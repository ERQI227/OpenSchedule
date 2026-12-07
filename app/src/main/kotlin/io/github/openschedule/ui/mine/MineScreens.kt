package io.github.openschedule.ui.mine

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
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
import io.github.openschedule.data.WidgetAppearanceSettings
import io.github.openschedule.importexport.IcsExporter
import io.github.openschedule.importexport.ImportPreviewResult
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.reminder.PlannedReminderPreview
import io.github.openschedule.ui.OcrFilterMode
import io.github.openschedule.ui.OcrUiState
import io.github.openschedule.ui.UpdateCheckState
import java.time.LocalDate

/** 「我的」Tab 内二级页面路由 */
enum class MineSubPage {
    HOME,
    APPEARANCE,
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
    widgetAppearance: WidgetAppearanceSettings = WidgetAppearanceSettings(),
    reminderSettings: ReminderSettings,
    isAutoMuteActive: Boolean = false,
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
    onSetWallpaperPath: (String?) -> Unit = {},
    onSetWallpaperDimAlpha: (Float) -> Unit = {},
    onSetCardOpacity: (Float) -> Unit = {},
    onUpdateWidgetAppearance: (WidgetAppearanceSettings) -> Unit = {},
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
    onRestoreRingerNow: () -> Unit = {},
    onSaveAdjustment: (ScheduleAdjustment) -> Unit,
    onDeleteAdjustment: (Long) -> Unit,
    onSaveCourseOverride: (CourseOverride) -> Unit = {},
    onDeleteCourseOverride: (Long) -> Unit = {},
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
            widgetAppearance = widgetAppearance,
            reminderSettings = reminderSettings,
            onSetShowNonCurrentWeek = onSetShowNonCurrentWeek,
            onSetShowWeekend = onSetShowWeekend,
            onOpenAppearance = { onNavigateSubPage(MineSubPage.APPEARANCE) },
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

        MineSubPage.APPEARANCE -> AppearanceSettingsScreen(
            displaySettings = displaySettings,
            widgetAppearance = widgetAppearance,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onSetWallpaperPath = onSetWallpaperPath,
            onSetWallpaperDimAlpha = onSetWallpaperDimAlpha,
            onSetCardOpacity = onSetCardOpacity,
            onUpdateWidgetAppearance = onUpdateWidgetAppearance,
            onShowMessage = onShowMessage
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
            isAutoMuteActive = isAutoMuteActive,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onUpdateSettings = onUpdateReminderSettings,
            onRefreshReminders = onRefreshReminders,
            onSendTestReminder = onSendTestReminder,
            onRestoreRingerNow = onRestoreRingerNow,
            onShowMessage = onShowMessage
        )

        MineSubPage.ADJUSTMENTS -> AdjustmentSettingsScreen(
            bundle = bundle,
            onBack = { onNavigateSubPage(MineSubPage.HOME) },
            onSaveAdjustment = onSaveAdjustment,
            onDeleteAdjustment = onDeleteAdjustment,
            onSaveCourseOverride = onSaveCourseOverride,
            onDeleteCourseOverride = onDeleteCourseOverride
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
    widgetAppearance: WidgetAppearanceSettings,
    reminderSettings: ReminderSettings,
    onSetShowNonCurrentWeek: (Boolean) -> Unit,
    onSetShowWeekend: (Boolean) -> Unit,
    onOpenAppearance: () -> Unit,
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
        schedule?.let {
            WeekUtils.currentWeekIndex(it.startDate, totalWeeks = it.totalWeeks, weekStartDay = it.weekStartDay)
        } ?: selectedWeek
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
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                ClickableSettingRow(
                    title = "壁纸与小组件外观",
                    value = buildString {
                        append(if (displaySettings.wallpaperPath != null) "已设壁纸" else "纯色底")
                        append(" · ")
                        append("小组件${widgetAppearance.bgOpacityPercent}%")
                    },
                    onClick = onOpenAppearance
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
                    if (reminderSettings.masterNotificationEnabled) {
                        if (reminderSettings.enabled) add("课前 ${reminderSettings.minutesBefore} 分钟")
                        if (reminderSettings.morningSummaryEnabled) add("早报 ${reminderSettings.morningSummaryTime}")
                        if (reminderSettings.eveningPreviewEnabled) add("预告 ${reminderSettings.eveningPreviewTime}")
                    }
                    if (reminderSettings.autoMuteEnabled) add("自动${reminderSettings.autoMuteMode.label.substringBefore("（")}")
                }.joinToString(" · ")
                NavigationEntryRow(
                    icon = Icons.Default.Notifications,
                    title = "课程提醒与自动静音",
                    subtitle = when {
                        reminderSummary.isNotEmpty() -> "已开启 · $reminderSummary"
                        !reminderSettings.masterNotificationEnabled -> "已关闭 · 按需开启通知或上课自动静音"
                        else -> "已开启总开关 · 暂未启用课前/播报"
                    },
                    onClick = onOpenReminder
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                val adjustmentCount = bundle?.adjustments?.size ?: 0
                val overrideCount = bundle?.courseOverrides?.size ?: 0
                NavigationEntryRow(
                    icon = Icons.Default.EventBusy,
                    title = "调休与单节临时微调",
                    subtitle = when {
                        adjustmentCount + overrideCount > 0 ->
                            "已配 $adjustmentCount 条调休 · $overrideCount 条单节微调"
                        else -> "整日放假调休 / 单节换教室、停课与临时加课"
                    },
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

