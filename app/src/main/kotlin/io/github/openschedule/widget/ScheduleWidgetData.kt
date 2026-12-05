package io.github.openschedule.widget

import android.graphics.Color
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.WeekUtils
import java.time.LocalDate
import java.time.LocalTime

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
        val weekIndex = WeekUtils.currentWeekIndex(
            startDateStr = bundle.schedule.startDate,
            today = targetDate,
            totalWeeks = bundle.schedule.totalWeeks
        )
        val dayOfWeek = targetDate.dayOfWeek.value
        val slotByNode = bundle.timeSlots.associateBy { it.node }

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

        val rawList = mutableListOf<WidgetCourseItem>()
        for (course in bundle.courses) {
            val colorInt = colorByCourseId[course.id] ?: Color.parseColor("#FFCC99")
            for (session in course.sessions) {
                if (session.dayOfWeek != dayOfWeek) continue
                if (!session.isActiveInWeek(weekIndex)) continue

                val startStr = if (session.isCustomTime) {
                    session.customStartTime ?: "08:00"
                } else {
                    slotByNode[session.startNode ?: 1]?.startTime ?: "08:00"
                }
                val endStr = if (session.isCustomTime) {
                    session.customEndTime ?: "09:40"
                } else {
                    slotByNode[session.endNode ?: (session.startNode ?: 1)]?.endTime ?: startStr
                }
                val startTime = runCatching { LocalTime.parse(startStr) }.getOrDefault(LocalTime.of(8, 0))
                val endTime = runCatching { LocalTime.parse(endStr) }.getOrDefault(startTime.plusMinutes(45))

                val teacher = session.teacherOverride.ifBlank { course.teacher }
                val timeSummary = if (session.isCustomTime) {
                    "$startStr-$endStr"
                } else {
                    "${session.timeLabel()} · $startStr-$endStr"
                }

                rawList += WidgetCourseItem(
                    courseName = course.name,
                    colorInt = colorInt,
                    timeSummary = timeSummary,
                    location = session.location.trim(),
                    teacher = teacher.trim(),
                    status = WidgetClassStatus.UPCOMING,
                    startTime = startTime,
                    endTime = endTime
                )
            }
        }

        val sorted = rawList.sortedBy { it.startTime }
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
                colorInt = Color.parseColor("#93C5FD")
            )
        }

        val currentWeek = WeekUtils.currentWeekIndex(
            startDateStr = bundle.schedule.startDate,
            today = nowDate,
            totalWeeks = bundle.schedule.totalWeeks
        )
        val weekLabel = "第${currentWeek}周"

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
                weekLabel = weekLabel,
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
            colorInt = Color.parseColor("#A7F3D0")
        )
    }

    private fun parseColorIntSafe(hex: String): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor("#FFCC99"))
}
