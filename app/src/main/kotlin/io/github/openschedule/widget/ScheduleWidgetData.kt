package io.github.openschedule.widget

import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.core.model.WeekUtils
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class WidgetClassStatus {
    IN_PROGRESS,
    NEXT,
    UPCOMING,
    FINISHED
}

internal data class WidgetCourseItem(
    val courseName: String,
    val colorInt: Int,
    val timeSummary: String,
    val location: String,
    val teacher: String,
    val status: WidgetClassStatus,
    val startTime: LocalTime,
    val endTime: LocalTime
)

internal data class WidgetTodoItem(
    val id: Long,
    val title: String,
    val courseName: String,
    val colorInt: Int,
    val dueLabel: String,
    val isOverdue: Boolean
)

/** 小组件单日展示快照：今日无未结束课程且无待办时，自动切换为明日课程列表 */
internal data class WidgetDayFeed(
    val isShowingTomorrow: Boolean,
    val displayDate: LocalDate,
    val courses: List<WidgetCourseItem>,
    val todos: List<WidgetTodoItem>
)

internal data class NextClassSnapshot(
    val badgeText: String,
    val weekLabel: String,
    val courseName: String,
    val timeLine: String,
    val locationLine: String,
    val colorInt: Int
)

/** 桌面小组件通用课表查询与状态计算工具 */
internal object ScheduleWidgetData {

    fun collectCoursesForDate(
        bundle: ScheduleBundle,
        targetDate: LocalDate,
        nowDate: LocalDate = LocalDate.now(),
        nowTime: LocalTime = LocalTime.now()
    ): List<WidgetCourseItem> {
        // 与主课表保持一致的一课一色解析
        val usedColors = mutableSetOf<String>()
        val colorByCourseId = bundle.courses.associate { c ->
            val hex = if (CoursePalette.isValidHexColor(c.colorHex) && !CoursePalette.isLegacyColor(c.colorHex)) {
                usedColors += c.colorHex.uppercase()
                c.colorHex
            } else {
                CoursePalette.pickDistinct(usedColors)
            }
            c.id to parseColorIntSafe(hex)
        }

        // 统一走 ScheduleDateResolver，天然联动放假停课与调休补课
        val resolvedItems = ScheduleDateResolver.activeSessionsForDate(bundle, targetDate)
        val sorted = resolvedItems.map { resolved ->
            val colorInt = colorByCourseId[resolved.course.id] ?: DEFAULT_COURSE_COLOR_INT
            val timeSummary = if (resolved.session.isCustomTime) {
                "${resolved.startTimeStr}-${resolved.endTimeStr}"
            } else {
                "${resolved.session.timeLabel()} · ${resolved.startTimeStr}-${resolved.endTimeStr}"
            }
            WidgetCourseItem(
                courseName = resolved.course.name,
                colorInt = colorInt,
                timeSummary = timeSummary,
                location = resolved.location,
                teacher = resolved.teacher,
                status = WidgetClassStatus.UPCOMING,
                startTime = resolved.startTime,
                endTime = resolved.endTime
            )
        }
        if (targetDate != nowDate) {
            val status = if (targetDate.isBefore(nowDate)) WidgetClassStatus.FINISHED else WidgetClassStatus.UPCOMING
            return sorted.map { it.copy(status = status) }
        }

        var foundNext = false
        return sorted.map { item ->
            val st = when {
                !nowTime.isBefore(item.startTime) && !nowTime.isAfter(item.endTime) -> WidgetClassStatus.IN_PROGRESS
                nowTime.isAfter(item.endTime) -> WidgetClassStatus.FINISHED
                !foundNext -> {
                    foundNext = true
                    WidgetClassStatus.NEXT
                }
                else -> WidgetClassStatus.UPCOMING
            }
            item.copy(status = st)
        }
    }

    /** 查找最近一节正在上或即将上的课程（今天优先，否则顺延查找未来 7 天） */
    fun findNextClass(
        bundle: ScheduleBundle?,
        nowDate: LocalDate = LocalDate.now(),
        nowTime: LocalTime = LocalTime.now()
    ): NextClassSnapshot {
        if (bundle == null) {
            return NextClassSnapshot(
                badgeText = "简时课表",
                weekLabel = "",
                courseName = "点击导入课表",
                timeLine = "支持 OCR 识图与教务直导",
                locationLine = "",
                colorInt = parseColorIntSafe("#93C5FD")
            )
        }

        fun weekLabelFor(date: LocalDate): String {
            val raw = ScheduleDateResolver.rawWeekIndex(
                bundle.schedule.startDate,
                date,
                bundle.schedule.weekStartDay
            ) ?: 1
            val total = bundle.schedule.totalWeeks.coerceAtLeast(1)
            return when {
                raw < 1 -> "未开学"
                raw > total -> "假期"
                else -> "第${raw}周"
            }
        }
        val weekLabel = weekLabelFor(nowDate)

        // 1. 先检查今天正在上或待上的课
        val todayItems = collectCoursesForDate(bundle, nowDate, nowDate, nowTime)
        val activeToday = todayItems.firstOrNull {
            it.status == WidgetClassStatus.IN_PROGRESS || it.status == WidgetClassStatus.NEXT
        }
        if (activeToday != null) {
            val badge = if (activeToday.status == WidgetClassStatus.IN_PROGRESS) "上课中" else "下节课"
            val locLine = buildList {
                if (activeToday.location.isNotBlank()) add("@${activeToday.location}")
                if (activeToday.teacher.isNotBlank()) add(activeToday.teacher)
            }.joinToString(" · ")
            return NextClassSnapshot(
                badgeText = badge,
                weekLabel = weekLabel,
                courseName = activeToday.courseName,
                timeLine = activeToday.timeSummary,
                locationLine = locLine.ifBlank { "教室未填写" },
                colorInt = activeToday.colorInt
            )
        }

        // 2. 今天已无剩余课程 -> 顺延查找未来 7 天最近一节课
        for (offset in 1..7) {
            val futureDate = nowDate.plusDays(offset.toLong())
            val items = collectCoursesForDate(bundle, futureDate, nowDate, nowTime)
            val first = items.firstOrNull() ?: continue
            val dayTag = when (offset) {
                1 -> "明日首节"
                2 -> "后天首节"
                else -> "${WeekUtils.dayOfWeekName(futureDate.dayOfWeek.value)}首节"
            }
            val locLine = buildList {
                if (first.location.isNotBlank()) add("@${first.location}")
                if (first.teacher.isNotBlank()) add(first.teacher)
            }.joinToString(" · ")
            return NextClassSnapshot(
                badgeText = dayTag,
                weekLabel = weekLabelFor(futureDate),
                courseName = first.courseName,
                timeLine = first.timeSummary,
                locationLine = locLine.ifBlank { "教室未填写" },
                colorInt = first.colorInt
            )
        }

        return NextClassSnapshot(
            badgeText = "无课",
            weekLabel = weekLabel,
            courseName = "近期没有课程",
            timeLine = "好好休息或自主学习吧",
            locationLine = bundle.schedule.name,
            colorInt = parseColorIntSafe("#A7F3D0")
        )
    }

    /** 聚合今日 / 24 小时内即将截止（含已逾期未完成）的待办与课表异动，供桌面小组件联动展示 */
    fun collectUrgentTodos(
        items: List<CampusItem>,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<WidgetTodoItem> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val endOfTodayMillis = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        val windowEndMillis = maxOf(nowMillis + 24L * 3600L * 1000L, endOfTodayMillis)
        val hmFmt = DateTimeFormatter.ofPattern("HH:mm")

        return items
            .filter { item ->
                !item.isCompleted &&
                    item.category != CampusItemCategory.NOTICE &&
                    item.dueAtMillis != null &&
                    item.dueAtMillis!! <= windowEndMillis
            }
            .sortedBy { it.dueAtMillis ?: Long.MAX_VALUE }
            .map { item ->
                val due = item.dueAtMillis!!
                val dueDt = Instant.ofEpochMilli(due).atZone(zone)
                val isOverdue = due < nowMillis
                val hm = dueDt.toLocalTime().format(hmFmt)
                val dueLabel = when {
                    isOverdue -> "已逾期 ${dueDt.monthValue}/${dueDt.dayOfMonth} $hm"
                    dueDt.toLocalDate() == today -> "今日 $hm 截止"
                    dueDt.toLocalDate() == today.plusDays(1) -> "明日 $hm 截止"
                    else -> "${dueDt.monthValue}/${dueDt.dayOfMonth} $hm"
                }
                WidgetTodoItem(
                    id = item.id,
                    title = item.title,
                    courseName = item.courseName,
                    colorInt = parseColorIntSafe(item.colorHex),
                    dueLabel = dueLabel,
                    isOverdue = isOverdue
                )
            }
    }

    /**
     * 智能构建小组件内容流（2×2 与 4×2 共享）：
     * - 当今天仍有正在上/待上的课程，或仍有今日/24h 内未完成待办时：展示今日课程与待办；
     * - 当今天既无未结束课程、也无待办任务时：若明天有课则自动切换为「明日课程」完整列表，否则显示空态。
     */
    fun buildSmartDayFeed(
        bundle: ScheduleBundle?,
        campusItems: List<CampusItem>,
        nowDate: LocalDate = LocalDate.now(),
        nowTime: LocalTime = LocalTime.now(),
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): WidgetDayFeed {
        val todayCourses = if (bundle != null) {
            collectCoursesForDate(bundle, nowDate, nowDate, nowTime)
        } else {
            emptyList()
        }
        val hasActiveTodayCourse = todayCourses.any { it.status != WidgetClassStatus.FINISHED }
        val urgentTodos = collectUrgentTodos(campusItems, nowMillis, zone)

        if (!hasActiveTodayCourse && urgentTodos.isEmpty()) {
            val tomorrow = nowDate.plusDays(1)
            val tomorrowCourses = if (bundle != null) {
                collectCoursesForDate(bundle, tomorrow, nowDate, nowTime)
            } else {
                emptyList()
            }
            if (tomorrowCourses.isNotEmpty()) {
                return WidgetDayFeed(
                    isShowingTomorrow = true,
                    displayDate = tomorrow,
                    courses = tomorrowCourses,
                    todos = emptyList()
                )
            }
            return WidgetDayFeed(
                isShowingTomorrow = false,
                displayDate = nowDate,
                courses = emptyList(),
                todos = emptyList()
            )
        }

        return WidgetDayFeed(
            isShowingTomorrow = false,
            displayDate = nowDate,
            courses = todayCourses,
            todos = urgentTodos
        )
    }

    private const val DEFAULT_COURSE_COLOR_INT: Int = 0xFFFFCC99.toInt()

    /** 纯 Kotlin 十六进制颜色解析（支持 #RRGGBB 与 #AARRGGBB，不依赖 Android Color stub，便于 JVM 单测） */
    internal fun parseColorIntSafe(hex: String): Int {
        val cleaned = hex.trim().removePrefix("#")
        return when (cleaned.length) {
            6 -> cleaned.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() } ?: DEFAULT_COURSE_COLOR_INT
            8 -> cleaned.toLongOrNull(16)?.toInt() ?: DEFAULT_COURSE_COLOR_INT
            else -> DEFAULT_COURSE_COLOR_INT
        }
    }
}
