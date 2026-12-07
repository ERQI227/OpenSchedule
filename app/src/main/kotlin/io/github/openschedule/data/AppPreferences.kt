package io.github.openschedule.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 课表全局显示与壁纸外观偏好 */
data class DisplaySettings(
    val showNonCurrentWeekCourses: Boolean = false,
    val showWeekend: Boolean = true,
    /** 自定义课表背景壁纸路径（私有目录文件，null 表示纯色默认背景） */
    val wallpaperPath: String? = null,
    /** 壁纸遮罩柔和度（0.0f..0.75f，浅色模式叠白柔化、深色模式叠黑压暗以保文字清晰） */
    val wallpaperDimAlpha: Float = 0.28f,
    /** 课程卡片不透明度（0.55f..1.0f，低于 1.0f 时配合微亮描边呈现通透毛玻璃质感） */
    val cardOpacity: Float = 0.90f
)

/** 现有 3 款桌面小组件的背景与文字配色风格 */
enum class WidgetStyleMode(val label: String) {
    FOLLOW_SYSTEM("跟随系统"),
    LIGHT("浅色底 · 深色字"),
    DARK("深色底 · 浅色字"),
    TRANSPARENT_DARK_TEXT("透明底 · 深色字"),
    TRANSPARENT_LIGHT_TEXT("透明底 · 浅色字")
}

/** 桌面小组件透明度与配色偏好（统一作用于今日 4×2、今日 2×2、下节课 2×2） */
data class WidgetAppearanceSettings(
    val styleMode: WidgetStyleMode = WidgetStyleMode.FOLLOW_SYSTEM,
    /** 背景不透明度百分比（0 = 全透明，100 = 完全不透明实色） */
    val bgOpacityPercent: Int = 92
)

/** 上课自动静音模式 */
enum class AutoMuteMode(val label: String) {
    VIBRATE("仅震动（推荐）"),
    SILENT("完全静音")
}

/** 提醒通知提示样式（分别对应独立 Android 通知渠道，切换立即生效） */
enum class ReminderAlertStyle(val label: String) {
    SOUND_AND_VIBRATE("响铃与震动"),
    VIBRATE_ONLY("仅震动"),
    SILENT("静默通知")
}

/** 课程提醒与上课自动静音偏好 */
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
    val eveningPreviewTime: String = "21:30",
    /** 上课自动静音开关（独立于通知弹窗，可单独开启） */
    val autoMuteEnabled: Boolean = false,
    val autoMuteMode: AutoMuteMode = AutoMuteMode.VIBRATE,
    /** 自动合并间隔 ≤25 分钟的连堂课，课间不反复切回响铃 */
    val autoMuteMergeContinuous: Boolean = true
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

    private val _widgetAppearance = MutableStateFlow(loadWidgetAppearance())
    val widgetAppearance: StateFlow<WidgetAppearanceSettings> = _widgetAppearance.asStateFlow()

    private val _autoMuteActive = MutableStateFlow(prefs.getBoolean(KEY_AUTO_MUTE_ACTIVE, false))
    val autoMuteActive: StateFlow<Boolean> = _autoMuteActive.asStateFlow()

    fun setShowNonCurrentWeekCourses(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_NON_CURRENT_WEEK, show).apply()
        _displaySettings.value = _displaySettings.value.copy(showNonCurrentWeekCourses = show)
    }

    fun setShowWeekend(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_WEEKEND, show).apply()
        _displaySettings.value = _displaySettings.value.copy(showWeekend = show)
    }

    fun setScheduleWallpaper(path: String?) {
        val clean = path?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit().putString(KEY_WALLPAPER_PATH, clean).apply()
        _displaySettings.value = _displaySettings.value.copy(wallpaperPath = clean)
    }

    fun setWallpaperDimAlpha(alpha: Float) {
        val safe = alpha.coerceIn(0f, 0.75f)
        prefs.edit().putFloat(KEY_WALLPAPER_DIM_ALPHA, safe).apply()
        _displaySettings.value = _displaySettings.value.copy(wallpaperDimAlpha = safe)
    }

    fun setCardOpacity(opacity: Float) {
        val safe = opacity.coerceIn(0.55f, 1f)
        prefs.edit().putFloat(KEY_CARD_OPACITY, safe).apply()
        _displaySettings.value = _displaySettings.value.copy(cardOpacity = safe)
    }

    fun updateWidgetAppearance(settings: WidgetAppearanceSettings) {
        val normalized = settings.copy(bgOpacityPercent = settings.bgOpacityPercent.coerceIn(0, 100))
        // 同步提交，确保紧随其后的小组件刷新广播 100% 读到最新透明度与配色
        prefs.edit()
            .putString(KEY_WIDGET_STYLE_MODE, normalized.styleMode.name)
            .putInt(KEY_WIDGET_BG_OPACITY, normalized.bgOpacityPercent)
            .commit()
        _widgetAppearance.value = normalized
    }

    /** 供小组件在后台进程直接读取最新外观偏好 */
    fun readWidgetAppearanceOnce(): WidgetAppearanceSettings = loadWidgetAppearance()

    /** 记录上课自动静音的运行态，用于下课安全恢复课前铃声模式 */
    fun saveAutoMuteRuntimeState(active: Boolean, savedRingerMode: Int, appliedRingerMode: Int) {
        prefs.edit()
            .putBoolean(KEY_AUTO_MUTE_ACTIVE, active)
            .putInt(KEY_AUTO_MUTE_SAVED_RINGER, savedRingerMode)
            .putInt(KEY_AUTO_MUTE_APPLIED_RINGER, appliedRingerMode)
            .apply()
        _autoMuteActive.value = active
    }

    fun clearAutoMuteRuntimeState() {
        prefs.edit()
            .putBoolean(KEY_AUTO_MUTE_ACTIVE, false)
            .remove(KEY_AUTO_MUTE_SAVED_RINGER)
            .remove(KEY_AUTO_MUTE_APPLIED_RINGER)
            .apply()
        _autoMuteActive.value = false
    }

    fun isAutoMuteCurrentlyActive(): Boolean = prefs.getBoolean(KEY_AUTO_MUTE_ACTIVE, false)

    fun getAutoMuteSavedRingerMode(): Int = prefs.getInt(KEY_AUTO_MUTE_SAVED_RINGER, -1)

    fun getAutoMuteAppliedRingerMode(): Int = prefs.getInt(KEY_AUTO_MUTE_APPLIED_RINGER, -1)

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
            .putBoolean(KEY_AUTO_MUTE_ENABLED, normalized.autoMuteEnabled)
            .putString(KEY_AUTO_MUTE_MODE, normalized.autoMuteMode.name)
            .putBoolean(KEY_AUTO_MUTE_MERGE, normalized.autoMuteMergeContinuous)
            .apply()
        _reminderSettings.value = normalized
    }

    private fun loadDisplaySettings(): DisplaySettings = DisplaySettings(
        showNonCurrentWeekCourses = prefs.getBoolean(KEY_SHOW_NON_CURRENT_WEEK, false),
        showWeekend = prefs.getBoolean(KEY_SHOW_WEEKEND, true),
        wallpaperPath = prefs.getString(KEY_WALLPAPER_PATH, null)?.takeIf { it.isNotBlank() },
        wallpaperDimAlpha = prefs.getFloat(KEY_WALLPAPER_DIM_ALPHA, 0.28f).coerceIn(0f, 0.75f),
        cardOpacity = prefs.getFloat(KEY_CARD_OPACITY, 0.90f).coerceIn(0.55f, 1f)
    )

    private fun loadWidgetAppearance(): WidgetAppearanceSettings = WidgetAppearanceSettings(
        styleMode = runCatching {
            WidgetStyleMode.valueOf(
                prefs.getString(KEY_WIDGET_STYLE_MODE, WidgetStyleMode.FOLLOW_SYSTEM.name).orEmpty()
            )
        }.getOrDefault(WidgetStyleMode.FOLLOW_SYSTEM),
        bgOpacityPercent = prefs.getInt(KEY_WIDGET_BG_OPACITY, 92).coerceIn(0, 100)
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
            eveningPreviewTime = normalizeHHmm(prefs.getString(KEY_REMINDER_EVENING_TIME, "21:30"), "21:30"),
            autoMuteEnabled = prefs.getBoolean(KEY_AUTO_MUTE_ENABLED, false),
            autoMuteMode = runCatching {
                AutoMuteMode.valueOf(prefs.getString(KEY_AUTO_MUTE_MODE, AutoMuteMode.VIBRATE.name).orEmpty())
            }.getOrDefault(AutoMuteMode.VIBRATE),
            autoMuteMergeContinuous = prefs.getBoolean(KEY_AUTO_MUTE_MERGE, true)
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
        private const val KEY_WALLPAPER_PATH = "schedule_wallpaper_path"
        private const val KEY_WALLPAPER_DIM_ALPHA = "schedule_wallpaper_dim_alpha"
        private const val KEY_CARD_OPACITY = "schedule_card_opacity"
        private const val KEY_WIDGET_STYLE_MODE = "widget_style_mode"
        private const val KEY_WIDGET_BG_OPACITY = "widget_bg_opacity_percent"
        private const val KEY_AUTO_MUTE_ENABLED = "auto_mute_enabled"
        private const val KEY_AUTO_MUTE_MODE = "auto_mute_mode"
        private const val KEY_AUTO_MUTE_MERGE = "auto_mute_merge_continuous"
        private const val KEY_AUTO_MUTE_ACTIVE = "auto_mute_runtime_active"
        private const val KEY_AUTO_MUTE_SAVED_RINGER = "auto_mute_saved_ringer_mode"
        private const val KEY_AUTO_MUTE_APPLIED_RINGER = "auto_mute_applied_ringer_mode"
    }
}
