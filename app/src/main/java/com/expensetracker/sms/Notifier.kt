package com.expensetracker.sms

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.YearMonth

object Notifier {
    private const val CH_TXN = "txns"
    private const val CH_BUDGET = "budget"
    private const val CH_BILLS = "bills"
    private const val CH_DAILY = "daily"
    const val EXTRA_OPEN_BILLS = "open_bills"
    const val EXTRA_PAY_BILL = "pay_bill_id"
    const val EXTRA_EDIT_TXN = "edit_txn"

    private fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TXN, "New transactions", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_BUDGET, "Budget alerts", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_BILLS, "Bill reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_DAILY, "Daily spending summary", NotificationManager.IMPORTANCE_DEFAULT))
    }

    @SuppressLint("MissingPermission")
    private fun show(ctx: Context, channel: String, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(ctx)
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    fun dailySummary(ctx: Context, title: String, text: String) = show(ctx, CH_DAILY, 7001, title, text)

    fun newTxn(ctx: Context, t: Txn) {
        val hideIncome = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getBoolean("hide_income", true)
        val title = when {
            t.isDebit -> "${fmt(t.amount)} spent · ${t.merchant}"
            hideIncome -> "Money received · ${t.merchant}" // amount stays behind the screen lock
            else -> "${fmt(t.amount)} received · ${t.merchant}"
        }
        if (!t.isDebit) {
            show(ctx, CH_TXN, txnNotifId(t.id), title, "${t.category} · tap to change category")
            return
        }
        // Spends get two quick actions: keep the category (teaches the AI) or change it.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(ctx)
        val id = txnNotifId(t.id)
        val change = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_EDIT_TXN, t.id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val ok = PendingIntent.getBroadcast(
            ctx, id, Intent(ctx, TxnActionReceiver::class.java).setAction(TxnActionReceiver.CONFIRM).putExtra(EXTRA_EDIT_TXN, t.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CH_TXN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(t.category)
            .setContentIntent(change)
            .setAutoCancel(true)
            .addAction(0, "✓ ${t.category}", ok)
            .addAction(0, "Change", change)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    fun txnNotifId(id: Long) = (id % 100000).toInt() + 10

    fun budget(ctx: Context, id: Int, title: String, text: String) = show(ctx, CH_BUDGET, id, title, text)

    /** Bill reminder with a "Pay now" action (opens the app, which opens the UPI app). */
    @SuppressLint("MissingPermission")
    fun billReminder(ctx: Context, bill: Bill, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannels(ctx)
        val id = 50_000 + (bill.id % 100_000).toInt()
        val open = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_OPEN_BILLS, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CH_BILLS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (!bill.autopay) {
            val pay = PendingIntent.getActivity(
                ctx, id + 1, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_PAY_BILL, bill.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, "Pay now", pay)
        }
        NotificationManagerCompat.from(ctx).notify(id, b.build())
    }

    fun billPaid(ctx: Context, bill: Bill, t: Txn) =
        show(ctx, CH_BILLS, 60_000 + (bill.id % 100_000).toInt(), "✅ ${bill.name} paid", "${fmt(t.amount)} payment detected and marked as paid.")
}

object BudgetAlerts {
    fun onNewDebit(ctx: Context, t: Txn) {
        val db = Db.get(ctx)
        val budgets = db.budgets(YearMonth.now())
        if (budgets.isEmpty()) return
        val all = db.txnsInMonth(YearMonth.now())
        val month = all.filter { it.isDebit && !it.ignored }

        budgets[Categories.TOTAL]?.let { limit ->
            val now = Spend.spent(all)
            check(ctx, 1, "Monthly budget", now - t.amount, now, limit)
        }
        budgets[t.category]?.let { limit ->
            val now = month.filter { it.category == t.category }.sumOf { it.amount }
            check(ctx, 2 + (t.category.hashCode() and 0xFFFF), "${t.category} budget", now - t.amount, now, limit)
        }
    }

    private fun check(ctx: Context, id: Int, name: String, before: Double, now: Double, limit: Double) {
        when {
            before < limit && now >= limit ->
                Notifier.budget(ctx, id, "⚠️ $name exceeded", "Spent ${fmt(now)} of ${fmt(limit)} this month (over by ${fmt(now - limit)}).")
            before < 0.8 * limit && now >= 0.8 * limit ->
                Notifier.budget(ctx, id, "$name: 80% used", "Spent ${fmt(now)} of ${fmt(limit)}. Only ${fmt(limit - now)} left this month.")
        }
    }
}

/** "✓ Food" on a new-spend notification: the category is right. Marks it reviewed and teaches the AI. */
class TxnActionReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != CONFIRM) return
        val id = intent.getLongExtra(Notifier.EXTRA_EDIT_TXN, -1L).takeIf { it > 0 } ?: return
        NotificationManagerCompat.from(ctx).cancel(Notifier.txnNotifId(id))
        val pending = goAsync()
        Thread {
            runCatching {
                val db = Db.get(ctx)
                db.txn(id)?.let { t ->
                    db.update(t.copy(aiReviewed = true))
                    CategoryAI.learn(ctx, t.merchant, t.category, 1f)
                    DataBus.bump()
                }
            }
            pending.finish()
        }.start()
    }

    companion object { const val CONFIRM = "com.expensetracker.sms.CONFIRM_CATEGORY" }
}
