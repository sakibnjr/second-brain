package com.planner.android.focus

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the process alive while a countdown is running. */
class FocusTimerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateCollection: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = FocusTimerManager.getInstance(this)
        val state = manager.refresh()
        // startForegroundService() requires startForeground() even when the timer
        // expires between the controller check and this callback.
        startForeground(
            FocusNotifications.RUNNING_NOTIFICATION_ID,
            FocusNotifications.buildRunningNotification(this, state)
        )
        if (!state.isRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        stateCollection?.cancel()
        stateCollection = serviceScope.launch {
            manager.state.collect { current ->
                if (!current.isRunning) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stateCollection?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}

object FocusTimerController {

    fun toggle(context: Context, presetId: String) {
        val manager = FocusTimerManager.getInstance(context)
        val state = manager.refresh()
        when {
            state.activePresetId == presetId && state.isRunning -> pause(context)
            state.activePresetId == presetId -> resume(context)
            else -> start(context, presetId)
        }
    }

    fun start(context: Context, presetId: String) {
        val manager = FocusTimerManager.getInstance(context)
        manager.startPreset(presetId)
        ensureService(context)
    }

    fun resume(context: Context) {
        val manager = FocusTimerManager.getInstance(context)
        manager.resume()
        ensureService(context)
    }

    fun pause(context: Context) {
        FocusTimerManager.getInstance(context).pause()
    }

    fun stop(context: Context) {
        FocusTimerManager.getInstance(context).stop()
    }

    fun ensureService(context: Context) {
        val manager = FocusTimerManager.getInstance(context)
        if (!manager.refresh().isRunning) return
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, FocusTimerService::class.java)
            )
        } catch (error: Exception) {
            // Background launch restrictions vary by Android version. The persisted
            // end timestamp remains valid and the next app/widget refresh re-syncs it.
            Log.w("FocusTimer", "Foreground timer service could not be started", error)
        }
    }
}
