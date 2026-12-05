package io.github.openschedule.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** 桌面小组件统一刷新入口（在课表变动、切课表、导入、开机、跨天、课间切换时自动触发） */
object ScheduleWidgetUpdater {

    /** 当前桌面是否存在至少一个本应用小组件 */
    fun hasActiveWidgets(context: Context): Boolean = runCatching {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        manager.getAppWidgetIds(ComponentName(appContext, TodayScheduleWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(appContext, TodayCompactWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(appContext, NextClassWidgetProvider::class.java)).isNotEmpty()
    }.getOrDefault(false)

    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)

        val todayIds = manager.getAppWidgetIds(ComponentName(appContext, TodayScheduleWidgetProvider::class.java))
        if (todayIds.isNotEmpty()) {
            val intent = Intent(appContext, TodayScheduleWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, todayIds)
            }
            appContext.sendBroadcast(intent)
        }

        val todayCompactIds = manager.getAppWidgetIds(ComponentName(appContext, TodayCompactWidgetProvider::class.java))
        if (todayCompactIds.isNotEmpty()) {
            val intent = Intent(appContext, TodayCompactWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, todayCompactIds)
            }
            appContext.sendBroadcast(intent)
        }

        val nextIds = manager.getAppWidgetIds(ComponentName(appContext, NextClassWidgetProvider::class.java))
        if (nextIds.isNotEmpty()) {
            val intent = Intent(appContext, NextClassWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, nextIds)
            }
            appContext.sendBroadcast(intent)
        }
    }
}
