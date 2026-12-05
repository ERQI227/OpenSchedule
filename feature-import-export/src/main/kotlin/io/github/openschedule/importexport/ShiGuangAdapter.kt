package io.github.openschedule.importexport

import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.SessionSource
import io.github.openschedule.core.model.TimeSlot
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 拾光课程表（ShiGuangSchedule）标准课程数组元素模型（CourseJsonModel）
 * 对齐开源仓库 shiguang_warehouse Bridge / 导出格式规范
 */
@Serializable
data class ShiGuangCourseDto(
    val name: String,
    val teacher: String = "",
    val position: String = "",
    val day: Int,
    val startSection: Int? = null,
    val endSection: Int? = null,
    val weeks: List<Int> = emptyList(),
    val isCustomTime: Boolean = false,
    val customStartTime: String? = null,
    val customEndTime: String? = null
)

/**
 * 拾光课程表预设作息时间段模型（TimeSlotJsonModel）
 */
@Serializable
data class ShiGuangTimeSlotDto(
    val number: Int,
    val startTime: String,
    val endTime: String
)

/** 拾光课程表双向无损适配转换器 */
object ShiGuangAdapter {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /** 将拾光扁平课程数组导入并按课程名聚合为本应用领域模型 */
    fun decodeCourses(
        rawJson: String,
        fallbackSchedule: ScheduleConfig
    ): Result<ScheduleBundle> = runCatching {
        val dtos = json.decodeFromString<List<ShiGuangCourseDto>>(rawJson)

        val maxWeekInFile = dtos.flatMap { it.weeks }.maxOrNull() ?: fallbackSchedule.totalWeeks
        val maxNodeInFile = dtos
            .filterNot { it.isCustomTime }
            .mapNotNull { it.endSection }
            .maxOrNull() ?: fallbackSchedule.maxNodesPerDay

        val adjustedSchedule = fallbackSchedule.copy(
            totalWeeks = maxOf(fallbackSchedule.totalWeeks, maxWeekInFile).coerceAtMost(30),
            maxNodesPerDay = maxOf(fallbackSchedule.maxNodesPerDay, maxNodeInFile).coerceAtMost(24)
        )

        // 按课程名聚合为 Course + 多条 CourseSession，避免全局课程列表重复
        val grouped = dtos.groupBy { it.name.trim() }
        val courses = grouped.map { (courseName, items) ->
            val distinctTeachers = items.map { it.teacher.trim() }.filter { it.isNotBlank() }.distinct()
            val commonTeacher = if (distinctTeachers.size == 1) distinctTeachers.first() else ""

            val sessions = items.map { dto ->
                val teacherOverride = if (commonTeacher.isEmpty()) dto.teacher.trim() else ""
                CourseSession(
                    dayOfWeek = dto.day,
                    isCustomTime = dto.isCustomTime,
                    startNode = if (dto.isCustomTime) null else dto.startSection,
                    endNode = if (dto.isCustomTime) null else dto.endSection,
                    customStartTime = if (dto.isCustomTime) dto.customStartTime else null,
                    customEndTime = if (dto.isCustomTime) dto.customEndTime else null,
                    weeks = dto.weeks,
                    location = dto.position.trim(),
                    teacherOverride = teacherOverride,
                    source = SessionSource.JSON_SHIGUANG
                )
            }

            Course(
                name = courseName,
                teacher = commonTeacher,
                colorHex = CoursePalette.pickForName(courseName),
                sessions = sessions
            )
        }

        ScheduleBundle(
            schedule = adjustedSchedule,
            timeSlots = DefaultTimeSlots.standard12().take(adjustedSchedule.maxNodesPerDay),
            courses = courses
        )
    }

    /** 解析拾光作息时间数组 */
    fun decodeTimeSlots(rawJson: String): Result<List<TimeSlot>> = runCatching {
        val dtos = json.decodeFromString<List<ShiGuangTimeSlotDto>>(rawJson)
        dtos.sortedBy { it.number }.map { TimeSlot(it.number, it.startTime, it.endTime) }
    }

    /** 将本应用课表导出为拾光课程表兼容 JSON 数组 */
    fun encodeCourses(bundle: ScheduleBundle): String {
        val flatList = bundle.courses.flatMap { course ->
            course.sessions.map { s ->
                ShiGuangCourseDto(
                    name = course.name,
                    teacher = s.teacherOverride.ifBlank { course.teacher },
                    position = s.location,
                    day = s.dayOfWeek,
                    startSection = if (s.isCustomTime) null else s.startNode,
                    endSection = if (s.isCustomTime) null else s.endNode,
                    weeks = s.weeks.distinct().sorted(),
                    isCustomTime = s.isCustomTime,
                    customStartTime = if (s.isCustomTime) s.customStartTime else null,
                    customEndTime = if (s.isCustomTime) s.customEndTime else null
                )
            }
        }
        return json.encodeToString(flatList)
    }

    /** 将本应用作息时间表导出为拾光 TimeSlotJsonModel[] */
    fun encodeTimeSlots(timeSlots: List<TimeSlot>): String {
        val list = timeSlots.sortedBy { it.node }.map {
            ShiGuangTimeSlotDto(number = it.node, startTime = it.startTime, endTime = it.endTime)
        }
        return json.encodeToString(list)
    }
}
