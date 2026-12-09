package com.expensetracker.sms

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Home-screen widget: this month's spending, today's, and the budget left. Never shows income. */
class SpendWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Thread {
            runCatching { render(ctx, mgr, ids) }
            pending.finish()
        }.start()
    }

    companion object {
        /** Redraw all widgets (after a new SMS or an edit). Cheap when none are placed. */
        fun refresh(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = runCatching { mgr.getAppWidgetIds(ComponentName(ctx, SpendWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            Thread { runCatching { render(ctx, mgr, ids) } }.start()
        }

        private fun render(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val db = Db.get(ctx)
            Spend.cashWallet = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getBoolean("cash_wallet", false)
            val ym = YearMonth.now()
            val month = db.txnsInMonth(ym)
            val spent = Spend.spent(month)
            val dayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val today = Spend.spent(month.filter { it.timestamp >= dayStart })
            val budget = db.budgets(ym)[Categories.TOTAL]
            val open = PendingIntent.getActivity(
                ctx, 900, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val v = RemoteViews(ctx.packageName, R.layout.widget_spend).apply {
                setTextViewText(R.id.widget_spent, fmt(spent))
                setTextViewText(R.id.widget_today, "Today: ${fmt(today)}")
                if (budget != null && budget > 0) {
                    val left = budget - spent
                    setViewVisibility(R.id.widget_progress, View.VISIBLE)
                    setViewVisibility(R.id.widget_budget, View.VISIBLE)
                    setProgressBar(R.id.widget_progress, 100, ((spent / budget) * 100).toInt().coerceIn(0, 100), false)
                    setTextViewText(R.id.widget_budget, if (left >= 0) "${fmt(left)} left of ${fmt(budget)}" else "${fmt(-left)} over budget")
                } else {
                    setViewVisibility(R.id.widget_progress, View.GONE)
                    setViewVisibility(R.id.widget_budget, View.GONE)
                }
                setOnClickPendingIntent(R.id.widget_root, open)
            }
            mgr.updateAppWidget(ids, v)
        }
    }
}
