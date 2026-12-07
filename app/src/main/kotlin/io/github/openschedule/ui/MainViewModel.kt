package io.github.openschedule.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.openschedule.BuildConfig
import io.github.openschedule.core.database.ScheduleRepository
import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.ScheduleAdjustment
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.TimeSlot
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.AppPreferences
import io.github.openschedule.data.DisplaySettings
import io.github.openschedule.data.ReminderSettings
import io.github.openschedule.data.StartPage
import io.github.openschedule.data.ThemeMode
import io.github.openschedule.data.WidgetAppearanceSettings
import io.github.openschedule.importexport.DetectedJsonFormat
import io.github.openschedule.importexport.IcsExporter
import io.github.openschedule.importexport.ImportPreviewResult
import io.github.openschedule.importexport.NativeJsonCodec
import io.github.openschedule.importexport.ScheduleImportService
import io.github.openschedule.importexport.ShiGuangAdapter
import io.github.openschedule.ocr.layout.ScheduleTableReconstructor
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.OcrRawOutput
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.ocr.provider.PreprocessedImageInput
import io.github.openschedule.ocr.provider.ScheduleOcrProvider
import io.github.openschedule.ocr.web.WebTimetableParser
import io.github.openschedule.reminder.CourseReminderScheduler
import io.github.openschedule.reminder.PlannedReminderPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class OcrFilterMode { ALL, ERRORS, WARNINGS }

data class UpdateDialogInfo(
    val latestTag: String,
    val hasUpdate: Boolean,
    val notes: String,
    val releaseUrl: String
)

data class UpdateCheckState(
    val isChecking: Boolean = false,
    val resultDialog: UpdateDialogInfo? = null
)

data class OcrUiState(
    val previewBitmap: Bitmap? = null,
    val isRecognizing: Boolean = false,
    val drafts: List<ParsedSessionDraft> = emptyList(),
    val selectedDraftId: String? = null,
    val filterMode: OcrFilterMode = OcrFilterMode.ALL,
    val globalWarnings: List<String> = emptyList(),
    val detectedStartDate: String? = null,
    val detectedTotalWeeks: Int? = null,
    val errorMessage: String? = null
) {
    val hasBlockerError: Boolean get() = drafts.any { it.status == DraftStatus.ERROR }
    val filteredDrafts: List<ParsedSessionDraft>
        get() = when (filterMode) {
            OcrFilterMode.ALL -> drafts
            OcrFilterMode.ERRORS -> drafts.filter { it.status == DraftStatus.ERROR }
            OcrFilterMode.WARNINGS -> drafts.filter { it.status == DraftStatus.WARNING }
        }
}

class MainViewModel(
    private val repository: ScheduleRepository,
    private val appPreferences: AppPreferences,
    private val reminderScheduler: CourseReminderScheduler,
    private val ocrProvider: ScheduleOcrProvider,
    private val onRefreshWidgets: () -> Unit = {}
) : ViewModel() {

    val allSchedules: StateFlow<List<ScheduleConfig>> = repository.observeAllSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val currentBundle: StateFlow<ScheduleBundle?> = repository.observeCurrentScheduleBundle()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val campusItems: StateFlow<List<CampusItem>> = repository.observeCampusItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val displaySettings: StateFlow<DisplaySettings> = appPreferences.displaySettings
    val reminderSettings: StateFlow<ReminderSettings> = appPreferences.reminderSettings
    val themeMode: StateFlow<ThemeMode> = appPreferences.themeMode
    val startPage: StateFlow<StartPage> = appPreferences.startPage
    val widgetAppearance: StateFlow<WidgetAppearanceSettings> = appPreferences.widgetAppearance
    val autoMuteActive: StateFlow<Boolean> = appPreferences.autoMuteActive

    private val _updateCheckState = MutableStateFlow(UpdateCheckState())
    val updateCheckState: StateFlow<UpdateCheckState> = _updateCheckState.asStateFlow()

    private val _selectedWeek = MutableStateFlow(1)
    val selectedWeek: StateFlow<Int> = _selectedWeek.asStateFlow()

    private val _jsonInputText = MutableStateFlow("")
    val jsonInputText: StateFlow<String> = _jsonInputText.asStateFlow()

    private val _importPreview = MutableStateFlow<ImportPreviewResult?>(null)
    val importPreview: StateFlow<ImportPreviewResult?> = _importPreview.asStateFlow()

    private val _selectedImportStrategy = MutableStateFlow(ImportStrategy.NEW_SCHEDULE)
    val selectedImportStrategy: StateFlow<ImportStrategy> = _selectedImportStrategy.asStateFlow()

    private val _ocrState = MutableStateFlow(OcrUiState())
    val ocrState: StateFlow<OcrUiState> = _ocrState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _upcomingReminders = MutableStateFlow<List<PlannedReminderPreview>>(emptyList())
    val upcomingReminders: StateFlow<List<PlannedReminderPreview>> = _upcomingReminders.asStateFlow()

    /** 外部「选中文字直达」或「文本分享」待填入智能提取弹窗的原始通知文本 */
    private val _pendingNoticeText = MutableStateFlow<String?>(null)
    val pendingNoticeText: StateFlow<String?> = _pendingNoticeText.asStateFlow()

    private var ocrJob: Job? = null
    private var jsonParseJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureDefaultSchedule()
            repository.getCurrentScheduleBundleOnce()?.let { bundle ->
                _selectedWeek.value = WeekUtils.currentWeekIndex(
                    startDateStr = bundle.schedule.startDate,
                    totalWeeks = bundle.schedule.totalWeeks,
                    weekStartDay = bundle.schedule.weekStartDay
                )
            }
        }
        // 当课表或提醒配置变化时，自动在后台线程同步本地提醒调度、刷新未来 7 天预览并刷新桌面小组件
        viewModelScope.launch {
            combine(currentBundle, reminderSettings) { bundle, settings -> bundle to settings }
                .collect { (bundle, settings) ->
                    val upcoming = withContext(Dispatchers.Default) {
                        reminderScheduler.reschedule(bundle, settings)
                        reminderScheduler.previewUpcoming(bundle, settings, limit = 10)
                    }
                    _upcomingReminders.value = upcoming
                    onRefreshWidgets()
                }
        }
        // 当待办列表或提醒样式/总开关变化时，自动在后台线程同步截止前本地闹钟
        viewModelScope.launch {
            combine(campusItems, reminderSettings) { items, settings -> items to settings }
                .collect { (items, settings) ->
                    withContext(Dispatchers.Default) {
                        reminderScheduler.rescheduleTodoReminders(
                            items = items,
                            alertStyle = settings.alertStyle,
                            masterEnabled = settings.masterNotificationEnabled
                        )
                    }
                }
        }
    }

    fun setPendingNoticeText(rawText: String) {
        val trimmed = rawText.trim().take(10_000)
        if (trimmed.isNotBlank()) {
            _pendingNoticeText.value = trimmed
        }
    }

    fun consumePendingNoticeText() {
        _pendingNoticeText.value = null
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun setThemeMode(mode: ThemeMode) {
        appPreferences.setThemeMode(mode)
        _toastMessage.value = "主题已切换为「${mode.label}」"
    }

    fun setStartPage(page: StartPage) {
        appPreferences.setStartPage(page)
        _toastMessage.value = "下次启动将默认打开「${page.label}」"
    }

    fun dismissUpdateDialog() {
        _updateCheckState.update { it.copy(resultDialog = null) }
    }

    /** 检查 GitHub Releases 最新版本 */
    fun checkForUpdate() {
        if (_updateCheckState.value.isChecking) return
        viewModelScope.launch {
            _updateCheckState.update { it.copy(isChecking = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URI("https://api.github.com/repos/ERQI227/OpenSchedule/releases/latest").toURL()
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8_000
                        readTimeout = 8_000
                        setRequestProperty("Accept", "application/vnd.github+json")
                    }
                    val code = conn.responseCode
                    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    conn.disconnect()
                    require(code in 200..299) { "HTTP $code" }
                    val obj = JSONObject(body)
                    val tag = obj.optString("tag_name", "")
                    val notes = obj.optString("body", "")
                    val htmlUrl = obj.optString("html_url", "https://github.com/ERQI227/OpenSchedule/releases")
                    UpdateDialogInfo(
                        latestTag = tag.ifBlank { "v${BuildConfig.VERSION_NAME}" },
                        hasUpdate = VersionComparator.isNewerVersion(tag, BuildConfig.VERSION_NAME),
                        notes = notes,
                        releaseUrl = htmlUrl
                    )
                }
            }
            result.fold(
                onSuccess = { info ->
                    _updateCheckState.value = UpdateCheckState(isChecking = false, resultDialog = info)
                },
                onFailure = { err ->
                    _updateCheckState.value = UpdateCheckState(isChecking = false)
                    _toastMessage.value = "检查更新失败，请检查网络连接（${err.message.orEmpty()}）"
                }
            )
        }
    }

    fun selectWeek(week: Int) {
        val maxWeek = currentBundle.value?.schedule?.totalWeeks ?: 20
        _selectedWeek.value = week.coerceIn(1, maxWeek)
    }

    // ---------- 显示偏好设置 ----------

    fun setShowNonCurrentWeekCourses(show: Boolean) {
        appPreferences.setShowNonCurrentWeekCourses(show)
    }

    fun setShowWeekend(show: Boolean) {
        appPreferences.setShowWeekend(show)
    }

    fun setScheduleWallpaper(path: String?) {
        appPreferences.setScheduleWallpaper(path)
    }

    fun setWallpaperDimAlpha(alpha: Float) {
        appPreferences.setWallpaperDimAlpha(alpha)
    }

    fun setCardOpacity(opacity: Float) {
        appPreferences.setCardOpacity(opacity)
    }

    fun updateWidgetAppearance(settings: WidgetAppearanceSettings) {
        appPreferences.updateWidgetAppearance(settings)
        onRefreshWidgets()
    }

    // ---------- 学期与当前课表参数设置 ----------

    fun updateStartDate(startDate: String) {
        val current = currentBundle.value?.schedule ?: return
        val parsed = runCatching { LocalDate.parse(startDate) }.getOrNull()
        if (parsed == null) {
            _toastMessage.value = "日期格式无效"
            return
        }
        viewModelScope.launch {
            val updated = current.copy(startDate = startDate)
            repository.updateScheduleConfig(updated)
            _selectedWeek.value = WeekUtils.currentWeekIndex(
                startDateStr = updated.startDate,
                totalWeeks = updated.totalWeeks,
                weekStartDay = updated.weekStartDay
            )
            _toastMessage.value = "开学日期已设为 ${parsed.year}年${parsed.monthValue}月${parsed.dayOfMonth}日"
        }
    }

    fun updateTotalWeeks(totalWeeks: Int) {
        val current = currentBundle.value?.schedule ?: return
        val safeTotal = totalWeeks.coerceIn(1, 30)
        viewModelScope.launch {
            repository.updateScheduleConfig(current.copy(totalWeeks = safeTotal))
            _selectedWeek.value = _selectedWeek.value.coerceIn(1, safeTotal)
            _toastMessage.value = "本学期总周数已设为 $safeTotal 周"
        }
    }

    /** 设置当前周数，并反推校准开学日期，确保后续打开 App 保持正确周次 */
    fun setCurrentWeekAndCalibrateStartDate(targetWeek: Int) {
        val current = currentBundle.value?.schedule ?: return
        val safeWeek = targetWeek.coerceIn(1, current.totalWeeks.coerceAtLeast(1))
        val today = LocalDate.now()
        val weekStartDayOfWeek = if (current.weekStartDay == 7) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
        val thisWeekStart = today.with(TemporalAdjusters.previousOrSame(weekStartDayOfWeek))
        val calibratedDate = thisWeekStart.minusWeeks((safeWeek - 1).toLong())
        viewModelScope.launch {
            repository.updateScheduleConfig(current.copy(startDate = calibratedDate.toString()))
            _selectedWeek.value = safeWeek
            _toastMessage.value =
                "已将当前周设为第 $safeWeek 周（开学日期同步为 ${calibratedDate.year}年${calibratedDate.monthValue}月${calibratedDate.dayOfMonth}日）"
        }
    }

    fun updateWeekStartDay(weekStartDay: Int) {
        val current = currentBundle.value?.schedule ?: return
        val safeStart = if (weekStartDay == 7) 7 else 1
        viewModelScope.launch {
            repository.updateScheduleConfig(current.copy(weekStartDay = safeStart))
            val label = if (safeStart == 7) "周日" else "周一"
            _toastMessage.value = "每周起始日已设为$label"
        }
    }

    /** 保存每节课的作息起止时间，并同步每日总节数 */
    fun updateTimeSlots(slots: List<TimeSlot>) {
        val current = currentBundle.value?.schedule ?: return
        if (slots.isEmpty()) return
        val normalized = slots
            .sortedBy { it.node }
            .mapIndexed { idx, slot -> slot.copy(node = idx + 1) }
        viewModelScope.launch {
            repository.updateTimeSlots(current.id, normalized)
            if (current.maxNodesPerDay != normalized.size) {
                repository.updateScheduleConfig(current.copy(maxNodesPerDay = normalized.size))
            }
            _toastMessage.value = "已保存上课时间设置"
        }
    }

    /** 一键恢复默认 12 节高校标准作息 */
    fun resetDefaultTimeSlots() {
        val current = currentBundle.value?.schedule ?: return
        val defaults = DefaultTimeSlots.standard12()
        viewModelScope.launch {
            repository.updateTimeSlots(current.id, defaults)
            if (current.maxNodesPerDay != defaults.size) {
                repository.updateScheduleConfig(current.copy(maxNodesPerDay = defaults.size))
            }
            _toastMessage.value = "已恢复默认上课时间（第1节 08:00-08:45）"
        }
    }

    // ---------- 课程提醒设置 ----------

    fun updateReminderSettings(settings: ReminderSettings) {
        // 写入偏好后由 init 中的 combine(currentBundle, reminderSettings) 在后台线程统一重排一次，不再同步重复 cancelAll()
        appPreferences.updateReminderSettings(settings)
        val bundle = currentBundle.value
        viewModelScope.launch {
            val previewCount = withContext(Dispatchers.Default) {
                reminderScheduler.previewUpcoming(bundle, settings, limit = 56).size
            }
            val anyOn = settings.masterNotificationEnabled &&
                (settings.enabled || settings.morningSummaryEnabled || settings.eveningPreviewEnabled)
            _toastMessage.value = when {
                !settings.masterNotificationEnabled -> "已关闭全部闹钟通知提醒"
                anyOn -> "提醒设置已更新（未来 7 天预计排期 $previewCount 条）"
                else -> "已开启闹钟通知，请按需打开下方具体提醒项"
            }
        }
    }

    fun refreshReminders() {
        val bundle = currentBundle.value
        val settings = reminderSettings.value
        viewModelScope.launch {
            val (count, upcoming) = withContext(Dispatchers.Default) {
                val c = reminderScheduler.reschedule(bundle, settings)
                val u = reminderScheduler.previewUpcoming(bundle, settings, limit = 10)
                c to u
            }
            _upcomingReminders.value = upcoming
            _toastMessage.value = "已重新校准提醒排期（未来 7 天共 $count 条）"
        }
    }

    fun sendTestReminder() {
        val sent = reminderScheduler.sendTestNotification(reminderSettings.value)
        _toastMessage.value = if (sent) {
            "已发送测试提醒通知"
        } else {
            "缺少通知权限，请在上方点击「通知权限」前往开启"
        }
    }

    // ---------- 节假日与调休管理 ----------

    fun saveAdjustment(adjustment: ScheduleAdjustment) {
        val current = currentBundle.value?.schedule ?: return
        viewModelScope.launch {
            repository.upsertAdjustment(current.id, adjustment)
            val label = if (adjustment.type == AdjustmentType.HOLIDAY) "放假停课" else "调休补课"
            _toastMessage.value = "已保存 ${adjustment.date}（$label），课表/提醒/小组件已同步"
        }
    }

    fun deleteAdjustment(adjustmentId: Long) {
        viewModelScope.launch {
            repository.deleteAdjustment(adjustmentId)
            _toastMessage.value = "已删除调休规则"
        }
    }

    /** 保存单节课程临时微调（仅当日停课 / 换教室改节次 / 临时加课） */
    fun saveCourseOverride(override: CourseOverride) {
        val current = currentBundle.value?.schedule ?: return
        viewModelScope.launch {
            repository.upsertCourseOverride(current.id, override)
            val actionText = when (override.type) {
                CourseOverrideType.CANCEL_ONCE -> "已设置 ${override.date}「${override.courseName}」单次停课"
                CourseOverrideType.MODIFY_ONCE -> "已保存 ${override.date}「${override.courseName}」临时调整"
                CourseOverrideType.EXTRA_ONCE -> "已在 ${override.date} 临时加课「${override.courseName}」"
            }
            _toastMessage.value = "$actionText，课表与提醒已同步"
        }
    }

    fun deleteCourseOverride(overrideId: Long) {
        viewModelScope.launch {
            repository.deleteCourseOverride(overrideId)
            _toastMessage.value = "已撤销单节临时微调，恢复原定安排"
        }
    }

    /** 导出标准 .ics 系统日历文本（自动联动调休规则与课前提醒分钟数） */
    fun buildIcsExport(): IcsExporter.ExportResult? {
        val bundle = currentBundle.value ?: return null
        val settings = reminderSettings.value
        val minutes = if (settings.masterNotificationEnabled && settings.enabled) settings.minutesBefore else 0
        return IcsExporter.export(bundle = bundle, alarmMinutesBefore = minutes)
    }

    // ---------- 校园待办 / 课表异动 / 通知管理 ----------

    fun saveCampusItem(item: CampusItem) {
        if (item.title.trim().isBlank()) {
            _toastMessage.value = "标题不能为空"
            return
        }
        viewModelScope.launch {
            repository.upsertCampusItem(item)
            onRefreshWidgets()
            val wantsRemind = item.dueAtMillis != null && item.remindBeforeMinutes > 0 && !item.isCompleted
            val hint = when {
                wantsRemind && reminderSettings.value.masterNotificationEnabled ->
                    "已保存「${item.title.trim()}」并安排截止前提醒"
                wantsRemind ->
                    "已保存「${item.title.trim()}」（闹钟通知总开关未开启，可在「我的 → 课程提醒设置」开启）"
                else ->
                    "已保存「${item.title.trim()}」"
            }
            _toastMessage.value = hint
        }
    }

    fun toggleCampusItemCompleted(id: Long, completed: Boolean) {
        viewModelScope.launch {
            repository.setCampusItemCompleted(id, completed)
            onRefreshWidgets()
            _toastMessage.value = if (completed) "已标记完成" else "已恢复为待处理"
        }
    }

    fun deleteCampusItem(id: Long) {
        viewModelScope.launch {
            repository.deleteCampusItem(id)
            onRefreshWidgets()
            _toastMessage.value = "已删除该记录"
        }
    }

    fun clearCompletedCampusItems() {
        viewModelScope.launch {
            repository.clearCompletedCampusItems()
            onRefreshWidgets()
            _toastMessage.value = "已清空已完成记录"
        }
    }

    // ---------- 多份课表管理 ----------

    fun switchSchedule(scheduleId: Long) {
        viewModelScope.launch {
            repository.switchSchedule(scheduleId)
            repository.getCurrentScheduleBundleOnce()?.let { bundle ->
                _selectedWeek.value = WeekUtils.currentWeekIndex(
                    bundle.schedule.startDate,
                    totalWeeks = bundle.schedule.totalWeeks
                )
            }
            _toastMessage.value = "已切换当前课表"
        }
    }

    fun createSchedule(
        name: String,
        startDate: String,
        totalWeeks: Int,
        weekStartDay: Int
    ) {
        val safeDate = if (runCatching { LocalDate.parse(startDate) }.isSuccess) {
            startDate
        } else {
            LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        }
        viewModelScope.launch {
            repository.createEmptySchedule(
                name = name,
                startDate = safeDate,
                totalWeeks = totalWeeks,
                weekStartDay = weekStartDay,
                switchToNew = true
            )
            _selectedWeek.value = WeekUtils.currentWeekIndex(safeDate, totalWeeks = totalWeeks.coerceIn(1, 30))
            _toastMessage.value = "已新建并切换到「${name.trim().ifBlank { "未命名课表" }}」"
        }
    }

    fun renameSchedule(config: ScheduleConfig, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) {
            _toastMessage.value = "课表名称不能为空"
            return
        }
        viewModelScope.launch {
            repository.updateScheduleConfig(config.copy(name = trimmed))
            _toastMessage.value = "已重命名为「$trimmed」"
        }
    }

    fun deleteSchedule(scheduleId: Long) {
        viewModelScope.launch {
            val deleted = repository.deleteSchedule(scheduleId)
            if (deleted) {
                repository.getCurrentScheduleBundleOnce()?.let { bundle ->
                    _selectedWeek.value = WeekUtils.currentWeekIndex(
                        bundle.schedule.startDate,
                        totalWeeks = bundle.schedule.totalWeeks
                    )
                }
                _toastMessage.value = "已删除课表"
            } else {
                _toastMessage.value = "至少需要保留 1 份课表，无法删除"
            }
        }
    }

    fun saveCourse(course: Course) {
        val scheduleId = currentBundle.value?.schedule?.id ?: return
        viewModelScope.launch {
            repository.upsertCourse(scheduleId, course)
            _toastMessage.value = "已保存课程「${course.name}」"
        }
    }

    fun deleteCourse(courseId: Long) {
        viewModelScope.launch {
            repository.deleteCourse(courseId)
            _toastMessage.value = "已删除课程"
        }
    }

    // ---------- JSON 导入与拾光兼容 ----------

    fun updateJsonInput(text: String) {
        _jsonInputText.value = text
    }

    fun setImportStrategy(strategy: ImportStrategy) {
        _selectedImportStrategy.value = strategy
    }

    fun parseJsonForPreview(rawText: String = _jsonInputText.value) {
        _jsonInputText.value = rawText
        val fallback = currentBundle.value?.schedule?.copy(id = 0L, name = "JSON导入课表")
            ?: ScheduleConfig(name = "JSON导入课表", startDate = LocalDate.now().toString())
        jsonParseJob?.cancel()
        jsonParseJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                ScheduleImportService.parseAndValidate(rawText, fallback)
            }
            _importPreview.value = preview
        }
    }

    fun confirmJsonImport() {
        val preview = _importPreview.value ?: return
        viewModelScope.launch {
            when (preview) {
                is ImportPreviewResult.ScheduleReady -> {
                    if (!preview.report.canImport) {
                        _toastMessage.value = "存在阻断级错误，请修正 JSON 后重试"
                        return@launch
                    }
                    val normalized = preview.report.normalizedBundle
                    // 拾光纯课程数组不含作息表，覆盖当前课表时保留用户原有自定义作息
                    val shouldReplaceTimeSlots = preview.detectedFormat != DetectedJsonFormat.SHIGUANG_COURSES
                    val (_, skipped) = repository.importBundle(
                        bundle = normalized,
                        strategy = _selectedImportStrategy.value,
                        replaceTimeSlots = shouldReplaceTimeSlots
                    )
                    repository.getCurrentScheduleBundleOnce()?.let { updated ->
                        _selectedWeek.value = WeekUtils.currentWeekIndex(
                            startDateStr = updated.schedule.startDate,
                            totalWeeks = updated.schedule.totalWeeks,
                            weekStartDay = updated.schedule.weekStartDay
                        )
                    }
                    _importPreview.value = null
                    _jsonInputText.value = ""
                    val extras = buildList {
                        if (skipped > 0) add("跳过 $skipped 条重复排课")
                        if (normalized.adjustments.isNotEmpty()) add("含 ${normalized.adjustments.size} 条调休规则")
                        if (normalized.campusItems.isNotEmpty()) add("含 ${normalized.campusItems.size} 条待办/通知")
                    }.joinToString("，")
                    val extraText = if (extras.isNotEmpty()) "（$extras）" else ""
                    _toastMessage.value = "导入成功$extraText"
                }

                is ImportPreviewResult.TimeSlotsReady -> {
                    val scheduleId = currentBundle.value?.schedule?.id ?: return@launch
                    repository.updateTimeSlots(scheduleId, preview.timeSlots)
                    _importPreview.value = null
                    _toastMessage.value = "已导入 ${preview.timeSlots.size} 条作息时间段"
                }

                is ImportPreviewResult.Failed -> {
                    _toastMessage.value = "解析失败，无法导入"
                }
            }
        }
    }

    fun buildNativeExportJson(): String? =
        currentBundle.value?.let { bundle ->
            NativeJsonCodec.encode(bundle, campusItems.value)
        }

    fun buildShiGuangExportJson(): String? =
        currentBundle.value?.let { ShiGuangAdapter.encodeBackupDocument(it) }

    // ---------- 纯本地离线 OCR 识别与可视化校对 ----------

    fun runOcrOnBitmap(bitmap: Bitmap) {
        ocrJob?.cancel()
        ocrJob = viewModelScope.launch {
            _ocrState.update {
                it.copy(
                    previewBitmap = bitmap,
                    isRecognizing = true,
                    errorMessage = null,
                    globalWarnings = emptyList(),
                    detectedStartDate = null,
                    detectedTotalWeeks = null
                )
            }
            val currentCfg = currentBundle.value?.schedule
            val runtimeConfig = OcrRuntimeConfig(
                defaultTotalWeeks = currentCfg?.totalWeeks ?: 20,
                maxNodesPerDay = currentCfg?.maxNodesPerDay ?: 12
            )

            // PNG 无损编码移入后台线程，避免高清课表长截图阻塞主线程
            val bytes = withContext(Dispatchers.Default) {
                ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
            }

            val input = PreprocessedImageInput(
                width = bitmap.width,
                height = bitmap.height,
                jpegBytes = bytes
            )

            ocrProvider.recognize(input, runtimeConfig).fold(
                onSuccess = { output ->
                    val (reconstructed, emptyMsg) = withContext(Dispatchers.Default) {
                        when (output) {
                            is OcrRawOutput.GridCells -> {
                                val r = ScheduleTableReconstructor.reconstructFromGridCells(
                                    cells = output.cells,
                                    footerText = output.footerText,
                                    config = runtimeConfig
                                )
                                r to "已切分 ${output.cells.size} 个课程格，但未能解析出有效课程，请上传更清晰的课表截图"
                            }

                            is OcrRawOutput.TextBlocks -> {
                                val r = ScheduleTableReconstructor.reconstruct(output.blocks, runtimeConfig)
                                r to "识别到 ${output.blocks.size} 段文字，但未能还原出课表网格，请裁剪掉多余边框后重试"
                            }
                        }
                    }
                    val noDraftError = if (reconstructed.drafts.isEmpty()) emptyMsg else null
                    _ocrState.update {
                        it.copy(
                            isRecognizing = false,
                            drafts = reconstructed.drafts,
                            selectedDraftId = reconstructed.drafts.firstOrNull()?.draftId,
                            globalWarnings = reconstructed.globalWarnings,
                            detectedStartDate = reconstructed.detectedStartDate,
                            detectedTotalWeeks = reconstructed.detectedTotalWeeks,
                            errorMessage = noDraftError
                        )
                    }
                },
                onFailure = { err ->
                    _ocrState.update {
                        it.copy(
                            isRecognizing = false,
                            errorMessage = err.message ?: "OCR 识别失败"
                        )
                    }
                }
            )
        }
    }

    fun selectOcrDraft(draftId: String) {
        _ocrState.update { it.copy(selectedDraftId = draftId) }
    }

    fun setOcrFilter(mode: OcrFilterMode) {
        _ocrState.update { it.copy(filterMode = mode) }
    }

    fun shiftOcrDays(delta: Int) {
        _ocrState.update {
            it.copy(drafts = ScheduleTableReconstructor.shiftAllDays(it.drafts, delta))
        }
    }

    fun updateOcrDraft(updated: ParsedSessionDraft, syncSameCourseTeacher: Boolean = false) {
        val evaluated = ScheduleTableReconstructor.reEvaluateStatus(updated)
        val targetCourseName = evaluated.courseName.trim()
        val newTeacher = evaluated.teacher.trim()
        _ocrState.update { state ->
            state.copy(
                drafts = state.drafts.map { item ->
                    when {
                        item.draftId == evaluated.draftId -> evaluated
                        syncSameCourseTeacher &&
                            targetCourseName.isNotEmpty() &&
                            newTeacher.isNotEmpty() &&
                            item.courseName.trim() == targetCourseName -> {
                            ScheduleTableReconstructor.reEvaluateStatus(item.copy(teacher = newTeacher))
                        }
                        else -> item
                    }
                }
            )
        }
    }

    /** 解析教务网页 DOM 抓取结果，零错字直入统一校对与新建课表流程 */
    fun importFromWebDomJson(rawJsResult: String): Boolean {
        val currentCfg = currentBundle.value?.schedule
        val runtimeConfig = OcrRuntimeConfig(
            defaultTotalWeeks = currentCfg?.totalWeeks ?: 20,
            maxNodesPerDay = currentCfg?.maxNodesPerDay ?: 12
        )
        return WebTimetableParser.parseFromDomJson(rawJsResult, runtimeConfig).fold(
            onSuccess = { reconstructed ->
                _ocrState.update {
                    it.copy(
                        previewBitmap = null,
                        isRecognizing = false,
                        drafts = reconstructed.drafts,
                        selectedDraftId = reconstructed.drafts.firstOrNull()?.draftId,
                        filterMode = OcrFilterMode.ALL,
                        globalWarnings = reconstructed.globalWarnings,
                        detectedStartDate = reconstructed.detectedStartDate,
                        detectedTotalWeeks = reconstructed.detectedTotalWeeks,
                        errorMessage = null
                    )
                }
                _toastMessage.value = "已从教务网页提取 ${reconstructed.drafts.size} 条课程，请确认后建表入库"
                true
            },
            onFailure = { err ->
                _toastMessage.value = err.message ?: "未能从当前网页提取课表"
                false
            }
        )
    }

    fun splitOcrDraft(draftId: String) {
        _ocrState.update { state ->
            val target = state.drafts.firstOrNull { it.draftId == draftId } ?: return@update state
            val (first, second) = ScheduleTableReconstructor.splitDraftIntoTwo(target)
            val nextList = state.drafts.flatMap { if (it.draftId == draftId) listOf(first, second) else listOf(it) }
            state.copy(drafts = nextList, selectedDraftId = second.draftId)
        }
    }

    fun deleteOcrDraft(draftId: String) {
        _ocrState.update { state ->
            val next = state.drafts.filterNot { it.draftId == draftId }
            state.copy(drafts = next, selectedDraftId = next.firstOrNull()?.draftId)
        }
    }

    fun clearOcrResults() {
        _ocrState.update {
            it.copy(
                previewBitmap = null,
                drafts = emptyList(),
                selectedDraftId = null,
                filterMode = OcrFilterMode.ALL,
                globalWarnings = emptyList(),
                detectedStartDate = null,
                detectedTotalWeeks = null,
                errorMessage = null
            )
        }
    }

    fun commitOcrDraftsToSchedule(
        strategy: ImportStrategy,
        customName: String? = null,
        customStartDate: String? = null,
        customTotalWeeks: Int? = null
    ) {
        val state = _ocrState.value
        if (state.drafts.isEmpty() || state.hasBlockerError) {
            _toastMessage.value = "请先修正所有红色错误项再导入"
            return
        }
        val fallbackBase = currentBundle.value?.schedule?.copy(id = 0L, name = "OCR识别课表")
            ?: ScheduleConfig(name = "OCR识别课表", startDate = LocalDate.now().toString())
        val resolvedName = customName?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackBase.name
        val rawStartDate = customStartDate?.trim()?.takeIf { it.isNotEmpty() }
            ?: state.detectedStartDate
            ?: fallbackBase.startDate
        // 校验开学日期合法性，防止 OCR 错字（如 2026-19-32）直接入库
        val resolvedStartDate = runCatching { LocalDate.parse(rawStartDate) }.getOrNull()?.toString()
            ?: fallbackBase.startDate
        val resolvedTotalWeeks = (customTotalWeeks ?: state.detectedTotalWeeks ?: fallbackBase.totalWeeks).coerceIn(1, 30)

        val base = fallbackBase.copy(
            name = resolvedName,
            startDate = resolvedStartDate,
            totalWeeks = resolvedTotalWeeks
        )
        val bundle = ScheduleTableReconstructor.toScheduleBundle(state.drafts, base)
        viewModelScope.launch {
            // OCR/网页抓取不含作息表，覆盖当前课表时保留用户自定义作息
            val (_, skipped) = repository.importBundle(bundle, strategy, replaceTimeSlots = false)
            repository.getCurrentScheduleBundleOnce()?.let { updated ->
                _selectedWeek.value = WeekUtils.currentWeekIndex(
                    startDateStr = updated.schedule.startDate,
                    totalWeeks = updated.schedule.totalWeeks,
                    weekStartDay = updated.schedule.weekStartDay
                )
            }
            // 入库完成后彻底清空待确认列表、筛选状态与原图缓存
            clearOcrResults()
            val extra = if (skipped > 0) "（去重跳过 $skipped 条）" else ""
            _toastMessage.value = "课表「$resolvedName」已入库$extra"
        }
    }

    class Factory(
        private val repository: ScheduleRepository,
        private val appPreferences: AppPreferences,
        private val reminderScheduler: CourseReminderScheduler,
        private val ocrProvider: ScheduleOcrProvider,
        private val onRefreshWidgets: () -> Unit = {}
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, appPreferences, reminderScheduler, ocrProvider, onRefreshWidgets) as T
        }
    }
}
