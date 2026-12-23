package com.planner.android.focus

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.planner.android.R

class FocusWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return FocusWidgetFactory(applicationContext)
    }
}

private class FocusWidgetFactory(context: Context) : RemoteViewsService.RemoteViewsFactory {
    private val appContext = context.applicationContext
    private val manager = FocusTimerManager.getInstance(appContext)
    private var presets: List<FocusPreset> = emptyList()
    private var state: FocusTimerState = FocusTimerState()

    override fun onCreate() {
        reload()
    }

    override fun onDataSetChanged() {
        reload()
    }

    override fun onDestroy() {
        presets = emptyList()
    }

    override fun getCount(): Int = presets.size

    override fun getViewAt(position: Int): RemoteViews {
        val preset = presets[position]
        val isActive = state.activePresetId == preset.id
        val title = if (isActive) {
            "${preset.label} · ${if (state.isRunning) "Running" else "Paused"}"
        } else {
            "${preset.label} · ${preset.durationMinutes} min"
        }
        val action = when {
            isActive && state.isRunning -> "Pause"
            isActive -> "Resume"
            else -> "Start"
        }
        return RemoteViews(appContext.packageName, R.layout.focus_widget_item).apply {
            setTextViewText(R.id.focus_widget_item_title, title)
            setTextViewText(R.id.focus_widget_item_action, action)
            setTextColor(
                R.id.focus_widget_item_action,
                if (isActive) Color.rgb(0x6C, 0x5C, 0xE7) else Color.DKGRAY
            )
            setOnClickFillInIntent(
                R.id.focus_widget_item_action,
                Intent().putExtra(FocusWidgetProvider.EXTRA_PRESET_ID, preset.id)
            )
        }
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false

    private fun reload() {
        state = manager.refresh()
        presets = manager.presets.value
    }
}
