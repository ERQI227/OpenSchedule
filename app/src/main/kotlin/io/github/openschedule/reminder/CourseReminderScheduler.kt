package io.github.openschedule.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.ReminderSettings
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** 纯本地课前提醒调度器（负责按当前课表调度未来 7 天内的上课提醒） */
class CourseReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /** 按最新课表与提醒配置重排未来 7 天内的课程提醒，返回已安排的提醒数量 */
    fun reschedule(bundle: ScheduleBundle?, settings: ReminderSettings): Int {
        cancelAll()
        if (!settings.enabled || bundle == null) return 0
        CourseReminderReceiver.ensureChannel(context)

        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val slotByNode = bundle.timeSlots.associateBy { it.node }

        data class PlannedReminder(
            val triggerMillis: Long,
            val title: String,
            val content: String
        )

        val planned = mutableListOf<PlannedReminder>()

        for (dayOffset in 0..6) {
            val targetDate = today.plusDays(dayOffset.toLong())
            val weekIndex = WeekUtils.currentWeekIndex(
                startDateStr = bundle.schedule.startDate,
                today = targetDate,
                totalWeeks = bundle.schedule.totalWeeks
            )
            val dayOfWeek = targetDate.dayOfWeek.value

            for (course in bundle.courses) {
                for (session in course.sessions) {
                    if (session.dayOfWeek != dayOfWeek) continue
                    if (settings.onlyCurrentWeek && !session.isActiveInWeek(weekIndex)) continue

                    val startTimeStr = if (session.isCustomTime) {
                        session.customStartTime
                    } else {
                        slotByNode[session.startNode ?: 1]?.startTime
                    } ?: continue

                    val startTime = runCatching { LocalTime.parse(startTimeStr) }.getOrNull() ?: continue
                    val triggerAt = LocalDateTime.of(targetDate, startTime)
                        .minusMinutes(settings.minutesBefore.toLong())
                    if (!triggerAt.isAfter(now)) continue

                    val loc = session.location.ifBlank { "地点未填写" }
                    val teacher = session.teacherOverride.ifBlank { course.teacher }
                    val content = buildString {
                        append("${session.timeLabel()}（$startTimeStr 开始）· $loc")
                        if (teacher.isNotBlank()) append(" · $teacher")
                    }
                    planned.add(
                        PlannedReminder(
                            triggerMillis = triggerAt.atZone(zone).toInstant().toEpochMilli(),
                            title = "即将上课：${course.name}",
                            content = content
                        )
                    )
                }
            }
        }

        val sorted = planned.sortedBy { it.triggerMillis }.take(MAX_SCHEDULED_ALARMS)
        sorted.forEachIndexed { index, item ->
            val requestCode = BASE_REQUEST_CODE + index
            val pendingIntent = buildPendingIntent(
                requestCode = requestCode,
                title = item.title,
                content = item.content
            )
            scheduleExactOrInexact(item.triggerMillis, pendingIntent)
        }
        return sorted.size
    }

    fun cancelAll() {
        for (index in 0 until MAX_SCHEDULED_ALARMS) {
            val requestCode = BASE_REQUEST_CODE + index
            val intent = Intent(context, CourseReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }

    /** 发送一条立即生效的本地测试提醒 */
    fun sendTestNotification(minutesBefore: Int): Boolean {
        return CourseReminderReceiver.showReminderNotification(
            context = context,
            title = "简时课表 · 测试提醒",
            content = "课程提醒已生效，将在每节课开始前 $minutesBefore 分钟提醒你上课。",
            notificationId = TEST_NOTIFICATION_ID
        )
    }

    private fun buildPendingIntent(
        requestCode: Int,
        title: String,
        content: String
    ): PendingIntent {
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            putExtra(CourseReminderReceiver.EXTRA_TITLE, title)
            putExtra(CourseReminderReceiver.EXTRA_CONTENT, content)
            putExtra(CourseReminderReceiver.EXTRA_NOTIFICATION_ID, requestCode)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleExactOrInexact(triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
        runCatching {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        }.onFailure {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    companion object {
        private const val BASE_REQUEST_CODE = 50000
        private const val MAX_SCHEDULED_ALARMS = 40
        private const val TEST_NOTIFICATION_ID = 49999
    }
}
