package com.planner.android.focus

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import com.planner.android.MainActivity
import com.planner.android.R

class FocusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateWidgets(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                FocusTimerManager.getInstance(context).refresh()
                updateWidgets(context, widgetIds(context))
            }
            ACTION_CONTROL -> {
                intent.getStringExtra(EXTRA_PRESET_ID)?.let { presetId ->
                    FocusTimerController.toggle(context, presetId)
                }
            }
            ACTION_PAUSE -> FocusTimerController.pause(context)
            ACTION_STOP -> FocusTimerController.stop(context)
        }
        if (
            intent.action == ACTION_CONTROL ||
            intent.action == ACTION_PAUSE ||
            intent.action == ACTION_STOP
        ) {
            // Let the launcher finish the click before applying the final views.
            Handler(Looper.getMainLooper()).postDelayed(
                { updateWidgets(context, widgetIds(context)) },
                500L
            )
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_REFRESH = "com.planner.android.focus.action.REFRESH"
        const val ACTION_CONTROL = "com.planner.android.focus.action.CONTROL"
        const val ACTION_PAUSE = "com.planner.android.focus.action.PAUSE"
        const val ACTION_STOP = "com.planner.android.focus.action.STOP"
        const val EXTRA_PRESET_ID = "com.planner.android.focus.extra.PRESET_ID"

        private const val OPEN_REQUEST = 7_301
        private const val STOP_REQUEST = 7_302
        private const val CONTROL_REQUEST = 7_303

        @Volatile
        private var lastListSignature: String? = null

        fun requestUpdate(context: Context) {
            context.sendBroadcast(
                Intent(context, FocusWidgetProvider::class.java).apply {
                    action = ACTION_REFRESH
                }
            )
        }

        private fun widgetIds(context: Context): IntArray {
            return AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, FocusWidgetProvider::class.java)
            )
        }

        private fun updateWidgets(context: Context, appWidgetIds: IntArray) {
            if (appWidgetIds.isEmpty()) return
            val manager = FocusTimerManager.getInstance(context)
            val state = manager.refresh()
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val status = when {
                state.isRunning -> "${FocusTimerManager.formatRemaining(state.remainingMillis)} left"
                state.isPaused -> "Paused · ${FocusTimerManager.formatRemaining(state.remainingMillis)}"
                state.completedAtMillis > 0L &&
                        System.currentTimeMillis() - state.completedAtMillis < 10 * 60_000L -> "Session complete"
                else -> "Choose a timer"
            }

            val listSignature = buildString {
                manager.presets.value.forEach { preset ->
                    append(preset.id).append(':').append(preset.label).append(':')
                        .append(preset.durationMinutes).append('|')
                }
                append(state.activePresetId).append(':').append(state.isRunning)
            }

            appWidgetIds.forEach { appWidgetId ->
                val views = RemoteViews(context.packageName, R.layout.focus_widget)
                views.setTextViewText(R.id.focus_widget_status, status)
                views.setViewVisibility(
                    R.id.focus_widget_stop,
                    if (state.hasActive) View.VISIBLE else View.GONE
                )

                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("com.planner.android.extra.OPEN_FOCUS", true)
                }
                views.setOnClickPendingIntent(
                    R.id.focus_widget_header,
                    PendingIntent.getActivity(
                        context,
                        OPEN_REQUEST,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                views.setOnClickPendingIntent(
                    R.id.focus_widget_stop,
                    PendingIntent.getBroadcast(
                        context,
                        STOP_REQUEST,
                        Intent(context, FocusWidgetProvider::class.java).apply {
                            action = ACTION_STOP
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )

                val adapterIntent = Intent(context, FocusWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    data = Uri.parse("focus-widget://$appWidgetId")
                }
                views.setRemoteAdapter(R.id.focus_preset_list, adapterIntent)
                views.setEmptyView(R.id.focus_preset_list, R.id.focus_widget_empty)

                val controlIntent = Intent(context, FocusWidgetProvider::class.java).apply {
                    action = ACTION_CONTROL
                }
                views.setPendingIntentTemplate(
                    R.id.focus_preset_list,
                    PendingIntent.getBroadcast(
                        context,
                        CONTROL_REQUEST,
                        controlIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                )
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
            if (lastListSignature != listSignature) {
                lastListSignature = listSignature
                appWidgetManager.notifyAppWidgetViewDataChanged(
                    appWidgetIds,
                    R.id.focus_preset_list
                )
            }
        }
    }
}
