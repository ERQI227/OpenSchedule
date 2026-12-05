package io.github.openschedule

import android.app.Application
import io.github.openschedule.core.database.AppDatabase
import io.github.openschedule.core.database.ScheduleRepository
import io.github.openschedule.data.AppPreferences
import io.github.openschedule.ocr.provider.LocalOfflineDemoOcrProvider
import io.github.openschedule.ocr.provider.RemoteApiOcrProviderSkeleton
import io.github.openschedule.ocr.provider.ScheduleOcrProvider
import io.github.openschedule.reminder.CourseReminderScheduler

/** 纯本地依赖容器（无第三方重型 DI 框架，便于开源阅读与二次开发） */
class OpenScheduleApplication : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val repository: ScheduleRepository by lazy { ScheduleRepository(database) }
    val appPreferences: AppPreferences by lazy { AppPreferences(this) }
    val reminderScheduler: CourseReminderScheduler by lazy { CourseReminderScheduler(this) }
    val ocrProviders: List<ScheduleOcrProvider> by lazy {
        listOf(
            LocalOfflineDemoOcrProvider(),
            RemoteApiOcrProviderSkeleton()
        )
    }
}
