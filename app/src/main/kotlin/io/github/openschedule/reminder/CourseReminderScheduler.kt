package io.github.openschedule.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.data.ReminderAlertStyle
import io.github.openschedule.data.ReminderSettings
import io.github.openschedule.widget.ScheduleWidgetData
import io.github.openschedule.widget.ScheduleWidgetUpdater
import java.time.Instant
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

    /** 按最新课表与提醒配置重排未来 7 天内的全部本地提醒，并维护小组件课间刷新点与每日保底续排，返回已安排的提醒数量 */
    fun reschedule(bundle: ScheduleBundle?, settings: ReminderSettings): Int {
        cancelAll()
        if (bundle == null) return 0
        // 即使提醒总开关关闭，只要桌面放置了小组件也维持一次课间/零点静默刷新闹钟
        scheduleNextWidgetRefresh(bundle)

        // 上课自动静音独立于通知弹窗总开关：开启时排入未来 7 天上课静音 / 下课恢复闹钟
        val autoMuteCount = if (settings.autoMuteEnabled) {
            scheduleAutoMuteAlarms(bundle, settings)
        } else {
            0
        }

        val anyNotificationEnabled = settings.masterNotificationEnabled &&
            (settings.enabled || settings.morningSummaryEnabled || settings.eveningPreviewEnabled)

        if (anyNotificationEnabled || settings.autoMuteEnabled) {
            // 每日凌晨保底续排闹钟：即便连续 7 天以上无课（寒暑假/国庆/空周），复课前也会自动续上，永不断档
            scheduleDailyRescheduleGuard()
        }

        if (!anyNotificationEnabled) return autoMuteCount

        CourseReminderReceiver.ensureChannels(context)
        val sorted = buildPlannedReminders(bundle, settings).take(MAX_SCHEDULED_ALARMS)
        sorted.forEachIndexed { index, item ->
            val requestCode = BASE_REQUEST_CODE + index
            val stableNotificationId = computeStableNotificationId(
                namespace = 1,
                triggerMillis = item.triggerMillis,
                key = "${item.kind.name}|${item.title}"
            )
            val pendingIntent = buildPendingIntent(
                requestCode = requestCode,
                notificationId = stableNotificationId,
                title = item.title,
                content = item.content,
                alertStyle = settings.alertStyle
            )
            scheduleExactOrInexact(item.triggerMillis, pendingIntent)
        }
        return sorted.size
    }

    /** 排入未来 7 天的上课自动静音与下课恢复响铃闹钟（支持连堂合并、自动联动放假/调休/单节停调补课） */
    private fun scheduleAutoMuteAlarms(bundle: ScheduleBundle, settings: ReminderSettings): Int {
        cancelAutoMuteAlarms()
        if (!AutoMuteHelper.hasDndPolicyAccess(context)) return 0

        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val events = mutableListOf<Pair<Long, String>>() // triggerMillis to ("MUTE" or "RESTORE")

        for (dayOffset in 0..6) {
            val targetDate = today.plusDays(dayOffset.toLong())
            val resolvedDay = ScheduleDateResolver.resolveDay(bundle, targetDate)
            if (resolvedDay.isHoliday) continue
            val sessions = ScheduleDateResolver.activeSessionsForDate(
                bundle = bundle,
                date = targetDate,
                respectCurrentWeek = true
            )
            if (sessions.isEmpty()) continue
            val windows = AutoMuteHelper.mergeMuteWindows(
                sessions = sessions,
                mergeContinuous = settings.autoMuteMergeContinuous
            )
            for (win in windows) {
                val startAt = LocalDateTime.of(targetDate, win.startTime)
                val endAt = LocalDateTime.of(targetDate, win.endTime)
                if (startAt.isAfter(now)) {
                    events += startAt.atZone(zone).toInstant().toEpochMilli() to CourseReminderReceiver.AUTO_MUTE_ACTION_MUTE
                }
                if (endAt.isAfter(now)) {
                    events += endAt.atZone(zone).toInstant().toEpochMilli() to CourseReminderReceiver.AUTO_MUTE_ACTION_RESTORE
                }
            }
        }

        val sorted = events.sortedBy { it.first }.take(MAX_AUTO_MUTE_ALARMS)
        sorted.forEachIndexed { idx, (triggerMillis, action) ->
            val requestCode = AUTO_MUTE_BASE_REQUEST_CODE + idx
            val intent = Intent(context, CourseReminderReceiver::class.java).apply {
                putExtra(CourseReminderReceiver.EXTRA_AUTO_MUTE_ACTION, action)
                putExtra(CourseReminderReceiver.EXTRA_AUTO_MUTE_MODE, settings.autoMuteMode.name)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            scheduleExactOrInexact(triggerMillis, pi)
        }
        return sorted.size
    }

    fun cancelAutoMuteAlarms() {
        for (index in 0 until MAX_AUTO_MUTE_ALARMS) {
            val requestCode = AUTO_MUTE_BASE_REQUEST_CODE + index
            val intent = Intent(context, CourseReminderReceiver::class.java)
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    /** 安排每日凌晨 02:30 保底续排闹钟（静默刷新未来 7 天课前与待办提醒，不弹任何通知） */
    private fun scheduleDailyRescheduleGuard() {
        cancelDailyRescheduleGuard()
        val now = LocalDateTime.now()
        val todayGuard = LocalDateTime.of(now.toLocalDate(), LocalTime.of(2, 30))
        val nextGuard = if (todayGuard.isAfter(now.plusMinutes(1))) {
            todayGuard
        } else {
            todayGuard.plusDays(1)
        }
        val triggerMillis = nextGuard.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            putExtra(CourseReminderReceiver.EXTRA_DAILY_RESCHEDULE_ONLY, true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            DAILY_RESCHEDULE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleExactOrInexact(triggerMillis, pi)
    }

    fun cancelDailyRescheduleGuard() {
        val intent = Intent(context, CourseReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            DAILY_RESCHEDULE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    /** 安排下一次桌面小组件课间切换 / 跨零点静默刷新（仅在桌面存在小组件时生效，绝不弹通知） */
    fun scheduleNextWidgetRefresh(bundle: ScheduleBundle?) {
        cancelWidgetRefresh()
        if (bundle == null || !ScheduleWidgetUpdater.hasActiveWidgets(context)) return

        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val todayCourses = ScheduleWidgetData.collectCoursesForDate(
            bundle = bundle,
            targetDate = today,
            nowDate = today,
            nowTime = now.toLocalTime()
        )
        val candidates = mutableListOf<LocalDateTime>()
        for (item in todayCourses) {
            val startAt = LocalDateTime.of(today, item.startTime).plusSeconds(5)
            val endAt = LocalDateTime.of(today, item.endTime).plusSeconds(5)
            if (startAt.isAfter(now)) candidates += startAt
            if (endAt.isAfter(now)) candidates += endAt
        }
        // 保底加入次日 00:01 跨天刷新点
        candidates += LocalDateTime.of(today.plusDays(1), LocalTime.of(0, 1))

        val nextAt = candidates.minOrNull() ?: return
        val triggerMillis = nextAt.atZone(zone).toInstant().toEpochMilli()
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            putExtra(CourseReminderReceiver.EXTRA_WIDGET_REFRESH_ONLY, true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            WIDGET_REFRESH_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleExactOrInexact(triggerMillis, pi)
    }

    fun cancelWidgetRefresh() {
        val intent = Intent(context, CourseReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            WIDGET_REFRESH_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    fun cancelAll() {
        cancelWidgetRefresh()
        cancelDailyRescheduleGuard()
        cancelAutoMuteAlarms()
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
        if (bundle == null || !settings.masterNotificationEnabled) return emptyList()
        if (!settings.enabled && !settings.morningSummaryEnabled && !settings.eveningPreviewEnabled) {
            return emptyList()
        }

        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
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
            val resolvedDay = ScheduleDateResolver.resolveDay(bundle, targetDate)
            // 放假停课日直接跳过提醒
            if (resolvedDay.isHoliday) return emptyList()
            val dayOfWeek = targetDate.dayOfWeek.value
            val isSwapWorkday = resolvedDay.adjustment?.type == AdjustmentType.SWAP_DAY
            // 勾选「跳过周末」时跳过普通周末，但周末调休补课仍正常提醒防忘课
            if (settings.skipWeekend && !isSwapWorkday && (dayOfWeek == 6 || dayOfWeek == 7)) return emptyList()

            val items = ScheduleDateResolver.activeSessionsForDate(
                bundle = bundle,
                date = targetDate,
                respectCurrentWeek = settings.onlyCurrentWeek
            )
            return items.map { item ->
                DaySessionInfo(
                    courseName = item.course.name,
                    timeLabel = item.session.timeLabel(),
                    startTimeStr = item.startTimeStr,
                    startTime = item.startTime,
                    location = item.location.ifBlank { "地点未填写" },
                    teacher = item.teacher
                )
            }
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

    /** 为每条提醒生成稳定且不易碰撞的通知 ID，避免多条未读提醒互相覆盖 */
    private fun computeStableNotificationId(namespace: Int, triggerMillis: Long, key: String): Int {
        val minuteBucket = (triggerMillis / 60_000L).toInt()
        val hash = (namespace * 31 + minuteBucket) * 31 + key.hashCode()
        return 60000 + (hash and 0x0FFFFFFF)
    }

    private fun buildPendingIntent(
        requestCode: Int,
        notificationId: Int,
        title: String,
        content: String,
        alertStyle: ReminderAlertStyle
    ): PendingIntent {
        val intent = Intent(context, CourseReminderReceiver::class.java).apply {
            putExtra(CourseReminderReceiver.EXTRA_TITLE, title)
            putExtra(CourseReminderReceiver.EXTRA_CONTENT, content)
            putExtra(CourseReminderReceiver.EXTRA_NOTIFICATION_ID, notificationId)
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
        }.onFailure { err ->
            Log.w(TAG, "Exact alarm scheduling failed, falling back to inexact alarm", err)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }.onFailure { fallbackErr ->
                Log.e(TAG, "Inexact alarm fallback also failed", fallbackErr)
            }
        }
    }

    /** 重排未完成待办/异动的截止前本地闹钟提醒（独立请求码段，不与课前提醒冲突） */
    fun rescheduleTodoReminders(
        items: List<CampusItem>,
        alertStyle: ReminderAlertStyle = ReminderAlertStyle.SOUND_AND_VIBRATE,
        masterEnabled: Boolean = true
    ): Int {
        cancelTodoReminders()
        if (!masterEnabled) return 0
        val nowMillis = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val dueFmt = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")

        val upcoming = items
            .asSequence()
            .filter { !it.isCompleted && it.dueAtMillis != null && it.remindBeforeMinutes > 0 }
            .mapNotNull { item ->
                val due = item.dueAtMillis ?: return@mapNotNull null
                val triggerAt = due - item.remindBeforeMinutes * 60_000L
                if (triggerAt <= nowMillis) return@mapNotNull null
                Triple(item, due, triggerAt)
            }
            .sortedBy { it.third }
            .take(MAX_TODO_ALARMS)
            .toList()

        if (upcoming.isEmpty()) return 0
        CourseReminderReceiver.ensureChannels(context)

        upcoming.forEachIndexed { index, (item, dueMillis, triggerMillis) ->
            val requestCode = TODO_BASE_REQUEST_CODE + index
            val stableNotificationId = computeStableNotificationId(
                namespace = 2,
                triggerMillis = triggerMillis,
                key = "${item.id}|${item.title}"
            )
            val dueText = LocalDateTime.ofInstant(Instant.ofEpochMilli(dueMillis), zone).format(dueFmt)
            val prefix = if (item.courseName.isNotBlank()) "【${item.courseName}】" else ""
            val beforeLabel = formatBeforeMinutes(item.remindBeforeMinutes)
            val title = "待办截止提醒：$prefix${item.title}"
            val content = "距离截止还剩 $beforeLabel（截止时间：$dueText）"
            val pendingIntent = buildPendingIntent(
                requestCode = requestCode,
                notificationId = stableNotificationId,
                title = title,
                content = content,
                alertStyle = alertStyle
            )
            scheduleExactOrInexact(triggerMillis, pendingIntent)
        }
        return upcoming.size
    }

    fun cancelTodoReminders() {
        for (index in 0 until MAX_TODO_ALARMS) {
            val requestCode = TODO_BASE_REQUEST_CODE + index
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

    private fun formatBeforeMinutes(minutes: Int): String = when {
        minutes >= 1440 && minutes % 1440 == 0 -> "${minutes / 1440} 天"
        minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} 小时"
        else -> "$minutes 分钟"
    }

    companion object {
        private const val TAG = "CourseReminderScheduler"
        private const val BASE_REQUEST_CODE = 50000
        private const val MAX_SCHEDULED_ALARMS = 56
        private const val TEST_NOTIFICATION_ID = 49999
        private const val DAILY_RESCHEDULE_REQUEST_CODE = 50998
        private const val WIDGET_REFRESH_REQUEST_CODE = 50999
        private const val TODO_BASE_REQUEST_CODE = 52000
        private const val MAX_TODO_ALARMS = 40
        private const val AUTO_MUTE_BASE_REQUEST_CODE = 54000
        private const val MAX_AUTO_MUTE_ALARMS = 40
    }
}
