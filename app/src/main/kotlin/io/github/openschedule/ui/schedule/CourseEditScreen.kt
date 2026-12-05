package io.github.openschedule.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.SessionSource
import io.github.openschedule.core.model.WeekUtils

private data class EditableSessionState(
    val key: Long,
    val id: Long = 0L,
    val teacher: String = "",
    val location: String = "",
    val isCustomTime: Boolean = false,
    val dayOfWeek: Int = 1,
    val startNode: Int = 1,
    val endNode: Int = 2,
    val customStartTime: String = "08:00",
    val customEndTime: String = "09:40",
    val weeks: List<Int> = (1..16).toList(),
    val source: SessionSource = SessionSource.MANUAL
)

/**
 * 拾光同款全屏「编辑课程 / 添加课程」页面：
 * - 顶栏：返回 + 标题 + 删除整门课 + 保存勾选
 * - 课程基础卡片：课程名称 + 16 色马卡龙选色圆点（一课一色）
 * - 每个排课时间段独立一张带左侧竖向主题色条的精致卡片：
 *   教师内联编辑 / 自定义时间开关 / 删除时段 / 地点输入框 / 备注输入框（0/300） /
 *   底部并排「淡蓝节次卡」+「淡紫上课周次多选卡」
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CourseEditFullScreenDialog(
    initial: Course?,
    defaultColorHex: String = CoursePalette.colors.first(),
    totalWeeks: Int,
    maxNodes: Int = 12,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    onDelete: (() -> Unit)?
) {
    val safeTotalWeeks = totalWeeks.coerceIn(1, 30)
    val safeMaxNodes = maxNodes.coerceIn(1, 24)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var courseName by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var courseNote by remember(initial) { mutableStateOf(initial?.note.orEmpty().take(300)) }
    var selectedColorHex by remember(initial, defaultColorHex) {
        mutableStateOf(
            initial?.colorHex?.takeIf { CoursePalette.isValidHexColor(it) && !CoursePalette.isLegacyColor(it) }
                ?: defaultColorHex
        )
    }

    var nextKey by remember { mutableIntStateOf(1000) }
    val sessions = remember(initial) {
        val list = if (initial != null && initial.sessions.isNotEmpty()) {
            initial.sessions.mapIndexed { idx, s ->
                EditableSessionState(
                    key = (idx + 1).toLong(),
                    id = s.id,
                    teacher = s.teacherOverride.ifBlank { initial.teacher },
                    location = s.location,
                    isCustomTime = s.isCustomTime,
                    dayOfWeek = s.dayOfWeek.coerceIn(1, 7),
                    startNode = (s.startNode ?: 1).coerceIn(1, safeMaxNodes),
                    endNode = (s.endNode ?: (s.startNode ?: 1)).coerceIn(1, safeMaxNodes),
                    customStartTime = s.customStartTime?.ifBlank { "08:00" } ?: "08:00",
                    customEndTime = s.customEndTime?.ifBlank { "09:40" } ?: "09:40",
                    weeks = s.weeks.distinct().sorted().ifEmpty { (1..safeTotalWeeks).toList() },
                    source = s.source
                )
            }
        } else {
            listOf(
                EditableSessionState(
                    key = 1L,
                    dayOfWeek = 1,
                    startNode = 1,
                    endNode = 2.coerceAtMost(safeMaxNodes),
                    weeks = (1..safeTotalWeeks).toList()
                )
            )
        }
        mutableStateListOf<EditableSessionState>().apply { addAll(list) }
    }

    var showDeleteCourseConfirm by remember { mutableStateOf(false) }
    var editingTimeIndex by remember { mutableStateOf<Int?>(null) }
    var editingWeeksIndex by remember { mutableStateOf<Int?>(null) }

    val accentColor = remember(selectedColorHex, isDark) {
        val raw = parseColorSafe(selectedColorHex)
        if (isDark) darkenForDarkMode(raw) else raw
    }

    fun buildAndSave() {
        val cleanName = courseName.trim()
        if (cleanName.isEmpty() || sessions.isEmpty()) return

        val nonBlankTeachers = sessions.map { it.teacher.trim() }.filter { it.isNotEmpty() }.distinct()
        val commonTeacher = if (nonBlankTeachers.size == 1) nonBlankTeachers.first() else ""

        val resultSessions = sessions.map { st ->
            val safeStart = st.startNode.coerceIn(1, safeMaxNodes)
            val safeEnd = st.endNode.coerceIn(safeStart, safeMaxNodes)
            val cleanWeeks = st.weeks.filter { it in 1..safeTotalWeeks }.distinct().sorted()
                .ifEmpty { listOf(1) }
            val sessionTeacher = st.teacher.trim()
            CourseSession(
                id = st.id,
                dayOfWeek = st.dayOfWeek.coerceIn(1, 7),
                isCustomTime = st.isCustomTime,
                startNode = if (st.isCustomTime) null else safeStart,
                endNode = if (st.isCustomTime) null else safeEnd,
                customStartTime = if (st.isCustomTime) st.customStartTime.trim().ifBlank { "08:00" } else null,
                customEndTime = if (st.isCustomTime) st.customEndTime.trim().ifBlank { "09:40" } else null,
                weeks = cleanWeeks,
                location = st.location.trim(),
                teacherOverride = if (commonTeacher.isEmpty()) sessionTeacher else "",
                source = st.source
            )
        }

        onSave(
            Course(
                id = initial?.id ?: 0L,
                courseId = initial?.courseId.orEmpty(),
                name = cleanName,
                teacher = commonTeacher,
                colorHex = selectedColorHex,
                credit = initial?.credit,
                note = courseNote.trim().take(300),
                sessions = resultSessions
            )
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (initial == null) "添加课程" else "编辑课程",
                            fontWeight = FontWeight.Medium
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        if (onDelete != null) {
                            IconButton(onClick = { showDeleteCourseConfirm = true }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除课程",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            enabled = courseName.isNotBlank() && sessions.isNotEmpty(),
                            onClick = { buildAndSave() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "保存课程",
                                tint = if (courseName.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                }
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. 顶部课程基础信息卡片（课程名称 + 一课一色选色）
                item(key = "course_header_card") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = courseName,
                                onValueChange = { courseName = it },
                                label = { Text("课程名称*") },
                                placeholder = { Text("例如：网页设计与制作") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "课程颜色",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    CoursePalette.colors.forEach { hex ->
                                        val isSelected = selectedColorHex.equals(hex, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(parseColorSafe(hex))
                                                .border(
                                                    width = if (isSelected) 2.dp else 0.5.dp,
                                                    color = if (isSelected) Color(0xFF1F2937) else Color(0x28000000),
                                                    shape = CircleShape
                                                )
                                                .clickable { selectedColorHex = hex },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "已选颜色",
                                                    tint = Color(0xFF1F2937),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. 每个排课时间段一张拾光同款圆角卡片（带左侧竖向主题色条 + 双色时间/周次卡）
                itemsIndexed(sessions, key = { _, s -> s.key }) { index, sessionState ->
                    SessionEditorCard(
                        session = sessionState,
                        note = courseNote,
                        accentColor = accentColor,
                        isDark = isDark,
                        canDelete = sessions.size > 1,
                        onTeacherChange = { newTeacher ->
                            sessions[index] = sessions[index].copy(teacher = newTeacher)
                        },
                        onLocationChange = { newLoc ->
                            sessions[index] = sessions[index].copy(location = newLoc)
                        },
                        onNoteChange = { newNote ->
                            courseNote = newNote.take(300)
                        },
                        onToggleCustomTime = { enabled ->
                            sessions[index] = sessions[index].copy(isCustomTime = enabled)
                        },
                        onDeleteSession = {
                            if (sessions.size > 1) {
                                sessions.removeAt(index)
                            }
                        },
                        onClickTimeBox = { editingTimeIndex = index },
                        onClickWeeksBox = { editingWeeksIndex = index }
                    )
                }

                // 3. 底部添加更多上课时间段按钮
                item(key = "add_session_btn") {
                    OutlinedButton(
                        onClick = {
                            val last = sessions.lastOrNull()
                            nextKey += 1
                            sessions += EditableSessionState(
                                key = nextKey.toLong(),
                                teacher = last?.teacher.orEmpty(),
                                location = last?.location.orEmpty(),
                                dayOfWeek = ((last?.dayOfWeek ?: 0) % 5) + 1,
                                startNode = last?.startNode ?: 1,
                                endNode = last?.endNode ?: 2.coerceAtMost(safeMaxNodes),
                                weeks = last?.weeks ?: (1..safeTotalWeeks).toList()
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("添加上课时间段")
                    }
                }
            }
        }
    }

    // 删除整门课程二次确认
    if (showDeleteCourseConfirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteCourseConfirm = false },
            title = { Text("确认删除课程？") },
            text = { Text("删除「${courseName.ifBlank { "该课程" }}」及其全部 ${sessions.size} 个上课时间段后将无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteCourseConfirm = false
                    onDelete()
                }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCourseConfirm = false }) { Text("取消") }
            }
        )
    }

    // 星期与节次 / 自定义时间编辑弹窗
    editingTimeIndex?.let { idx ->
        val target = sessions.getOrNull(idx)
        if (target != null) {
            SessionTimePickerDialog(
                session = target,
                maxNodes = safeMaxNodes,
                onDismiss = { editingTimeIndex = null },
                onConfirm = { day, startN, endN, cStart, cEnd ->
                    sessions[idx] = sessions[idx].copy(
                        dayOfWeek = day,
                        startNode = startN,
                        endNode = endN,
                        customStartTime = cStart,
                        customEndTime = cEnd
                    )
                    editingTimeIndex = null
                }
            )
        }
    }

    // 上课周次可视化多选网格弹窗
    editingWeeksIndex?.let { idx ->
        val target = sessions.getOrNull(idx)
        if (target != null) {
            WeeksMultiSelectDialog(
                initialWeeks = target.weeks,
                totalWeeks = safeTotalWeeks,
                onDismiss = { editingWeeksIndex = null },
                onConfirm = { picked ->
                    sessions[idx] = sessions[idx].copy(weeks = picked)
                    editingWeeksIndex = null
                }
            )
        }
    }
}

/** 单个排课时间段编辑卡片（1:1 复刻拾光课程表设计语言） */
@Composable
private fun SessionEditorCard(
    session: EditableSessionState,
    note: String,
    accentColor: Color,
    isDark: Boolean,
    canDelete: Boolean,
    onTeacherChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onToggleCustomTime: (Boolean) -> Unit,
    onDeleteSession: () -> Unit,
    onClickTimeBox: () -> Unit,
    onClickWeeksBox: () -> Unit
) {
    val cardBg = if (isDark) MaterialTheme.colorScheme.surfaceContainer else Color(0xFFF1F4F8)
    val timeBoxBg = if (isDark) Color(0xFF1E3446) else Color(0xFFDCEEF8)
    val timeBoxTitleColor = if (isDark) Color(0xFF93C5FD) else Color(0xFF3E637A)
    val weeksBoxBg = if (isDark) Color(0xFF2B2A4A) else Color(0xFFE0E2FA)
    val weeksBoxTitleColor = if (isDark) Color(0xFFA5B4FC) else Color(0xFF4F55A0)
    val primaryText = MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = cardBg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            // 左侧圆润竖向课程色条
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .fillMaxHeight()
                    .background(accentColor)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 头部行：教师内联编辑 + 自定义时间开关 + 红色删除时段按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = "授课教师",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (session.teacher.isEmpty()) {
                            Text(
                                text = "输入教师姓名",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }
                        BasicTextField(
                            value = session.teacher,
                            onValueChange = onTeacherChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = primaryText
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text(
                        text = "自定义时间",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Switch(
                        checked = session.isCustomTime,
                        onCheckedChange = onToggleCustomTime,
                        modifier = Modifier.scale(0.8f)
                    )
                    IconButton(
                        enabled = canDelete,
                        onClick = onDeleteSession,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "删除时间段",
                            tint = if (canDelete) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // 上课地点描边输入框
                OutlinedTextField(
                    value = session.location,
                    onValueChange = onLocationChange,
                    placeholder = { Text("输入上课地点") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // 课程备注输入框 + 右下角 0 / 300 计数
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = onNoteChange,
                        placeholder = { Text("备注") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                modifier = Modifier.size(19.dp)
                            )
                        },
                        maxLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "${note.length} / 300",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 3.dp, end = 4.dp)
                    )
                }

                // 底部并排双色信息卡片（左：星期与节次/自定义时间；右：上课周次）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 左侧淡蓝卡片
                    Surface(
                        onClick = onClickTimeBox,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(14.dp),
                        color = timeBoxBg
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = WeekUtils.dayOfWeekName(session.dayOfWeek),
                                style = MaterialTheme.typography.labelMedium,
                                color = timeBoxTitleColor
                            )
                            val timeMainText = if (session.isCustomTime) {
                                "${session.customStartTime}-${session.customEndTime}"
                            } else if (session.startNode == session.endNode) {
                                "${session.startNode}节"
                            } else {
                                "${session.startNode}-${session.endNode}节"
                            }
                            Text(
                                text = timeMainText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryText
                            )
                        }
                    }

                    // 右侧淡紫卡片
                    Surface(
                        onClick = onClickWeeksBox,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(14.dp),
                        color = weeksBoxBg
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "上课周次",
                                style = MaterialTheme.typography.labelMedium,
                                color = weeksBoxTitleColor
                            )
                            val weeksSummary = if (session.weeks.isEmpty()) {
                                "点击选择周次"
                            } else {
                                "已选: ${session.weeks.sorted().joinToString(", ")}"
                            }
                            Text(
                                text = weeksSummary,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = primaryText,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 星期与节次（或自定义起止时间）选择弹窗 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionTimePickerDialog(
    session: EditableSessionState,
    maxNodes: Int,
    onDismiss: () -> Unit,
    onConfirm: (day: Int, startNode: Int, endNode: Int, customStart: String, customEnd: String) -> Unit
) {
    var pickedDay by remember { mutableIntStateOf(session.dayOfWeek) }
    var startNodeText by remember { mutableStateOf(session.startNode.toString()) }
    var endNodeText by remember { mutableStateOf(session.endNode.toString()) }
    var customStart by remember { mutableStateOf(session.customStartTime) }
    var customEnd by remember { mutableStateOf(session.customEndTime) }

    val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (session.isCustomTime) "设置自定义上课时间" else "设置星期与节次") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("选择星期", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dayLabels.forEachIndexed { idx, label ->
                        val dayVal = idx + 1
                        FilterChip(
                            selected = pickedDay == dayVal,
                            onClick = { pickedDay = dayVal },
                            label = { Text(label) }
                        )
                    }
                }

                if (session.isCustomTime) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = customStart,
                            onValueChange = { customStart = it },
                            label = { Text("开始时间") },
                            placeholder = { Text("08:00") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customEnd,
                            onValueChange = { customEnd = it },
                            label = { Text("结束时间") },
                            placeholder = { Text("09:40") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = startNodeText,
                            onValueChange = { input ->
                                if (input.all { it.isDigit() } && input.length <= 2) startNodeText = input
                            },
                            label = { Text("开始节") },
                            suffix = { Text("节") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endNodeText,
                            onValueChange = { input ->
                                if (input.all { it.isDigit() } && input.length <= 2) endNodeText = input
                            },
                            label = { Text("结束节") },
                            suffix = { Text("节") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val s = (startNodeText.toIntOrNull() ?: session.startNode).coerceIn(1, maxNodes)
                val e = (endNodeText.toIntOrNull() ?: s).coerceIn(s, maxNodes)
                onConfirm(pickedDay, s, e, customStart.trim().ifBlank { "08:00" }, customEnd.trim().ifBlank { "09:40" })
            }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 可视化上课周次多选网格弹窗（支持全选 / 单周 / 双周 / 清空 / 任意单点） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeeksMultiSelectDialog(
    initialWeeks: List<Int>,
    totalWeeks: Int,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit
) {
    val selected = remember(initialWeeks) {
        mutableStateListOf<Int>().apply { addAll(initialWeeks.distinct().sorted()) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择上课周次（共 $totalWeeks 周）") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 快捷选择行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = {
                            selected.clear()
                            selected.addAll(1..totalWeeks)
                        },
                        label = { Text("全选", fontSize = 12.sp) }
                    )
                    AssistChip(
                        onClick = {
                            selected.clear()
                            selected.addAll((1..totalWeeks).filter { it % 2 == 1 })
                        },
                        label = { Text("单周", fontSize = 12.sp) }
                    )
                    AssistChip(
                        onClick = {
                            selected.clear()
                            selected.addAll((1..totalWeeks).filter { it % 2 == 0 })
                        },
                        label = { Text("双周", fontSize = 12.sp) }
                    )
                    AssistChip(
                        onClick = { selected.clear() },
                        label = { Text("清空", fontSize = 12.sp) }
                    )
                }

                // 5 列数字圆角网格
                val allWeeks = (1..totalWeeks).toList()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allWeeks.chunked(5).forEach { rowWeeks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowWeeks.forEach { w ->
                                val isPicked = w in selected
                                Surface(
                                    onClick = {
                                        if (isPicked) selected.remove(w) else selected.add(w)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isPicked) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = w.toString(),
                                            textAlign = TextAlign.Center,
                                            fontSize = 14.sp,
                                            fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isPicked) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                            repeat(5 - rowWeeks.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = { onConfirm(selected.distinct().sorted()) }
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
