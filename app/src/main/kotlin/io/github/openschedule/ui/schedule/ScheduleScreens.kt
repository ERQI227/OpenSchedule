package io.github.openschedule.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.DisplaySettings
import java.time.LocalDate

/** 周课表主视图（支持周次切换、多课表切换、非本周显示、周末显隐、每周起始日与单课新增/编辑） */
@Composable
fun WeekScheduleScreen(
    bundle: ScheduleBundle?,
    allSchedules: List<ScheduleConfig>,
    selectedWeek: Int,
    displaySettings: DisplaySettings,
    onSelectWeek: (Int) -> Unit,
    onSwitchSchedule: (Long) -> Unit,
    onSaveCourse: (Course) -> Unit,
    onDeleteCourse: (Long) -> Unit
) {
    var editingCourse by remember { mutableStateOf<Course?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showScheduleMenu by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "添加课程")
            }
        }
    ) { innerPadding ->
        if (bundle == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("正在加载本地课表...")
            }
            return@Scaffold
        }

        // 根据「是否显示周末」与「每周起始日」动态计算星期列顺序
        val visibleDays = remember(displaySettings.showWeekend, bundle.schedule.weekStartDay) {
            if (!displaySettings.showWeekend) {
                listOf(1, 2, 3, 4, 5)
            } else if (bundle.schedule.weekStartDay == 7) {
                listOf(7, 1, 2, 3, 4, 5, 6)
            } else {
                listOf(1, 2, 3, 4, 5, 6, 7)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 顶部课表切换与周次导航栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    OutlinedButton(onClick = { showScheduleMenu = true }) {
                        Text(
                            text = bundle.schedule.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(
                        expanded = showScheduleMenu,
                        onDismissRequest = { showScheduleMenu = false }
                    ) {
                        allSchedules.forEach { cfg ->
                            DropdownMenuItem(
                                text = {
                                    Text(if (cfg.isCurrent) "✓ ${cfg.name}" else cfg.name)
                                },
                                onClick = {
                                    showScheduleMenu = false
                                    onSwitchSchedule(cfg.id)
                                }
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onSelectWeek(selectedWeek - 1) }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "上一周")
                    }
                    Text(
                        text = "第 $selectedWeek / ${bundle.schedule.totalWeeks} 周",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(onClick = { onSelectWeek(selectedWeek + 1) }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "下一周")
                    }
                }
            }

            // 星期表头（联动周末显隐与每周起始日）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(vertical = 6.dp)
            ) {
                Spacer(modifier = Modifier.width(38.dp))
                visibleDays.forEach { day ->
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = WeekUtils.dayOfWeekName(day),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // 周网格主体（按节次行滚动展示）
            val maxNodes = bundle.schedule.maxNodesPerDay.coerceIn(8, 16)
            val nodeHeight = 62.dp
            val activeEntries = remember(bundle, selectedWeek) {
                bundle.courses.flatMap { course ->
                    course.sessions
                        .filter { it.isActiveInWeek(selectedWeek) && !it.isCustomTime }
                        .map { session -> course to session }
                }
            }
            val nonCurrentWeekEntries = remember(bundle, selectedWeek, displaySettings.showNonCurrentWeekCourses) {
                if (!displaySettings.showNonCurrentWeekCourses) {
                    emptyList()
                } else {
                    bundle.courses.flatMap { course ->
                        course.sessions
                            .filter { !it.isActiveInWeek(selectedWeek) && !it.isCustomTime }
                            .map { session -> course to session }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    // 左侧节次与作息时间列
                    Column(modifier = Modifier.width(38.dp)) {
                        for (node in 1..maxNodes) {
                            val slot = bundle.timeSlots.firstOrNull { it.node == node }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(nodeHeight)
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(text = "$node", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                if (slot != null) {
                                    Text(
                                        text = slot.startTime,
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = slot.endTime,
                                        fontSize = 8.sp,
                                        lineHeight = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }
                    }

                    // 星期课程列
                    visibleDays.forEach { day ->
                        val dayActiveItems = activeEntries.filter { it.second.dayOfWeek == day }
                        val dayInactiveItems = nonCurrentWeekEntries.filter { it.second.dayOfWeek == day }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(nodeHeight * maxNodes)
                        ) {
                            // 背景分隔线
                            Column(modifier = Modifier.fillMaxSize()) {
                                for (node in 1..maxNodes) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(nodeHeight)
                                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                    )
                                }
                            }

                            // 先绘制非本周课程（底层浅灰半透明样式，避免遮挡本周课程）
                            dayInactiveItems.forEach { (course, session) ->
                                val startN = (session.startNode ?: 1).coerceIn(1, maxNodes)
                                val endN = (session.endNode ?: startN).coerceIn(startN, maxNodes)
                                val span = (endN - startN + 1).coerceAtLeast(1)

                                Box(
                                    modifier = Modifier
                                        .padding(top = nodeHeight * (startN - 1) + 2.dp, start = 1.dp, end = 1.dp)
                                        .fillMaxWidth()
                                        .height(nodeHeight * span - 4.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                        .border(
                                            0.5.dp,
                                            MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { editingCourse = course }
                                        .padding(4.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Text(
                                            text = "[非本周]",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 8.sp,
                                            lineHeight = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = course.name,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (session.location.isNotBlank()) {
                                            Text(
                                                text = "@${session.location}",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                                fontSize = 8.sp,
                                                lineHeight = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            // 再绘制本周课程卡片（置顶高亮）
                            dayActiveItems.forEach { (course, session) ->
                                val startN = (session.startNode ?: 1).coerceIn(1, maxNodes)
                                val endN = (session.endNode ?: startN).coerceIn(startN, maxNodes)
                                val span = (endN - startN + 1).coerceAtLeast(1)
                                val hasConflict = dayActiveItems.count { (_, other) ->
                                    val os = other.startNode ?: return@count false
                                    val oe = other.endNode ?: os
                                    os <= endN && oe >= startN
                                } > 1

                                val cardColor = parseColorSafe(course.colorHex)
                                Box(
                                    modifier = Modifier
                                        .padding(top = nodeHeight * (startN - 1) + 2.dp, start = 1.dp, end = 1.dp)
                                        .fillMaxWidth()
                                        .height(nodeHeight * span - 4.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(cardColor.copy(alpha = 0.92f))
                                        .clickable { editingCourse = course }
                                        .padding(4.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Text(
                                            text = course.name,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (session.location.isNotBlank()) {
                                            Text(
                                                text = "@${session.location}",
                                                color = Color.White.copy(alpha = 0.92f),
                                                fontSize = 9.sp,
                                                lineHeight = 11.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (hasConflict) {
                                            Text(
                                                text = "重课",
                                                color = Color(0xFFFFF59D),
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        CourseEditDialog(
            initial = null,
            totalWeeks = bundle?.schedule?.totalWeeks ?: 16,
            onDismiss = { showAddDialog = false },
            onSave = {
                onSaveCourse(it)
                showAddDialog = false
            },
            onDelete = null
        )
    }

    editingCourse?.let { target ->
        CourseEditDialog(
            initial = target,
            totalWeeks = bundle?.schedule?.totalWeeks ?: 16,
            onDismiss = { editingCourse = null },
            onSave = {
                onSaveCourse(it)
                editingCourse = null
            },
            onDelete = {
                onDeleteCourse(target.id)
                editingCourse = null
            }
        )
    }
}

/** 今日课表视图 */
@Composable
fun TodayScheduleScreen(
    bundle: ScheduleBundle?,
    selectedWeek: Int
) {
    val todayDayOfWeek = LocalDate.now().dayOfWeek.value // 1..7
    val todayItems = remember(bundle, selectedWeek, todayDayOfWeek) {
        bundle?.courses.orEmpty().flatMap { course ->
            course.sessions
                .filter { it.dayOfWeek == todayDayOfWeek && it.isActiveInWeek(selectedWeek) }
                .map { session -> course to session }
        }.sortedBy { (_, s) -> s.startNode ?: 99 }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "今日课表 · 第 $selectedWeek 周 ${WeekUtils.dayOfWeekName(todayDayOfWeek)}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (todayItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("今天没有安排课程，好好休息或自主学习吧", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(todayItems) { (course, session) ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = course.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val teacher = session.teacherOverride.ifBlank { course.teacher }
                            Text(
                                text = "${session.timeLabel()} · ${session.location.ifBlank { "未设地点" }}" +
                                    if (teacher.isNotBlank()) " · $teacher" else "",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = WeekUtils.formatWeeks(session.weeks),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 全局课程管理页 */
@Composable
fun CourseListScreen(
    bundle: ScheduleBundle?,
    onSaveCourse: (Course) -> Unit,
    onDeleteCourse: (Long) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var editingCourse by remember { mutableStateOf<Course?>(null) }

    val courses = remember(bundle, query) {
        bundle?.courses.orEmpty().filter {
            query.isBlank() || it.name.contains(query, ignoreCase = true) || it.teacher.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("搜索课程名或教师") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "共 ${courses.size} 门课程",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(courses, key = { it.id }) { course ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingCourse = course }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(course.name, fontWeight = FontWeight.Bold)
                            val summary = course.sessions.joinToString(" | ") { s ->
                                "${WeekUtils.dayOfWeekName(s.dayOfWeek)} ${s.timeLabel()} ${WeekUtils.formatWeeks(s.weeks)}"
                            }
                            Text(
                                text = summary.ifBlank { "无排课时间" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteCourse(course.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除课程")
                        }
                    }
                }
            }
        }
    }

    editingCourse?.let { target ->
        CourseEditDialog(
            initial = target,
            totalWeeks = bundle?.schedule?.totalWeeks ?: 16,
            onDismiss = { editingCourse = null },
            onSave = {
                onSaveCourse(it)
                editingCourse = null
            },
            onDelete = {
                onDeleteCourse(target.id)
                editingCourse = null
            }
        )
    }
}

@Composable
private fun CourseEditDialog(
    initial: Course?,
    totalWeeks: Int,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    onDelete: (() -> Unit)?
) {
    val firstSession = initial?.sessions?.firstOrNull()
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var teacher by remember { mutableStateOf(initial?.teacher.orEmpty()) }
    var location by remember { mutableStateOf(firstSession?.location.orEmpty()) }
    var dayText by remember { mutableStateOf((firstSession?.dayOfWeek ?: 1).toString()) }
    var startNodeText by remember { mutableStateOf((firstSession?.startNode ?: 1).toString()) }
    var endNodeText by remember { mutableStateOf((firstSession?.endNode ?: 2).toString()) }
    var startWeekText by remember { mutableStateOf((firstSession?.weeks?.minOrNull() ?: 1).toString()) }
    var endWeekText by remember { mutableStateOf((firstSession?.weeks?.maxOrNull() ?: totalWeeks).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加课程" else "编辑课程") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("课程名称*") }, singleLine = true)
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("授课教师") }, singleLine = true)
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("上课地点") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dayText,
                        onValueChange = { dayText = it },
                        label = { Text("星期(1-7)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = startNodeText,
                        onValueChange = { startNodeText = it },
                        label = { Text("开始节") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = endNodeText,
                        onValueChange = { endNodeText = it },
                        label = { Text("结束节") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startWeekText,
                        onValueChange = { startWeekText = it },
                        label = { Text("起始周") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = endWeekText,
                        onValueChange = { endWeekText = it },
                        label = { Text("结束周") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val day = (dayText.toIntOrNull() ?: 1).coerceIn(1, 7)
                    val sNode = (startNodeText.toIntOrNull() ?: 1).coerceIn(1, 24)
                    val eNode = (endNodeText.toIntOrNull() ?: sNode).coerceIn(sNode, 24)
                    val sWeek = (startWeekText.toIntOrNull() ?: 1).coerceIn(1, 30)
                    val eWeek = (endWeekText.toIntOrNull() ?: totalWeeks).coerceIn(sWeek, 30)
                    val updatedSession = CourseSession(
                        dayOfWeek = day,
                        startNode = sNode,
                        endNode = eNode,
                        weeks = (sWeek..eWeek).toList(),
                        location = location.trim()
                    )
                    val restSessions = initial?.sessions?.drop(1).orEmpty()
                    onSave(
                        Course(
                            id = initial?.id ?: 0L,
                            courseId = initial?.courseId.orEmpty(),
                            name = name.trim(),
                            teacher = teacher.trim(),
                            colorHex = initial?.colorHex ?: CoursePalette.pickForName(name.trim()),
                            sessions = listOf(updatedSession) + restSessions
                        )
                    )
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

private fun parseColorSafe(hex: String): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(Color(0xFF3B82F6))
}
