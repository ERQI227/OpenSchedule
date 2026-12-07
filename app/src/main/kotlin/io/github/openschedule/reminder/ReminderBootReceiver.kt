package io.github.openschedule.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.widget.ScheduleWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 系统开机、应用覆盖升级、系统时间或时区变更广播接收器：
 * 自动读取本地数据库与提醒偏好，无缝恢复未来 7 天的课前提醒与每日课表汇总。
 */
class ReminderBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val app = context.applicationContext as? OpenScheduleApplication ?: return
        // 开机、时间/时区变更或应用更新时，同步刷新桌面小组件
        ScheduleWidgetUpdater.refreshAll(context)
        val settings = app.appPreferences.reminderSettings.value

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val bundle = app.repository.getCurrentScheduleBundleOnce()
                app.reminderScheduler.reschedule(bundle, settings)
                val todoItems = app.repository.getActiveRemindableCampusItemsOnce()
                app.reminderScheduler.rescheduleTodoReminders(
                    items = todoItems,
                    alertStyle = settings.alertStyle,
                    masterEnabled = settings.masterNotificationEnabled
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to reschedule reminders on broadcast: $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderBootReceiver"
        private const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            ACTION_EXACT_ALARM_PERMISSION_CHANGED
        )
    }
}
