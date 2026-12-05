package io.github.openschedule.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** 桌面小组件统一刷新入口（在课表变动、切课表、导入、开机、跨天时自动触发） */
object ScheduleWidgetUpdater {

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
