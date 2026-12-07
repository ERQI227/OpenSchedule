package io.github.openschedule.ui.ocr

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import io.github.openschedule.data.SafeStreamReader
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.ui.OcrFilterMode
import io.github.openschedule.ui.OcrUiState
import io.github.openschedule.ui.mine.ChineseDatePickerDialog
import io.github.openschedule.ui.mine.ScheduleDatePickerRow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * 纯本地离线 OCR 图片识别与可视化校对界面：
 * - 100% 端侧 ML Kit 离线识别（自动切割表格线 + 逐格放大）
 * - 点击「新建课表入库」弹窗自定义课表名称、开学日期（支持按当前周一键校准）与总周数
 * - 入库成功或点击「清空列表」后彻底清空待确认列表与状态
 */
@Composable
fun OcrProofreadScreen(
    state: OcrUiState,
    defaultStartDate: String,
    defaultTotalWeeks: Int,
    onRunOcr: (Bitmap) -> Unit,
    onClearOcrResults: () -> Unit,
    onSelectDraft: (String) -> Unit,
    onSetFilter: (OcrFilterMode) -> Unit,
    onShiftDays: (Int) -> Unit,
    onUpdateDraft: (ParsedSessionDraft, Boolean) -> Unit,
    onSplitDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onCommitDrafts: (ImportStrategy, String?, String?, Int?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showImagePreview by remember { mutableStateOf(true) }
    var showCreateScheduleDialog by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<ParsedSessionDraft?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    SafeStreamReader.decodeSampledBitmap(context, uri, maxSidePx = 2400)
                }
                if (bitmap != null) {
                    showImagePreview = true
                    onRunOcr(bitmap)
                } else {
                    Toast.makeText(context, "图片解码失败或格式不受支持，请重试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. 极简顶部单行操作栏：本地离线说明 + 选图按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "端侧离线 PP-OCRv4（简体中文专用）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { imagePicker.launch("image/*") },
                enabled = !state.isRecognizing,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp)
            ) {
                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("选择课表截图", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }

        if (state.isRecognizing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        state.errorMessage?.let { err ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = err,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        // 2. 空态展示
        if (state.drafts.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                state.previewBitmap?.let { bmp ->
                    OriginalImagePreviewBox(
                        bitmap = bmp,
                        highlightBox = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Text(
                    text = if (state.isRecognizing) {
                        "正在自动切割表格并逐格放大识别，请稍候..."
                    } else {
                        "点击右上角「选择课表截图」导入教务课表图片\n支持纯本地离线识别与可视化逐项校对"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
            return@Column
        }

        // 3. 可一键收起的原图对照区
        val selectedDraft = state.drafts.firstOrNull { it.draftId == state.selectedDraftId }
        if (showImagePreview && state.previewBitmap != null) {
            OriginalImagePreviewBox(
                bitmap = state.previewBitmap,
                highlightBox = selectedDraft?.sourceBox,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(185.dp)
            )
        }

        // 4. 紧凑单行横向滑动工具条
        val errorCount = state.drafts.count { it.status == DraftStatus.ERROR }
        val warningCount = state.drafts.count { it.status == DraftStatus.WARNING }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.filterMode == OcrFilterMode.ALL,
                onClick = { onSetFilter(OcrFilterMode.ALL) },
                label = { Text("全部(${state.drafts.size})") }
            )
            if (errorCount > 0) {
                FilterChip(
                    selected = state.filterMode == OcrFilterMode.ERRORS,
                    onClick = { onSetFilter(OcrFilterMode.ERRORS) },
                    label = { Text("错误($errorCount)") }
                )
            }
            if (warningCount > 0) {
                FilterChip(
                    selected = state.filterMode == OcrFilterMode.WARNINGS,
                    onClick = { onSetFilter(OcrFilterMode.WARNINGS) },
                    label = { Text("待确认($warningCount)") }
                )
            }
            if (state.previewBitmap != null) {
                AssistChip(
                    onClick = { showImagePreview = !showImagePreview },
                    leadingIcon = {
                        Icon(
                            imageVector = if (showImagePreview) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(if (showImagePreview) "收起原图" else "展开原图") }
                )
            }
            AssistChip(onClick = { onShiftDays(-1) }, label = { Text("← 星期左移") })
            AssistChip(onClick = { onShiftDays(+1) }, label = { Text("星期右移 →") })
            AssistChip(onClick = onClearOcrResults, label = { Text("清空列表") })
        }

        if (state.detectedStartDate != null || state.detectedTotalWeeks != null) {
            Text(
                text = "已识别学期信息：" +
                    listOfNotNull(
                        state.detectedStartDate?.let { "开学 $it" },
                        state.detectedTotalWeeks?.let { "共 $it 周" }
                    ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // 5. 校对课程清单
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.filteredDrafts, key = { it.draftId }) { draft ->
                val isSelected = draft.draftId == state.selectedDraftId
                val borderColor = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    draft.status == DraftStatus.ERROR -> MaterialTheme.colorScheme.error
                    draft.status == DraftStatus.WARNING -> Color(0xFFD97706)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(if (isSelected) 2.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
                        .clickable { onSelectDraft(draft.draftId) }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = draft.courseName.ifBlank { "【缺少课程名】" },
                                    fontWeight = FontWeight.Bold,
                                    color = if (draft.status == DraftStatus.ERROR) MaterialTheme.colorScheme.error else Color.Unspecified,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${WeekUtils.dayOfWeekName(draft.dayOfWeek)} 第${draft.startNode}-${draft.endNode}节 · ${WeekUtils.formatWeeks(draft.weeks)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = listOfNotNull(
                                        draft.location.takeIf { it.isNotBlank() }?.let { "@$it" },
                                        draft.teacher.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ").ifBlank { "地点/教师未识别" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row {
                                IconButton(onClick = { editingDraft = draft }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "编辑", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onSplitDraft(draft.draftId) }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = "拆课", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteDraft(draft.draftId) }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        draft.notes.forEach { note ->
                            Text(
                                text = "! $note",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (draft.status == DraftStatus.ERROR) MaterialTheme.colorScheme.error else Color(0xFFB45309)
                            )
                        }
                    }
                }
            }
        }

        // 6. 底部固定双入库按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                enabled = !state.hasBlockerError,
                onClick = { showCreateScheduleDialog = true }
            ) {
                Text(if (state.hasBlockerError) "请先修正错误项" else "新建课表入库")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                enabled = !state.hasBlockerError,
                onClick = { onCommitDrafts(ImportStrategy.MERGE_CURRENT, null, null, null) }
            ) {
                Text("合并至当前课表")
            }
        }
    }

    if (showCreateScheduleDialog) {
        CreateRecognizedScheduleDialog(
            initialStartDate = state.detectedStartDate ?: defaultStartDate,
            initialTotalWeeks = state.detectedTotalWeeks ?: defaultTotalWeeks,
            onDismiss = { showCreateScheduleDialog = false },
            onConfirm = { name, startDate, totalWeeks ->
                showCreateScheduleDialog = false
                onCommitDrafts(ImportStrategy.NEW_SCHEDULE, name, startDate, totalWeeks)
            }
        )
    }

    editingDraft?.let { target ->
        OcrDraftEditDialog(
            draft = target,
            onDismiss = { editingDraft = null },
            onSave = { updated, syncTeacher ->
                onUpdateDraft(updated, syncTeacher)
                editingDraft = null
            }
        )
    }
}

/** 原图等比预览画布：保持原图真实长宽比不拉伸变形，红框精确贴合原图绘制区域 */
@Composable
private fun OriginalImagePreviewBox(
    bitmap: Bitmap,
    highlightBox: NormalizedBox?,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val ratio = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0.4f, 3.0f)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 4f)
                    offset = if (scale > 1f) offset + pan else Offset.Zero
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(ratio)
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "待校对原课表图",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            if (highlightBox != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val left = highlightBox.left * size.width
                    val top = highlightBox.top * size.height
                    val w = highlightBox.width * size.width
                    val h = highlightBox.height * size.height
                    drawRect(color = Color(0x33EF4444), topLeft = Offset(left, top), size = Size(w, h))
                    drawRect(
                        color = Color(0xFFEF4444),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        style = Stroke(width = 3.5f)
                    )
                }
            }
        }
    }
}

/** 入库前自定义新建课表名称、总周数与可视化中文年月历开学日期选择弹窗 */
@Composable
private fun CreateRecognizedScheduleDialog(
    initialStartDate: String,
    initialTotalWeeks: Int,
    onDismiss: () -> Unit,
    onConfirm: (name: String, startDate: String, totalWeeks: Int) -> Unit
) {
    val parsedInitialDate = remember(initialStartDate) {
        runCatching { LocalDate.parse(initialStartDate) }.getOrElse {
            LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        }
    }
    var name by remember { mutableStateOf("新识别课表") }
    var pickedStartDate by remember { mutableStateOf(parsedInitialDate) }
    var totalWeeksText by remember { mutableStateOf(initialTotalWeeks.toString()) }
    var currentWeekText by remember {
        mutableStateOf(WeekUtils.currentWeekIndex(parsedInitialDate.toString(), totalWeeks = initialTotalWeeks).toString())
    }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "新建课表设置",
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
                    onClick = { showDatePicker = true }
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
                                    val thisMonday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                                    pickedStartDate = thisMonday.minusWeeks((w - 1).toLong())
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

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "点选开学日期或填写当前周次会自动联动校准，确保本周课程准确显示。",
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
                    val safeTotal = (totalWeeksText.toIntOrNull() ?: initialTotalWeeks).coerceIn(1, 30)
                    onConfirm(name.trim(), pickedStartDate.toString(), safeTotal)
                }
            ) {
                Text("确认建表")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showDatePicker) {
        ChineseDatePickerDialog(
            title = "选择日期",
            initialDate = pickedStartDate,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                pickedStartDate = picked
                val safeTotal = (totalWeeksText.toIntOrNull() ?: initialTotalWeeks).coerceIn(1, 30)
                currentWeekText = WeekUtils.currentWeekIndex(picked.toString(), totalWeeks = safeTotal).toString()
                showDatePicker = false
            }
        )
    }
}

@Composable
private fun OcrDraftEditDialog(
    draft: ParsedSessionDraft,
    onDismiss: () -> Unit,
    onSave: (ParsedSessionDraft, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(draft.courseName) }
    var teacher by remember { mutableStateOf(draft.teacher) }
    var location by remember { mutableStateOf(draft.location) }
    var dayText by remember { mutableStateOf(draft.dayOfWeek.toString()) }
    var startNodeText by remember { mutableStateOf(draft.startNode.toString()) }
    var endNodeText by remember { mutableStateOf(draft.endNode.toString()) }
    var weeksText by remember { mutableStateOf(draft.weeks.joinToString(",")) }
    var syncSameCourseTeacher by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("校对课程信息") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("课程名*") }, singleLine = true)
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("教室地点") }, singleLine = true)
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("授课教师") }, singleLine = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { syncSameCourseTeacher = !syncSameCourseTeacher },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = syncSameCourseTeacher,
                        onCheckedChange = { syncSameCourseTeacher = it }
                    )
                    Text(
                        text = "同步更新同名课程的授课教师",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dayText, onValueChange = { dayText = it }, label = { Text("星期") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = startNodeText, onValueChange = { startNodeText = it }, label = { Text("开始节") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = endNodeText, onValueChange = { endNodeText = it }, label = { Text("结束节") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                OutlinedTextField(
                    value = weeksText,
                    onValueChange = { weeksText = it },
                    label = { Text("周次列表（英文逗号分隔，如 1,3,5,7）") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsedWeeks = weeksText.split(",").mapNotNull { it.trim().toIntOrNull() }.distinct().sorted()
                onSave(
                    draft.copy(
                        courseName = name.trim(),
                        teacher = teacher.trim(),
                        location = location.trim(),
                        dayOfWeek = dayText.toIntOrNull() ?: draft.dayOfWeek,
                        startNode = startNodeText.toIntOrNull() ?: draft.startNode,
                        endNode = endNodeText.toIntOrNull() ?: draft.endNode,
                        weeks = parsedWeeks,
                        confidence = 1.0f,
                        notes = emptyList()
                    ),
                    syncSameCourseTeacher
                )
            }) {
                Text("确认修正")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
