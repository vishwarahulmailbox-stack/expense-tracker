package com.expensetracker.sms

import android.content.Context
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * A daily evening nudge (9 PM by default) with what was spent today.
 * Built on the phone from saved transactions; turned off or re-timed in Settings.
 */
object DailySummary {
    private const val WORK = "daily-summary"
    const val PREF_ON = "daily_summary_on"
    const val PREF_MINUTES = "daily_summary_minutes"
    const val DEFAULT_MINUTES = 21 * 60

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    fun isOn(ctx: Context) = prefs(ctx).getBoolean(PREF_ON, true)
    fun minutes(ctx: Context) = prefs(ctx).getInt(PREF_MINUTES, DEFAULT_MINUTES)

    fun set(ctx: Context, on: Boolean, minutes: Int) {
        prefs(ctx).edit().putBoolean(PREF_ON, on).putInt(PREF_MINUTES, minutes).apply()
        schedule(ctx, replace = true)
    }

    /**
     * Next summary at the chosen time. Uses an "allow while idle" alarm, so it arrives on time
     * even when the phone is resting (WorkManager could run it 15–60 min late). No special
     * permission needed. [replace] is kept for callers; the alarm is always re-set.
     */
    @Suppress("UNUSED_PARAMETER")
    fun schedule(ctx: Context, replace: Boolean = false) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK) // older versions used WorkManager
        val am = ctx.getSystemService(android.app.AlarmManager::class.java) ?: return
        val pi = android.app.PendingIntent.getBroadcast(
            ctx, 9001, android.content.Intent(ctx, DailySummaryReceiver::class.java).setAction(ACTION),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.cancel(pi)
        if (!isOn(ctx)) return
        val now = LocalDateTime.now()
        val m = minutes(ctx)
        var next = now.toLocalDate().atTime(LocalTime.of(m / 60, m % 60))
        if (!next.isAfter(now.plusSeconds(30))) next = next.plusDays(1)
        val at = next.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
    }

    const val ACTION = "com.expensetracker.sms.DAILY_SUMMARY"

    /** Title and text for a day. Pure, so it can be unit-tested. */
    fun message(txns: List<Txn>, day: LocalDate): Pair<String, String> {
        val spends = txns.filter {
            it.isDebit && !it.ignored && it.category != Categories.SELF && toLocalDate(it.timestamp) == day
        }
        if (spends.isEmpty()) {
            return "No spends tracked today" to
                "Nice, a no-spend day! Paid cash somewhere? Add it in a tap so your month stays accurate."
        }
        val total = spends.sumOf { it.amount }
        val top = spends.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }.take(3)
            .joinToString(", ") { "${it.key} ${fmt(it.value)}" }
        val n = spends.size
        return "Today you spent ${fmt(total)}" to
            "$n payment${if (n == 1) "" else "s"} · $top. Have a look and check the categories are right."
    }

    fun showNow(ctx: Context) {
        val today = LocalDate.now()
        val (title, text) = message(Db.get(ctx).txnsInMonth(java.time.YearMonth.from(today)), today)
        Notifier.dailySummary(ctx, title, text)
    }
}

/** Kept so work queued by older versions finds its class; it only moves the schedule to an alarm. */
class DailySummaryWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        DailySummary.schedule(applicationContext)
        return Result.success()
    }
}

/** The alarm fired: show today's summary and set tomorrow's. */
class DailySummaryReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        if (intent.action != DailySummary.ACTION) return
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                runCatching { DailySummary.showNow(app) }
                DailySummary.schedule(app)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** Alarms are cleared on reboot, app update or clock change: set the daily summary again. */
class RescheduleReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: android.content.Intent) {
        runCatching { DailySummary.schedule(context.applicationContext) }
    }
}
