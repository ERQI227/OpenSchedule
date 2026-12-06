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

/** 提醒通知提示样式（分别对应独立 Android 通知渠道，切换立即生效） */
enum class ReminderAlertStyle(val label: String) {
    SOUND_AND_VIBRATE("响铃与震动"),
    VIBRATE_ONLY("仅震动"),
    SILENT("静默通知")
}

/** 课程提醒偏好 */
data class ReminderSettings(
    /** 闹钟通知总开关：由用户自主决定是否需要任何课前/早晚/待办闹钟通知（默认关闭） */
    val masterNotificationEnabled: Boolean = false,
    val enabled: Boolean = false,
    val minutesBefore: Int = 15,
    val onlyCurrentWeek: Boolean = true,
    val skipWeekend: Boolean = false,
    val alertStyle: ReminderAlertStyle = ReminderAlertStyle.SOUND_AND_VIBRATE,
    val morningSummaryEnabled: Boolean = false,
    val morningSummaryTime: String = "07:30",
    val eveningPreviewEnabled: Boolean = false,
    val eveningPreviewTime: String = "21:30"
)

/** 应用主题模式 */
enum class ThemeMode(val label: String) {
    FOLLOW_SYSTEM("跟随系统"),
    LIGHT("浅色模式"),
    DARK("深色模式")
}

/** 应用默认启动页 */
enum class StartPage(val label: String, val tabIndex: Int) {
    TODAY("今日课表", 0),
    WEEK("课表", 1),
    TODO("待办", 2)
}

/** 本地轻量偏好存储（SharedPreferences 封装，纯离线零额外依赖） */
class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _displaySettings = MutableStateFlow(loadDisplaySettings())
    val displaySettings: StateFlow<DisplaySettings> = _displaySettings.asStateFlow()

    private val _reminderSettings = MutableStateFlow(loadReminderSettings())
    val reminderSettings: StateFlow<ReminderSettings> = _reminderSettings.asStateFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _startPage = MutableStateFlow(loadStartPage())
    val startPage: StateFlow<StartPage> = _startPage.asStateFlow()

    fun setShowNonCurrentWeekCourses(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_NON_CURRENT_WEEK, show).apply()
        _displaySettings.value = _displaySettings.value.copy(showNonCurrentWeekCourses = show)
    }

    fun setShowWeekend(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_WEEKEND, show).apply()
        _displaySettings.value = _displaySettings.value.copy(showWeekend = show)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setStartPage(page: StartPage) {
        prefs.edit().putString(KEY_START_PAGE, page.name).apply()
        _startPage.value = page
    }

    fun updateReminderSettings(settings: ReminderSettings) {
        val safeMinutes = settings.minutesBefore.coerceIn(1, 120)
        val safeMorning = normalizeHHmm(settings.morningSummaryTime, "07:30")
        val safeEvening = normalizeHHmm(settings.eveningPreviewTime, "21:30")
        val normalized = settings.copy(
            minutesBefore = safeMinutes,
            morningSummaryTime = safeMorning,
            eveningPreviewTime = safeEvening
        )
        prefs.edit()
            .putBoolean(KEY_REMINDER_MASTER_ENABLED, normalized.masterNotificationEnabled)
            .putBoolean(KEY_REMINDER_ENABLED, normalized.enabled)
            .putInt(KEY_REMINDER_MINUTES_BEFORE, normalized.minutesBefore)
            .putBoolean(KEY_REMINDER_ONLY_CURRENT_WEEK, normalized.onlyCurrentWeek)
            .putBoolean(KEY_REMINDER_SKIP_WEEKEND, normalized.skipWeekend)
            .putString(KEY_REMINDER_ALERT_STYLE, normalized.alertStyle.name)
            .putBoolean(KEY_REMINDER_MORNING_ENABLED, normalized.morningSummaryEnabled)
            .putString(KEY_REMINDER_MORNING_TIME, normalized.morningSummaryTime)
            .putBoolean(KEY_REMINDER_EVENING_ENABLED, normalized.eveningPreviewEnabled)
            .putString(KEY_REMINDER_EVENING_TIME, normalized.eveningPreviewTime)
            .apply()
        _reminderSettings.value = normalized
    }

    private fun loadDisplaySettings(): DisplaySettings = DisplaySettings(
        showNonCurrentWeekCourses = prefs.getBoolean(KEY_SHOW_NON_CURRENT_WEEK, false),
        showWeekend = prefs.getBoolean(KEY_SHOW_WEEKEND, true)
    )

    private fun loadReminderSettings(): ReminderSettings {
        val enabled = prefs.getBoolean(KEY_REMINDER_ENABLED, false)
        val morning = prefs.getBoolean(KEY_REMINDER_MORNING_ENABLED, false)
        val evening = prefs.getBoolean(KEY_REMINDER_EVENING_ENABLED, false)
        val legacyAnyOn = enabled || morning || evening
        val master = if (prefs.contains(KEY_REMINDER_MASTER_ENABLED)) {
            prefs.getBoolean(KEY_REMINDER_MASTER_ENABLED, false)
        } else {
            legacyAnyOn
        }
        return ReminderSettings(
            masterNotificationEnabled = master,
            enabled = enabled,
            minutesBefore = prefs.getInt(KEY_REMINDER_MINUTES_BEFORE, 15).coerceIn(1, 120),
            onlyCurrentWeek = prefs.getBoolean(KEY_REMINDER_ONLY_CURRENT_WEEK, true),
            skipWeekend = prefs.getBoolean(KEY_REMINDER_SKIP_WEEKEND, false),
            alertStyle = runCatching {
                ReminderAlertStyle.valueOf(
                    prefs.getString(KEY_REMINDER_ALERT_STYLE, ReminderAlertStyle.SOUND_AND_VIBRATE.name).orEmpty()
                )
            }.getOrDefault(ReminderAlertStyle.SOUND_AND_VIBRATE),
            morningSummaryEnabled = morning,
            morningSummaryTime = normalizeHHmm(prefs.getString(KEY_REMINDER_MORNING_TIME, "07:30"), "07:30"),
            eveningPreviewEnabled = evening,
            eveningPreviewTime = normalizeHHmm(prefs.getString(KEY_REMINDER_EVENING_TIME, "21:30"), "21:30")
        )
    }

    private fun normalizeHHmm(raw: String?, fallback: String): String {
        val text = raw?.trim().orEmpty()
        return if (Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(text)) text else fallback
    }

    private fun loadThemeMode(): ThemeMode =
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, ThemeMode.FOLLOW_SYSTEM.name).orEmpty()) }
            .getOrDefault(ThemeMode.FOLLOW_SYSTEM)

    private fun loadStartPage(): StartPage =
        runCatching { StartPage.valueOf(prefs.getString(KEY_START_PAGE, StartPage.WEEK.name).orEmpty()) }
            .getOrDefault(StartPage.WEEK)

    companion object {
        private const val PREFS_NAME = "open_schedule_prefs"
        private const val KEY_SHOW_NON_CURRENT_WEEK = "show_non_current_week"
        private const val KEY_SHOW_WEEKEND = "show_weekend"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_START_PAGE = "start_page"
        private const val KEY_REMINDER_MASTER_ENABLED = "reminder_master_enabled"
        private const val KEY_REMINDER_ENABLED = "reminder_enabled"
        private const val KEY_REMINDER_MINUTES_BEFORE = "reminder_minutes_before"
        private const val KEY_REMINDER_ONLY_CURRENT_WEEK = "reminder_only_current_week"
        private const val KEY_REMINDER_SKIP_WEEKEND = "reminder_skip_weekend"
        private const val KEY_REMINDER_ALERT_STYLE = "reminder_alert_style"
        private const val KEY_REMINDER_MORNING_ENABLED = "reminder_morning_enabled"
        private const val KEY_REMINDER_MORNING_TIME = "reminder_morning_time"
        private const val KEY_REMINDER_EVENING_ENABLED = "reminder_evening_enabled"
        private const val KEY_REMINDER_EVENING_TIME = "reminder_evening_time"
    }
}
