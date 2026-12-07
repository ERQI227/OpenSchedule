package io.github.openschedule.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    @ColumnInfo(name = "start_date") val startDate: String,
    @ColumnInfo(name = "total_weeks") val totalWeeks: Int,
    @ColumnInfo(name = "week_start_day") val weekStartDay: Int,
    @ColumnInfo(name = "max_nodes_per_day") val maxNodesPerDay: Int,
    @ColumnInfo(name = "is_current") val isCurrent: Boolean,
    @ColumnInfo(name = "ui_config_json") val uiConfigJson: String? = null
)

@Entity(
    tableName = "time_slots",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["schedule_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["schedule_id", "node"], unique = true)]
)
data class TimeSlotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "schedule_id") val scheduleId: Long,
    val node: Int,
    @ColumnInfo(name = "start_time") val startTime: String,
    @ColumnInfo(name = "end_time") val endTime: String
)

@Entity(
    tableName = "courses",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["schedule_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["schedule_id"])]
)
data class CourseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "schedule_id") val scheduleId: Long,
    @ColumnInfo(name = "course_uid") val courseUid: String,
    val name: String,
    @ColumnInfo(name = "default_teacher") val defaultTeacher: String,
    @ColumnInfo(name = "color_hex") val colorHex: String,
    val credit: Double?,
    val note: String
)

@Entity(
    tableName = "course_sessions",
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["course_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["course_id"]), Index(value = ["day_of_week"])]
)
data class CourseSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "course_id") val courseId: Long,
    @ColumnInfo(name = "day_of_week") val dayOfWeek: Int,
    @ColumnInfo(name = "is_custom_time") val isCustomTime: Boolean,
    @ColumnInfo(name = "start_node") val startNode: Int?,
    @ColumnInfo(name = "end_node") val endNode: Int?,
    @ColumnInfo(name = "custom_start_time") val customStartTime: String?,
    @ColumnInfo(name = "custom_end_time") val customEndTime: String?,
    @ColumnInfo(name = "weeks_json") val weeksJson: String,
    val location: String,
    @ColumnInfo(name = "teacher_override") val teacherOverride: String,
    @ColumnInfo(name = "source_type") val sourceType: String
)

@Entity(
    tableName = "schedule_adjustments",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["schedule_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["schedule_id", "date"], unique = true)]
)
data class ScheduleAdjustmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "schedule_id") val scheduleId: Long,
    val date: String,
    val type: String,
    @ColumnInfo(name = "source_date") val sourceDate: String?,
    @ColumnInfo(name = "source_day_of_week") val sourceDayOfWeek: Int?,
    val note: String
)

@Entity(
    tableName = "course_overrides",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["schedule_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["schedule_id"]),
        Index(value = ["schedule_id", "date"])
    ]
)
data class CourseOverrideEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "schedule_id") val scheduleId: Long,
    val date: String,
    val type: String,
    @ColumnInfo(name = "course_name") val courseName: String,
    @ColumnInfo(name = "target_start_node") val targetStartNode: Int?,
    @ColumnInfo(name = "target_end_node") val targetEndNode: Int?,
    @ColumnInfo(name = "is_custom_time") val isCustomTime: Boolean,
    @ColumnInfo(name = "new_start_node") val newStartNode: Int?,
    @ColumnInfo(name = "new_end_node") val newEndNode: Int?,
    @ColumnInfo(name = "custom_start_time") val customStartTime: String?,
    @ColumnInfo(name = "custom_end_time") val customEndTime: String?,
    @ColumnInfo(name = "new_location") val newLocation: String,
    @ColumnInfo(name = "new_teacher") val newTeacher: String,
    @ColumnInfo(name = "color_hex") val colorHex: String,
    val note: String
)

data class CourseWithSessionsRelation(
    @Embedded val course: CourseEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "course_id"
    )
    val sessions: List<CourseSessionEntity>
)

data class ScheduleWithDetailsRelation(
    @Embedded val schedule: ScheduleEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "schedule_id"
    )
    val timeSlots: List<TimeSlotEntity>,
    @Relation(
        entity = CourseEntity::class,
        parentColumn = "id",
        entityColumn = "schedule_id"
    )
    val courses: List<CourseWithSessionsRelation>,
    @Relation(
        parentColumn = "id",
        entityColumn = "schedule_id"
    )
    val adjustments: List<ScheduleAdjustmentEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "schedule_id"
    )
    val courseOverrides: List<CourseOverrideEntity>
)

@Entity(
    tableName = "campus_items",
    indices = [
        Index(value = ["category"]),
        Index(value = ["is_completed", "due_at_millis"])
    ]
)
data class CampusItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String,
    @ColumnInfo(name = "course_name") val courseName: String,
    @ColumnInfo(name = "color_hex") val colorHex: String,
    val title: String,
    val content: String,
    @ColumnInfo(name = "due_at_millis") val dueAtMillis: Long?,
    @ColumnInfo(name = "remind_before_minutes") val remindBeforeMinutes: Int,
    @ColumnInfo(name = "is_completed") val isCompleted: Boolean,
    @ColumnInfo(name = "completed_at_millis") val completedAtMillis: Long?,
    @ColumnInfo(name = "source_text") val sourceText: String,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long
)
