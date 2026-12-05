package io.github.openschedule.ui.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.ocr.provider.DraftStatus
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrProviderMode
import io.github.openschedule.ocr.provider.ParsedSessionDraft
import io.github.openschedule.ocr.provider.RemoteApiConfig
import io.github.openschedule.ui.OcrFilterMode
import io.github.openschedule.ui.OcrUiState

/**
 * OCR 图片识别与上下分屏可视化校对界面：
 * - 支持端侧纯离线模式（默认）与预留 BYOK 云端 API 配置入口
 * - 上半区原图缩放 + 红框高亮定位当前选中课程
 * - 下半区支持状态筛选、批量偏移星期列、单项编辑、一键拆课及阻断入库门禁
 */
@Composable
fun OcrProofreadScreen(
    state: OcrUiState,
    onSelectMode: (OcrProviderMode) -> Unit,
    onUpdateRemoteConfig: (RemoteApiConfig) -> Unit,
    onRunOcr: (Bitmap?) -> Unit,
    onSelectDraft: (String) -> Unit,
    onSetFilter: (OcrFilterMode) -> Unit,
    onShiftDays: (Int) -> Unit,
    onUpdateDraft: (ParsedSessionDraft) -> Unit,
    onSplitDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onCommitDrafts: (ImportStrategy) -> Unit
) {
    val context = LocalContext.current
    var showApiConfig by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<ParsedSessionDraft?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            onRunOcr(bitmap)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 顶部引擎切换与图片入口
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("OCR 图片识别与校对", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = { showApiConfig = !showApiConfig }) {
                Text(if (showApiConfig) "收起 API 接口" else "预留 API 接口")
            }
        }

        if (showApiConfig) {
            RemoteApiConfigCard(
                selectedMode = state.selectedMode,
                config = state.remoteApiConfig,
                onSelectMode = onSelectMode,
                onUpdateConfig = onUpdateRemoteConfig
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                onClick = { imagePicker.launch("image/*") }
            ) {
                Text("选择课表截图")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = { onRunOcr(null) }
            ) {
                Text("运行离线演示样本")
            }
        }

        if (state.isRecognizing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        state.errorMessage?.let { err ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(text = err, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        if (state.drafts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "请选择清晰教务课表截图，或点击「运行离线演示样本」体验可视化校对闭环。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@Column
        }

        // 上半区：原图/坐标预览画布（支持双指缩放 + 当前课程红框定位）
        val selectedDraft = state.drafts.firstOrNull { it.draftId == state.selectedDraftId }
        OriginalImagePreviewBox(
            bitmap = state.previewBitmap,
            highlightBox = selectedDraft?.sourceBox,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.36f)
        )

        // 校对筛选胶囊与快捷纠偏工具条
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = state.filterMode == OcrFilterMode.ALL,
                onClick = { onSetFilter(OcrFilterMode.ALL) },
                label = { Text("全部(${state.drafts.size})") }
            )
            FilterChip(
                selected = state.filterMode == OcrFilterMode.ERRORS,
                onClick = { onSetFilter(OcrFilterMode.ERRORS) },
                label = { Text("错误(${state.drafts.count { it.status == DraftStatus.ERROR }})") }
            )
            FilterChip(
                selected = state.filterMode == OcrFilterMode.WARNINGS,
                onClick = { onSetFilter(OcrFilterMode.WARNINGS) },
                label = { Text("待确认(${state.drafts.count { it.status == DraftStatus.WARNING }})") }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = { onShiftDays(-1) }, modifier = Modifier.weight(1f)) {
                Text("星期整体左移 ←")
            }
            OutlinedButton(onClick = { onShiftDays(+1) }, modifier = Modifier.weight(1f)) {
                Text("星期整体右移 →")
            }
        }

        // 下半区：结构化校对清单
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.64f),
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
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = draft.courseName.ifBlank { "【缺少课程名】" },
                                    fontWeight = FontWeight.Bold,
                                    color = if (draft.status == DraftStatus.ERROR) MaterialTheme.colorScheme.error else Color.Unspecified
                                )
                                Text(
                                    text = "${WeekUtils.dayOfWeekName(draft.dayOfWeek)} 第${draft.startNode}-${draft.endNode}节 · ${WeekUtils.formatWeeks(draft.weeks)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "地点：${draft.location.ifBlank { "未识别" }} · 教师：${draft.teacher.ifBlank { "未识别" }} · 置信度 ${(draft.confidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                IconButton(onClick = { editingDraft = draft }) {
                                    Icon(Icons.Default.Edit, contentDescription = "编辑")
                                }
                                IconButton(onClick = { onSplitDraft(draft.draftId) }) {
                                    Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = "一键拆分为两门课")
                                }
                                IconButton(onClick = { onDeleteDraft(draft.draftId) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除")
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

        // 底部入库门禁按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                enabled = !state.hasBlockerError,
                onClick = { onCommitDrafts(ImportStrategy.NEW_SCHEDULE) }
            ) {
                Text(if (state.hasBlockerError) "请先修正红色错误项" else "新建课表入库")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                enabled = !state.hasBlockerError,
                onClick = { onCommitDrafts(ImportStrategy.MERGE_CURRENT) }
            ) {
                Text("合并至当前课表")
            }
        }
    }

    editingDraft?.let { target ->
        OcrDraftEditDialog(
            draft = target,
            onDismiss = { editingDraft = null },
            onSave = {
                onUpdateDraft(it)
                editingDraft = null
            }
        )
    }
}

@Composable
private fun OriginalImagePreviewBox(
    bitmap: Bitmap?,
    highlightBox: NormalizedBox?,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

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
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "待校对原课表图",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // 演示样本无实图时绘制轻量示意网格
                Canvas(modifier = Modifier.fillMaxSize()) {
                    for (c in 1..5) {
                        val x = size.width * (0.10f + c * 0.16f)
                        drawLine(Color.Gray.copy(alpha = 0.25f), Offset(x, 0f), Offset(x, size.height), 1f)
                    }
                    for (r in 1..8) {
                        val y = size.height * (0.10f + r * 0.10f)
                        drawLine(Color.Gray.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), 1f)
                    }
                }
                Text(
                    text = "原图定位预览区（支持双指缩放，红框指示当前选中课程坐标）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(6.dp)
                )
            }

            if (highlightBox != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val left = highlightBox.left * size.width
                    val top = highlightBox.top * size.height
                    val w = highlightBox.width * size.width
                    val h = highlightBox.height * size.height
                    drawRect(
                        color = Color(0x33EF4444),
                        topLeft = Offset(left, top),
                        size = Size(w, h)
                    )
                    drawRect(
                        color = Color(0xFFEF4444),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        style = Stroke(width = 4f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteApiConfigCard(
    selectedMode: OcrProviderMode,
    config: RemoteApiConfig,
    onSelectMode: (OcrProviderMode) -> Unit,
    onUpdateConfig: (RemoteApiConfig) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("启用预留云端 API 接口（BYOK）", fontWeight = FontWeight.SemiBold)
                    Text(
                        "默认关闭以保持 100% 本地离线；开启后可接入自定义云端 OCR/VLM",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Switch(
                    checked = selectedMode == OcrProviderMode.REMOTE_API_BYOK,
                    onCheckedChange = { useRemote ->
                        onSelectMode(if (useRemote) OcrProviderMode.REMOTE_API_BYOK else OcrProviderMode.LOCAL_OFFLINE)
                        onUpdateConfig(config.copy(enabled = useRemote))
                    }
                )
            }
            if (selectedMode == OcrProviderMode.REMOTE_API_BYOK) {
                OutlinedTextField(
                    value = config.endpointUrl,
                    onValueChange = { onUpdateConfig(config.copy(endpointUrl = it)) },
                    label = { Text("API Endpoint URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = config.apiKey,
                    onValueChange = { onUpdateConfig(config.copy(apiKey = it)) },
                    label = { Text("API Key（仅保存在本地）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun OcrDraftEditDialog(
    draft: ParsedSessionDraft,
    onDismiss: () -> Unit,
    onSave: (ParsedSessionDraft) -> Unit
) {
    var name by remember { mutableStateOf(draft.courseName) }
    var teacher by remember { mutableStateOf(draft.teacher) }
    var location by remember { mutableStateOf(draft.location) }
    var dayText by remember { mutableStateOf(draft.dayOfWeek.toString()) }
    var startNodeText by remember { mutableStateOf(draft.startNode.toString()) }
    var endNodeText by remember { mutableStateOf(draft.endNode.toString()) }
    var weeksText by remember { mutableStateOf(draft.weeks.joinToString(",")) }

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
                    )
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
