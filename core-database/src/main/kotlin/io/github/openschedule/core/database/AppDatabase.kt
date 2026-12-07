package io.github.openschedule.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.openschedule.core.database.dao.CampusItemDao
import io.github.openschedule.core.database.dao.ScheduleDao
import io.github.openschedule.core.database.entity.CampusItemEntity
import io.github.openschedule.core.database.entity.CourseEntity
import io.github.openschedule.core.database.entity.CourseOverrideEntity
import io.github.openschedule.core.database.entity.CourseSessionEntity
import io.github.openschedule.core.database.entity.ScheduleAdjustmentEntity
import io.github.openschedule.core.database.entity.ScheduleEntity
import io.github.openschedule.core.database.entity.TimeSlotEntity

@Database(
    entities = [
        ScheduleEntity::class,
        TimeSlotEntity::class,
        CourseEntity::class,
        CourseSessionEntity::class,
        ScheduleAdjustmentEntity::class,
        CampusItemEntity::class,
        CourseOverrideEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao
    abstract fun campusItemDao(): CampusItemDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** v1 -> v2 无损升级：新增节假日/调休规则表 schedule_adjustments，保留全部已有课表 */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `schedule_adjustments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `schedule_id` INTEGER NOT NULL,
                        `date` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `source_date` TEXT,
                        `source_day_of_week` INTEGER,
                        `note` TEXT NOT NULL,
                        FOREIGN KEY(`schedule_id`) REFERENCES `schedules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_schedule_adjustments_schedule_id_date`
                    ON `schedule_adjustments` (`schedule_id`, `date`)
                    """.trimIndent()
                )
            }
        }

        /** v2 -> v3 无损升级：新增校园待办/课表异动/通知表 campus_items，保留全部已有课表与调休 */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `campus_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `category` TEXT NOT NULL,
                        `course_name` TEXT NOT NULL,
                        `color_hex` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `due_at_millis` INTEGER,
                        `remind_before_minutes` INTEGER NOT NULL,
                        `is_completed` INTEGER NOT NULL,
                        `completed_at_millis` INTEGER,
                        `source_text` TEXT NOT NULL,
                        `created_at_millis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_campus_items_category`
                    ON `campus_items` (`category`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_campus_items_is_completed_due_at_millis`
                    ON `campus_items` (`is_completed`, `due_at_millis`)
                    """.trimIndent()
                )
            }
        }

        /** v3 -> v4 无损升级：新增单节课程级临时微调表 course_overrides（单次停课/换教室/临时加课） */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_overrides` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `schedule_id` INTEGER NOT NULL,
                        `date` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `course_name` TEXT NOT NULL,
                        `target_start_node` INTEGER,
                        `target_end_node` INTEGER,
                        `is_custom_time` INTEGER NOT NULL,
                        `new_start_node` INTEGER,
                        `new_end_node` INTEGER,
                        `custom_start_time` TEXT,
                        `custom_end_time` TEXT,
                        `new_location` TEXT NOT NULL,
                        `new_teacher` TEXT NOT NULL,
                        `color_hex` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        FOREIGN KEY(`schedule_id`) REFERENCES `schedules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_course_overrides_schedule_id`
                    ON `course_overrides` (`schedule_id`)
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_course_overrides_schedule_id_date`
                    ON `course_overrides` (`schedule_id`, `date`)
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "open_schedule.db"
                )
                    // 显式使用 TRUNCATE 日志模式，确保 Android Auto Backup 拷贝单文件 open_schedule.db 时数据完整一致、不因漏掉 -wal 而丢数或损坏
                    .setJournalMode(JournalMode.TRUNCATE)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
