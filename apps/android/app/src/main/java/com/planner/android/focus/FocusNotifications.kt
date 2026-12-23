package com.planner.android.focus

import android.Manifest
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
import com.planner.android.MainActivity

object FocusNotifications {
    const val RUNNING_CHANNEL_ID = "focus_timer_running"
    const val COMPLETION_CHANNEL_ID = "focus_timer_completion"
    const val RUNNING_NOTIFICATION_ID = 7_201
    private const val COMPLETION_NOTIFICATION_ID = 7_202
    private const val OPEN_FOCUS_REQUEST = 7_210
    private const val PAUSE_REQUEST = 7_211
    private const val STOP_REQUEST = 7_212

    @Volatile
    private var channelsCreated = false

    @Volatile
    private var lastNotifiedCompletion: Long = 0L

    fun onStateChanged(context: Context, state: FocusTimerState) {
        ensureChannels(context)
        if (state.isRunning) {
            notifyRunning(context, state)
        } else {
            cancelRunning(context)
            if (
                state.completedAtMillis > 0L &&
                !state.completedLabel.isNullOrBlank() &&
                lastNotifiedCompletion != state.completedAtMillis
            ) {
                lastNotifiedCompletion = state.completedAtMillis
                showCompleted(context, state.completedLabel)
            }
        }
    }

    fun buildRunningNotification(context: Context, state: FocusTimerState): android.app.Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            OPEN_FOCUS_REQUEST,
            openFocusIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getBroadcast(
            context,
            PAUSE_REQUEST,
            Intent(context, FocusWidgetProvider::class.java).apply {
                action = FocusWidgetProvider.ACTION_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getBroadcast(
            context,
            STOP_REQUEST,
            Intent(context, FocusWidgetProvider::class.java).apply {
                action = FocusWidgetProvider.ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val remaining = FocusTimerManager.formatRemaining(state.remainingMillis)
        return NotificationCompat.Builder(context, RUNNING_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("$remaining left")
            .setContentText(state.activeLabel ?: "Focus session")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory("timer")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, (state.progress * 100).toInt(), false)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                pauseIntent
            )
            .addAction(
                android.R.drawable.ic_delete,
                "Stop",
                stopIntent
            )
            .build()
    }

    fun cancelRunning(context: Context) {
        NotificationManagerCompat.from(context).cancel(RUNNING_NOTIFICATION_ID)
    }

    private fun notifyRunning(context: Context, state: FocusTimerState) {
        if (!hasNotificationPermission(context)) return
        try {
            NotificationManagerCompat.from(context).notify(
                RUNNING_NOTIFICATION_ID,
                buildRunningNotification(context, state)
            )
        } catch (_: SecurityException) {
        }
    }

    private fun showCompleted(context: Context, label: String) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return
        val openIntent = PendingIntent.getActivity(
            context,
            OPEN_FOCUS_REQUEST,
            openFocusIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, COMPLETION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Focus session complete")
            .setContentText("Great work—$label is finished.")
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory("timer")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(COMPLETION_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun openFocusIntent(context: Context): Intent {
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("com.planner.android.extra.OPEN_FOCUS", true)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannels(context: Context) {
        if (channelsCreated || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        synchronized(this) {
            if (channelsCreated) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    RUNNING_CHANNEL_ID,
                    "Focus timer",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Live countdown for the active Pomodoro timer"
                    setShowBadge(false)
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    COMPLETION_CHANNEL_ID,
                    "Focus completions",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when a Pomodoro session finishes"
                }
            )
            channelsCreated = true
        }
    }
}
