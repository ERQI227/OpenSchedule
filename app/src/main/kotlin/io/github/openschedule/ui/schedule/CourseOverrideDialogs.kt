package io.github.openschedule.ui.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.ui.mine.ChineseDatePickerDialog
import java.time.LocalDate

/** 课程快捷点击上下文（携带当日自然日与是否已命中单节微调） */
data class CourseQuickActionTarget(
    val date: LocalDate,
    val course: Course,
    val session: CourseSession,
    val resolvedColorHex: String,
    val overrideBadge: String? = null,
    val overrideId: Long? = null
)

/**
 * 点击周课表或今日课表课程卡片后的轻量快捷菜单：
 * - 编辑整门课程（改全学期周次/教师/颜色）；
 * - 仅本次换教室 / 改节次（不影响其他周次）；
 * - 仅本次停课一次（或一键撤销本次临调 / 删除本次加课）。
 */
@Composable
fun CourseQuickActionDialog(
    target: CourseQuickActionTarget,
    onDismiss: () -> Unit,
    onEditFullCourse: () -> Unit,
    onModifyOnce: () -> Unit,
    onCancelOnce: () -> Unit,
    onRevertOverride: (Long) -> Unit
) {
    val dowName = WeekUtils.dayOfWeekName(target.date.dayOfWeek.value)
    val dateLabel = "${target.date.monthValue}月${target.date.dayOfMonth}日 $dowName"
    val isExtraOnly = target.overrideBadge == "加课" && target.course.id <= 0L
    val locationText = target.session.location.ifBlank { "地点未填写" }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = target.course.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    target.overrideBadge?.let { badge ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "$dateLabel · ${target.session.timeLabel()} · $locationText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isExtraOnly) {
                    QuickActionRowButton(
                        icon = Icons.Default.SwapHoriz,
                        title = "仅本次换教室 / 改节次",
                        subtitle = "只修改 $dateLabel 这一节，不影响其余周次",
                        onClick = onModifyOnce
                    )
                }
                if (target.overrideId != null) {
                    QuickActionRowButton(
                        icon = Icons.Default.Delete,
                        title = if (target.overrideBadge == "加课") "删除本次临时加课" else "撤销本次临时微调",
                        subtitle = if (target.overrideBadge == "加课") "移除 $dateLabel 这节临时补课" else "恢复 $dateLabel 原定上课安排",
                        isDestructive = true,
                        onClick = { onRevertOverride(target.overrideId) }
                    )
                } else {
                    QuickActionRowButton(
                        icon = Icons.Default.EventBusy,
                        title = "仅本次停课一次",
                        subtitle = "仅隐藏 $dateLabel 这节课，自动同步提醒与小组件",
                        isDestructive = true,
                        onClick = onCancelOnce
                    )
                }
                if (!isExtraOnly) {
                    QuickActionRowButton(
                        icon = Icons.Default.Edit,
                        title = "编辑整门课程",
                        subtitle = "修改全学期上课周次、时间段、教师或颜色",
                        onClick = onEditFullCourse
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun QuickActionRowButton(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val bg = if (isDestructive) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.32f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = bg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 仅本次换教室 / 改节次弹窗 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SingleSessionOverrideDialog(
    target: CourseQuickActionTarget,
    maxNodes: Int,
    onDismiss: () -> Unit,
    onConfirm: (CourseOverride) -> Unit
) {
    val safeMax = maxNodes.coerceIn(6, 16)
    var newLocation by remember(target) { mutableStateOf(target.session.location) }
    var newTeacher by remember(target) {
        mutableStateOf(target.session.teacherOverride.ifBlank { target.course.teacher })
    }
    var startNode by remember(target) {
        mutableIntStateOf((target.session.startNode ?: 1).coerceIn(1, safeMax))
    }
    var endNode by remember(target) {
        mutableIntStateOf((target.session.endNode ?: startNode).coerceIn(startNode, safeMax))
    }
    var note by remember(target) { mutableStateOf("临时调整") }

    val dowName = WeekUtils.dayOfWeekName(target.date.dayOfWeek.value)
    val dateLabel = "${target.date.monthValue}月${target.date.dayOfMonth}日 $dowName"

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        title = {
            Column {
                Text("仅本次换教室 / 改节次", fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${target.course.name} · $dateLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = newLocation,
                    onValueChange = { newLocation = it },
                    label = { Text("本次上课教室") },
                    placeholder = { Text("例如：教二楼305 / 实训室8605") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("本次起止节次（第 $startNode - $endNode 节）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NodeStepperPill(
                        label = "开始节",
                        value = startNode,
                        min = 1,
                        max = safeMax,
                        onChange = { next ->
                            startNode = next
                            if (endNode < next) endNode = next
                        },
                        modifier = Modifier.weight(1f)
                    )
                    NodeStepperPill(
                        label = "结束节",
                        value = endNode,
                        min = startNode,
                        max = safeMax,
                        onChange = { endNode = it },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = newTeacher,
                    onValueChange = { newTeacher = it },
                    label = { Text("授课教师（选填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        CourseOverride(
                            id = target.overrideId ?: 0L,
                            date = target.date.toString(),
                            type = CourseOverrideType.MODIFY_ONCE,
                            courseName = target.course.name.trim(),
                            targetStartNode = target.session.startNode,
                            targetEndNode = target.session.endNode,
                            isCustomTime = false,
                            newStartNode = startNode,
                            newEndNode = endNode,
                            newLocation = newLocation.trim(),
                            newTeacher = newTeacher.trim(),
                            note = note.trim().ifBlank { "单节临时调整" }
                        )
                    )
                }
            ) {
                Text("保存本次调整")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 指定自然日临时加一节补课弹窗（EXTRA_ONCE） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtraClassOverrideDialog(
    knownCourses: List<Course>,
    maxNodes: Int,
    initialDate: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onConfirm: (CourseOverride) -> Unit
) {
    val safeMax = maxNodes.coerceIn(6, 16)
    var selectedDate by remember { mutableStateOf(initialDate) }
    var showDatePicker by remember { mutableStateOf(false) }
    var courseName by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var startNode by remember { mutableIntStateOf(1) }
    var endNode by remember { mutableIntStateOf(2.coerceAtMost(safeMax)) }
    var note by remember { mutableStateOf("临时补课") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text("临时加一节补课", fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 日期选择行
                Surface(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "补课日期：${selectedDate.year}年${selectedDate.monthValue}月${selectedDate.dayOfMonth}日（${WeekUtils.dayOfWeekName(selectedDate.dayOfWeek.value)}）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = courseName,
                    onValueChange = { courseName = it },
                    label = { Text("课程名称") },
                    placeholder = { Text("输入课程名，或点下方已有课程快填") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (knownCourses.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        knownCourses.take(8).forEach { c ->
                            FilterChip(
                                selected = courseName.trim() == c.name.trim(),
                                onClick = {
                                    courseName = c.name
                                    if (teacher.isBlank()) teacher = c.teacher
                                    if (location.isBlank()) {
                                        location = c.sessions.firstOrNull { it.location.isNotBlank() }?.location.orEmpty()
                                    }
                                },
                                label = {
                                    Text(
                                        text = c.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }

                Text("补课节次（第 $startNode - $endNode 节）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NodeStepperPill(
                        label = "开始节",
                        value = startNode,
                        min = 1,
                        max = safeMax,
                        onChange = { next ->
                            startNode = next
                            if (endNode < next) endNode = next
                        },
                        modifier = Modifier.weight(1f)
                    )
                    NodeStepperPill(
                        label = "结束节",
                        value = endNode,
                        min = startNode,
                        max = safeMax,
                        onChange = { endNode = it },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("上课教室（选填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    label = { Text("授课教师（选填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = courseName.trim().isNotEmpty(),
                onClick = {
                    val matched = knownCourses.firstOrNull { it.name.trim().equals(courseName.trim(), ignoreCase = true) }
                    onConfirm(
                        CourseOverride(
                            date = selectedDate.toString(),
                            type = CourseOverrideType.EXTRA_ONCE,
                            courseName = courseName.trim(),
                            isCustomTime = false,
                            newStartNode = startNode,
                            newEndNode = endNode,
                            newLocation = location.trim(),
                            newTeacher = teacher.trim(),
                            colorHex = matched?.colorHex.orEmpty(),
                            note = note.trim().ifBlank { "临时补课" }
                        )
                    )
                }
            ) {
                Text("确认加课")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showDatePicker) {
        ChineseDatePickerDialog(
            initialDate = selectedDate,
            title = "选择临时补课日期",
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                selectedDate = picked
                showDatePicker = false
            }
        )
    }
}

@Composable
private fun NodeStepperPill(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = value > min) { onChange((value - 1).coerceAtLeast(min)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("-", fontWeight = FontWeight.Bold)
                }
                Text("第${value}节", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(enabled = value < max) { onChange((value + 1).coerceAtMost(max)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("+", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
