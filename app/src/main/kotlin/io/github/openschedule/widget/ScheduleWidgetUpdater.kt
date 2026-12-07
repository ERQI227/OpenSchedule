package io.github.openschedule.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context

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

        // 直接调用 Provider 的异步更新方法直刷 AppWidgetManager，彻底避免国产桌面后台广播限流/延迟
        val todayIds = manager.getAppWidgetIds(ComponentName(appContext, TodayScheduleWidgetProvider::class.java))
        if (todayIds.isNotEmpty()) {
            TodayScheduleWidgetProvider().updateWidgets(appContext, manager, todayIds)
        }

        val todayCompactIds = manager.getAppWidgetIds(ComponentName(appContext, TodayCompactWidgetProvider::class.java))
        if (todayCompactIds.isNotEmpty()) {
            TodayCompactWidgetProvider().updateWidgets(appContext, manager, todayCompactIds)
        }

        val nextIds = manager.getAppWidgetIds(ComponentName(appContext, NextClassWidgetProvider::class.java))
        if (nextIds.isNotEmpty()) {
            NextClassWidgetProvider().updateWidgets(appContext, manager, nextIds)
        }
    }
}
