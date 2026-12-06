package io.github.openschedule.core.model

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 排课数据来源标记 */
@Serializable
enum class SessionSource {
    MANUAL,
    OCR_LOCAL,
    OCR_REMOTE_API,
    JSON_NATIVE,
    JSON_SHIGUANG
}

/** 课表导入策略 */
enum class ImportStrategy {
    /** 新建为独立课表（默认推荐，无损） */
    NEW_SCHEDULE,
    /** 合并至当前课表（自动去重完全重复项，保留冲突标记） */
    MERGE_CURRENT,
    /** 覆盖当前课表全部课程（高风险，需二次确认） */
    REPLACE_CURRENT
}

/** 课表/学期配置 */
@Serializable
data class ScheduleConfig(
    val id: Long = 0L,
    val name: String,
    /** 开学第一周周一日期，格式 YYYY-MM-DD */
    val startDate: String,
    val totalWeeks: Int = 20,
    /** 一周起始日：1 = 周一，7 = 周日 */
    val weekStartDay: Int = 1,
    val maxNodesPerDay: Int = 12,
    val isCurrent: Boolean = false
)

/** 作息时间段（与课表绑定） */
@Serializable
data class TimeSlot(
    val node: Int,
    /** 上课时间，24小时制 HH:mm */
    val startTime: String,
    /** 下课时间，24小时制 HH:mm */
    val endTime: String
)

/** 课程主实体（1 门课可拥有多条排课安排） */
@Serializable
data class Course(
    val id: Long = 0L,
    val courseId: String = "",
    val name: String,
    val teacher: String = "",
    val colorHex: String = CoursePalette.pickForName(name),
    val credit: Double? = null,
    val note: String = "",
    val sessions: List<CourseSession> = emptyList()
)

/** 具体排课条目，同时兼容按节次与拾光课程表的自定义起止时间 */
@Serializable
data class CourseSession(
    val id: Long = 0L,
    /** 星期几：1 = 周一 .. 7 = 周日 */
    val dayOfWeek: Int,
    val isCustomTime: Boolean = false,
    val startNode: Int? = null,
    val endNode: Int? = null,
    val customStartTime: String? = null,
    val customEndTime: String? = null,
    /** 显式升序去重周次数组，例如 [1, 3, 5, 7] */
    val weeks: List<Int>,
    val location: String = "",
    /** 排课级教师覆写，为空时继承所属 Course.teacher */
    val teacherOverride: String = "",
    val source: SessionSource = SessionSource.MANUAL
) {
    /** 校验该排课在某一周是否上课 */
    fun isActiveInWeek(week: Int): Boolean = weeks.contains(week)

    /** 获取实际显示的节次范围描述 */
    fun timeLabel(): String = if (isCustomTime) {
        "${customStartTime.orEmpty()}-${customEndTime.orEmpty()}"
    } else {
        val s = startNode ?: 1
        val e = endNode ?: s
        if (s == e) "第${s}节" else "第${s}-${e}节"
    }
}

/** 节假日/调休类型 */
@Serializable
enum class AdjustmentType {
    /** 放假停课：当天所有课程自动隐藏/不提醒 */
    HOLIDAY,
    /** 调休补课：当天改上指定原日期或指定星期的课程 */
    SWAP_DAY
}

/** 单日节假日放假或调休补课规则 */
@Serializable
data class ScheduleAdjustment(
    val id: Long = 0L,
    /** 生效日期，格式 YYYY-MM-DD */
    val date: String,
    val type: AdjustmentType = AdjustmentType.HOLIDAY,
    /** 当 type == SWAP_DAY 时，被补课的原日期（YYYY-MM-DD），可精确继承原日期所属周次与单双周 */
    val sourceDate: String? = null,
    /** 当 sourceDate 为空时，按当前周的星期几（1 = 周一 .. 7 = 周日）补课 */
    val sourceDayOfWeek: Int? = null,
    /** 备注，如「国庆放假」「五一调休补周一」 */
    val note: String = ""
)

/** 整张课表聚合快照（用于渲染、导入预览与备份导出） */
@Serializable
data class ScheduleBundle(
    val schedule: ScheduleConfig,
    val timeSlots: List<TimeSlot> = DefaultTimeSlots.standard12(),
    val courses: List<Course> = emptyList(),
    val adjustments: List<ScheduleAdjustment> = emptyList(),
    val campusItems: List<CampusItem> = emptyList()
)

/** 预设高校 12 节标准作息模板 */
object DefaultTimeSlots {
    fun standard12(): List<TimeSlot> = listOf(
        TimeSlot(1, "08:00", "08:45"),
        TimeSlot(2, "08:55", "09:40"),
        TimeSlot(3, "10:00", "10:45"),
        TimeSlot(4, "10:55", "11:40"),
        TimeSlot(5, "14:00", "14:45"),
        TimeSlot(6, "14:55", "15:40"),
        TimeSlot(7, "16:00", "16:45"),
        TimeSlot(8, "16:55", "17:40"),
        TimeSlot(9, "19:00", "19:45"),
        TimeSlot(10, "19:55", "20:40"),
        TimeSlot(11, "20:50", "21:35"),
        TimeSlot(12, "21:45", "22:30")
    )
}

/** 柔和马卡龙课程调色板（浅底深字高可读性，支持一课一色不撞色分配） */
object CoursePalette {
    val colors = listOf(
        "#FFCC99", // 0 暖蜜桃橙
        "#FFE899", // 1 奶油柠檬黄
        "#E6FF99", // 2 嫩青草黄绿
        "#C4FF99", // 3 清新牛油果绿
        "#99FFB8", // 4 薄荷青绿
        "#99FFE6", // 5 冰川薄荷蓝
        "#99E6FF", // 6 天空蔚蓝
        "#99C8FF", // 7 晴空浅蓝
        "#C2C2FF", // 8 雾霾浅蓝紫
        "#FF99E6", // 9 樱花粉紫
        "#FFB3D9", // 10 草莓浅粉
        "#FFB8B8", // 11 珊瑚蜜粉
        "#DFC2FF", // 12 淡薰衣草紫
        "#FFE0B8", // 13 杏仁奶黄
        "#C8F5D4", // 14 浅青柠绿
        "#B8E8FC"  // 15 柔雾天青
    )

    /** 兼容旧版 v0.1.x 饱和色，用于自动升级为柔和马卡龙色 */
    val legacyColors = setOf(
        "#3B82F6", "#10B981", "#F59E0B", "#EF4444",
        "#8B5CF6", "#06B6D4", "#EC4899", "#6366F1",
        "#14B8A6", "#F97316", "#84CC16", "#0EA5E9"
    )

    fun isLegacyColor(hex: String): Boolean = legacyColors.contains(hex.uppercase())

    fun pickForName(name: String): String {
        val index = (name.hashCode() and 0x7fffffff) % colors.size
        return colors[index]
    }

    /**
     * 一课一色分配器：优先使用指定索引（若未被占用），否则顺序挑选第一个未使用的马卡龙色，
     * 仅当课程数超过 16 门时才循环复用。
     */
    fun pickDistinct(usedColors: MutableSet<String>, preferredIndex: Int? = null): String {
        if (preferredIndex != null && preferredIndex >= 0) {
            val preferred = colors[preferredIndex % colors.size]
            if (usedColors.add(preferred)) return preferred
        }
        val unused = colors.firstOrNull { it !in usedColors }
        val chosen = unused ?: colors[usedColors.size % colors.size]
        usedColors.add(chosen)
        return chosen
    }

    fun isValidHexColor(value: String): Boolean {
        return Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$").matches(value)
    }
}

/** 周次与日期计算工具 */
object WeekUtils {
    private val weekdayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun dayOfWeekName(dayOfWeek: Int): String =
        weekdayNames.getOrElse(dayOfWeek - 1) { "周$dayOfWeek" }

    /**
     * 将显式周次列表格式化为简洁中文描述，例如：
     * [1,2,3,4] -> "1-4周"
     * [1,3,5,7] -> "1-7周(单)"
     * [2,4,6,8] -> "2-8周(双)"
     */
    fun formatWeeks(rawWeeks: List<Int>): String {
        val sorted = rawWeeks.distinct().sorted()
        if (sorted.isEmpty()) return "未设周次"
        if (sorted.size == 1) return "第${sorted.first()}周"

        val isAllOdd = sorted.all { it % 2 == 1 }
        val isAllEven = sorted.all { it % 2 == 0 }
        val isStepTwo = sorted.zipWithNext().all { (a, b) -> b - a == 2 }
        if (isStepTwo && (isAllOdd || isAllEven)) {
            val tag = if (isAllOdd) "单" else "双"
            return "${sorted.first()}-${sorted.last()}周($tag)"
        }

        val segments = mutableListOf<String>()
        var start = sorted.first()
        var prev = start
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                segments.add(if (start == prev) "$start" else "$start-$prev")
                start = cur
                prev = cur
            }
        }
        segments.add(if (start == prev) "$start" else "$start-$prev")
        return "${segments.joinToString(",")}周"
    }

    /** 根据开学第一周周一日期计算指定日期属于第几周（最小返回 1） */
    fun currentWeekIndex(startDateStr: String, today: LocalDate = LocalDate.now(), totalWeeks: Int = 20): Int {
        val start = runCatching { LocalDate.parse(startDateStr) }.getOrNull() ?: return 1
        val days = ChronoUnit.DAYS.between(start, today)
        val week = (days / 7L).toInt() + 1
        return week.coerceIn(1, totalWeeks.coerceAtLeast(1))
    }
}
