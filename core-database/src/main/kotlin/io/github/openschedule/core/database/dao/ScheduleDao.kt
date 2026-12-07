package io.github.openschedule.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.github.openschedule.core.database.entity.CourseEntity
import io.github.openschedule.core.database.entity.CourseOverrideEntity
import io.github.openschedule.core.database.entity.CourseSessionEntity
import io.github.openschedule.core.database.entity.ScheduleAdjustmentEntity
import io.github.openschedule.core.database.entity.ScheduleEntity
import io.github.openschedule.core.database.entity.ScheduleWithDetailsRelation
import io.github.openschedule.core.database.entity.TimeSlotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDao {

    @Query("SELECT * FROM schedules ORDER BY id ASC")
    fun observeAllSchedules(): Flow<List<ScheduleEntity>>

    @Transaction
    @Query("SELECT * FROM schedules WHERE is_current = 1 LIMIT 1")
    fun observeCurrentScheduleDetails(): Flow<ScheduleWithDetailsRelation?>

    @Transaction
    @Query("SELECT * FROM schedules WHERE id = :scheduleId LIMIT 1")
    suspend fun getScheduleDetailsById(scheduleId: Long): ScheduleWithDetailsRelation?

    @Transaction
    @Query("SELECT * FROM schedules WHERE is_current = 1 LIMIT 1")
    suspend fun getCurrentScheduleDetails(): ScheduleWithDetailsRelation?

    @Query("SELECT * FROM schedules ORDER BY id ASC")
    suspend fun getAllSchedulesOnce(): List<ScheduleEntity>

    @Query("SELECT COUNT(*) FROM schedules")
    suspend fun countSchedules(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(entity: ScheduleEntity): Long

    @Update
    suspend fun updateSchedule(entity: ScheduleEntity)

    @Query("UPDATE schedules SET is_current = 0")
    suspend fun clearCurrentFlags()

    @Query("UPDATE schedules SET is_current = 1 WHERE id = :scheduleId")
    suspend fun markCurrentSchedule(scheduleId: Long)

    @Transaction
    suspend fun switchCurrentSchedule(scheduleId: Long) {
        clearCurrentFlags()
        markCurrentSchedule(scheduleId)
    }

    @Query("DELETE FROM schedules WHERE id = :scheduleId")
    suspend fun deleteSchedule(scheduleId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTimeSlots(slots: List<TimeSlotEntity>)

    @Query("DELETE FROM time_slots WHERE schedule_id = :scheduleId")
    suspend fun deleteTimeSlotsBySchedule(scheduleId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourse(course: CourseEntity): Long

    @Update
    suspend fun updateCourse(course: CourseEntity)

    @Query("DELETE FROM courses WHERE id = :courseId")
    suspend fun deleteCourse(courseId: Long)

    @Query("DELETE FROM courses WHERE schedule_id = :scheduleId")
    suspend fun deleteCoursesBySchedule(scheduleId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSessions(sessions: List<CourseSessionEntity>)

    @Query("DELETE FROM course_sessions WHERE course_id = :courseId")
    suspend fun deleteSessionsByCourse(courseId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAdjustment(entity: ScheduleAdjustmentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAdjustments(entities: List<ScheduleAdjustmentEntity>)

    @Query("DELETE FROM schedule_adjustments WHERE id = :adjustmentId")
    suspend fun deleteAdjustment(adjustmentId: Long)

    @Query("DELETE FROM schedule_adjustments WHERE schedule_id = :scheduleId")
    suspend fun deleteAdjustmentsBySchedule(scheduleId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourseOverride(entity: CourseOverrideEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourseOverrides(entities: List<CourseOverrideEntity>)

    @Query("DELETE FROM course_overrides WHERE id = :overrideId")
    suspend fun deleteCourseOverride(overrideId: Long)

    @Query("DELETE FROM course_overrides WHERE schedule_id = :scheduleId")
    suspend fun deleteCourseOverridesBySchedule(scheduleId: Long)
}
