package io.github.openschedule.ui.mine

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.ScheduleAdjustment
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.TimeSlot
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.DisplaySettings
import io.github.openschedule.data.ReminderSettings
import io.github.openschedule.data.StartPage
import io.github.openschedule.data.ThemeMode
import io.github.openschedule.importexport.IcsExporter
import io.github.openschedule.importexport.ImportPreviewResult
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.reminder.PlannedReminderPreview
import io.github.openschedule.ui.OcrFilterMode
import io.github.openschedule.ui.OcrUiState
import io.github.openschedule.ui.UpdateCheckState
import io.github.openschedule.ui.importexport.JsonImportExportScreen
import io.github.openschedule.ui.ocr.OcrProofreadScreen
import io.github.openschedule.ui.schedule.CourseListScreen
import io.github.openschedule.ui.web.WebScheduleImportScreen
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** 「我的」Tab 内二级页面路由 */
enum class MineSubPage {
    HOME,
    TIME_SLOTS,
    IMPORT_EXPORT,
    REMINDER,
    ADJUSTMENTS,
    MANAGE_SCHEDULES,
    ALL_COURSES,
    MORE,
    FEEDBACK
}

/** 课程导入导出聚合页内部标签 */
enum class ImportExportTab {
    OCR,
    WEB,
    JSON
}

/** 将 ISO 日期（YYYY-MM-DD）格式化为中文日期，如 2026年12月1日 */
private fun formatChineseDate(isoDate: String?): String {
    if (isoDate.isNullOrBlank()) return "未设置"
    val parsed = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return isoDate
    return "${parsed.year}年${parsed.monthValue}月${parsed.dayOfMonth}日"
}

/** 格式化时分为 HH:mm */
private fun formatTimeHHmm(hour: Int, minute: Int): String {
    val h = hour.coerceIn(0, 23).toString().padStart(2, '0')
    val m = minute.coerceIn(0, 59).toString().padStart(2, '0')
    return "$h:$m"
}

/** 「我的」根容器：统一管理主页及各二级设置/工具页面 */
@Composable
fun MineTabRoot(
    subPage: MineSubPage,
    importExportTab: ImportExportTab,
    onNavigateSubPage: (MineSubPage) -> Unit,
    onSelectImportExportTab: (ImportExportTab) -> Unit,
    bundle: ScheduleBundle?,
    allSchedules: List<ScheduleConfig>,
    selectedWeek: Int,
    displaySettings: DisplaySettings,
    reminderSettings: ReminderSettings,
    upcomingReminders: List<PlannedReminderPreview>,
    themeMode: ThemeMode,
    startPage: StartPage,
    updateCheckState: UpdateCheckState,
    jsonInput: String,
    importPreview: ImportPreviewResult?,
    importStrategy: ImportStrategy,
    ocrState: OcrUiState,
    onSetShowNonCurrentWeek: (Boolean) -> Unit,
    onSetShowWeekend: (Boolean) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectStartPage: (StartPage) -> Unit,
    onCheckUpdate: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onUpdateStartDate: (String) -> Unit,
    onUpdateTotalWeeks: (Int) -> Unit,
    onSetCurrentWeek: (Int) -> Unit,
    onUpdateWeekStartDay: (Int) -> Unit,
    onUpdateTimeSlots: (List<TimeSlot>) -> Unit,
    onResetDefaultTimeSlots: () -> Unit,
    onUpdateReminderSettings: (ReminderSettings) -> Unit,
    onRefreshReminders: () -> Unit,
    onSendTestReminder: () -> Unit,
    onSaveAdjustment: (ScheduleAdjustment) -> Unit,
    onDeleteAdjustment: (Long) -> Unit,
    onSwitchSchedule: (Long) -> Unit,
    onCreateSchedule: (String, String, Int, Int) -> Unit,
    onRenameSchedule: (ScheduleConfig, String) -> Unit,
    onDeleteSchedule: (Long) -> Unit,
    onSaveCourse: (Course) -> Unit,
    onDeleteCourse: (Long) -> Unit,
    onJsonTextChange: (String) -> Unit,
    onParseJson: (String) -> Unit,
    onSelectImportStrategy: (ImportStrategy) -> Unit,
    onConfirmJsonImport: () -> Unit,
    onBuildNativeExport: () -> String?,
    onBuildShiGuangExport: () -> String?,
    onBuildIcsExport: () -> IcsExporter.ExportResult?,
    onShowMessage: (String) -> Unit,
    onRunOcr: (Bitmap) -> Unit,
    onImportFromWebDom: (String) -> Boolean,
    onClearOcrResults: () -> Unit,
    onSelectOcrDraft: (String) -> Unit,
    onSetOcrFilter: (OcrFilterMode) -> Unit,
    onShiftOcrDays: (Int) -> Unit,
    onUpdateOcrDraft: (ParsedSessionDraft, Boolean) -> Unit,
    onSplitOcrDraft: (String) -> Unit,
    onDeleteOcrDraft: (String) -> Unit,
    onCommitOcrDrafts: (ImportStrategy, String?, String?, Int?) -> Unit
) {
    BackHandler(enabled = subPage != MineSubPage.HOME) {
        if (subPage == MineSubPage.FEEDBACK) {
            onNavigateSubPage(MineSubPage.MORE)
        } else {
            onNavigateSubPage(MineSubPage.HOME)
        }
    }

    when (subPage) {
        MineSubPage.HOME -> MineHomeScreen(
            bundle = bundle,
            allSchedulesCount = allSchedules.size,
            selectedWeek = selectedWeek,
            displaySettings = displaySettings,
            reminderSettings = reminderSettings,
            onSetShowNonCurrentWeek = onSetShowNonCurrentWeek,
            onSetShowWeekend = onSetShowWeekend,
            onUpdateStartDate = onUpdateStartDate,
            onUpdateTotalWeeks = onUpdateTotalWeeks,
            onSetCurrentWeek = onSetCurrentWeek,
            onUpdateWeekStartDay = onUpdateWeekStartDay,
            onOpenTimeSlots = { onNavigateSubPage(MineSubPage.TIME_SLOTS) },
            onOpenImportExport = { onNavigateSubPage(MineSubPage.IMPORT_EXPORT) },
            onOpenReminder = { onNavigateSubPage(MineSubPage.REMINDER) },
            onOpenAdjustments = { onNavigateSubPage(MineSubPage.ADJUSTMENTS) },
            onOpenManageSchedules = { onNavigateSubPage(MineSubPage.MANAGE_SCHEDULES) },
            onOpenAllCourses = { onNavigateSubPage(MineSubPage.ALL_COURSES) },
            onOpenMore = { onNavigateSubPage(MineSubPage.MORE) }
        )

        MineSubPage.TIME_SLOTS -> TimeSlotsSettingsScreen(
            bundle = bundle,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onSaveTimeSlots = onUpdateTimeSlots,
            onResetDefault = onResetDefaultTimeSlots
        )

        MineSubPage.IMPORT_EXPORT -> ImportExportHubScreen(
            selectedTab = importExportTab,
            onSelectTab = onSelectImportExportTab,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            defaultStartDate = bundle?.schedule?.startDate ?: LocalDate.now().toString(),
            defaultTotalWeeks = bundle?.schedule?.totalWeeks ?: 20,
            jsonInput = jsonInput,
            importPreview = importPreview,
            importStrategy = importStrategy,
            ocrState = ocrState,
            onJsonTextChange = onJsonTextChange,
            onParseJson = onParseJson,
            onSelectImportStrategy = onSelectImportStrategy,
            onConfirmJsonImport = onConfirmJsonImport,
            onBuildNativeExport = onBuildNativeExport,
            onBuildShiGuangExport = onBuildShiGuangExport,
            onBuildIcsExport = onBuildIcsExport,
            onShowMessage = onShowMessage,
            onRunOcr = onRunOcr,
            onImportFromWebDom = onImportFromWebDom,
            onClearOcrResults = onClearOcrResults,
            onSelectOcrDraft = onSelectOcrDraft,
            onSetOcrFilter = onSetOcrFilter,
            onShiftOcrDays = onShiftOcrDays,
            onUpdateOcrDraft = onUpdateOcrDraft,
            onSplitOcrDraft = onSplitOcrDraft,
            onDeleteOcrDraft = onDeleteOcrDraft,
            onCommitOcrDrafts = onCommitOcrDrafts
        )

        MineSubPage.REMINDER -> ReminderSettingsScreen(
            settings = reminderSettings,
            upcomingReminders = upcomingReminders,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onUpdateSettings = onUpdateReminderSettings,
            onRefreshReminders = onRefreshReminders,
            onSendTestReminder = onSendTestReminder,
            onShowMessage = onShowMessage
        )

        MineSubPage.ADJUSTMENTS -> AdjustmentSettingsScreen(
            bundle = bundle,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onSaveAdjustment = onSaveAdjustment,
            onDeleteAdjustment = onDeleteAdjustment
        )

        MineSubPage.MANAGE_SCHEDULES -> ScheduleManagerScreen(
            schedules = allSchedules,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onSwitchSchedule = onSwitchSchedule,
            onCreateSchedule = onCreateSchedule,
            onRenameSchedule = onRenameSchedule,
            onDeleteSchedule = onDeleteSchedule
        )

        MineSubPage.ALL_COURSES -> AllCoursesSubScreen(
            bundle = bundle,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onSaveCourse = onSaveCourse,
            onDeleteCourse = onDeleteCourse
        )

        MineSubPage.MORE -> MoreScreen(
            themeMode = themeMode,
            startPage = startPage,
            updateState = updateCheckState,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onCheckUpdate = onCheckUpdate,
            onDismissUpdateDialog = onDismissUpdateDialog,
            onSelectThemeMode = onSelectThemeMode,
            onSelectStartPage = onSelectStartPage,
            onOpenFeedback = { onNavigateSubPage(MineSubPage.FEEDBACK) }
        )

        MineSubPage.FEEDBACK -> FeedbackScreen(
            onBack = { onNavigateSubPage(MineSubPage.MORE) },
            onShowMessage = onShowMessage
        )
    }
}

@Composable
private fun MineHomeScreen(
    bundle: ScheduleBundle?,
    allSchedulesCount: Int,
    selectedWeek: Int,
    displaySettings: DisplaySettings,
    reminderSettings: ReminderSettings,
    onSetShowNonCurrentWeek: (Boolean) -> Unit,
    onSetShowWeekend: (Boolean) -> Unit,
    onUpdateStartDate: (String) -> Unit,
    onUpdateTotalWeeks: (Int) -> Unit,
    onSetCurrentWeek: (Int) -> Unit,
    onUpdateWeekStartDay: (Int) -> Unit,
    onOpenTimeSlots: () -> Unit,
    onOpenImportExport: () -> Unit,
    onOpenReminder: () -> Unit,
    onOpenAdjustments: () -> Unit,
    onOpenManageSchedules: () -> Unit,
    onOpenAllCourses: () -> Unit,
    onOpenMore: () -> Unit
) {
    val schedule = bundle?.schedule
    val currentCalculatedWeek = remember(schedule) {
        schedule?.let { WeekUtils.currentWeekIndex(it.startDate, totalWeeks = it.totalWeeks) } ?: selectedWeek
    }
    val timeSlotsSummary = remember(bundle?.timeSlots) {
        val slots = bundle?.timeSlots.orEmpty().sortedBy { it.node }
        val first = slots.firstOrNull()
        if (first != null) "共 ${slots.size} 节 · ${first.startTime}起" else "点击设置"
    }

    var showStartDatePicker by remember { mutableStateOf(false) }
    var showTotalWeeksDialog by remember { mutableStateOf(false) }
    var showCurrentWeekDialog by remember { mutableStateOf(false) }
    var showWeekStartDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "我的",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // 当前课表概览卡片
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenManageSchedules() },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = schedule?.name ?: "默认学期课表",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (schedule != null) {
                            "当前第 $currentCalculatedWeek / ${schedule.totalWeeks} 周 · 开学 ${formatChineseDate(schedule.startDate)}"
                        } else {
                            "正在加载课表配置..."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "管理课表",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        // 1. 课表显示设置
        SectionTitle("课表显示")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                SwitchSettingRow(
                    title = "显示非本周课表",
                    subtitle = "以同色半透明展示以后还要上的非本周课（已上完的自动隐藏）",
                    checked = displaySettings.showNonCurrentWeekCourses,
                    onCheckedChange = onSetShowNonCurrentWeek
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SwitchSettingRow(
                    title = "显示周末",
                    subtitle = "关闭后仅展示周一至周五课程列",
                    checked = displaySettings.showWeekend,
                    onCheckedChange = onSetShowWeekend
                )
            }
        }

        // 2. 学期与作息时间设置
        SectionTitle("学期与时间设置")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                ClickableSettingRow(
                    title = "设置开学日期",
                    value = formatChineseDate(schedule?.startDate),
                    onClick = { showStartDatePicker = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ClickableSettingRow(
                    title = "本学期总周数",
                    value = "${schedule?.totalWeeks ?: 20} 周",
                    onClick = { showTotalWeeksDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ClickableSettingRow(
                    title = "当前周数",
                    value = "第 $currentCalculatedWeek 周",
                    onClick = { showCurrentWeekDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ClickableSettingRow(
                    title = "每周起始日",
                    value = if (schedule?.weekStartDay == 7) "周日" else "周一",
                    onClick = { showWeekStartDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ClickableSettingRow(
                    title = "上课时间设置",
                    value = timeSlotsSummary,
                    onClick = onOpenTimeSlots
                )
            }
        }

        // 3. 工具与数据管理
        SectionTitle("工具与管理")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                NavigationEntryRow(
                    icon = Icons.Default.FileUpload,
                    title = "课程导入导出",
                    subtitle = "PP-OCRv4 识图 · 教务网页直导 · 备份 / 日历(.ics)",
                    onClick = onOpenImportExport
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                val reminderSummary = buildList {
                    if (reminderSettings.enabled) add("课前 ${reminderSettings.minutesBefore} 分钟")
                    if (reminderSettings.morningSummaryEnabled) add("早报 ${reminderSettings.morningSummaryTime}")
                    if (reminderSettings.eveningPreviewEnabled) add("预告 ${reminderSettings.eveningPreviewTime}")
                }.joinToString(" · ")
                NavigationEntryRow(
                    icon = Icons.Default.Notifications,
                    title = "课程提醒设置",
                    subtitle = if (reminderSummary.isNotEmpty()) "已开启 · $reminderSummary" else "未开启",
                    onClick = onOpenReminder
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                val adjustmentCount = bundle?.adjustments?.size ?: 0
                NavigationEntryRow(
                    icon = Icons.Default.EventBusy,
                    title = "节假日与调休",
                    subtitle = if (adjustmentCount > 0) "已配置 $adjustmentCount 条规则 · 全链路自动生效" else "放假停课 / 调休补课，联动课表、提醒与小组件",
                    onClick = onOpenAdjustments
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                NavigationEntryRow(
                    icon = Icons.Default.CalendarMonth,
                    title = "管理多份课表",
                    subtitle = "共 $allSchedulesCount 份课表 · 新建、切换、重命名或删除",
                    onClick = onOpenManageSchedules
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                NavigationEntryRow(
                    icon = Icons.AutoMirrored.Filled.List,
                    title = "全部课程管理",
                    subtitle = "当前课表共 ${bundle?.courses?.size ?: 0} 门课程 · 搜索与编辑",
                    onClick = onOpenAllCourses
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                NavigationEntryRow(
                    icon = Icons.Default.MoreHoriz,
                    title = "更多",
                    subtitle = "检查更新 · 主题与启动页 · 开源信息",
                    onClick = onOpenMore
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    // 纯中文开学日期选择弹窗
    if (showStartDatePicker && schedule != null) {
        val initialDate = remember(schedule.startDate) {
            runCatching { LocalDate.parse(schedule.startDate) }.getOrElse { LocalDate.now() }
        }
        ChineseDatePickerDialog(
            title = "选择开学日期",
            initialDate = initialDate,
            onDismiss = { showStartDatePicker = false },
            onConfirm = { picked ->
                onUpdateStartDate(picked.toString())
                showStartDatePicker = false
            }
        )
    }

    // 本学期总周数弹窗
    if (showTotalWeeksDialog && schedule != null) {
        NumberPickerDialog(
            title = "设置本学期总周数",
            description = "范围 1 ~ 30 周",
            initialValue = schedule.totalWeeks,
            maxValue = 30,
            onDismiss = { showTotalWeeksDialog = false },
            onConfirm = {
                onUpdateTotalWeeks(it)
                showTotalWeeksDialog = false
            }
        )
    }

    // 当前周数弹窗
    if (showCurrentWeekDialog && schedule != null) {
        NumberPickerDialog(
            title = "设置当前周数",
            description = "确认后将自动校准开学日期，确保每周自动递增正确",
            initialValue = currentCalculatedWeek,
            maxValue = schedule.totalWeeks.coerceAtLeast(1),
            onDismiss = { showCurrentWeekDialog = false },
            onConfirm = {
                onSetCurrentWeek(it)
                showCurrentWeekDialog = false
            }
        )
    }

    // 每周起始日选择弹窗
    if (showWeekStartDialog && schedule != null) {
        AlertDialog(
            onDismissRequest = { showWeekStartDialog = false },
            title = { Text("设置每周起始日") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onUpdateWeekStartDay(1)
                                showWeekStartDialog = false
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = schedule.weekStartDay != 7,
                            onClick = {
                                onUpdateWeekStartDay(1)
                                showWeekStartDialog = false
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("周一（周一 ~ 周日）")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onUpdateWeekStartDay(7)
                                showWeekStartDialog = false
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = schedule.weekStartDay == 7,
                            onClick = {
                                onUpdateWeekStartDay(7)
                                showWeekStartDialog = false
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("周日（周日 ~ 周六）")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWeekStartDialog = false }) { Text("关闭") }
            }
        )
    }
}

/** 上课时间（作息时间段）设置二级页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeSlotsSettingsScreen(
    bundle: ScheduleBundle?,
    onBack: () -> Unit,
    onSaveTimeSlots: (List<TimeSlot>) -> Unit,
    onResetDefault: () -> Unit
) {
    val currentSlots = remember(bundle?.timeSlots) {
        val raw = bundle?.timeSlots.orEmpty().sortedBy { it.node }
        if (raw.isEmpty()) DefaultTimeSlots.standard12() else raw
    }
    var editingSlot by remember { mutableStateOf<TimeSlot?>(null) }

    fun adjustTotalNodes(targetCount: Int) {
        val clamped = targetCount.coerceIn(6, 16)
        if (clamped == currentSlots.size) return
        val updated = if (clamped < currentSlots.size) {
            currentSlots.take(clamped)
        } else {
            val list = currentSlots.toMutableList()
            while (list.size < clamped) {
                val nextNode = list.size + 1
                val prevEnd = list.lastOrNull()?.endTime?.let {
                    runCatching { LocalTime.parse(it) }.getOrNull()
                } ?: LocalTime.of(8, 0)
                val newStart = prevEnd.plusMinutes(10)
                val newEnd = newStart.plusMinutes(45)
                val safeStart = if (newStart.isBefore(prevEnd)) LocalTime.of(22, 0) else newStart
                val safeEnd = if (newEnd.isBefore(safeStart)) LocalTime.of(23, 50) else newEnd
                list.add(
                    TimeSlot(
                        node = nextNode,
                        startTime = formatTimeHHmm(safeStart.hour, safeStart.minute),
                        endTime = formatTimeHHmm(safeEnd.hour, safeEnd.minute)
                    )
                )
            }
            list
        }
        onSaveTimeSlots(updated)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("上课时间设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = onResetDefault) {
                        Text("恢复默认")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 每日总节数快捷调整卡片
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "每日课程总节数",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "点击下方任意节次可修改上课与下课时间",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                enabled = currentSlots.size > 6,
                                onClick = { adjustTotalNodes(currentSlots.size - 1) }
                            ) { Text("-") }
                            Text(
                                text = "${currentSlots.size} 节",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            OutlinedButton(
                                enabled = currentSlots.size < 16,
                                onClick = { adjustTotalNodes(currentSlots.size + 1) }
                            ) { Text("+") }
                        }
                    }
                }
            }

            // 节次列表
            items(currentSlots, key = { it.node }) { slot ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingSlot = slot }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "第 ${slot.node} 节",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${slot.startTime} - ${slot.endTime}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "修改时间",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    editingSlot?.let { target ->
        EditTimeSlotDialog(
            slot = target,
            onDismiss = { editingSlot = null },
            onConfirm = { updatedSlot ->
                val nextSlots = currentSlots.map {
                    if (it.node == updatedSlot.node) updatedSlot else it
                }
                onSaveTimeSlots(nextSlots)
                editingSlot = null
            }
        )
    }
}

/** 单节课程起止时间编辑弹窗（全中文，支持小时/分钟编辑与常用课时快捷计算） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTimeSlotDialog(
    slot: TimeSlot,
    onDismiss: () -> Unit,
    onConfirm: (TimeSlot) -> Unit
) {
    val parsedStart = remember(slot.startTime) {
        runCatching { LocalTime.parse(slot.startTime) }.getOrElse { LocalTime.of(8, 0) }
    }
    val parsedEnd = remember(slot.endTime) {
        runCatching { LocalTime.parse(slot.endTime) }.getOrElse { LocalTime.of(8, 45) }
    }

    var startHour by remember(slot) { mutableStateOf(parsedStart.hour.toString().padStart(2, '0')) }
    var startMinute by remember(slot) { mutableStateOf(parsedStart.minute.toString().padStart(2, '0')) }
    var endHour by remember(slot) { mutableStateOf(parsedEnd.hour.toString().padStart(2, '0')) }
    var endMinute by remember(slot) { mutableStateOf(parsedEnd.minute.toString().padStart(2, '0')) }

    val startTimeVal = remember(startHour, startMinute) {
        val h = startHour.toIntOrNull()
        val m = startMinute.toIntOrNull()
        if (h != null && m != null && h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
    }
    val endTimeVal = remember(endHour, endMinute) {
        val h = endHour.toIntOrNull()
        val m = endMinute.toIntOrNull()
        if (h != null && m != null && h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
    }
    val isValid = startTimeVal != null && endTimeVal != null && endTimeVal.isAfter(startTimeVal)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改第 ${slot.node} 节上课时间") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "上课时间（24小时制）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = startHour,
                        onValueChange = { if (it.all { ch -> ch.isDigit() } && it.length <= 2) startHour = it },
                        label = { Text("时") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Text(":", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = startMinute,
                        onValueChange = { if (it.all { ch -> ch.isDigit() } && it.length <= 2) startMinute = it },
                        label = { Text("分") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "下课时间（24小时制）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = endHour,
                        onValueChange = { if (it.all { ch -> ch.isDigit() } && it.length <= 2) endHour = it },
                        label = { Text("时") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Text(":", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = endMinute,
                        onValueChange = { if (it.all { ch -> ch.isDigit() } && it.length <= 2) endMinute = it },
                        label = { Text("分") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 常用课时一键推算下课时间
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(40, 45, 50, 90).forEach { duration ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val base = startTimeVal ?: return@FilterChip
                                val calcEnd = base.plusMinutes(duration.toLong())
                                if (calcEnd.isAfter(base)) {
                                    endHour = calcEnd.hour.toString().padStart(2, '0')
                                    endMinute = calcEnd.minute.toString().padStart(2, '0')
                                }
                            },
                            label = { Text("课时${duration}分钟") }
                        )
                    }
                }

                if (!isValid) {
                    Text(
                        text = "请输入有效时间（时 00-23、分 00-59），且下课时间须晚于上课时间",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isValid,
                onClick = {
                    val s = startTimeVal ?: return@TextButton
                    val e = endTimeVal ?: return@TextButton
                    onConfirm(
                        slot.copy(
                            startTime = formatTimeHHmm(s.hour, s.minute),
                            endTime = formatTimeHHmm(e.hour, e.minute)
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 100% 纯中文 Material 3 风格年月历选择弹窗：
 * - 顶部显示「选择日期」与大号当前选定中文日期
 * - 点击「YYYY年M月 ▼」可切换 3 列年份网格快速选年，右侧 < / > 切换月份
 * - 支持全 App（设置开学日期、新建课表、OCR 新建课表入库）统一复用
 */
@Composable
internal fun ChineseDatePickerDialog(
    title: String = "选择日期",
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    var selectedDate by remember(initialDate) { mutableStateOf(initialDate) }
    var displayedMonth by remember(initialDate) { mutableStateOf(YearMonth.from(initialDate)) }
    var showYearPicker by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now() }

    val firstDayOfMonth = displayedMonth.atDay(1)
    val leadingEmptyCount = firstDayOfMonth.dayOfWeek.value - 1
    val daysInMonth = displayedMonth.lengthOfMonth()
    val totalCells = ((leadingEmptyCount + daysInMonth + 6) / 7) * 7
    val weekdayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
    val years = remember { (2020..2045).toList() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${selectedDate.year}年${selectedDate.monthValue}月${selectedDate.dayOfMonth}日",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Normal
                )
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider()
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 左侧「2026年12月 ▼」年份切换按钮 + 右侧 < / > 切月按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showYearPicker = !showYearPicker }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${displayedMonth.year}年${displayedMonth.monthValue}月",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showYearPicker) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                            contentDescription = "切换年份"
                        )
                    }

                    if (!showYearPicker) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { displayedMonth = displayedMonth.minusMonths(1) }) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "上一月")
                            }
                            IconButton(onClick = { displayedMonth = displayedMonth.plusMonths(1) }) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "下一月")
                            }
                        }
                    }
                }

                if (showYearPicker) {
                    // 3 列年份网格（对齐参考图2样式）
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(252.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        years.chunked(3).forEach { rowYears ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowYears.forEach { year ->
                                    val isSelectedYear = year == displayedMonth.year
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(RoundedCornerShape(19.dp))
                                            .background(
                                                if (isSelectedYear) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                                else Color.Transparent
                                            )
                                            .clickable {
                                                displayedMonth = YearMonth.of(year, displayedMonth.monthValue)
                                                val safeDay = selectedDate.dayOfMonth.coerceAtMost(displayedMonth.lengthOfMonth())
                                                selectedDate = displayedMonth.atDay(safeDay)
                                                showYearPicker = false
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = year.toString(),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelectedYear) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSelectedYear) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                repeat(3 - rowYears.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    // 中文星期表头（一 ~ 日）
                    Row(modifier = Modifier.fillMaxWidth()) {
                        weekdayLabels.forEach { label ->
                            Text(
                                text = label,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // 日期网格
                    val rows = totalCells / 7
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (row in 0 until rows) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                for (col in 0 until 7) {
                                    val cellIndex = row * 7 + col
                                    val dayNum = cellIndex - leadingEmptyCount + 1
                                    if (dayNum in 1..daysInMonth) {
                                        val cellDate = displayedMonth.atDay(dayNum)
                                        val isSelected = cellDate == selectedDate
                                        val isToday = cellDate == today
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .padding(2.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                                    else Color.Transparent
                                                )
                                                .then(
                                                    if (isToday && !isSelected) {
                                                        Modifier.border(
                                                            1.dp,
                                                            MaterialTheme.colorScheme.primary,
                                                            CircleShape
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clickable { selectedDate = cellDate },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = dayNum.toString(),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else if (isToday) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        }
                                    } else {
                                        Spacer(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedDate) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 课程导入导出聚合页：整合 OCR 图片识别 与 JSON 导入导出 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportExportHubScreen(
    selectedTab: ImportExportTab,
    onSelectTab: (ImportExportTab) -> Unit,
    onBack: () -> Unit,
    defaultStartDate: String,
    defaultTotalWeeks: Int,
    jsonInput: String,
    importPreview: ImportPreviewResult?,
    importStrategy: ImportStrategy,
    ocrState: OcrUiState,
    onJsonTextChange: (String) -> Unit,
    onParseJson: (String) -> Unit,
    onSelectImportStrategy: (ImportStrategy) -> Unit,
    onConfirmJsonImport: () -> Unit,
    onBuildNativeExport: () -> String?,
    onBuildShiGuangExport: () -> String?,
    onBuildIcsExport: () -> IcsExporter.ExportResult?,
    onShowMessage: (String) -> Unit,
    onRunOcr: (Bitmap) -> Unit,
    onImportFromWebDom: (String) -> Boolean,
    onClearOcrResults: () -> Unit,
    onSelectOcrDraft: (String) -> Unit,
    onSetOcrFilter: (OcrFilterMode) -> Unit,
    onShiftOcrDays: (Int) -> Unit,
    onUpdateOcrDraft: (ParsedSessionDraft, Boolean) -> Unit,
    onSplitOcrDraft: (String) -> Unit,
    onDeleteOcrDraft: (String) -> Unit,
    onCommitOcrDrafts: (ImportStrategy, String?, String?, Int?) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("课程导入导出") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val selectedIdx = when (selectedTab) {
                ImportExportTab.OCR -> 0
                ImportExportTab.WEB -> 1
                ImportExportTab.JSON -> 2
            }
            TabRow(selectedTabIndex = selectedIdx) {
                Tab(
                    selected = selectedTab == ImportExportTab.OCR,
                    onClick = { onSelectTab(ImportExportTab.OCR) },
                    text = { Text("OCR 识图") }
                )
                Tab(
                    selected = selectedTab == ImportExportTab.WEB,
                    onClick = { onSelectTab(ImportExportTab.WEB) },
                    text = { Text("教务导入") }
                )
                Tab(
                    selected = selectedTab == ImportExportTab.JSON,
                    onClick = { onSelectTab(ImportExportTab.JSON) },
                    text = { Text("备份 / 日历") }
                )
            }

            when (selectedTab) {
                ImportExportTab.OCR -> OcrProofreadScreen(
                    state = ocrState,
                    defaultStartDate = defaultStartDate,
                    defaultTotalWeeks = defaultTotalWeeks,
                    onRunOcr = onRunOcr,
                    onClearOcrResults = onClearOcrResults,
                    onSelectDraft = onSelectOcrDraft,
                    onSetFilter = onSetOcrFilter,
                    onShiftDays = onShiftOcrDays,
                    onUpdateDraft = onUpdateOcrDraft,
                    onSplitDraft = onSplitOcrDraft,
                    onDeleteDraft = onDeleteOcrDraft,
                    onCommitDrafts = onCommitOcrDrafts
                )

                ImportExportTab.WEB -> WebScheduleImportScreen(
                    onExtractedDomJson = { rawJson ->
                        if (onImportFromWebDom(rawJson)) {
                            onSelectTab(ImportExportTab.OCR)
                        }
                    },
                    onShowMessage = onShowMessage
                )

                ImportExportTab.JSON -> JsonImportExportScreen(
                    jsonText = jsonInput,
                    preview = importPreview,
                    selectedStrategy = importStrategy,
                    onJsonTextChange = onJsonTextChange,
                    onParseJson = onParseJson,
                    onSelectStrategy = onSelectImportStrategy,
                    onConfirmImport = onConfirmJsonImport,
                    onBuildNativeExport = onBuildNativeExport,
                    onBuildShiGuangExport = onBuildShiGuangExport,
                    onBuildIcsExport = onBuildIcsExport,
                    onShowMessage = onShowMessage
                )
            }
        }
    }
}

/** 多份课表管理二级页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleManagerScreen(
    schedules: List<ScheduleConfig>,
    onBack: () -> Unit,
    onSwitchSchedule: (Long) -> Unit,
    onCreateSchedule: (String, String, Int, Int) -> Unit,
    onRenameSchedule: (ScheduleConfig, String) -> Unit,
    onDeleteSchedule: (Long) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingTarget by remember { mutableStateOf<ScheduleConfig?>(null) }
    var deletingTarget by remember { mutableStateOf<ScheduleConfig?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("管理多份课表") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "新建课表")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(schedules, key = { it.id }) { config ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!config.isCurrent) onSwitchSchedule(config.id)
                        },
                    colors = if (config.isCurrent) {
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    } else {
                        CardDefaults.cardColors()
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = config.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (config.isCurrent) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "当前使用",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val startDayLabel = if (config.weekStartDay == 7) "周日起始" else "周一起始"
                            Text(
                                text = "开学 ${formatChineseDate(config.startDate)} · 共 ${config.totalWeeks} 周 · $startDayLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!config.isCurrent) {
                                Text(
                                    text = "点击卡片即可切换为当前课表",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Row {
                            IconButton(onClick = { renamingTarget = config }) {
                                Icon(Icons.Default.Edit, contentDescription = "重命名课表")
                            }
                            IconButton(
                                enabled = schedules.size > 1,
                                onClick = { deletingTarget = config }
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "删除课表")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        val defaultMonday = remember {
            LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        }
        var name by remember { mutableStateOf("") }
        var pickedStartDate by remember { mutableStateOf(defaultMonday) }
        var showCreateDatePicker by remember { mutableStateOf(false) }
        var totalWeeksText by remember { mutableStateOf("20") }
        var currentWeekText by remember { mutableStateOf("1") }
        var weekStartDay by remember { mutableIntStateOf(1) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = {
                Text(
                    text = "新建课表",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("课表名称*") },
                        placeholder = { Text("例如：2026 秋季学期") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    ScheduleDatePickerRow(
                        date = pickedStartDate,
                        onClick = { showCreateDatePicker = true }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = currentWeekText,
                            onValueChange = { input ->
                                if (input.all { ch -> ch.isDigit() } && input.length <= 2) {
                                    currentWeekText = input
                                    val w = input.toIntOrNull()
                                    if (w != null && w in 1..30) {
                                        val anchorDay = if (weekStartDay == 7) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
                                        val thisWeekStart = LocalDate.now().with(TemporalAdjusters.previousOrSame(anchorDay))
                                        pickedStartDate = thisWeekStart.minusWeeks((w - 1).toLong())
                                    }
                                }
                            },
                            label = { Text("当前周次") },
                            suffix = { Text("周") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = totalWeeksText,
                            onValueChange = { input ->
                                if (input.all { ch -> ch.isDigit() } && input.length <= 2) {
                                    totalWeeksText = input
                                }
                            },
                            label = { Text("总周数") },
                            suffix = { Text("周") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilterChip(
                            selected = weekStartDay == 1,
                            onClick = { weekStartDay = 1 },
                            label = {
                                Text(
                                    text = "周一起始",
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = weekStartDay == 7,
                            onClick = { weekStartDay = 7 },
                            label = {
                                Text(
                                    text = "周日起始",
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "点选开学日期或填写当前周次会自动联动校准",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    onClick = {
                        onCreateSchedule(
                            name.trim(),
                            pickedStartDate.toString(),
                            (totalWeeksText.toIntOrNull() ?: 20).coerceIn(1, 30),
                            weekStartDay
                        )
                        showCreateDialog = false
                    }
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("取消") }
            }
        )

        if (showCreateDatePicker) {
            ChineseDatePickerDialog(
                title = "选择开学日期",
                initialDate = pickedStartDate,
                onDismiss = { showCreateDatePicker = false },
                onConfirm = { picked ->
                    pickedStartDate = picked
                    val safeTotal = (totalWeeksText.toIntOrNull() ?: 20).coerceIn(1, 30)
                    currentWeekText = WeekUtils.currentWeekIndex(picked.toString(), totalWeeks = safeTotal).toString()
                    showCreateDatePicker = false
                }
            )
        }
    }

    renamingTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text("重命名课表") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("课表名称") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        onRenameSchedule(target, newName)
                        renamingTarget = null
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) { Text("取消") }
            }
        )
    }

    deletingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTarget = null },
            title = { Text("确认删除课表？") },
            text = { Text("删除「${target.name}」后，该课表下的全部课程与排课记录将被清空且无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSchedule(target.id)
                        deletingTarget = null
                    }
                ) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTarget = null }) { Text("取消") }
            }
        )
    }
}

/** 全部课程管理二级页（复用原有 CourseListScreen） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllCoursesSubScreen(
    bundle: ScheduleBundle?,
    onBack: () -> Unit,
    onSaveCourse: (Course) -> Unit,
    onDeleteCourse: (Long) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("全部课程管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            CourseListScreen(
                bundle = bundle,
                onSaveCourse = onSaveCourse,
                onDeleteCourse = onDeleteCourse
            )
        }
    }
}

@Composable
internal fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
internal fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ClickableSettingRow(
    title: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NavigationEntryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NumberPickerDialog(
    title: String,
    description: String,
    initialValue: Int,
    maxValue: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val minValue = 1
    val safeMax = maxValue.coerceAtLeast(minValue)
    val safeInitial = initialValue.coerceIn(minValue, safeMax)
    val values = remember(minValue, safeMax) { (minValue..safeMax).toList() }
    val itemHeight = 52.dp
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial - minValue)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val currentVal by remember(minValue, safeMax) {
        derivedStateOf {
            val itemPx = with(density) { itemHeight.toPx() }
            val offset = listState.firstVisibleItemScrollOffset
            val idx = if (offset > itemPx / 2f) {
                listState.firstVisibleItemIndex + 1
            } else {
                listState.firstVisibleItemIndex
            }
            (minValue + idx).coerceIn(minValue, safeMax)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // 3 行居中吸附数字滚轮选择器
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight * 3),
                    contentAlignment = Alignment.Center
                ) {
                    // 选中行上下两条细分割线
                    HorizontalDivider(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = itemHeight)
                            .fillMaxWidth(0.92f),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    )
                    HorizontalDivider(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = itemHeight)
                            .fillMaxWidth(0.92f),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    )

                    LazyColumn(
                        state = listState,
                        flingBehavior = flingBehavior,
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        item(key = "pad_top") {
                            Spacer(modifier = Modifier.height(itemHeight))
                        }
                        items(values, key = { it }) { num ->
                            val isSelected = num == currentVal
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(itemHeight)
                                    .clickable {
                                        scope.launch {
                                            listState.animateScrollToItem((num - minValue).coerceAtLeast(0))
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = num.toString(),
                                    fontSize = if (isSelected) 26.sp else 18.sp,
                                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    }
                                )
                            }
                        }
                        item(key = "pad_bottom") {
                            Spacer(modifier = Modifier.height(itemHeight))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(22.dp),
                onClick = { onConfirm(currentVal) }
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            FilledTonalButton(
                shape = RoundedCornerShape(22.dp),
                onClick = onDismiss
            ) {
                Text("取消")
            }
        }
    )
}

/** 统一的新建课表开学日期选择卡片行（透明底与 OutlinedTextField 视觉完全融合） */
@Composable
internal fun ScheduleDatePickerRow(
    date: LocalDate,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.CalendarMonth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "开学日期",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${date.year}年${date.monthValue}月${date.dayOfMonth}日",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "选择日期",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
