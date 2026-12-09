package com.expensetracker.sms

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.expensetracker.sms.ui.App
import com.expensetracker.sms.ui.AppTheme

/** What a notification asked us to open. */
data class LaunchRequest(val openBills: Boolean, val payBillId: Long?, val editTxnId: Long? = null)

class MainActivity : FragmentActivity() {
    private val launch = mutableStateOf<LaunchRequest?>(null)
    private val prefs by lazy { getSharedPreferences("prefs", MODE_PRIVATE) }
    /** App lock (Settings): covers the app until the phone's screen lock is used. */
    private val locked = mutableStateOf(false)
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applySecure(this)
        com.expensetracker.sms.ui.AppLang.init(this)
        if (savedInstanceState == null) locked.value = prefs.getBoolean(PREF_APP_LOCK, false)
        BillReminders.schedule(this)
        DailySummary.schedule(this)
        handle(intent)
        setContent {
            AppTheme {
                androidx.compose.foundation.layout.Box {
                    App(launch = launch.value, onLaunchHandled = { launch.value = null })
                    if (locked.value) com.expensetracker.sms.ui.LockScreen { unlock() }
                }
            }
        }
        if (locked.value) unlock()
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Lock again after 30 s in the background (not when coming back from the file picker etc. quickly).
        if (prefs.getBoolean(PREF_APP_LOCK, false) && stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 30_000) {
            locked.value = true
            unlock()
        }
    }

    private fun unlock() {
        com.expensetracker.sms.ui.unlockWithDeviceLock(
            this,
            onSuccess = { locked.value = false },
            // Screen lock was removed from the phone: don't trap the user out of their data.
            onNoScreenLock = { prefs.edit().putBoolean(PREF_APP_LOCK, false).apply(); locked.value = false },
            title = "Unlock Expense Tracker",
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    companion object {
        const val PREF_APP_LOCK = "app_lock"
        const val PREF_SECURE = "hide_in_recents"

        /** "Hide in recent apps": blank preview in the app switcher and no screenshots. */
        fun applySecure(a: android.app.Activity) {
            val on = a.getSharedPreferences("prefs", MODE_PRIVATE).getBoolean(PREF_SECURE, false)
            if (on) a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else a.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        val pay = i.getLongExtra(Notifier.EXTRA_PAY_BILL, -1L).takeIf { it > 0 }
        val open = i.getBooleanExtra(Notifier.EXTRA_OPEN_BILLS, false)
        val edit = i.getLongExtra(Notifier.EXTRA_EDIT_TXN, -1L).takeIf { it > 0 }
        if (edit != null) {
            androidx.core.app.NotificationManagerCompat.from(this).cancel(Notifier.txnNotifId(edit))
            launch.value = LaunchRequest(openBills = false, payBillId = null, editTxnId = edit)
        } else if (pay != null || open) launch.value = LaunchRequest(openBills = true, payBillId = pay)
    }
}
