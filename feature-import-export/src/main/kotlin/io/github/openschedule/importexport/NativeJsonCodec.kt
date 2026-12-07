package io.github.openschedule.importexport

import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ScheduleAdjustment
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import io.github.openschedule.core.model.SessionSource
import io.github.openschedule.core.model.TimeSlot
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime

/** 本应用标准 JSON v1.2 文档结构（含课表、作息、调休、单节临时微调与待办通知，向后兼容 v1.0 / v1.1） */
@Serializable
data class NativeScheduleDocument(
    val schemaVersion: String = CURRENT_SCHEMA_VERSION,
    val exportedAt: String = OffsetDateTime.now().toString(),
    val schedule: NativeScheduleMeta,
    val timeSlots: List<NativeTimeSlot> = emptyList(),
    val courses: List<NativeCourse> = emptyList(),
    val adjustments: List<NativeAdjustment> = emptyList(),
    val courseOverrides: List<NativeCourseOverride> = emptyList(),
    val campusItems: List<NativeCampusItem> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = "1.2"
        const val SUPPORTED_MAJOR_VERSION = 1
    }
}

@Serializable
data class NativeScheduleMeta(
    val name: String,
    val startDate: String,
    val totalWeeks: Int,
    val weekStartDay: Int = 1,
    val maxNodesPerDay: Int = 12
)

@Serializable
data class NativeTimeSlot(
    val node: Int,
    val startTime: String,
    val endTime: String
)

@Serializable
data class NativeCourse(
    val courseId: String = "",
    val name: String,
    val teacher: String = "",
    val color: String = "",
    val credit: Double? = null,
    val note: String = "",
    val sessions: List<NativeSession> = emptyList()
)

@Serializable
data class NativeSession(
    val dayOfWeek: Int,
    val isCustomTime: Boolean = false,
    val startNode: Int? = null,
    val endNode: Int? = null,
    val customStartTime: String? = null,
    val customEndTime: String? = null,
    val weeks: List<Int>,
    val location: String = "",
    val teacher: String = ""
)

@Serializable
data class NativeAdjustment(
    val date: String,
    val type: String = AdjustmentType.HOLIDAY.name,
    val sourceDate: String? = null,
    val sourceDayOfWeek: Int? = null,
    val note: String = ""
)

@Serializable
data class NativeCourseOverride(
    val date: String,
    val type: String = CourseOverrideType.MODIFY_ONCE.name,
    val courseName: String,
    val targetStartNode: Int? = null,
    val targetEndNode: Int? = null,
    val isCustomTime: Boolean = false,
    val newStartNode: Int? = null,
    val newEndNode: Int? = null,
    val customStartTime: String? = null,
    val customEndTime: String? = null,
    val newLocation: String = "",
    val newTeacher: String = "",
    val color: String = "",
    val note: String = ""
)

@Serializable
data class NativeCampusItem(
    val category: String = CampusItemCategory.TODO.name,
    val courseName: String = "",
    val color: String = "#FFCC99",
    val title: String,
    val content: String = "",
    val dueAtMillis: Long? = null,
    val remindBeforeMinutes: Int = 0,
    val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null,
    val sourceText: String = "",
    val createdAtMillis: Long = 0L
)

/** 本应用标准 JSON 编解码器（支持次版本未知字段忽略与主版本门禁） */
object NativeJsonCodec {
    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun encode(
        bundle: ScheduleBundle,
        campusItems: List<CampusItem> = bundle.campusItems
    ): String {
        val doc = NativeScheduleDocument(
            schemaVersion = NativeScheduleDocument.CURRENT_SCHEMA_VERSION,
            schedule = NativeScheduleMeta(
                name = bundle.schedule.name,
                startDate = bundle.schedule.startDate,
                totalWeeks = bundle.schedule.totalWeeks,
                weekStartDay = bundle.schedule.weekStartDay,
                maxNodesPerDay = bundle.schedule.maxNodesPerDay
            ),
            timeSlots = bundle.timeSlots.map { NativeTimeSlot(it.node, it.startTime, it.endTime) },
            courses = bundle.courses.map { c ->
                NativeCourse(
                    courseId = c.courseId,
                    name = c.name,
                    teacher = c.teacher,
                    color = c.colorHex,
                    credit = c.credit,
                    note = c.note,
                    sessions = c.sessions.map { s ->
                        NativeSession(
                            dayOfWeek = s.dayOfWeek,
                            isCustomTime = s.isCustomTime,
                            startNode = s.startNode,
                            endNode = s.endNode,
                            customStartTime = s.customStartTime,
                            customEndTime = s.customEndTime,
                            weeks = s.weeks,
                            location = s.location,
                            teacher = s.teacherOverride
                        )
                    }
                )
            },
            adjustments = bundle.adjustments.map { a ->
                NativeAdjustment(
                    date = a.date,
                    type = a.type.name,
                    sourceDate = a.sourceDate,
                    sourceDayOfWeek = a.sourceDayOfWeek,
                    note = a.note
                )
            },
            courseOverrides = bundle.courseOverrides.map { o ->
                NativeCourseOverride(
                    date = o.date,
                    type = o.type.name,
                    courseName = o.courseName,
                    targetStartNode = o.targetStartNode,
                    targetEndNode = o.targetEndNode,
                    isCustomTime = o.isCustomTime,
                    newStartNode = o.newStartNode,
                    newEndNode = o.newEndNode,
                    customStartTime = o.customStartTime,
                    customEndTime = o.customEndTime,
                    newLocation = o.newLocation,
                    newTeacher = o.newTeacher,
                    color = o.colorHex,
                    note = o.note
                )
            },
            campusItems = campusItems.map { item ->
                NativeCampusItem(
                    category = item.category.name,
                    courseName = item.courseName,
                    color = item.colorHex,
                    title = item.title,
                    content = item.content,
                    dueAtMillis = item.dueAtMillis,
                    remindBeforeMinutes = item.remindBeforeMinutes,
                    isCompleted = item.isCompleted,
                    completedAtMillis = item.completedAtMillis,
                    sourceText = item.sourceText,
                    createdAtMillis = item.createdAtMillis
                )
            }
        )
        return prettyJson.encodeToString(doc)
    }

    fun decode(rawJson: String): Result<ScheduleBundle> = runCatching {
        val doc = prettyJson.decodeFromString<NativeScheduleDocument>(rawJson)
        val major = doc.schemaVersion.substringBefore('.').toIntOrNull()
            ?: error("schemaVersion 格式非法：${doc.schemaVersion}")
        if (major <= 0 || major > NativeScheduleDocument.SUPPORTED_MAJOR_VERSION) {
            error("文件主版本(${doc.schemaVersion})不受当前应用支持(${NativeScheduleDocument.CURRENT_SCHEMA_VERSION})，请检查文件或升级应用")
        }

        val slots = if (doc.timeSlots.isEmpty()) {
            DefaultTimeSlots.standard12().take(doc.schedule.maxNodesPerDay.coerceIn(1, 24))
        } else {
            doc.timeSlots.map { TimeSlot(it.node, it.startTime, it.endTime) }
        }

        val courses = doc.courses.map { c ->
            val resolvedColor = c.color.ifBlank { CoursePalette.pickForName(c.name) }
            Course(
                courseId = c.courseId,
                name = c.name,
                teacher = c.teacher,
                colorHex = resolvedColor,
                credit = c.credit,
                note = c.note,
                sessions = c.sessions.map { s ->
                    CourseSession(
                        dayOfWeek = s.dayOfWeek,
                        isCustomTime = s.isCustomTime,
                        startNode = s.startNode,
                        endNode = s.endNode,
                        customStartTime = s.customStartTime,
                        customEndTime = s.customEndTime,
                        weeks = s.weeks,
                        location = s.location,
                        teacherOverride = s.teacher,
                        source = SessionSource.JSON_NATIVE
                    )
                }
            )
        }

        val adjustments = doc.adjustments.mapNotNull { a ->
            val date = a.date.trim()
            if (date.isEmpty()) return@mapNotNull null
            ScheduleAdjustment(
                date = date,
                type = runCatching { AdjustmentType.valueOf(a.type.trim().uppercase()) }
                    .getOrDefault(AdjustmentType.HOLIDAY),
                sourceDate = a.sourceDate?.trim()?.takeIf { it.isNotEmpty() },
                sourceDayOfWeek = a.sourceDayOfWeek?.coerceIn(1, 7),
                note = a.note.trim()
            )
        }

        val nowMillis = System.currentTimeMillis()
        val campusItems = doc.campusItems.mapNotNull { item ->
            val title = item.title.trim()
            if (title.isEmpty()) return@mapNotNull null
            CampusItem(
                category = runCatching { CampusItemCategory.valueOf(item.category.trim().uppercase()) }
                    .getOrDefault(CampusItemCategory.TODO),
                courseName = item.courseName.trim(),
                colorHex = if (CoursePalette.isValidHexColor(item.color)) item.color else "#FFCC99",
                title = title,
                content = item.content.trim(),
                dueAtMillis = item.dueAtMillis,
                remindBeforeMinutes = item.remindBeforeMinutes.coerceAtLeast(0),
                isCompleted = item.isCompleted,
                completedAtMillis = item.completedAtMillis,
                sourceText = item.sourceText.trim(),
                createdAtMillis = item.createdAtMillis.takeIf { it > 0L } ?: nowMillis
            )
        }

        val courseOverrides = doc.courseOverrides.mapNotNull { o ->
            val date = o.date.trim()
            val courseName = o.courseName.trim()
            if (date.isEmpty() || courseName.isEmpty()) return@mapNotNull null
            CourseOverride(
                date = date,
                type = runCatching { CourseOverrideType.valueOf(o.type.trim().uppercase()) }
                    .getOrDefault(CourseOverrideType.MODIFY_ONCE),
                courseName = courseName,
                targetStartNode = o.targetStartNode,
                targetEndNode = o.targetEndNode,
                isCustomTime = o.isCustomTime,
                newStartNode = o.newStartNode,
                newEndNode = o.newEndNode,
                customStartTime = o.customStartTime?.trim()?.takeIf { it.isNotEmpty() },
                customEndTime = o.customEndTime?.trim()?.takeIf { it.isNotEmpty() },
                newLocation = o.newLocation.trim(),
                newTeacher = o.newTeacher.trim(),
                colorHex = if (CoursePalette.isValidHexColor(o.color)) o.color else "",
                note = o.note.trim()
            )
        }

        ScheduleBundle(
            schedule = ScheduleConfig(
                name = doc.schedule.name,
                startDate = doc.schedule.startDate,
                totalWeeks = doc.schedule.totalWeeks,
                weekStartDay = doc.schedule.weekStartDay,
                maxNodesPerDay = doc.schedule.maxNodesPerDay
            ),
            timeSlots = slots,
            courses = courses,
            adjustments = adjustments,
            campusItems = campusItems,
            courseOverrides = courseOverrides
        )
    }
}
