package io.github.openschedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import io.github.openschedule.MainActivity
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import io.github.openschedule.core.model.WeekUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** 「今日课表」4×2 可滚动桌面小组件 */
class TodayScheduleWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            ScheduleWidgetUpdater.refreshAll(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? OpenScheduleApplication
                val bundle = app?.repository?.getCurrentScheduleBundleOnce()
                val today = LocalDate.now()
                val nowTime = LocalTime.now()
                val dateTitle = "${today.monthValue}月${today.dayOfMonth}日 ${WeekUtils.dayOfWeekName(today.dayOfWeek.value)}"
                val weekLabel = if (bundle != null) {
                    val w = WeekUtils.currentWeekIndex(bundle.schedule.startDate, today, bundle.schedule.totalWeeks)
                    "第${w}周"
                } else {
                    "简时课表"
                }
                val todayCourses = if (bundle != null) {
                    ScheduleWidgetData.collectCoursesForDate(bundle, today, today, nowTime)
                } else {
                    emptyList()
                }
                val tomorrowCourses = if (bundle != null && todayCourses.isEmpty()) {
                    ScheduleWidgetData.collectCoursesForDate(bundle, today.plusDays(1), today, nowTime)
                } else {
                    emptyList()
                }

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
                    views.setTextViewText(R.id.tv_widget_date, dateTitle)
                    views.setTextViewText(R.id.tv_widget_week, weekLabel)
                    views.setTextViewText(
                        R.id.tv_widget_count,
                        if (todayCourses.isEmpty()) "无课" else "共${todayCourses.size}节"
                    )

                    // 空态文案（今天无课时顺带预告明天首节课）
                    if (todayCourses.isEmpty()) {
                        views.setTextViewText(R.id.tv_widget_empty_title, "今天没有课程安排")
                        val firstTomorrow = tomorrowCourses.firstOrNull()
                        val sub = if (firstTomorrow != null) {
                            "明日共 ${tomorrowCourses.size} 节 · 首节 ${firstTomorrow.courseName}（${firstTomorrow.timeSummary}）"
                        } else {
                            "好好休息或自主学习吧"
                        }
                        views.setTextViewText(R.id.tv_widget_empty_sub, sub)
                    }

                    // 绑定 ListView 远程列表数据源
                    val serviceIntent = Intent(context, TodayScheduleWidgetService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    views.setRemoteAdapter(R.id.lv_widget_courses, serviceIntent)
                    views.setEmptyView(R.id.lv_widget_courses, R.id.layout_widget_empty)

                    // 点击抬头、空态或列表项打开主应用
                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openAppPending = PendingIntent.getActivity(
                        context,
                        widgetId,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_today_header, openAppPending)
                    views.setOnClickPendingIntent(R.id.layout_widget_empty, openAppPending)
                    views.setPendingIntentTemplate(R.id.lv_widget_courses, openAppPending)

                    // 右上角「刷新」按钮点击立即刷新
                    val refreshIntent = Intent(context, TodayScheduleWidgetProvider::class.java).apply {
                        action = ACTION_REFRESH
                    }
                    val refreshPending = PendingIntent.getBroadcast(
                        context,
                        widgetId + 10000,
                        refreshIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.btn_widget_refresh, refreshPending)

                    appWidgetManager.updateAppWidget(widgetId, views)
                    appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.lv_widget_courses)
                }
            } catch (_: Throwable) {
                // 静默兜底，防止异常阻塞 Launcher 更新
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "io.github.openschedule.widget.ACTION_REFRESH_TODAY"
    }
}
