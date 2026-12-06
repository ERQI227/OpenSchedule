package io.github.openschedule.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.openschedule.MainActivity
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.data.ReminderAlertStyle
import io.github.openschedule.widget.ScheduleWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 课前与每日汇总提醒广播接收器（触发后自动滚动续排未来 7 天提醒，永不断档） */
class CourseReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val widgetRefreshOnly = intent.getBooleanExtra(EXTRA_WIDGET_REFRESH_ONLY, false)
        if (widgetRefreshOnly) {
            ScheduleWidgetUpdater.refreshAll(context)
            val app = context.applicationContext as? OpenScheduleApplication ?: return
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val bundle = app.repository.getCurrentScheduleBundleOnce()
                    app.reminderScheduler.scheduleNextWidgetRefresh(bundle)
                } catch (_: Throwable) {
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "课程提醒"
        val content = intent.getStringExtra(EXTRA_CONTENT) ?: "即将开始上课，请做好准备"
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 1001)
        val styleName = intent.getStringExtra(EXTRA_ALERT_STYLE)
        val style = runCatching {
            ReminderAlertStyle.valueOf(styleName.orEmpty())
        }.getOrDefault(ReminderAlertStyle.SOUND_AND_VIBRATE)

        showReminderNotification(
            context = context,
            title = title,
            content = content,
            notificationId = notificationId,
            alertStyle = style
        )

        // 每次提醒触发后自动后台滚动续排未来 7 天并刷新桌面小组件状态（如切换“上课中 / 下一节”）
        ScheduleWidgetUpdater.refreshAll(context)
        val app = context.applicationContext as? OpenScheduleApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.appPreferences.reminderSettings.value
                val bundle = app.repository.getCurrentScheduleBundleOnce()
                app.reminderScheduler.reschedule(bundle, settings)
                val todoItems = app.repository.getActiveRemindableCampusItemsOnce()
                app.reminderScheduler.rescheduleTodoReminders(
                    items = todoItems,
                    alertStyle = settings.alertStyle,
                    masterEnabled = settings.masterNotificationEnabled
                )
            } catch (_: Throwable) {
                // 静默忽略续排异常，不影响通知送达
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val CHANNEL_SOUND_VIBRATE = "course_reminder_sound_vibrate"
        const val CHANNEL_VIBRATE_ONLY = "course_reminder_vibrate_only"
        const val CHANNEL_SILENT = "course_reminder_silent"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_CONTENT = "extra_content"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_ALERT_STYLE = "extra_alert_style"
        const val EXTRA_WIDGET_REFRESH_ONLY = "extra_widget_refresh_only"

        fun channelIdFor(style: ReminderAlertStyle): String = when (style) {
            ReminderAlertStyle.SOUND_AND_VIBRATE -> CHANNEL_SOUND_VIBRATE
            ReminderAlertStyle.VIBRATE_ONLY -> CHANNEL_VIBRATE_ONLY
            ReminderAlertStyle.SILENT -> CHANNEL_SILENT
        }

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            if (manager.getNotificationChannel(CHANNEL_SOUND_VIBRATE) == null) {
                val ch = NotificationChannel(
                    CHANNEL_SOUND_VIBRATE,
                    "上课提醒（响铃与震动）",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "在课程开始前发送带声音和震动的上课提醒"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 260, 140, 260)
                }
                manager.createNotificationChannel(ch)
            }

            if (manager.getNotificationChannel(CHANNEL_VIBRATE_ONLY) == null) {
                val ch = NotificationChannel(
                    CHANNEL_VIBRATE_ONLY,
                    "上课提醒（仅震动）",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "在课程开始前仅通过震动提醒，不播放铃声"
                    setSound(null, null)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 300, 160, 300)
                }
                manager.createNotificationChannel(ch)
            }

            if (manager.getNotificationChannel(CHANNEL_SILENT) == null) {
                val ch = NotificationChannel(
                    CHANNEL_SILENT,
                    "上课提醒（静默通知）",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "静默展示上课提醒通知，无声无震动"
                    setSound(null, null)
                    enableVibration(false)
                }
                manager.createNotificationChannel(ch)
            }
        }

        fun showReminderNotification(
            context: Context,
            title: String,
            content: String,
            notificationId: Int,
            alertStyle: ReminderAlertStyle = ReminderAlertStyle.SOUND_AND_VIBRATE
        ): Boolean {
            ensureChannels(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return false
            }

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val priority = when (alertStyle) {
                ReminderAlertStyle.SILENT -> NotificationCompat.PRIORITY_DEFAULT
                else -> NotificationCompat.PRIORITY_HIGH
            }

            val notification = NotificationCompat.Builder(context, channelIdFor(alertStyle))
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(content.lines().firstOrNull().orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(content))
                .setPriority(priority)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setSilent(alertStyle == ReminderAlertStyle.SILENT)
                .setContentIntent(pendingIntent)
                .build()

            NotificationManagerCompat.from(context).notify(notificationId, notification)
            return true
        }
    }
}
