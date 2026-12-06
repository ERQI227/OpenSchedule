package io.github.openschedule.reminder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 一键写入「手机系统时钟真闹钟」工具：
 * - 通过 Android 标准 AlarmClock.ACTION_SET_ALARM 调起原生系统时钟；
 * - 即使应用被杀后台、未授通知权限或国产系统省电拦截，系统时钟真闹钟仍能准时响铃。
 */
object SystemAlarmHelper {

    /**
     * 将待办的提醒时刻（优先截止时间减去提前提醒分钟数；若未设提前提醒则直接使用截止时刻）写入手机系统时钟。
     * @return 成功时返回友好提示文案，失败时返回异常原因
     */
    fun scheduleTodoSystemAlarm(
        context: Context,
        title: String,
        dueAtMillis: Long,
        remindBeforeMinutes: Int = 0,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Result<String> = runCatching {
        val cleanTitle = title.trim().ifBlank { "简时待办提醒" }
        val preferredTriggerMillis = if (remindBeforeMinutes > 0) {
            val early = dueAtMillis - remindBeforeMinutes * 60_000L
            if (early > nowMillis) early else dueAtMillis
        } else {
            dueAtMillis
        }

        val targetDt = Instant.ofEpochMilli(preferredTriggerMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val targetDate: LocalDate = targetDt.toLocalDate()
        val hour = targetDt.hour
        val minute = targetDt.minute
        val hmLabel = targetDt.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
        val alarmMessage = "[简时待办] $cleanTitle"

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, alarmMessage)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        context.startActivity(intent)

        val dateNote = when {
            targetDate == today -> "今天 $hmLabel"
            targetDate == today.plusDays(1) -> "明天 $hmLabel"
            else -> "${targetDate.monthValue}月${targetDate.dayOfMonth}日 $hmLabel（请在系统时钟中确认日期）"
        }
        "已调起系统时钟设定真闹钟：$dateNote"
    }.recoverCatching { err ->
        throw IllegalStateException("未能打开手机系统时钟应用，请确认已安装系统时钟（${err.message.orEmpty()}）")
    }
}
