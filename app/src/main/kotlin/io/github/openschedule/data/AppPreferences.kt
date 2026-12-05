package io.github.openschedule.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 课表全局显示偏好 */
data class DisplaySettings(
    val showNonCurrentWeekCourses: Boolean = false,
    val showWeekend: Boolean = true
)

/** 课程提醒偏好 */
data class ReminderSettings(
    val enabled: Boolean = false,
    val minutesBefore: Int = 15,
    val onlyCurrentWeek: Boolean = true
)

/** 本地轻量偏好存储（SharedPreferences 封装，纯离线零额外依赖） */
class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _displaySettings = MutableStateFlow(loadDisplaySettings())
    val displaySettings: StateFlow<DisplaySettings> = _displaySettings.asStateFlow()

    private val _reminderSettings = MutableStateFlow(loadReminderSettings())
    val reminderSettings: StateFlow<ReminderSettings> = _reminderSettings.asStateFlow()

    fun setShowNonCurrentWeekCourses(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_NON_CURRENT_WEEK, show).apply()
        _displaySettings.value = _displaySettings.value.copy(showNonCurrentWeekCourses = show)
    }

    fun setShowWeekend(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_WEEKEND, show).apply()
        _displaySettings.value = _displaySettings.value.copy(showWeekend = show)
    }

    fun updateReminderSettings(settings: ReminderSettings) {
        val safeMinutes = settings.minutesBefore.coerceIn(1, 120)
        val normalized = settings.copy(minutesBefore = safeMinutes)
        prefs.edit()
            .putBoolean(KEY_REMINDER_ENABLED, normalized.enabled)
            .putInt(KEY_REMINDER_MINUTES_BEFORE, normalized.minutesBefore)
            .putBoolean(KEY_REMINDER_ONLY_CURRENT_WEEK, normalized.onlyCurrentWeek)
            .apply()
        _reminderSettings.value = normalized
    }

    private fun loadDisplaySettings(): DisplaySettings = DisplaySettings(
        showNonCurrentWeekCourses = prefs.getBoolean(KEY_SHOW_NON_CURRENT_WEEK, false),
        showWeekend = prefs.getBoolean(KEY_SHOW_WEEKEND, true)
    )

    private fun loadReminderSettings(): ReminderSettings = ReminderSettings(
        enabled = prefs.getBoolean(KEY_REMINDER_ENABLED, false),
        minutesBefore = prefs.getInt(KEY_REMINDER_MINUTES_BEFORE, 15).coerceIn(1, 120),
        onlyCurrentWeek = prefs.getBoolean(KEY_REMINDER_ONLY_CURRENT_WEEK, true)
    )

    companion object {
        private const val PREFS_NAME = "open_schedule_prefs"
        private const val KEY_SHOW_NON_CURRENT_WEEK = "show_non_current_week"
        private const val KEY_SHOW_WEEKEND = "show_weekend"
        private const val KEY_REMINDER_ENABLED = "reminder_enabled"
        private const val KEY_REMINDER_MINUTES_BEFORE = "reminder_minutes_before"
        private const val KEY_REMINDER_ONLY_CURRENT_WEEK = "reminder_only_current_week"
    }
}
