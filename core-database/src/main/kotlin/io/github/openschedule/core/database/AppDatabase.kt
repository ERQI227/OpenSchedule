package io.github.openschedule.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import io.github.openschedule.core.database.dao.ScheduleDao
import io.github.openschedule.core.database.entity.CourseEntity
import io.github.openschedule.core.database.entity.CourseSessionEntity
import io.github.openschedule.core.database.entity.ScheduleEntity
import io.github.openschedule.core.database.entity.TimeSlotEntity

@Database(
    entities = [
        ScheduleEntity::class,
        TimeSlotEntity::class,
        CourseEntity::class,
        CourseSessionEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "open_schedule.db"
                ).build().also { instance = it }
            }
        }
    }
}
