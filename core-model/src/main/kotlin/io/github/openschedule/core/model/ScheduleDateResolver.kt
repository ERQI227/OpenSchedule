package io.github.openschedule.core.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 指定自然日经调休/放假规则解析后的排课上下文 */
data class ResolvedScheduleDay(
    val date: LocalDate,
    val isHoliday: Boolean,
    val adjustment: ScheduleAdjustment?,
    val effectiveWeek: Int,
    val effectiveDayOfWeek: Int,
    /** 短徽标（如「休」「补周一」），用于周课表表头和长图 */
    val badgeLabel: String?,
    /** 完整提示文案（如「国庆放假 · 当日停课」），用于今日课表与横幅 */
    val detailLabel: String?
)

/** 解析后的单条当日生效课程（已结合调休、节次时间与自定义时间） */
data class ResolvedCourseSession(
    val course: Course,
    val session: CourseSession,
    val startTimeStr: String,
    val endTimeStr: String,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val teacher: String,
    val location: String
)

/**
 * 全应用统一的日期排课解析器（Single Source of Truth）：
 * 周课表、今日课表、桌面小组件、课前/早晚提醒、.ics 日历导出、课表长图均共用此处逻辑，
 * 保证「放假停课」与「调休补课」一次配置、处处严格一致。
 */
object ScheduleDateResolver {

    /** 计算指定学期第 [week] 周中，星期 [dayOfWeek]（1=周一..7=周日）对应的自然日 */
    fun dateForWeekAndDay(schedule: ScheduleConfig, week: Int, dayOfWeek: Int): LocalDate? {
        val start = runCatching { LocalDate.parse(schedule.startDate) }.getOrNull() ?: return null
        val startDow = start.dayOfWeek.value // 1..7
        // 开学第一周的周一基准日期
        val week1Monday = start.minusDays((startDow - 1).toLong())
        val safeWeek = week.coerceAtLeast(1)
        val safeDow = dayOfWeek.coerceIn(1, 7)
        val offsetDays = if (schedule.weekStartDay == 7 && safeDow == 7) {
            // 若以周日为每周第一天，周日处于该周最前一天（比周一早 1 天）
            (safeWeek - 1L) * 7L - 1L
        } else {
            (safeWeek - 1L) * 7L + (safeDow - 1L)
        }
        return week1Monday.plusDays(offsetDays)
    }

    /** 计算某自然日在当前学期中的原始周次（未夹逼，便于判断是否在学期范围内） */
    fun rawWeekIndex(startDateStr: String, date: LocalDate): Int? {
        val start = runCatching { LocalDate.parse(startDateStr) }.getOrNull() ?: return null
        val startDow = start.dayOfWeek.value
        val week1Monday = start.minusDays((startDow - 1).toLong())
        val days = ChronoUnit.DAYS.between(week1Monday, date)
        return Math.floorDiv(days, 7L).toInt() + 1
    }

    /** 解析某自然日的放假/调休状态与实际应上的周次/星期几 */
    fun resolveDay(bundle: ScheduleBundle, date: LocalDate): ResolvedScheduleDay {
        val dateStr = date.toString()
        val adjustment = bundle.adjustments.firstOrNull { it.date == dateStr }
        val normalWeek = WeekUtils.currentWeekIndex(
            startDateStr = bundle.schedule.startDate,
            today = date,
            totalWeeks = bundle.schedule.totalWeeks
        )
        val normalDow = date.dayOfWeek.value

        if (adjustment == null) {
            return ResolvedScheduleDay(
                date = date,
                isHoliday = false,
                adjustment = null,
                effectiveWeek = normalWeek,
                effectiveDayOfWeek = normalDow,
                badgeLabel = null,
                detailLabel = null
            )
        }

        return when (adjustment.type) {
            AdjustmentType.HOLIDAY -> {
                val notePrefix = adjustment.note.trim().ifBlank { "节假日放假" }
                ResolvedScheduleDay(
                    date = date,
                    isHoliday = true,
                    adjustment = adjustment,
                    effectiveWeek = normalWeek,
                    effectiveDayOfWeek = normalDow,
                    badgeLabel = "休",
                    detailLabel = "$notePrefix · 当日停课"
                )
            }

            AdjustmentType.SWAP_DAY -> {
                val parsedSource = adjustment.sourceDate
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val effectiveWeek = if (parsedSource != null) {
                    WeekUtils.currentWeekIndex(
                        startDateStr = bundle.schedule.startDate,
                        today = parsedSource,
                        totalWeeks = bundle.schedule.totalWeeks
                    )
                } else {
                    normalWeek
                }
                val effectiveDow = parsedSource?.dayOfWeek?.value
                    ?: adjustment.sourceDayOfWeek?.coerceIn(1, 7)
                    ?: normalDow
                val dowName = WeekUtils.dayOfWeekName(effectiveDow)
                val shortDow = dowName.removePrefix("周")
                val notePrefix = adjustment.note.trim().ifBlank { "调休补课" }
                val sourceDesc = if (parsedSource != null) {
                    "${parsedSource.monthValue}/${parsedSource.dayOfMonth}（第${effectiveWeek}周${dowName}）"
                } else {
                    "第${effectiveWeek}周${dowName}"
                }
                ResolvedScheduleDay(
                    date = date,
                    isHoliday = false,
                    adjustment = adjustment,
                    effectiveWeek = effectiveWeek,
                    effectiveDayOfWeek = effectiveDow,
                    badgeLabel = "补$shortDow",
                    detailLabel = "$notePrefix · 改上${sourceDesc}课程"
                )
            }
        }
    }

    /** 获取指定自然日实际生效的全部课程（已应用放假停课与调休补课，按上课时间升序排列） */
    fun activeSessionsForDate(
        bundle: ScheduleBundle,
        date: LocalDate,
        respectCurrentWeek: Boolean = true
    ): List<ResolvedCourseSession> {
        val resolved = resolveDay(bundle, date)
        if (resolved.isHoliday) return emptyList()

        val slotByNode = bundle.timeSlots.associateBy { it.node }
        val result = mutableListOf<ResolvedCourseSession>()
        for (course in bundle.courses) {
            for (session in course.sessions) {
                if (session.dayOfWeek != resolved.effectiveDayOfWeek) continue
                if (respectCurrentWeek && !session.isActiveInWeek(resolved.effectiveWeek)) continue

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

                result += ResolvedCourseSession(
                    course = course,
                    session = session,
                    startTimeStr = startStr,
                    endTimeStr = endStr,
                    startTime = startTime,
                    endTime = endTime,
                    teacher = session.teacherOverride.ifBlank { course.teacher }.trim(),
                    location = session.location.trim()
                )
            }
        }
        return result.sortedWith(compareBy<ResolvedCourseSession> { it.startTime }.thenBy { it.course.name })
    }
}
