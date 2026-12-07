package io.github.openschedule.ui.schedule

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.ResolvedCourseSession
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.DisplaySettings
import io.github.openschedule.data.WallpaperStorage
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
    onSaveCourseOverride: (CourseOverride) -> Unit = {},
    onDeleteCourseOverride: (Long) -> Unit = {},
    onExportLongImage: ((ScheduleBundle, Int, Boolean) -> Unit)? = null
) {
    var editingCourse by remember { mutableStateOf<Course?>(null) }
    var quickActionTarget by remember { mutableStateOf<CourseQuickActionTarget?>(null) }
    var modifyOnceTarget by remember { mutableStateOf<CourseQuickActionTarget?>(null) }
    var overlappingSheetItems by remember { mutableStateOf<List<OverlappingCourseItem>?>(null) }
    var addDefaultColorHex by remember { mutableStateOf<String?>(null) }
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
    val latestSelectedWeek by rememberUpdatedState(selectedWeek)
    val latestOnSelectWeek by rememberUpdatedState(onSelectWeek)
    // 手滑翻页实时同步选中的周次（使用 rememberUpdatedState 避免闭包捕获过时的初始周次）
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val targetWeek = page + 1
                if (targetWeek != latestSelectedWeek) {
                    latestOnSelectWeek(targetWeek)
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
    var activePageScrollOffset by remember { mutableIntStateOf(0) }
    val showTopHeader by remember { derivedStateOf { activePageScrollOffset < 24 } }
    val actualCurrentWeek = remember(bundle.schedule) {
        WeekUtils.currentWeekIndex(
            startDateStr = bundle.schedule.startDate,
            totalWeeks = totalWeeks,
            weekStartDay = bundle.schedule.weekStartDay
        )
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

    val isDarkRoot = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val wallpaperBitmap by produceState<ImageBitmap?>(initialValue = null, displaySettings.wallpaperPath) {
        value = withContext(Dispatchers.IO) {
            WallpaperStorage.loadBitmap(displaySettings.wallpaperPath)?.asImageBitmap()
        }
    }
    val hasWallpaper = wallpaperBitmap != null
    val chromeBgColor = if (hasWallpaper) {
        MaterialTheme.colorScheme.surface.copy(alpha = if (isDarkRoot) 0.74f else 0.80f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardOpacity = displaySettings.cardOpacity.coerceIn(0.55f, 1f)
    val showGlassBorder = hasWallpaper || cardOpacity < 0.98f
    val glassBorderColor = Color.White.copy(alpha = if (isDarkRoot) 0.16f else 0.55f)

    Box(modifier = Modifier.fillMaxSize()) {
        wallpaperBitmap?.let { bmp ->
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // 柔和遮罩：浅色模式叠白雾、深色模式叠暗幕，保证课表文字在任意壁纸上清晰可读
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (isDarkRoot) {
                            Color.Black.copy(alpha = displaySettings.wallpaperDimAlpha.coerceIn(0f, 0.75f))
                        } else {
                            Color.White.copy(alpha = displaySettings.wallpaperDimAlpha.coerceIn(0f, 0.75f))
                        }
                    )
            )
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
                        .background(chromeBgColor)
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
                    IconButton(onClick = {
                        // 在点击事件中一次性分配推荐色，杜绝组合期副作用导致重组覆盖用户手选颜色
                        val used = bundle.courses.map { it.colorHex.uppercase() }.toMutableSet()
                        addDefaultColorHex = CoursePalette.pickDistinct(used)
                    }) {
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
                val pageScrollState = rememberScrollState()
                val isCurrentPage = pagerState.currentPage == pageIndex
                LaunchedEffect(isCurrentPage, pageScrollState) {
                    if (isCurrentPage) {
                        snapshotFlow { pageScrollState.value }
                            .collect { activePageScrollOffset = it }
                    }
                }
                val weekStartDate = remember(bundle.schedule, pageWeek) {
                    ScheduleDateResolver.dateForWeekAndDay(
                        schedule = bundle.schedule,
                        week = pageWeek,
                        dayOfWeek = bundle.schedule.weekStartDay
                    ) ?: baseStartDate.plusWeeks((pageWeek - 1).toLong())
                }
                val futureNonCurrentWeekEntries = remember(bundle, pageWeek) {
                    // 未来仍需上课的非本周课程（存在大于当前展示周的周次）；已全部上完的课程自动隐藏
                    bundle.courses.flatMap { course ->
                        course.sessions
                            .filter { s ->
                                !s.isActiveInWeek(pageWeek) &&
                                    s.weeks.any { w -> w > pageWeek }
                            }
                            .map { session -> course to session }
                    }
                }
                val nonCurrentWeekEntries = remember(futureNonCurrentWeekEntries, displaySettings.showNonCurrentWeekCourses) {
                    if (displaySettings.showNonCurrentWeekCourses) futureNonCurrentWeekEntries else emptyList()
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // 星期表头（联动周末显隐、每周起始日与自定义壁纸磨砂底色）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(chromeBgColor)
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
                            val date = ScheduleDateResolver.dateForWeekAndDay(bundle.schedule, pageWeek, day)
                                ?: weekStartDate.plusDays((day - 1).toLong())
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

                    // 周网格主体（每页独立 ScrollState，仅同步当前活动页的滚动偏移控制顶栏折叠）
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(pageScrollState)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            // 左侧节次与作息时间列（有壁纸时自动启用半透明磨砂底色，并柔和网格线）
                            val timeAxisBorderAlpha = if (hasWallpaper || cardOpacity < 0.98f) 0.16f else 0.28f
                            Column(
                                modifier = Modifier
                                    .width(40.dp)
                                    .background(if (hasWallpaper) chromeBgColor.copy(alpha = 0.62f) else Color.Transparent)
                            ) {
                                for (node in 1..maxNodes) {
                                    val slot = bundle.timeSlots.firstOrNull { it.node == node }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(nodeHeight)
                                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = timeAxisBorderAlpha)),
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

                            // 星期课程列（自动联动放假停课、整日调休补课与单节临时微调）
                            visibleDays.forEach { day ->
                                val columnDate = ScheduleDateResolver.dateForWeekAndDay(bundle.schedule, pageWeek, day)
                                    ?: weekStartDate.plusDays((day - 1).toLong())
                                val resolvedDay = ScheduleDateResolver.resolveDay(bundle, columnDate)
                                val dayResolvedItems: List<ResolvedCourseSession> =
                                    ScheduleDateResolver.activeSessionsForDate(bundle, columnDate, respectCurrentWeek = true)
                                val dayActiveItems = dayResolvedItems.map { it.course to it.session }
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

                                fun visualRange(s: CourseSession): IntRange =
                                    ScheduleDateResolver.resolveVisualNodeRange(s, bundle.timeSlots, maxNodes)

                                fun collectOverlapping(startN: Int, endN: Int): List<OverlappingCourseItem> {
                                    val actives = dayActiveItems
                                        .filter { (_, other) ->
                                            val r = visualRange(other)
                                            r.first <= endN && r.last >= startN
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
                                            val r = visualRange(other)
                                            r.first <= endN && r.last >= startN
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
                                    val primaryTextBase = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1F2937)
                                    val secondaryTextBase = if (isDark) Color(0xFFCBD5E1) else Color(0xFF374151)
                                    val surfaceCanvasColor = MaterialTheme.colorScheme.surface

                                    // 同一时段重叠卡片只渲染 1 张顶层代表卡，避免多张卡片叠加导致文字重影；
                                    // 点击时仍通过 collectOverlapping 弹出完整「重叠课程列表」底部抽屉。
                                    val visibleInactiveItems = run {
                                        val sorted = dayInactiveItems.sortedWith(
                                            compareBy<Pair<Course, CourseSession>>(
                                                { (_, s) -> s.weeks.firstOrNull { it > pageWeek } ?: Int.MAX_VALUE },
                                                { (_, s) ->
                                                    val r = visualRange(s)
                                                    -(r.last - r.first)
                                                },
                                                { (c, _) -> c.name }
                                            )
                                        )
                                        val picked = mutableListOf<Pair<Course, CourseSession>>()
                                        for (entry in sorted) {
                                            val r = visualRange(entry.second)
                                            // 若已被本周课完全覆盖，则无需再画底层非本周卡
                                            val coveredByActive = dayActiveItems.any { (_, active) ->
                                                val ar = visualRange(active)
                                                ar.first <= r.first && ar.last >= r.last
                                            }
                                            if (coveredByActive) continue
                                            // 若与已挑选的非本周代表卡时间重叠，不再重复绘制（由代表卡的层叠图标统一入口查看）
                                            val overlapsPicked = picked.any { (_, other) ->
                                                val or = visualRange(other)
                                                or.first <= r.last && or.last >= r.first
                                            }
                                            if (!overlapsPicked) {
                                                picked += entry
                                            }
                                        }
                                        picked
                                    }

                                    val visibleActiveItems = run {
                                        val sorted = dayResolvedItems.sortedWith(
                                            compareBy<ResolvedCourseSession>(
                                                { s ->
                                                    val r = visualRange(s.session)
                                                    -(r.last - r.first)
                                                },
                                                { it.course.name }
                                            )
                                        )
                                        val picked = mutableListOf<ResolvedCourseSession>()
                                        for (entry in sorted) {
                                            val r = visualRange(entry.session)
                                            val overlapsPicked = picked.any { other ->
                                                val or = visualRange(other.session)
                                                or.first <= r.last && or.last >= r.first
                                            }
                                            if (!overlapsPicked) {
                                                picked += entry
                                            }
                                        }
                                        picked
                                    }

                                    // 记录被课程卡片占用的节次：被卡片覆盖的格子不再绘制背景网格线，
                                    // 彻底避免降低卡片透明度后第 1-2 节之间的横线穿透卡片内部显得割裂。
                                    val occupiedNodes = buildSet {
                                        visibleActiveItems.forEach { addAll(visualRange(it.session)) }
                                        visibleInactiveItems.forEach { addAll(visualRange(it.second)) }
                                    }
                                    val gridLineAlpha = if (hasWallpaper || cardOpacity < 0.98f) 0.12f else 0.22f
                                    val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = gridLineAlpha)

                                    // 仅在空白节次绘制极轻背景网格线
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        for (node in 1..maxNodes) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(nodeHeight)
                                                    .then(
                                                        if (node !in occupiedNodes) {
                                                            Modifier.border(0.5.dp, gridLineColor)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            )
                                        }
                                    }

                                    // 先绘制非本周课程（采用 100% 不透明柔和浅化混合色，既区分非本周又彻底杜绝透底重影）
                                    visibleInactiveItems.forEach { (course, session) ->
                                        val range = visualRange(session)
                                        val startN = range.first
                                        val endN = range.last
                                        val span = (endN - startN + 1).coerceAtLeast(1)
                                        val overlapping = collectOverlapping(startN, endN)

                                        val resolvedHex = resolvedColorByCourseId[course.id] ?: course.colorHex
                                        val rawColor = parseColorSafe(resolvedHex)
                                        val baseBg = if (isDark) darkenForDarkMode(rawColor) else rawColor
                                        val opaqueSoftBg = lerp(surfaceCanvasColor, baseBg, if (isDark) 0.56f else 0.58f)
                                        val teacher = session.teacherOverride.ifBlank { course.teacher }

                                        Box(
                                            modifier = Modifier
                                                .padding(top = nodeHeight * (startN - 1) + 2.dp, start = 2.dp, end = 2.dp)
                                                .fillMaxWidth()
                                                .height(nodeHeight * span - 4.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(opaqueSoftBg.copy(alpha = (cardOpacity * 0.90f).coerceIn(0.45f, 1f)))
                                                .then(
                                                    if (showGlassBorder) {
                                                        Modifier.border(0.7.dp, glassBorderColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                                    } else Modifier
                                                )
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
                                                    text = if (session.isCustomTime) "[非本周·${session.timeLabel()}]" else "[非本周]",
                                                    color = primaryTextBase.copy(alpha = 0.68f),
                                                    fontSize = 8.5.sp,
                                                    lineHeight = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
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

                                    // 再绘制本周课程卡片（柔和马卡龙本色，支持单节「临调 / 加课」微调角标与快捷菜单）
                                    visibleActiveItems.forEach { resolvedEntry ->
                                        val course = resolvedEntry.course
                                        val session = resolvedEntry.session
                                        val range = visualRange(session)
                                        val startN = range.first
                                        val endN = range.last
                                        val span = (endN - startN + 1).coerceAtLeast(1)
                                        val overlapping = collectOverlapping(startN, endN)
                                        val hasConflict = overlapping.size > 1

                                        val resolvedHex = resolvedColorByCourseId[course.id] ?: course.colorHex
                                        val rawColor = parseColorSafe(resolvedHex)
                                        val cardBgColor = if (isDark) darkenForDarkMode(rawColor) else rawColor
                                        val teacher = resolvedEntry.teacher

                                        val isMultiPeriod = span >= 3
                                        val startClock = resolvedEntry.startTimeStr
                                        val endClock = resolvedEntry.endTimeStr

                                        val cardShape = RoundedCornerShape(if (isMultiPeriod) 10.dp else 8.dp)
                                        Box(
                                            modifier = Modifier
                                                .padding(top = nodeHeight * (startN - 1) + 2.dp, start = 2.dp, end = 2.dp)
                                                .fillMaxWidth()
                                                .height(nodeHeight * span - 4.dp)
                                                .clip(cardShape)
                                                .background(cardBgColor.copy(alpha = cardOpacity))
                                                .then(
                                                    if (showGlassBorder) {
                                                        Modifier.border(0.8.dp, glassBorderColor, cardShape)
                                                    } else Modifier
                                                )
                                                .clickable {
                                                    if (hasConflict) {
                                                        overlappingSheetItems = overlapping
                                                    } else {
                                                        quickActionTarget = CourseQuickActionTarget(
                                                            date = columnDate,
                                                            course = course,
                                                            session = session,
                                                            resolvedColorHex = resolvedHex,
                                                            overrideBadge = resolvedEntry.overrideBadge,
                                                            overrideId = resolvedEntry.overrideId
                                                        )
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
                                                    if (resolvedEntry.overrideBadge != null) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(primaryTextBase.copy(alpha = 0.16f))
                                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                                        ) {
                                                            Text(
                                                                text = resolvedEntry.overrideBadge!!,
                                                                color = primaryTextBase.copy(alpha = 0.92f),
                                                                fontSize = 8.sp,
                                                                lineHeight = 9.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    } else if (session.isCustomTime) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(primaryTextBase.copy(alpha = 0.12f))
                                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                                        ) {
                                                            Text(
                                                                text = session.timeLabel(),
                                                                color = primaryTextBase.copy(alpha = 0.85f),
                                                                fontSize = 8.sp,
                                                                lineHeight = 9.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    } else if (isMultiPeriod) {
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
                                                if (isMultiPeriod && startClock.isNotBlank() && endClock.isNotBlank()) {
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

    addDefaultColorHex?.let { initialColor ->
        CourseEditFullScreenDialog(
            initial = null,
            defaultColorHex = initialColor,
            totalWeeks = bundle.schedule.totalWeeks,
            maxNodes = bundle.schedule.maxNodesPerDay,
            onDismiss = { addDefaultColorHex = null },
            onSave = {
                onSaveCourse(it)
                addDefaultColorHex = null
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
            maxNodes = bundle.schedule.maxNodesPerDay,
            onDismiss = { modifyOnceTarget = null },
            onConfirm = { ov ->
                modifyOnceTarget = null
                onSaveCourseOverride(ov)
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
