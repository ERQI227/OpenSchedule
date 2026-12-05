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
 * 拾光课程表（ShiGuangSchedule）课程元素模型（CourseJsonModel）
 * 兼容 Bridge 扁平导出数组与完整备份包中的 courses 元素（允许字段显式为 null）
 */
@Serializable
data class ShiGuangCourseDto(
    val id: String? = null,
    val name: String,
    val teacher: String? = null,
    val position: String? = null,
    val day: Int,
    val startSection: Int? = null,
    val endSection: Int? = null,
    val color: Int? = null,
    val weeks: List<Int> = emptyList(),
    val isCustomTime: Boolean = false,
    val customStartTime: String? = null,
    val customEndTime: String? = null,
    val remark: String? = null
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

/**
 * 拾光课程表整表备份配置项（config）
 */
@Serializable
data class ShiGuangConfigDto(
    val semesterStartDate: String? = null,
    val semesterTotalWeeks: Int? = null,
    val defaultClassDuration: Int? = null,
    val defaultBreakDuration: Int? = null,
    val firstDayOfWeek: Int? = null
)

/**
 * 拾光课程表完整备份 JSON 文档结构：{ courses, timeSlots, config }
 */
@Serializable
data class ShiGuangBackupDocument(
    val courses: List<ShiGuangCourseDto> = emptyList(),
    val timeSlots: List<ShiGuangTimeSlotDto> = emptyList(),
    val config: ShiGuangConfigDto? = null
)

/** 拾光课程表双向无损适配转换器（支持完整备份包 + 扁平课程数组 + 作息时间数组） */
object ShiGuangAdapter {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** 解析拾光完整备份包：{ courses, timeSlots, config } */
    fun decodeBackupDocument(
        rawJson: String,
        fallbackSchedule: ScheduleConfig
    ): Result<ScheduleBundle> = runCatching {
        val doc = json.decodeFromString<ShiGuangBackupDocument>(rawJson)
        val parsedSlots = doc.timeSlots
            .sortedBy { it.number }
            .map { TimeSlot(it.number, it.startTime, it.endTime) }

        val maxWeekInCourses = doc.courses.flatMap { it.weeks }.maxOrNull() ?: 0
        val maxNodeInCourses = doc.courses
            .filterNot { it.isCustomTime }
            .mapNotNull { it.endSection }
            .maxOrNull() ?: 0
        val maxNodeInSlots = parsedSlots.maxOfOrNull { it.node } ?: 0

        val cfg = doc.config
        val resolvedStartDate = cfg?.semesterStartDate?.takeIf { it.isNotBlank() } ?: fallbackSchedule.startDate
        val resolvedTotalWeeks = maxOf(
            cfg?.semesterTotalWeeks ?: fallbackSchedule.totalWeeks,
            maxWeekInCourses
        ).coerceIn(1, 30)
        val resolvedWeekStart = when (cfg?.firstDayOfWeek) {
            7 -> 7
            1 -> 1
            else -> fallbackSchedule.weekStartDay
        }
        val resolvedMaxNodes = maxOf(
            maxNodeInSlots,
            maxNodeInCourses,
            if (parsedSlots.isNotEmpty()) parsedSlots.size else fallbackSchedule.maxNodesPerDay
        ).coerceIn(1, 24)

        val resolvedSchedule = fallbackSchedule.copy(
            startDate = resolvedStartDate,
            totalWeeks = resolvedTotalWeeks,
            weekStartDay = resolvedWeekStart,
            maxNodesPerDay = resolvedMaxNodes
        )

        val courses = aggregateCourses(doc.courses)
        val finalSlots = parsedSlots.ifEmpty { DefaultTimeSlots.standard12().take(resolvedMaxNodes) }

        ScheduleBundle(
            schedule = resolvedSchedule,
            timeSlots = finalSlots,
            courses = courses
        )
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
            totalWeeks = maxOf(fallbackSchedule.totalWeeks, maxWeekInFile).coerceIn(1, 30),
            maxNodesPerDay = maxOf(fallbackSchedule.maxNodesPerDay, maxNodeInFile).coerceIn(1, 24)
        )

        ScheduleBundle(
            schedule = adjustedSchedule,
            timeSlots = DefaultTimeSlots.standard12().take(adjustedSchedule.maxNodesPerDay),
            courses = aggregateCourses(dtos)
        )
    }

    /** 解析拾光作息时间数组 */
    fun decodeTimeSlots(rawJson: String): Result<List<TimeSlot>> = runCatching {
        val dtos = json.decodeFromString<List<ShiGuangTimeSlotDto>>(rawJson)
        dtos.sortedBy { it.number }.map { TimeSlot(it.number, it.startTime, it.endTime) }
    }

    /** 将本应用课表导出为拾光完整备份包格式（含 courses + timeSlots + config，可直接导回拾光 App） */
    fun encodeBackupDocument(bundle: ScheduleBundle): String {
        val doc = ShiGuangBackupDocument(
            courses = flattenCourses(bundle),
            timeSlots = bundle.timeSlots.sortedBy { it.node }.map {
                ShiGuangTimeSlotDto(number = it.node, startTime = it.startTime, endTime = it.endTime)
            },
            config = ShiGuangConfigDto(
                semesterStartDate = bundle.schedule.startDate,
                semesterTotalWeeks = bundle.schedule.totalWeeks,
                defaultClassDuration = 45,
                defaultBreakDuration = 10,
                firstDayOfWeek = bundle.schedule.weekStartDay
            )
        )
        return json.encodeToString(doc)
    }

    /** 将本应用课表导出为拾光扁平课程数组（CourseJsonModel[]） */
    fun encodeCourses(bundle: ScheduleBundle): String =
        json.encodeToString(flattenCourses(bundle))

    /** 将本应用作息时间表导出为拾光 TimeSlotJsonModel[] */
    fun encodeTimeSlots(timeSlots: List<TimeSlot>): String {
        val list = timeSlots.sortedBy { it.node }.map {
            ShiGuangTimeSlotDto(number = it.node, startTime = it.startTime, endTime = it.endTime)
        }
        return json.encodeToString(list)
    }

    private fun aggregateCourses(dtos: List<ShiGuangCourseDto>): List<Course> {
        val grouped = dtos.groupBy { it.name.trim() }
        val usedColors = mutableSetOf<String>()
        return grouped.map { (courseName, items) ->
            val distinctTeachers = items
                .map { it.teacher.orEmpty().trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val commonTeacher = if (distinctTeachers.size == 1) distinctTeachers.first() else ""

            val colorIndex = items.firstNotNullOfOrNull { it.color }
            val resolvedColor = CoursePalette.pickDistinct(usedColors, preferredIndex = colorIndex)

            val mergedRemarks = items
                .mapNotNull { it.remark?.trim()?.takeIf { r -> r.isNotEmpty() } }
                .distinct()
                .joinToString("\n")

            val sessions = items.map { dto ->
                val itemTeacher = dto.teacher.orEmpty().trim()
                val teacherOverride = if (commonTeacher.isEmpty()) itemTeacher else ""
                CourseSession(
                    dayOfWeek = dto.day,
                    isCustomTime = dto.isCustomTime,
                    startNode = if (dto.isCustomTime) null else dto.startSection,
                    endNode = if (dto.isCustomTime) null else dto.endSection,
                    customStartTime = if (dto.isCustomTime) dto.customStartTime else null,
                    customEndTime = if (dto.isCustomTime) dto.customEndTime else null,
                    weeks = dto.weeks,
                    location = dto.position.orEmpty().trim(),
                    teacherOverride = teacherOverride,
                    source = SessionSource.JSON_SHIGUANG
                )
            }

            Course(
                name = courseName,
                teacher = commonTeacher,
                colorHex = resolvedColor,
                note = mergedRemarks,
                sessions = sessions
            )
        }
    }

    private fun flattenCourses(bundle: ScheduleBundle): List<ShiGuangCourseDto> {
        return bundle.courses.flatMap { course ->
            val colorIdx = CoursePalette.colors.indexOf(course.colorHex).takeIf { it >= 0 }
            course.sessions.map { s ->
                ShiGuangCourseDto(
                    name = course.name,
                    teacher = s.teacherOverride.ifBlank { course.teacher },
                    position = s.location,
                    day = s.dayOfWeek,
                    startSection = if (s.isCustomTime) null else s.startNode,
                    endSection = if (s.isCustomTime) null else s.endNode,
                    color = colorIdx,
                    weeks = s.weeks.distinct().sorted(),
                    isCustomTime = s.isCustomTime,
                    customStartTime = if (s.isCustomTime) s.customStartTime else null,
                    customEndTime = if (s.isCustomTime) s.customEndTime else null,
                    remark = course.note.ifBlank { null }
                )
            }
        }
    }
}
