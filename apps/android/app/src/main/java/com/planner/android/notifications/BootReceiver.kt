package com.planner.android.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import com.planner.android.focus.FocusTimerController
import com.planner.android.focus.FocusTimerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val supportedActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED
        )
        if (action in supportedActions) {
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                context.getSystemService(UserManager::class.java)?.isUserUnlocked == false
            ) {
                // Room and SharedPreferences are credential-protected until first unlock.
                return
            }
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    ReminderScheduler.rescheduleAllFromDatabase(context.applicationContext)
                    FocusTimerManager.getInstance(context.applicationContext).refresh()
                    try {
                        FocusTimerController.ensureService(context.applicationContext)
                    } catch (_: Exception) {
                        // Some Android versions restrict foreground-service launch from boot.
                        // Persistent end-time state still keeps the countdown correct.
                    }
                } catch (_: Exception) {
                    // A failed reschedule must not crash the broadcast process.
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
