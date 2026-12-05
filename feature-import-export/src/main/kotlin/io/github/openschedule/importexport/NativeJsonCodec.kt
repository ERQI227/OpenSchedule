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
import java.time.OffsetDateTime

/** 本应用标准 JSON v1.0 文档结构 */
@Serializable
data class NativeScheduleDocument(
    val schemaVersion: String = CURRENT_SCHEMA_VERSION,
    val exportedAt: String = OffsetDateTime.now().toString(),
    val schedule: NativeScheduleMeta,
    val timeSlots: List<NativeTimeSlot> = emptyList(),
    val courses: List<NativeCourse> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = "1.0"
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

/** 本应用标准 JSON 编解码器（支持次版本未知字段忽略与主版本门禁） */
object NativeJsonCodec {
    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(bundle: ScheduleBundle): String {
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
            }
        )
        return prettyJson.encodeToString(doc)
    }

    fun decode(rawJson: String): Result<ScheduleBundle> = runCatching {
        val doc = prettyJson.decodeFromString<NativeScheduleDocument>(rawJson)
        val major = doc.schemaVersion.substringBefore('.').toIntOrNull()
            ?: error("schemaVersion 格式非法：${doc.schemaVersion}")
        if (major > NativeScheduleDocument.SUPPORTED_MAJOR_VERSION) {
            error("文件主版本(${doc.schemaVersion})高于当前应用支持版本(${NativeScheduleDocument.CURRENT_SCHEMA_VERSION})，请升级应用后重试")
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

        ScheduleBundle(
            schedule = ScheduleConfig(
                name = doc.schedule.name,
                startDate = doc.schedule.startDate,
                totalWeeks = doc.schedule.totalWeeks,
                weekStartDay = doc.schedule.weekStartDay,
                maxNodesPerDay = doc.schedule.maxNodesPerDay
            ),
            timeSlots = slots,
            courses = courses
        )
    }
}
