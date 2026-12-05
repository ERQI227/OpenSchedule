package io.github.openschedule.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.openschedule.core.database.ScheduleRepository
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.TimeSlot
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.AppPreferences
import io.github.openschedule.data.DisplaySettings
import io.github.openschedule.data.ReminderSettings
import io.github.openschedule.importexport.ImportPreviewResult
import io.github.openschedule.importexport.NativeJsonCodec
import io.github.openschedule.importexport.ScheduleImportService
import io.github.openschedule.importexport.ShiGuangAdapter
import io.github.openschedule.ocr.layout.ScheduleTableReconstructor
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.OcrProviderMode
import io.github.openschedule.ocr.provider.OcrRawOutput
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.ocr.provider.PreprocessedImageInput
import io.github.openschedule.ocr.provider.RemoteApiConfig
import io.github.openschedule.ocr.provider.ScheduleOcrProvider
import io.github.openschedule.reminder.CourseReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class OcrFilterMode { ALL, ERRORS, WARNINGS }

data class OcrUiState(
    val selectedMode: OcrProviderMode = OcrProviderMode.LOCAL_OFFLINE,
    val remoteApiConfig: RemoteApiConfig = RemoteApiConfig(),
    val previewBitmap: Bitmap? = null,
    val isRecognizing: Boolean = false,
    val drafts: List<ParsedSessionDraft> = emptyList(),
    val selectedDraftId: String? = null,
    val filterMode: OcrFilterMode = OcrFilterMode.ALL,
    val globalWarnings: List<String> = emptyList(),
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
    private val ocrProviders: List<ScheduleOcrProvider>
) : ViewModel() {

    val allSchedules: StateFlow<List<ScheduleConfig>> = repository.observeAllSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val currentBundle: StateFlow<ScheduleBundle?> = repository.observeCurrentScheduleBundle()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val displaySettings: StateFlow<DisplaySettings> = appPreferences.displaySettings
    val reminderSettings: StateFlow<ReminderSettings> = appPreferences.reminderSettings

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

    init {
        viewModelScope.launch {
            repository.ensureDefaultSchedule()
            repository.getCurrentScheduleBundleOnce()?.let { bundle ->
                _selectedWeek.value = WeekUtils.currentWeekIndex(
                    bundle.schedule.startDate,
                    totalWeeks = bundle.schedule.totalWeeks
                )
            }
        }
        // 当课表或提醒配置变化时，自动同步本地提醒调度
        viewModelScope.launch {
            combine(currentBundle, reminderSettings) { bundle, settings -> bundle to settings }
                .collect { (bundle, settings) ->
                    reminderScheduler.reschedule(bundle, settings)
                }
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(message: String) {
        _toastMessage.value = message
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
                totalWeeks = updated.totalWeeks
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
        appPreferences.updateReminderSettings(settings)
        val scheduledCount = reminderScheduler.reschedule(currentBundle.value, settings)
        _toastMessage.value = if (settings.enabled) {
            "课程提醒已开启（未来7天已安排 $scheduledCount 节提醒）"
        } else {
            "已关闭课程提醒"
        }
    }

    fun sendTestReminder() {
        val minutes = reminderSettings.value.minutesBefore
        val sent = reminderScheduler.sendTestNotification(minutes)
        _toastMessage.value = if (sent) {
            "已发送测试提醒通知"
        } else {
            "缺少通知权限，请在系统设置中允许通知"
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
        _importPreview.value = ScheduleImportService.parseAndValidate(rawText, fallback)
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
                    val (_, skipped) = repository.importBundle(
                        preview.report.normalizedBundle,
                        _selectedImportStrategy.value
                    )
                    _importPreview.value = null
                    _jsonInputText.value = ""
                    val extra = if (skipped > 0) "（已自动跳过 $skipped 条重复排课）" else ""
                    _toastMessage.value = "导入成功$extra"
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
        currentBundle.value?.let { NativeJsonCodec.encode(it) }

    fun buildShiGuangExportJson(): String? =
        currentBundle.value?.let { ShiGuangAdapter.encodeCourses(it) }

    // ---------- OCR 识别与可视化校对 ----------

    fun selectOcrMode(mode: OcrProviderMode) {
        _ocrState.update { it.copy(selectedMode = mode, errorMessage = null) }
    }

    fun updateRemoteApiConfig(config: RemoteApiConfig) {
        _ocrState.update { it.copy(remoteApiConfig = config, errorMessage = null) }
    }

    fun runOcrOnBitmap(bitmap: Bitmap?) {
        viewModelScope.launch {
            _ocrState.update {
                it.copy(
                    previewBitmap = bitmap,
                    isRecognizing = true,
                    errorMessage = null,
                    globalWarnings = emptyList()
                )
            }
            val currentCfg = currentBundle.value?.schedule
            val runtimeConfig = OcrRuntimeConfig(
                defaultTotalWeeks = currentCfg?.totalWeeks ?: 16,
                maxNodesPerDay = currentCfg?.maxNodesPerDay ?: 12,
                remoteApiConfig = _ocrState.value.remoteApiConfig
            )
            val provider = ocrProviders.firstOrNull { it.mode == _ocrState.value.selectedMode }
                ?: ocrProviders.first()

            val bytes = bitmap?.let { bmp ->
                ByteArrayOutputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    out.toByteArray()
                }
            } ?: ByteArray(0)

            val input = PreprocessedImageInput(
                width = bitmap?.width ?: 1080,
                height = bitmap?.height ?: 1920,
                jpegBytes = bytes
            )

            provider.recognize(input, runtimeConfig).fold(
                onSuccess = { output ->
                    when (output) {
                        is OcrRawOutput.TextBlocks -> {
                            val reconstructed = ScheduleTableReconstructor.reconstruct(output.blocks, runtimeConfig)
                            _ocrState.update {
                                it.copy(
                                    isRecognizing = false,
                                    drafts = reconstructed.drafts,
                                    selectedDraftId = reconstructed.drafts.firstOrNull()?.draftId,
                                    globalWarnings = reconstructed.globalWarnings
                                )
                            }
                        }

                        is OcrRawOutput.StructuredDrafts -> {
                            _ocrState.update {
                                it.copy(
                                    isRecognizing = false,
                                    drafts = output.drafts,
                                    selectedDraftId = output.drafts.firstOrNull()?.draftId
                                )
                            }
                        }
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

    fun updateOcrDraft(updated: ParsedSessionDraft) {
        val evaluated = ScheduleTableReconstructor.reEvaluateStatus(updated)
        _ocrState.update { state ->
            state.copy(drafts = state.drafts.map { if (it.draftId == evaluated.draftId) evaluated else it })
        }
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

    fun commitOcrDraftsToSchedule(strategy: ImportStrategy) {
        val state = _ocrState.value
        if (state.drafts.isEmpty() || state.hasBlockerError) {
            _toastMessage.value = "请先修正所有红色错误项再导入"
            return
        }
        val base = currentBundle.value?.schedule?.copy(id = 0L, name = "OCR识别课表")
            ?: ScheduleConfig(name = "OCR识别课表", startDate = LocalDate.now().toString())
        val bundle = ScheduleTableReconstructor.toScheduleBundle(state.drafts, base)
        viewModelScope.launch {
            val (_, skipped) = repository.importBundle(bundle, strategy)
            _ocrState.update { it.copy(drafts = emptyList(), previewBitmap = null, selectedDraftId = null) }
            val extra = if (skipped > 0) "（去重跳过 $skipped 条）" else ""
            _toastMessage.value = "OCR 课表已入库$extra"
        }
    }

    class Factory(
        private val repository: ScheduleRepository,
        private val appPreferences: AppPreferences,
        private val reminderScheduler: CourseReminderScheduler,
        private val ocrProviders: List<ScheduleOcrProvider>
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, appPreferences, reminderScheduler, ocrProviders) as T
        }
    }
}
