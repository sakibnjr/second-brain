package com.planner.android.focus

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class FocusPreset(
    val id: String,
    val label: String,
    val durationMinutes: Int
)

data class FocusTimerState(
    val activePresetId: String? = null,
    val activeLabel: String? = null,
    val durationMillis: Long = 0L,
    val remainingMillis: Long = 0L,
    val isRunning: Boolean = false,
    val completedLabel: String? = null,
    val completedAtMillis: Long = 0L
) {
    val hasActive: Boolean get() = activePresetId != null
    val isPaused: Boolean get() = hasActive && !isRunning
    val progress: Float
        get() = if (durationMillis <= 0L) {
            0f
        } else {
            (1f - remainingMillis.toFloat() / durationMillis.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * Owns customizable presets and the persistent timer state.
 *
 * The end timestamp is stored instead of only a countdown value, so process death,
 * widget reloads and device reboots do not reset or add time to a running session.
 */
class FocusTimerManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val preferences: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickerJob: Job? = null
    private var completionExpiryJob: Job? = null

    private val _presets = MutableStateFlow(readPresets())
    val presets: StateFlow<List<FocusPreset>> = _presets.asStateFlow()

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<FocusTimerState> = _state.asStateFlow()

    init {
        if (_state.value.isRunning) startTickerLocked()
    }

    @Synchronized
    fun addPreset(durationMinutes: Int, label: String = ""): FocusPreset {
        require(durationMinutes in MIN_MINUTES..MAX_MINUTES) {
            "Duration must be between $MIN_MINUTES and $MAX_MINUTES minutes"
        }
        val preset = FocusPreset(
            id = UUID.randomUUID().toString(),
            label = label.trim().ifBlank { "$durationMinutes min focus" },
            durationMinutes = durationMinutes
        )
        val updated = _presets.value + preset
        savePresets(updated)
        _presets.value = updated
        notifyWidget()
        return preset
    }

    @Synchronized
    fun deletePreset(presetId: String) {
        if (_state.value.activePresetId == presetId) stop()
        val updated = _presets.value.filterNot { it.id == presetId }
        if (updated.size == _presets.value.size) return
        savePresets(updated)
        _presets.value = updated
        notifyWidget()
    }

    @Synchronized
    fun startPreset(presetId: String) {
        val preset = _presets.value.firstOrNull { it.id == presetId } ?: return
        completionExpiryJob?.cancel()
        val durationMillis = preset.durationMinutes * 60_000L
        val now = System.currentTimeMillis()
        preferences.edit()
            .putString(KEY_ACTIVE_ID, preset.id)
            .putString(KEY_ACTIVE_LABEL, preset.label)
            .putLong(KEY_DURATION_MILLIS, durationMillis)
            .putLong(KEY_REMAINING_MILLIS, durationMillis)
            .putLong(KEY_END_AT_MILLIS, now + durationMillis)
            .putBoolean(KEY_RUNNING, true)
            .remove(KEY_COMPLETED_LABEL)
            .putLong(KEY_COMPLETED_AT_MILLIS, 0L)
            .apply()
        publish(readState())
        startTickerLocked()
    }

    @Synchronized
    fun pause() {
        val current = readState()
        if (!current.hasActive || !current.isRunning) return
        preferences.edit()
            .putBoolean(KEY_RUNNING, false)
            .putLong(KEY_REMAINING_MILLIS, current.remainingMillis)
            .remove(KEY_END_AT_MILLIS)
            .apply()
        tickerJob?.cancel()
        publish(readState())
    }

    @Synchronized
    fun resume() {
        val current = readState()
        if (!current.hasActive || current.isRunning) return
        if (current.remainingMillis <= 0L) {
            current.activePresetId?.let { startPreset(it) }
            return
        }
        val now = System.currentTimeMillis()
        preferences.edit()
            .putBoolean(KEY_RUNNING, true)
            .putLong(KEY_END_AT_MILLIS, now + current.remainingMillis)
            .apply()
        publish(readState())
        startTickerLocked()
    }

    @Synchronized
    fun stop() {
        tickerJob?.cancel()
        completionExpiryJob?.cancel()
        preferences.edit()
            .remove(KEY_ACTIVE_ID)
            .remove(KEY_ACTIVE_LABEL)
            .remove(KEY_DURATION_MILLIS)
            .remove(KEY_REMAINING_MILLIS)
            .remove(KEY_END_AT_MILLIS)
            .putBoolean(KEY_RUNNING, false)
            .remove(KEY_COMPLETED_LABEL)
            .putLong(KEY_COMPLETED_AT_MILLIS, 0L)
            .apply()
        publish(FocusTimerState())
    }

    /** Re-reads persistent state without broadcasting a normal tick. */
    @Synchronized
    fun refresh(): FocusTimerState {
        val snapshot = readState()
        if (snapshot.isRunning && snapshot.remainingMillis <= 0L) {
            complete(snapshot)
        } else {
            _state.value = snapshot
            if (snapshot.isRunning) startTickerLocked() else tickerJob?.cancel()
        }
        return _state.value
    }

    @Synchronized
    private fun tick() {
        val snapshot = readState()
        if (!snapshot.isRunning) {
            tickerJob?.cancel()
            return
        }
        if (snapshot.remainingMillis <= 0L) {
            complete(snapshot)
        } else {
            publish(snapshot)
        }
    }

    @Synchronized
    private fun complete(snapshot: FocusTimerState) {
        tickerJob?.cancel()
        val completedAt = System.currentTimeMillis()
        preferences.edit()
            .remove(KEY_ACTIVE_ID)
            .remove(KEY_ACTIVE_LABEL)
            .remove(KEY_DURATION_MILLIS)
            .remove(KEY_REMAINING_MILLIS)
            .remove(KEY_END_AT_MILLIS)
            .putBoolean(KEY_RUNNING, false)
            .putString(KEY_COMPLETED_LABEL, snapshot.activeLabel)
            .putLong(KEY_COMPLETED_AT_MILLIS, completedAt)
            .apply()
        publish(readState())
        val expiresAt = completedAt + COMPLETION_VISIBLE_MILLIS
        completionExpiryJob = scope.launch {
            delay((expiresAt - System.currentTimeMillis()).coerceAtLeast(0L))
            publish(readState())
        }
    }

    private fun startTickerLocked() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                tick()
            }
        }
    }

    private fun publish(newState: FocusTimerState) {
        val changed = _state.value != newState
        _state.value = newState
        if (changed) {
            FocusNotifications.onStateChanged(appContext, newState)
            notifyWidget()
        }
    }

    private fun notifyWidget() {
        appContext.sendBroadcast(
            Intent(appContext, FocusWidgetProvider::class.java).apply {
                action = FocusWidgetProvider.ACTION_REFRESH
            }
        )
    }

    private fun readState(): FocusTimerState {
        val activeId = preferences.getString(KEY_ACTIVE_ID, null)
        val completedLabel = preferences.getString(KEY_COMPLETED_LABEL, null)
        val completedAt = preferences.getLong(KEY_COMPLETED_AT_MILLIS, 0L)
        if (activeId.isNullOrBlank()) {
            val completionVisible = completedAt > 0L &&
                    System.currentTimeMillis() - completedAt < COMPLETION_VISIBLE_MILLIS
            return FocusTimerState(
                completedLabel = if (completionVisible) completedLabel else null,
                completedAtMillis = if (completionVisible) completedAt else 0L
            )
        }
        val running = preferences.getBoolean(KEY_RUNNING, false)
        val duration = preferences.getLong(KEY_DURATION_MILLIS, 0L)
        val remaining = if (running) {
            val endAt = preferences.getLong(KEY_END_AT_MILLIS, 0L)
            (endAt - System.currentTimeMillis()).coerceAtLeast(0L)
        } else {
            preferences.getLong(KEY_REMAINING_MILLIS, 0L).coerceAtLeast(0L)
        }
        return FocusTimerState(
            activePresetId = activeId,
            activeLabel = preferences.getString(KEY_ACTIVE_LABEL, null) ?: "Focus",
            durationMillis = duration,
            remainingMillis = remaining,
            isRunning = running,
            completedLabel = completedLabel,
            completedAtMillis = completedAt
        )
    }

    private fun readPresets(): List<FocusPreset> {
        val raw = preferences.getString(KEY_PRESETS_JSON, null) ?: return defaultPresets()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    add(
                        FocusPreset(
                            id = item.getString("id"),
                            label = item.optString("label", "Focus"),
                            durationMinutes = item.getInt("durationMinutes")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            defaultPresets()
        }
    }

    private fun savePresets(presets: List<FocusPreset>) {
        val array = JSONArray()
        presets.forEach { preset ->
            array.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("label", preset.label)
                    .put("durationMinutes", preset.durationMinutes)
            )
        }
        preferences.edit().putString(KEY_PRESETS_JSON, array.toString()).apply()
    }

    private fun defaultPresets(): List<FocusPreset> = listOf(
        FocusPreset("preset_10", "Quick focus", 10),
        FocusPreset("preset_15", "Short focus", 15),
        FocusPreset("preset_25", "Classic Pomodoro", 25)
    )

    companion object {
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 180

        private const val COMPLETION_VISIBLE_MILLIS = 10 * 60_000L
        private const val PREFS_NAME = "second_brain_focus"
        private const val KEY_PRESETS_JSON = "presets_json"
        private const val KEY_ACTIVE_ID = "active_id"
        private const val KEY_ACTIVE_LABEL = "active_label"
        private const val KEY_DURATION_MILLIS = "duration_millis"
        private const val KEY_REMAINING_MILLIS = "remaining_millis"
        private const val KEY_END_AT_MILLIS = "end_at_millis"
        private const val KEY_RUNNING = "running"
        private const val KEY_COMPLETED_LABEL = "completed_label"
        private const val KEY_COMPLETED_AT_MILLIS = "completed_at_millis"

        @Volatile
        private var INSTANCE: FocusTimerManager? = null

        fun getInstance(context: Context): FocusTimerManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FocusTimerManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun formatRemaining(millis: Long): String {
            val totalSeconds = (millis.coerceAtLeast(0L) + 999L) / 1_000L
            val hours = totalSeconds / 3_600L
            val minutes = (totalSeconds % 3_600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%02d:%02d".format(minutes, seconds)
            }
        }
    }
}
