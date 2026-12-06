package io.github.openschedule.ui.mine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.TimeSlot
import java.time.LocalTime

internal fun formatTimeHHmm(hour: Int, minute: Int): String =
    "${hour.coerceIn(0, 23).toString().padStart(2, '0')}:${minute.coerceIn(0, 59).toString().padStart(2, '0')}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeSlotsSettingsScreen(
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
                        Spacer(modifier = Modifier.width(12.dp))
                        // 紧凑一体化步进器胶囊，与全 App 胶囊风格保持一致
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val canDec = currentSlots.size > 6
                                val canInc = currentSlots.size < 16
                                Surface(
                                    onClick = { if (canDec) adjustTotalNodes(currentSlots.size - 1) },
                                    enabled = canDec,
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (canDec) {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier.size(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Remove,
                                            contentDescription = "减少一节",
                                            tint = if (canDec) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "${currentSlots.size} 节",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .widthIn(min = 48.dp)
                                        .padding(horizontal = 6.dp)
                                )

                                Surface(
                                    onClick = { if (canInc) adjustTotalNodes(currentSlots.size + 1) },
                                    enabled = canInc,
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (canInc) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier.size(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "增加一节",
                                            tint = if (canInc) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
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
