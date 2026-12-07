package io.github.openschedule.ui.importexport

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.ImportStrategy
import io.github.openschedule.core.model.IssueSeverity
import io.github.openschedule.data.SafeStreamReader
import io.github.openschedule.importexport.IcsExporter
import io.github.openschedule.importexport.ImportPreviewResult
import io.github.openschedule.ui.schedule.ScheduleImageExporter

/** JSON 上传/粘贴导入与双格式（标准 v1.0 / 拾光兼容）导出界面 */
@Composable
fun JsonImportExportScreen(
    jsonText: String,
    preview: ImportPreviewResult?,
    selectedStrategy: ImportStrategy,
    onJsonTextChange: (String) -> Unit,
    onParseJson: (String) -> Unit,
    onSelectStrategy: (ImportStrategy) -> Unit,
    onConfirmImport: () -> Unit,
    onBuildNativeExport: () -> String?,
    onBuildShiGuangExport: () -> String?,
    onBuildIcsExport: () -> IcsExporter.ExportResult?,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val openJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    SafeStreamReader.readUtf8WithLimit(context, uri)
                }
                readResult.onSuccess { content ->
                    if (content.isNotBlank()) {
                        onParseJson(content)
                    } else {
                        onShowMessage("所选文件内容为空")
                    }
                }.onFailure {
                    onShowMessage("读取文件失败：${it.message}")
                }
            }
        }
    }

    val saveNativeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val payload = withContext(Dispatchers.Default) { onBuildNativeExport() }
                    ?: return@launch
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(payload) }
                    }
                }.onSuccess { onShowMessage("已导出标准备份 JSON") }
                    .onFailure { onShowMessage("导出失败：${it.message}") }
            }
        }
    }

    val saveShiGuangLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val payload = withContext(Dispatchers.Default) { onBuildShiGuangExport() }
                    ?: return@launch
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(payload) }
                    }
                }.onSuccess { onShowMessage("已导出拾光课程表兼容 JSON") }
                    .onFailure { onShowMessage("导出失败：${it.message}") }
            }
        }
    }

    val saveIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/calendar")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.Default) { onBuildIcsExport() }
                    ?: return@launch
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(result.content) }
                    }
                }.onSuccess { onShowMessage("已导出 .ics 日历文件（含 ${result.eventCount} 节课程）") }
                    .onFailure { onShowMessage("导出 .ics 失败：${it.message}") }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "JSON 导入与备份（兼容拾光课程表）",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "自动识别「简时标准 v1.0」与「拾光课程表完整备份 / 课程列表 / 作息时间表」",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 导入入口按钮行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                onClick = { openJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            ) {
                Text("选择 JSON 文件")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = { onParseJson(jsonText) },
                enabled = jsonText.isNotBlank()
            ) {
                Text("校验粘贴内容")
            }
        }

        OutlinedTextField(
            value = jsonText,
            onValueChange = onJsonTextChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp),
            label = { Text("或直接粘贴 JSON 文本") },
            placeholder = { Text("粘贴简时标准 JSON 或拾光课程表导出的 JSON 数组...") }
        )

        // 解析与分级校验预览区
        if (preview != null) {
            when (preview) {
                is ImportPreviewResult.Failed -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("校验未通过（${preview.detectedFormat.displayName}）", fontWeight = FontWeight.Bold)
                            preview.issues.take(10).forEach { issue ->
                                Text("• [${issue.path}] ${issue.message}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                is ImportPreviewResult.TimeSlotsReady -> {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("识别成功：${preview.detectedFormat.displayName}", fontWeight = FontWeight.Bold)
                            Text("共 ${preview.timeSlots.size} 条作息时间段，将更新到当前课表。")
                            Button(onClick = onConfirmImport, modifier = Modifier.fillMaxWidth()) {
                                Text("应用作息时间表")
                            }
                        }
                    }
                }

                is ImportPreviewResult.ScheduleReady -> {
                    val report = preview.report
                    val bundle = report.normalizedBundle
                    val sessionCount = bundle.courses.sumOf { it.sessions.size }

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("识别格式：${preview.detectedFormat.displayName}", fontWeight = FontWeight.Bold)
                            val extraParts = buildList {
                                if (bundle.adjustments.isNotEmpty()) add("${bundle.adjustments.size} 条调休")
                                if (bundle.campusItems.isNotEmpty()) add("${bundle.campusItems.size} 条待办/通知")
                            }.joinToString(" · ")
                            val summaryLine = "课表：${bundle.schedule.name} | 共 ${bundle.courses.size} 门课 / $sessionCount 条排课" +
                                if (extraParts.isNotEmpty()) " · $extraParts" else ""
                            Text(summaryLine)

                            if (report.blockers.isNotEmpty()) {
                                Text("阻断错误 (${report.blockers.size})：", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                report.blockers.take(6).forEach {
                                    Text("• [${it.path}] ${it.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            if (report.warnings.isNotEmpty() || report.conflicts.isNotEmpty()) {
                                val warnTint = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
                                    Color(0xFFFBBF24)
                                } else {
                                    Color(0xFFB45309)
                                }
                                Text(
                                    text = "告警 ${report.warnings.size} 条 · 时间冲突 ${report.conflicts.size} 条",
                                    color = warnTint,
                                    fontWeight = FontWeight.SemiBold
                                )
                                (report.warnings + report.conflicts).take(6).forEach { item ->
                                    val prefix = if (item.severity == IssueSeverity.CONFLICT) "[冲突]" else "[提示]"
                                    Text("• $prefix ${item.message}", style = MaterialTheme.typography.bodySmall)
                                }
                            }

                            // 导入策略选择
                            Text("选择导入方式：", fontWeight = FontWeight.SemiBold)
                            StrategyOption(
                                label = "新建独立课表（推荐，不影响原数据）",
                                selected = selectedStrategy == ImportStrategy.NEW_SCHEDULE,
                                onClick = { onSelectStrategy(ImportStrategy.NEW_SCHEDULE) }
                            )
                            StrategyOption(
                                label = "合并至当前课表（自动跳过完全重复排课）",
                                selected = selectedStrategy == ImportStrategy.MERGE_CURRENT,
                                onClick = { onSelectStrategy(ImportStrategy.MERGE_CURRENT) }
                            )
                            StrategyOption(
                                label = "覆盖当前课表（将清空当前课表原课程）",
                                selected = selectedStrategy == ImportStrategy.REPLACE_CURRENT,
                                onClick = { onSelectStrategy(ImportStrategy.REPLACE_CURRENT) }
                            )

                            Button(
                                onClick = onConfirmImport,
                                enabled = report.canImport,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (report.canImport) "确认导入入库" else "请先修复阻断错误")
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("本地导出与跨应用迁移", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = { saveNativeLauncher.launch("openschedule_backup.json") }
            ) {
                Text("导出标准备份")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = { saveShiGuangLauncher.launch("shiguang_compatible.json") }
            ) {
                Text("导出拾光格式")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text("导出系统日历（.ics · 支持手表/平板/日历同步）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            text = "按真实学期日期展开全部课程，自动应用已设置的放假停课与调休补课规则，并附带课前提醒闹钟。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                onClick = { saveIcsLauncher.launch("openschedule_calendar.ics") }
            ) {
                Text("保存 .ics 文件")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        val result = withContext(Dispatchers.Default) { onBuildIcsExport() }
                        if (result == null || result.eventCount == 0) {
                            onShowMessage("当前课表暂无可导出的课程日程")
                        } else {
                            val shareRes = withContext(Dispatchers.IO) {
                                ScheduleImageExporter.shareIcsFile(
                                    context = context,
                                    content = result.content,
                                    fileName = "openschedule_calendar.ics"
                                )
                            }
                            shareRes.onFailure {
                                onShowMessage("调起系统分享失败：${it.message}")
                            }
                        }
                    }
                }
            ) {
                Text("分享到日历")
            }
        }
    }
}

@Composable
private fun StrategyOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = label, style = MaterialTheme.typography.bodySmall)
    }
}
