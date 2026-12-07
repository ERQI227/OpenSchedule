package io.github.openschedule.ui.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.ResolvedCourseSession
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.core.model.WeekUtils
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal enum class DashboardSessionStatus {
    IN_PROGRESS,
    NEXT,
    UPCOMING,
    FINISHED
}

/**
 * 升级版「今日仪表盘」：
 * - 顶部一键切换「今天 / 明天」
 * - 实时「上课中 / 下节课 / 已结束」倒计时焦点卡
 * - 时间轴 + 一课一色色条卡片（点击任意课程直达编辑弹窗）
 * - 底部联动展示今日 / 24h 内即将截止待办
 */
@Composable
fun TodayScheduleScreen(
    bundle: ScheduleBundle?,
    selectedWeek: Int,
    campusItems: List<CampusItem> = emptyList(),
    onSaveCourse: (Course) -> Unit = {},
    onDeleteCourse: (Long) -> Unit = {},
    onSaveCourseOverride: (CourseOverride) -> Unit = {},
    onDeleteCourseOverride: (Long) -> Unit = {},
    onToggleTodoComplete: (Long, Boolean) -> Unit = { _, _ -> },
    onOpenTodoTab: () -> Unit = {}
) {
    var dayOffset by remember { mutableIntStateOf(0) } // 0 = 今天, 1 = 明天
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var editingCourse by remember { mutableStateOf<Course?>(null) }
    var quickActionTarget by remember { mutableStateOf<CourseQuickActionTarget?>(null) }
    var modifyOnceTarget by remember { mutableStateOf<CourseQuickActionTarget?>(null) }

    // 每 30 秒刷新一次实时倒计时与上课状态
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    val zone = remember { ZoneId.systemDefault() }
    val nowDateTime = remember(nowMillis) { Instant.ofEpochMilli(nowMillis).atZone(zone) }
    val today = nowDateTime.toLocalDate()
    val nowTime = nowDateTime.toLocalTime()
    val targetDate = remember(today, dayOffset) { today.plusDays(dayOffset.toLong()) }
    val isViewingToday = dayOffset == 0
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val resolvedDay = remember(bundle, targetDate) {
        bundle?.let { ScheduleDateResolver.resolveDay(it, targetDate) }
    }
    val daySessions = remember(bundle, targetDate) {
        bundle?.let { ScheduleDateResolver.activeSessionsForDate(it, targetDate) }.orEmpty()
    }
    val tomorrowFirst = remember(bundle, today) {
        bundle?.let { ScheduleDateResolver.activeSessionsForDate(it, today.plusDays(1)).firstOrNull() }
    }

    // 与周课表、小组件严格一致的一课一色解析
    val resolvedColorByCourseId = remember(bundle) {
        val used = mutableSetOf<String>()
        bundle?.courses.orEmpty().associate { c ->
            val normalized = c.colorHex.uppercase()
            val finalHex = if (
                CoursePalette.isValidHexColor(normalized) &&
                !CoursePalette.isLegacyColor(normalized) &&
                used.add(normalized)
            ) {
                normalized
            } else {
                CoursePalette.pickDistinct(used)
            }
            c.id to finalHex
        }
    }

    // 计算每节课的实时状态
    val sessionStatuses = remember(daySessions, isViewingToday, nowTime) {
        if (!isViewingToday) {
            daySessions.map { DashboardSessionStatus.UPCOMING }
        } else {
            var foundNext = false
            daySessions.map { item ->
                when {
                    !nowTime.isBefore(item.startTime) && !nowTime.isAfter(item.endTime) ->
                        DashboardSessionStatus.IN_PROGRESS
                    nowTime.isAfter(item.endTime) ->
                        DashboardSessionStatus.FINISHED
                    !foundNext -> {
                        foundNext = true
                        DashboardSessionStatus.NEXT
                    }
                    else -> DashboardSessionStatus.UPCOMING
                }
            }
        }
    }

    // 底部联动：筛选今日 / 24h 内即将截止（含已逾期未完成）待办
    val urgentTodos = remember(campusItems, nowMillis, today, dayOffset) {
        val windowEndMillis = if (dayOffset == 0) {
            maxOf(
                nowMillis + 24L * 3600L * 1000L,
                today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
            )
        } else {
            today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        }
        campusItems
            .filter { item ->
                !item.isCompleted &&
                    item.category != CampusItemCategory.NOTICE &&
                    item.dueAtMillis != null &&
                    item.dueAtMillis!! <= windowEndMillis
            }
            .sortedBy { it.dueAtMillis ?: Long.MAX_VALUE }
    }

    val currentWeek = resolvedDay?.effectiveWeek ?: selectedWeek

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 顶部标题栏 + 「今天 / 明天」一键切换胶囊
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isViewingToday) "今日仪表盘" else "明日预览",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${targetDate.monthValue}月${targetDate.dayOfMonth}日 · 第 $currentWeek 周 · ${WeekUtils.dayOfWeekName(targetDate.dayOfWeek.value)} · 共 ${daySessions.size} 节",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 今天 / 明天 胶囊切换
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf(0 to "今天", 1 to "明天").forEach { (offset, label) ->
                            val selected = dayOffset == offset
                            Surface(
                                onClick = { dayOffset = offset },
                                shape = RoundedCornerShape(9.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 放假停课 / 调休补课提示横幅
        resolvedDay?.detailLabel?.let { detail ->
            item(key = "adjustment_banner") {
                val isHoliday = resolvedDay.isHoliday
                val bannerBg = if (isHoliday) {
                    if (isDark) Color(0xFF450A0A) else Color(0xFFFEE2E2)
                } else {
                    if (isDark) Color(0xFF172554) else Color(0xFFDBEAFE)
                }
                val bannerFg = if (isHoliday) {
                    if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                } else {
                    if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bannerBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = bannerFg,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // 3. 实时「上课中 / 下节课 / 已结束」焦点倒计时卡片
        item(key = "hero_status") {
            val activeIdx = sessionStatuses.indexOfFirst {
                it == DashboardSessionStatus.IN_PROGRESS || it == DashboardSessionStatus.NEXT
            }
            val focusItem = if (isViewingToday) {
                if (activeIdx >= 0) daySessions[activeIdx] else null
            } else {
                daySessions.firstOrNull()
            }
            val focusStatus = if (isViewingToday && activeIdx >= 0) sessionStatuses[activeIdx] else null
            val focusColorHex = focusItem?.let { resolvedColorByCourseId[it.course.id] ?: it.course.colorHex }

            HeroStatusCard(
                isViewingToday = isViewingToday,
                isHoliday = resolvedDay?.isHoliday == true,
                totalCount = daySessions.size,
                finishedCount = sessionStatuses.count { it == DashboardSessionStatus.FINISHED },
                focusItem = focusItem,
                focusStatus = focusStatus,
                focusColorHex = focusColorHex,
                tomorrowFirst = tomorrowFirst,
                nowTime = nowTime,
                isDark = isDark,
                onClickCourse = { item ->
                    val hex = resolvedColorByCourseId[item.course.id] ?: item.course.colorHex
                    quickActionTarget = CourseQuickActionTarget(
                        date = targetDate,
                        course = item.course,
                        session = item.session,
                        resolvedColorHex = hex,
                        overrideBadge = item.overrideBadge,
                        overrideId = item.overrideId
                    )
                }
            )
        }

        // 4. 课程时间轴标题
        item(key = "timeline_title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isViewingToday) "今日时间轴" else "明日课程安排",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (daySessions.isNotEmpty()) {
                    Text(
                        text = "点击可临调或编辑",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 5. 时间轴课程卡片列表
        if (daySessions.isEmpty()) {
            item(key = "empty_classes") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = when {
                                resolvedDay?.isHoliday == true -> "当日放假停课，好好休息吧"
                                isViewingToday -> "今天没有安排课程"
                                else -> "明天没有安排课程"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "可利用空余时间处理下方待办或自主学习",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                items = daySessions,
                key = { idx, s -> "${s.course.id}_${s.session.id}_$idx" }
            ) { index, item ->
                val status = sessionStatuses.getOrElse(index) { DashboardSessionStatus.UPCOMING }
                val resolvedHex = resolvedColorByCourseId[item.course.id] ?: item.course.colorHex
                TimelineCourseRow(
                    item = item,
                    status = status,
                    accentColor = parseColorSafe(resolvedHex),
                    nowTime = nowTime,
                    isViewingToday = isViewingToday,
                    isFirst = index == 0,
                    isLast = index == daySessions.lastIndex,
                    isDark = isDark,
                    onClick = {
                        quickActionTarget = CourseQuickActionTarget(
                            date = targetDate,
                            course = item.course,
                            session = item.session,
                            resolvedColorHex = resolvedHex,
                            overrideBadge = item.overrideBadge,
                            overrideId = item.overrideId
                        )
                    }
                )
            }
        }

        // 6. 底部联动：今日 / 24h 内即将截止待办
        item(key = "todo_section_header") {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (urgentTodos.isNotEmpty()) {
                            "今日 / 24h 内即将截止待办 (${urgentTodos.size})"
                        } else {
                            "今日 / 24h 内即将截止待办"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(onClick = onOpenTodoTab) {
                    Text("全部待办", style = MaterialTheme.typography.labelMedium)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (urgentTodos.isEmpty()) {
            item(key = "todo_empty") {
                Surface(
                    onClick = onOpenTodoTab,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "24 小时内暂无即将截止的待办作业，点击去记录或粘贴通知",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                items = urgentTodos.take(6),
                key = { _, todo -> "dash_todo_${todo.id}" }
            ) { _, todo ->
                DashboardTodoCard(
                    item = todo,
                    nowMillis = nowMillis,
                    isDark = isDark,
                    onToggleComplete = { onToggleTodoComplete(todo.id, !todo.isCompleted) },
                    onClick = onOpenTodoTab
                )
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(10.dp))
        }
    }

    quickActionTarget?.let { target ->
        CourseQuickActionDialog(
            target = target,
            onDismiss = { quickActionTarget = null },
            onEditFullCourse = {
                quickActionTarget = null
                editingCourse = target.course.copy(colorHex = target.resolvedColorHex)
            },
            onModifyOnce = {
                quickActionTarget = null
                modifyOnceTarget = target
            },
            onCancelOnce = {
                quickActionTarget = null
                onSaveCourseOverride(
                    CourseOverride(
                        date = target.date.toString(),
                        type = CourseOverrideType.CANCEL_ONCE,
                        courseName = target.course.name.trim(),
                        targetStartNode = target.session.startNode,
                        targetEndNode = target.session.endNode,
                        note = "单次停课"
                    )
                )
            },
            onRevertOverride = { ovId ->
                quickActionTarget = null
                onDeleteCourseOverride(ovId)
            }
        )
    }

    modifyOnceTarget?.let { target ->
        SingleSessionOverrideDialog(
            target = target,
            maxNodes = bundle?.schedule?.maxNodesPerDay ?: 12,
            onDismiss = { modifyOnceTarget = null },
            onConfirm = { ov ->
                modifyOnceTarget = null
                onSaveCourseOverride(ov)
            }
        )
    }

    // 点击课程编辑整门课弹窗
    editingCourse?.let { target ->
        CourseEditFullScreenDialog(
            initial = target,
            defaultColorHex = target.colorHex,
            totalWeeks = bundle?.schedule?.totalWeeks ?: 20,
            maxNodes = bundle?.schedule?.maxNodesPerDay ?: 12,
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

