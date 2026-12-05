package io.github.openschedule.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.ReminderAlertStyle
import io.github.openschedule.data.ReminderSettings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 提醒类型：单节课前 / 每日早间播报 / 次日晚间预告 */
enum class ReminderKind(val badge: String) {
    CLASS_BEFORE("课前"),
    MORNING_SUMMARY("早报"),
    EVENING_PREVIEW("预告")
}

/** 即将触发的本地提醒预览条目 */
data class PlannedReminderPreview(
    val triggerMillis: Long,
    val triggerTimeLabel: String,
    val title: String,
    val subtitle: String,
    val kind: ReminderKind
)

/** 纯本地课前与早晚课表汇总提醒调度器（负责按当前课表滚动调度未来 7 天内的全部提醒） */
class CourseReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private data class PlannedReminder(
        val triggerAt: LocalDateTime,
        val triggerMillis: Long,
        val title: String,
        val content: String,
        val kind: ReminderKind
    )

    /** 检测系统当前是否具备精确闹钟权限（Android 12+ 需用户放行，否则闹钟可能延迟 5~15 分钟） */
    fun canScheduleExactAlarms(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        alarmManager.canScheduleExactAlarms()
    } else {
        true
    }

    /** 预览未来 7 天即将触发的提醒列表（供设置页可视化展示，不改动系统 Alarm） */
    fun previewUpcoming(
        bundle: ScheduleBundle?,
        settings: ReminderSettings,
        limit: Int = 10
    ): List<PlannedReminderPreview> {
        val items = buildPlannedReminders(bundle, settings).take(limit)
        val today = LocalDate.now()
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
        return items.map { item ->
            val date = item.triggerAt.toLocalDate()
            val dayLabel = when (date) {
                today -> "今天"
                today.plusDays(1) -> "明天"
                today.plusDays(2) -> "后天"
                else -> "${date.monthValue}/${date.dayOfMonth} ${WeekUtils.dayOfWeekName(date.dayOfWeek.value)}"
            }
            PlannedReminderPreview(
                triggerMillis = item.triggerMillis,
                triggerTimeLabel = "$dayLabel ${item.triggerAt.format(timeFmt)}",
                title = item.title,
                subtitle = item.content.lines().firstOrNull().orEmpty(),
                kind = item.kind
            )
        }
    }

    /** 按最新课表与提醒配置重排未来 7 天内的全部本地提醒，返回已安排的提醒数量 */
    fun reschedule(bundle: ScheduleBundle?, settings: ReminderSettings): Int {
        cancelAll()
        if (bundle == null) return 0
        val anyEnabled = settings.enabled || settings.morningSummaryEnabled || settings.eveningPreviewEnabled
        if (!anyEnabled) return 0

        CourseReminderReceiver.ensureChannels(context)
        val sorted = buildPlannedReminders(bundle, settings).take(MAX_SCHEDULED_ALARMS)
        sorted.forEachIndexed { index, item ->
            val requestCode = BASE_REQUEST_CODE + index
            val pendingIntent = buildPendingIntent(
                requestCode = requestCode,
                title = item.title,
                content = item.content,
                alertStyle = settings.alertStyle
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

    /** 发送一条立即生效的本地测试提醒（使用当前选择的提示样式） */
    fun sendTestNotification(settings: ReminderSettings): Boolean {
        val exactHint = if (canScheduleExactAlarms()) "精确闹钟已就绪" else "建议开启精确闹钟权限以防延迟"
        return CourseReminderReceiver.showReminderNotification(
            context = context,
            title = "简时课表 · 测试提醒",
            content = "课前提醒已生效（提前 ${settings.minutesBefore} 分钟 · ${settings.alertStyle.label} · $exactHint）。",
            notificationId = TEST_NOTIFICATION_ID,
            alertStyle = settings.alertStyle
        )
    }

    private fun buildPlannedReminders(
        bundle: ScheduleBundle?,
        settings: ReminderSettings
    ): List<PlannedReminder> {
        if (bundle == null) return emptyList()
        if (!settings.enabled && !settings.morningSummaryEnabled && !settings.eveningPreviewEnabled) {
            return emptyList()
        }

        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val slotByNode = bundle.timeSlots.associateBy { it.node }
        val planned = mutableListOf<PlannedReminder>()

        data class DaySessionInfo(
            val courseName: String,
            val timeLabel: String,
            val startTimeStr: String,
            val startTime: LocalTime,
            val location: String,
            val teacher: String
        )

        fun collectSessionsForDate(targetDate: LocalDate): List<DaySessionInfo> {
            val dayOfWeek = targetDate.dayOfWeek.value
            if (settings.skipWeekend && (dayOfWeek == 6 || dayOfWeek == 7)) return emptyList()
            val weekIndex = WeekUtils.currentWeekIndex(
                startDateStr = bundle.schedule.startDate,
                today = targetDate,
                totalWeeks = bundle.schedule.totalWeeks
            )
            val list = mutableListOf<DaySessionInfo>()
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

                    list += DaySessionInfo(
                        courseName = course.name,
                        timeLabel = session.timeLabel(),
                        startTimeStr = startTimeStr,
                        startTime = startTime,
                        location = session.location.ifBlank { "地点未填写" },
                        teacher = session.teacherOverride.ifBlank { course.teacher }
                    )
                }
            }
            return list.sortedBy { it.startTime }
        }

        val morningTime = runCatching { LocalTime.parse(settings.morningSummaryTime) }.getOrDefault(LocalTime.of(7, 30))
        val eveningTime = runCatching { LocalTime.parse(settings.eveningPreviewTime) }.getOrDefault(LocalTime.of(21, 30))

        for (dayOffset in 0..6) {
            val targetDate = today.plusDays(dayOffset.toLong())
            val daySessions = collectSessionsForDate(targetDate)

            // 1. 单节课前提醒
            if (settings.enabled && daySessions.isNotEmpty()) {
                for (item in daySessions) {
                    val triggerAt = LocalDateTime.of(targetDate, item.startTime)
                        .minusMinutes(settings.minutesBefore.toLong())
                    if (!triggerAt.isAfter(now)) continue
                    val content = buildString {
                        append("${item.timeLabel}（${item.startTimeStr} 开始）· ${item.location}")
                        if (item.teacher.isNotBlank()) append(" · ${item.teacher}")
                    }
                    planned += PlannedReminder(
                        triggerAt = triggerAt,
                        triggerMillis = triggerAt.atZone(zone).toInstant().toEpochMilli(),
                        title = "即将上课：${item.courseName}",
                        content = content,
                        kind = ReminderKind.CLASS_BEFORE
                    )
                }
            }

            // 2. 今日课程早间播报
            if (settings.morningSummaryEnabled && daySessions.isNotEmpty()) {
                val triggerAt = LocalDateTime.of(targetDate, morningTime)
                if (triggerAt.isAfter(now)) {
                    val first = daySessions.first()
                    val detailLines = daySessions.take(5).joinToString("\n") { s ->
                        "• ${s.startTimeStr} ${s.courseName}（${s.location}）"
                    }
                    val suffix = if (daySessions.size > 5) "\n…共 ${daySessions.size} 节课程" else ""
                    planned += PlannedReminder(
                        triggerAt = triggerAt,
                        triggerMillis = triggerAt.atZone(zone).toInstant().toEpochMilli(),
                        title = "今日共 ${daySessions.size} 节课 · 首节 ${first.startTimeStr}",
                        content = "$detailLines$suffix",
                        kind = ReminderKind.MORNING_SUMMARY
                    )
                }
            }

            // 3. 明日课程晚间预告
            if (settings.eveningPreviewEnabled) {
                val tomorrowDate = targetDate.plusDays(1)
                val tomorrowSessions = collectSessionsForDate(tomorrowDate)
                if (tomorrowSessions.isNotEmpty()) {
                    val triggerAt = LocalDateTime.of(targetDate, eveningTime)
                    if (triggerAt.isAfter(now)) {
                        val first = tomorrowSessions.first()
                        val earlyHint = if (first.startTime.isBefore(LocalTime.of(8, 31))) "有早课！" else "首节 ${first.startTimeStr}"
                        val detailLines = tomorrowSessions.take(5).joinToString("\n") { s ->
                            "• ${s.startTimeStr} ${s.courseName}（${s.location}）"
                        }
                        val suffix = if (tomorrowSessions.size > 5) "\n…共 ${tomorrowSessions.size} 节课程" else ""
                        planned += PlannedReminder(
                            triggerAt = triggerAt,
                            triggerMillis = triggerAt.atZone(zone).toInstant().toEpochMilli(),
                            title = "明日共 ${tomorrowSessions.size} 节课 · $earlyHint",
                            content = "$detailLines$suffix",
                            kind = ReminderKind.EVENING_PREVIEW
                        )
                    }
                }
            }
        }

        return planned.sortedBy { it.triggerMillis }
    }

    private fun buildPendingIntent(
        requestCode: Int,
        title: String,
        content: String,
        alertStyle: ReminderAlertStyle
    ): PendingIntent {
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            putExtra(CourseReminderReceiver.EXTRA_TITLE, title)
            putExtra(CourseReminderReceiver.EXTRA_CONTENT, content)
            putExtra(CourseReminderReceiver.EXTRA_NOTIFICATION_ID, requestCode)
            putExtra(CourseReminderReceiver.EXTRA_ALERT_STYLE, alertStyle.name)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleExactOrInexact(triggerAtMillis: Long, pendingIntent: PendingIntent) {
        val canExact = canScheduleExactAlarms()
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
        private const val MAX_SCHEDULED_ALARMS = 56
        private const val TEST_NOTIFICATION_ID = 49999
    }
}
