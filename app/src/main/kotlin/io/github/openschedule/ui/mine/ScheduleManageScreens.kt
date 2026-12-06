package io.github.openschedule.ui.mine

import android.graphics.Bitmap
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.importexport.IcsExporter
import io.github.openschedule.importexport.ImportPreviewResult
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.ui.OcrFilterMode
import io.github.openschedule.ui.OcrUiState
import io.github.openschedule.ui.importexport.JsonImportExportScreen
import io.github.openschedule.ui.ocr.OcrProofreadScreen
import io.github.openschedule.ui.schedule.CourseListScreen
import io.github.openschedule.ui.web.WebScheduleImportScreen
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** 课程导入导出聚合页：整合 OCR 图片识别、教务导入与 JSON/ICS 备份导出 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportExportHubScreen(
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
            PrimaryTabRow(selectedTabIndex = selectedIdx) {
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
internal fun ScheduleManagerScreen(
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
internal fun AllCoursesSubScreen(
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
