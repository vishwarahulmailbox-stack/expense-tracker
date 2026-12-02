package com.expensetracker.sms

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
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

    /** Next run at the chosen time. [replace] = settings changed; otherwise keep an already planned run. */
    fun schedule(ctx: Context, replace: Boolean = false) {
        val wm = WorkManager.getInstance(ctx)
        if (!isOn(ctx)) { wm.cancelUniqueWork(WORK); return }
        val now = LocalDateTime.now()
        val m = minutes(ctx)
        var next = now.toLocalDate().atTime(LocalTime.of(m / 60, m % 60))
        if (!next.isAfter(now.plusMinutes(1))) next = next.plusDays(1)
        val req = OneTimeWorkRequestBuilder<DailySummaryWorker>()
            .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
            .build()
        wm.enqueueUniqueWork(WORK, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
    }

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

class DailySummaryWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        runCatching { DailySummary.showNow(applicationContext) }
        DailySummary.schedule(applicationContext, replace = true) // plan tomorrow's
        return Result.success()
    }
}
