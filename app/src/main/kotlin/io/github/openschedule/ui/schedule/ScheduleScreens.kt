package io.github.openschedule.ui.schedule

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.DisplaySettings
import java.time.LocalDate

/** 周课表主视图（支持周次切换、多课表切换、非本周显示、重叠课程抽屉、周末显隐、每周起始日与单课新增/编辑） */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun WeekScheduleScreen(
    bundle: ScheduleBundle?,
    allSchedules: List<ScheduleConfig>,
    selectedWeek: Int,
    displaySettings: DisplaySettings,
    onSelectWeek: (Int) -> Unit,
    onSwitchSchedule: (Long) -> Unit,
    onSaveCourse: (Course) -> Unit,
    onDeleteCourse: (Long) -> Unit,
    onExportLongImage: ((ScheduleBundle, Int, Boolean) -> Unit)? = null
) {
    var editingCourse by remember { mutableStateOf<Course?>(null) }
    var overlappingSheetItems by remember { mutableStateOf<List<OverlappingCourseItem>?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showScheduleMenu by remember { mutableStateOf(false) }
    var showWeekPickerDialog by remember { mutableStateOf(false) }

    if (bundle == null) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text("正在加载本地课表...")
        }
        return
    }

    val totalWeeks = bundle.schedule.totalWeeks.coerceIn(1, 30)
    val pagerState = rememberPagerState(
        initialPage = (selectedWeek - 1).coerceIn(0, totalWeeks - 1),
        pageCount = { totalWeeks }
    )
    // 手滑翻页实时同步选中的周次
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val targetWeek = page + 1
                if (targetWeek != selectedWeek) {
                    onSelectWeek(targetWeek)
                }
            }
    }
    // 顶部周次弹窗切换或切课表时平滑滚动到对应页
    LaunchedEffect(selectedWeek, totalWeeks) {
        val targetPage = (selectedWeek - 1).coerceIn(0, totalWeeks - 1)
        if (pagerState.currentPage != targetPage) {
            pagerState.animateScrollToPage(targetPage)
        }
    }

    val displayWeek = pagerState.currentPage + 1
    val gridScrollState = rememberScrollState()
    val showTopHeader by remember { derivedStateOf { gridScrollState.value < 24 } }
    val actualCurrentWeek = remember(bundle.schedule) {
        WeekUtils.currentWeekIndex(bundle.schedule.startDate, totalWeeks = totalWeeks)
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

    Column(modifier = Modifier.fillMaxSize()) {
        // 极简可折叠顶栏：向下滚动课表时平滑收起，最大化课表显示面积
        AnimatedVisibility(
            visible = showTopHeader,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                // 左侧：多课表快速切换轻量图标
                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                    IconButton(onClick = { showScheduleMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "切换课表",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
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

                // 中间：极简居中「第 N 周 ▼」（点击直选周次）
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showWeekPickerDialog = true }
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "第 $displayWeek 周",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "选择周次",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (displayWeek != actualCurrentWeek) {
                        Text(
                            text = "非本周（当前第${actualCurrentWeek}周）",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // 右侧：导出高清课表长图 + 轻量添加课程按钮
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onExportLongImage != null) {
                        val darkForExport = MaterialTheme.colorScheme.background.luminance() < 0.5f
                        IconButton(
                            onClick = { onExportLongImage(bundle, displayWeek, darkForExport) }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = "导出课表长图",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "添加课程",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

            // 自动保证当前课表一课一色柔和马卡龙配色（兼容老版饱和色自动升级显示）
            val resolvedColorByCourseId = remember(bundle.courses) {
                val used = mutableSetOf<String>()
                bundle.courses.associate { c ->
                    val normalized = c.colorHex.uppercase()
                    val assigned = if (
                        CoursePalette.isValidHexColor(normalized) &&
                        !CoursePalette.isLegacyColor(normalized) &&
                        used.add(normalized)
                    ) {
                        normalized
                    } else {
                        CoursePalette.pickDistinct(used)
                    }
                    c.id to assigned
                }
            }

            val baseStartDate = remember(bundle.schedule.startDate) {
                runCatching { LocalDate.parse(bundle.schedule.startDate) }.getOrElse { LocalDate.now() }
            }
            val maxNodes = bundle.schedule.maxNodesPerDay.coerceIn(8, 16)
            val nodeHeight = 72.dp
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val shortWeekNames = listOf("一", "二", "三", "四", "五", "六", "日")

            // 左右手滑翻页周课表（HorizontalPager）
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { pageIndex ->
                val pageWeek = pageIndex + 1
                val weekStartDate = remember(baseStartDate, pageWeek) {
                    baseStartDate.plusWeeks((pageWeek - 1).toLong())
                }
                val activeEntries = remember(bundle, pageWeek) {
                    bundle.courses.flatMap { course ->
                        course.sessions
                            .filter { it.isActiveInWeek(pageWeek) && !it.isCustomTime }
                            .map { session -> course to session }
                    }
                }
                val futureNonCurrentWeekEntries = remember(bundle, pageWeek) {
                    // 未来仍需上课的非本周课程（存在大于当前展示周的周次）；已全部上完的课程自动隐藏
                    bundle.courses.flatMap { course ->
                        course.sessions
                            .filter { s ->
                                !s.isActiveInWeek(pageWeek) &&
                                    s.weeks.any { w -> w > pageWeek } &&
                                    !s.isCustomTime
                            }
                            .map { session -> course to session }
                    }
                }
                val nonCurrentWeekEntries = remember(futureNonCurrentWeekEntries, displaySettings.showNonCurrentWeekCourses) {
                    if (displaySettings.showNonCurrentWeekCourses) futureNonCurrentWeekEntries else emptyList()
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // 星期表头（联动周末显隐与每周起始日，显示该页周对应日期）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = weekStartDate.year.toString(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        visibleDays.forEach { day ->
                            val offsetDays = if (bundle.schedule.weekStartDay == 7 && day == 7) -1L else (day - 1).toLong()
                            val date = weekStartDate.plusDays(offsetDays)
                            val dateLabel = "${date.monthValue.toString().padStart(2, '0')}-${date.dayOfMonth.toString().padStart(2, '0')}"
                            val isToday = date == LocalDate.now()
                            val resolvedDay = ScheduleDateResolver.resolveDay(bundle, date)
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = shortWeekNames.getOrElse(day - 1) { "$day" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = dateLabel,
                                    fontSize = 10.sp,
                                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                resolvedDay.badgeLabel?.let { badge ->
                                    val isHoliday = resolvedDay.isHoliday
                                    val badgeBg = if (isHoliday) {
                                        if (isDark) Color(0xFF450A0A) else Color(0xFFFEE2E2)
                                    } else {
                                        if (isDark) Color(0xFF172554) else Color(0xFFDBEAFE)
                                    }
                                    val badgeFg = if (isHoliday) {
                                        if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                                    } else {
                                        if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(badgeBg)
                                            .padding(horizontal = 4.dp, vertical = 0.5.dp)
                                    ) {
                                        Text(
                                            text = badge,
                                            fontSize = 8.5.sp,
                                            lineHeight = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeFg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 周网格主体（拉长格子高度，共享纵向滚动位置与顶栏自动折叠）
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(gridScrollState)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            // 左侧节次与作息时间列
                            Column(modifier = Modifier.width(40.dp)) {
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
                                        Text(text = "$node", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        if (slot != null) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = slot.startTime,
                                                fontSize = 8.5.sp,
                                                lineHeight = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = slot.endTime,
                                                fontSize = 8.5.sp,
                                                lineHeight = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                            )
                                        }
                                    }
                                }
                            }

                            // 星期课程列（自动联动放假停课与调休补课规则）
                            visibleDays.forEach { day ->
                                val offsetDays = if (bundle.schedule.weekStartDay == 7 && day == 7) -1L else (day - 1).toLong()
                                val columnDate = weekStartDate.plusDays(offsetDays)
                                val resolvedDay = ScheduleDateResolver.resolveDay(bundle, columnDate)
                                val dayActiveItems = when {
                                    resolvedDay.isHoliday -> emptyList()
                                    resolvedDay.adjustment?.type == AdjustmentType.SWAP_DAY -> {
                                        bundle.courses.flatMap { course ->
                                            course.sessions
                                                .filter { s ->
                                                    !s.isCustomTime &&
                                                        s.dayOfWeek == resolvedDay.effectiveDayOfWeek &&
                                                        s.isActiveInWeek(resolvedDay.effectiveWeek)
                                                }
                                                .map { session -> course to session }
                                        }
                                    }
                                    else -> activeEntries.filter { it.second.dayOfWeek == day }
                                }
                                val dayInactiveItems = if (resolvedDay.adjustment != null) {
                                    emptyList()
                                } else {
                                    nonCurrentWeekEntries.filter { it.second.dayOfWeek == day }
                                }
                                val dayAllFutureItems = if (resolvedDay.adjustment != null) {
                                    emptyList()
                                } else {
                                    futureNonCurrentWeekEntries.filter { it.second.dayOfWeek == day }
                                }

                                fun collectOverlapping(startN: Int, endN: Int): List<OverlappingCourseItem> {
                                    val actives = dayActiveItems
                                        .filter { (_, other) ->
                                            val os = other.startNode ?: return@filter false
                                            val oe = other.endNode ?: os
                                            os <= endN && oe >= startN
                                        }
                                        .map { (c, s) ->
                                            OverlappingCourseItem(
                                                course = c,
                                                session = s,
                                                resolvedColorHex = resolvedColorByCourseId[c.id] ?: c.colorHex,
                                                isCurrentWeek = true,
                                                pageWeek = pageWeek
                                            )
                                        }
                                    val futures = dayAllFutureItems
                                        .filter { (_, other) ->
                                            val os = other.startNode ?: return@filter false
                                            val oe = other.endNode ?: os
                                            os <= endN && oe >= startN
                                        }
                                        .map { (c, s) ->
                                            OverlappingCourseItem(
                                                course = c,
                                                session = s,
                                                resolvedColorHex = resolvedColorByCourseId[c.id] ?: c.colorHex,
                                                isCurrentWeek = false,
                                                pageWeek = pageWeek
                                            )
                                        }
                                    return actives + futures
                                }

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

                                    val primaryTextBase = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1F2937)
                                    val secondaryTextBase = if (isDark) Color(0xFFCBD5E1) else Color(0xFF374151)

                                    // 先绘制非本周课程（保留原本马卡龙本色，仅降低透明度，不做灰白空框）
                                    dayInactiveItems.forEach { (course, session) ->
                                        val startN = (session.startNode ?: 1).coerceIn(1, maxNodes)
                                        val endN = (session.endNode ?: startN).coerceIn(startN, maxNodes)
                                        val span = (endN - startN + 1).coerceAtLeast(1)
                                        val overlapping = collectOverlapping(startN, endN)

                                        val resolvedHex = resolvedColorByCourseId[course.id] ?: course.colorHex
                                        val rawColor = parseColorSafe(resolvedHex)
                                        val baseBg = if (isDark) darkenForDarkMode(rawColor) else rawColor
                                        val teacher = session.teacherOverride.ifBlank { course.teacher }

                                        Box(
                                            modifier = Modifier
                                                .padding(top = nodeHeight * (startN - 1) + 2.dp, start = 2.dp, end = 2.dp)
                                                .fillMaxWidth()
                                                .height(nodeHeight * span - 4.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(baseBg.copy(alpha = if (isDark) 0.52f else 0.58f))
                                                .clickable {
                                                    if (overlapping.size > 1) {
                                                        overlappingSheetItems = overlapping
                                                    } else {
                                                        editingCourse = course.copy(colorHex = resolvedHex)
                                                    }
                                                }
                                                .padding(horizontal = 5.dp, vertical = 5.dp)
                                        ) {
                                            Column(modifier = Modifier.fillMaxSize()) {
                                                Text(
                                                    text = "[非本周]",
                                                    color = primaryTextBase.copy(alpha = 0.68f),
                                                    fontSize = 8.5.sp,
                                                    lineHeight = 10.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = course.name,
                                                    color = primaryTextBase.copy(alpha = 0.72f),
                                                    fontSize = 11.sp,
                                                    lineHeight = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (teacher.isNotBlank()) {
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = teacher,
                                                        color = secondaryTextBase.copy(alpha = 0.68f),
                                                        fontSize = 9.5.sp,
                                                        lineHeight = 11.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (session.location.isNotBlank()) {
                                                    Text(
                                                        text = "@${session.location}",
                                                        color = secondaryTextBase.copy(alpha = 0.65f),
                                                        fontSize = 9.5.sp,
                                                        lineHeight = 11.sp,
                                                        maxLines = 4,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            if (overlapping.size > 1) {
                                                Icon(
                                                    imageVector = Icons.Default.Layers,
                                                    contentDescription = "存在重叠课程",
                                                    tint = primaryTextBase.copy(alpha = 0.62f),
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .size(14.dp)
                                                )
                                            }
                                        }
                                    }

                                    // 再绘制本周课程卡片（柔和马卡龙本色全不透明，压在顶层）
                                    dayActiveItems.forEach { (course, session) ->
                                        val startN = (session.startNode ?: 1).coerceIn(1, maxNodes)
                                        val endN = (session.endNode ?: startN).coerceIn(startN, maxNodes)
                                        val span = (endN - startN + 1).coerceAtLeast(1)
                                        val overlapping = collectOverlapping(startN, endN)
                                        val hasConflict = overlapping.size > 1

                                        val resolvedHex = resolvedColorByCourseId[course.id] ?: course.colorHex
                                        val rawColor = parseColorSafe(resolvedHex)
                                        val cardBgColor = if (isDark) darkenForDarkMode(rawColor) else rawColor
                                        val teacher = session.teacherOverride.ifBlank { course.teacher }

                                        val isMultiPeriod = span >= 3
                                        val startClock = bundle.timeSlots.firstOrNull { it.node == startN }?.startTime
                                        val endClock = bundle.timeSlots.firstOrNull { it.node == endN }?.endTime

                                        Box(
                                            modifier = Modifier
                                                .padding(top = nodeHeight * (startN - 1) + 2.dp, start = 2.dp, end = 2.dp)
                                                .fillMaxWidth()
                                                .height(nodeHeight * span - 4.dp)
                                                .clip(RoundedCornerShape(if (isMultiPeriod) 10.dp else 8.dp))
                                                .background(cardBgColor)
                                                .clickable {
                                                    if (hasConflict) {
                                                        overlappingSheetItems = overlapping
                                                    } else {
                                                        editingCourse = course.copy(colorHex = resolvedHex)
                                                    }
                                                }
                                                .padding(
                                                    horizontal = if (isMultiPeriod) 6.dp else 5.dp,
                                                    vertical = if (isMultiPeriod) 7.dp else 5.dp
                                                )
                                        ) {
                                            Column(
                                                modifier = Modifier.fillMaxSize(),
                                                verticalArrangement = if (isMultiPeriod) Arrangement.SpaceBetween else Arrangement.Top
                                            ) {
                                                Column(
                                                    verticalArrangement = Arrangement.spacedBy(if (isMultiPeriod) 3.dp else 1.5.dp)
                                                ) {
                                                    if (isMultiPeriod) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(primaryTextBase.copy(alpha = 0.10f))
                                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                                        ) {
                                                            Text(
                                                                text = "${startN}-${endN}节连堂",
                                                                color = primaryTextBase.copy(alpha = 0.80f),
                                                                fontSize = 8.5.sp,
                                                                lineHeight = 10.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = course.name,
                                                        color = primaryTextBase,
                                                        fontSize = if (isMultiPeriod) 11.5.sp else 11.sp,
                                                        lineHeight = if (isMultiPeriod) 14.5.sp else 13.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = if (isMultiPeriod) 4 else 3,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (teacher.isNotBlank()) {
                                                        Text(
                                                            text = teacher,
                                                            color = secondaryTextBase,
                                                            fontSize = if (isMultiPeriod) 10.sp else 9.5.sp,
                                                            lineHeight = 12.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    if (session.location.isNotBlank()) {
                                                        Text(
                                                            text = "@${session.location}",
                                                            color = secondaryTextBase,
                                                            fontSize = if (isMultiPeriod) 10.sp else 9.5.sp,
                                                            lineHeight = if (isMultiPeriod) 12.5.sp else 11.5.sp,
                                                            maxLines = if (isMultiPeriod) 8 else 4,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }

                                                // 多课连堂卡片底部补充起止时段与节数提示，消除大段留白失衡感
                                                if (isMultiPeriod && startClock != null && endClock != null) {
                                                    Column(
                                                        modifier = Modifier.padding(end = if (hasConflict) 16.dp else 0.dp)
                                                    ) {
                                                        Text(
                                                            text = "$startClock-$endClock",
                                                            color = secondaryTextBase.copy(alpha = 0.72f),
                                                            fontSize = 8.5.sp,
                                                            lineHeight = 10.5.sp,
                                                            maxLines = 1
                                                        )
                                                        Text(
                                                            text = "共${span}节",
                                                            color = secondaryTextBase.copy(alpha = 0.65f),
                                                            fontSize = 8.5.sp,
                                                            lineHeight = 10.5.sp,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                            }
                                            if (hasConflict) {
                                                Icon(
                                                    imageVector = Icons.Default.Layers,
                                                    contentDescription = "存在重叠课程",
                                                    tint = primaryTextBase.copy(alpha = 0.72f),
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .size(14.dp)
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

    if (showWeekPickerDialog) {
        AlertDialog(
            onDismissRequest = { showWeekPickerDialog = false },
            title = { Text("选择周次（共 ${bundle.schedule.totalWeeks} 周）") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (w in 1..bundle.schedule.totalWeeks) {
                            val label = if (w == actualCurrentWeek) "第${w}周(本)" else "第${w}周"
                            FilterChip(
                                selected = w == selectedWeek,
                                onClick = {
                                    onSelectWeek(w)
                                    showWeekPickerDialog = false
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSelectWeek(actualCurrentWeek)
                    showWeekPickerDialog = false
                }) { Text("回到本周") }
            },
            dismissButton = {
                TextButton(onClick = { showWeekPickerDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showAddDialog) {
        val usedColors = remember(bundle) {
            bundle?.courses.orEmpty().map { it.colorHex.uppercase() }.toMutableSet()
        }
        CourseEditFullScreenDialog(
            initial = null,
            defaultColorHex = CoursePalette.pickDistinct(usedColors),
            totalWeeks = bundle?.schedule?.totalWeeks ?: 20,
            maxNodes = bundle?.schedule?.maxNodesPerDay ?: 12,
            onDismiss = { showAddDialog = false },
            onSave = {
                onSaveCourse(it)
                showAddDialog = false
            },
            onDelete = null
        )
    }

    overlappingSheetItems?.let { items ->
        val isDarkSheet = MaterialTheme.colorScheme.background.luminance() < 0.5f
        OverlappingCoursesBottomSheet(
            items = items,
            timeSlots = bundle.timeSlots,
            isDark = isDarkSheet,
            onDismiss = { overlappingSheetItems = null },
            onSelectCourse = { selected ->
                overlappingSheetItems = null
                editingCourse = selected.course.copy(colorHex = selected.resolvedColorHex)
            }
        )
    }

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

private data class OverlappingCourseItem(
    val course: Course,
    val session: CourseSession,
    val resolvedColorHex: String,
    val isCurrentWeek: Boolean,
    val pageWeek: Int
)

/** 拾光同款「重叠课程列表」底部抽屉：支持滑动查看同时间格本周课与未来未开课课程（斜条纹区分） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlappingCoursesBottomSheet(
    items: List<OverlappingCourseItem>,
    timeSlots: List<io.github.openschedule.core.model.TimeSlot>,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSelectCourse: (OverlappingCourseItem) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val primaryTextBase = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1F2937)
    val secondaryTextBase = if (isDark) Color(0xFFCBD5E1) else Color(0xFF374151)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "重叠课程列表",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )

            items.forEach { item ->
                val rawColor = parseColorSafe(item.resolvedColorHex)
                val baseBg = if (isDark) darkenForDarkMode(rawColor) else rawColor
                val startN = item.session.startNode ?: 1
                val endN = item.session.endNode ?: startN
                val startTime = timeSlots.firstOrNull { it.node == startN }?.startTime
                val endTime = timeSlots.firstOrNull { it.node == endN }?.endTime
                val clockText = if (startTime != null && endTime != null) " ($startTime-$endTime)" else ""
                val nodeLabel = if (startN == endN) "第${startN}节" else "第${startN}-${endN}节"
                val futureWeeksHint = if (!item.isCurrentWeek) {
                    val futureWeeks = item.session.weeks.filter { it > item.pageWeek }
                    val rangeStr = formatCompactWeeks(futureWeeks)
                    if (rangeStr.isNotEmpty()) " · 第${rangeStr}周" else ""
                } else {
                    ""
                }
                val teacher = item.session.teacherOverride.ifBlank { item.course.teacher }

                Surface(
                    onClick = { onSelectCourse(item) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (item.isCurrentWeek) baseBg else baseBg.copy(alpha = if (isDark) 0.28f else 0.34f),
                    shadowElevation = if (item.isCurrentWeek) 2.dp else 0.dp
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // 未开课/非本周课程叠加 45° 柔和斜条纹纹理，直观区分状态
                        if (!item.isCurrentWeek) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val stripeStep = 12.dp.toPx()
                                val stripeWidth = 4.dp.toPx()
                                val stripeColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.55f)
                                val span = size.width + size.height
                                var x = -size.height
                                while (x < span) {
                                    drawLine(
                                        color = stripeColor,
                                        start = Offset(x, size.height),
                                        end = Offset(x + size.height, 0f),
                                        strokeWidth = stripeWidth
                                    )
                                    x += stripeStep
                                }
                            }
                        }

                        val titleAlpha = if (item.isCurrentWeek) 1f else 0.58f
                        val bodyAlpha = if (item.isCurrentWeek) 0.88f else 0.52f

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.course.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryTextBase.copy(alpha = titleAlpha),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!item.isCurrentWeek) {
                                    Text(
                                        text = "未开课",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = primaryTextBase.copy(alpha = 0.55f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "时间：$nodeLabel$clockText$futureWeeksHint",
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryTextBase.copy(alpha = bodyAlpha)
                            )
                            if (item.session.location.isNotBlank()) {
                                Text(
                                    text = "地点：${item.session.location}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextBase.copy(alpha = bodyAlpha)
                                )
                            }
                            if (teacher.isNotBlank()) {
                                Text(
                                    text = "老师：$teacher",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextBase.copy(alpha = bodyAlpha)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatCompactWeeks(weeks: List<Int>): String {
    if (weeks.isEmpty()) return ""
    val sorted = weeks.distinct().sorted()
    val ranges = mutableListOf<String>()
    var start = sorted.first()
    var prev = start
    for (i in 1 until sorted.size) {
        val cur = sorted[i]
        if (cur == prev + 1) {
            prev = cur
        } else {
            ranges += if (start == prev) "$start" else "$start-$prev"
            start = cur
            prev = cur
        }
    }
    ranges += if (start == prev) "$start" else "$start-$prev"
    return ranges.joinToString(",")
}

/** 今日课表视图（完整联动放假停课与调休补课） */
@Composable
fun TodayScheduleScreen(
    bundle: ScheduleBundle?,
    selectedWeek: Int
) {
    val today = LocalDate.now()
    val todayDayOfWeek = today.dayOfWeek.value
    val resolvedDay = remember(bundle, today) {
        bundle?.let { ScheduleDateResolver.resolveDay(it, today) }
    }
    val todayItems = remember(bundle, today) {
        bundle?.let { ScheduleDateResolver.activeSessionsForDate(it, today) }.orEmpty()
    }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        val currentWeek = resolvedDay?.effectiveWeek ?: selectedWeek
        Text(
            text = "今日课表 · 第 $currentWeek 周 ${WeekUtils.dayOfWeekName(todayDayOfWeek)}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        resolvedDay?.detailLabel?.let { detail ->
            Spacer(modifier = Modifier.height(8.dp))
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
                shape = RoundedCornerShape(10.dp),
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
        Spacer(modifier = Modifier.height(12.dp))
        if (todayItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val emptyText = if (resolvedDay?.isHoliday == true) {
                    "今日放假停课，好好休息吧"
                } else {
                    "今天没有安排课程，好好休息或自主学习吧"
                }
                Text(emptyText, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(todayItems) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = item.course.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${item.session.timeLabel()}（${item.startTimeStr}-${item.endTimeStr}）· ${item.location.ifBlank { "未设地点" }}" +
                                    if (item.teacher.isNotBlank()) " · ${item.teacher}" else "",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = WeekUtils.formatWeeks(item.session.weeks),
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

internal fun parseColorSafe(hex: String): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(Color(0xFFFFCC99))
}

internal fun darkenForDarkMode(color: Color): Color {
    return Color(
        red = (color.red * 0.42f).coerceIn(0f, 1f),
        green = (color.green * 0.42f).coerceIn(0f, 1f),
        blue = (color.blue * 0.42f).coerceIn(0f, 1f),
        alpha = 0.94f
    )
}
