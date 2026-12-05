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
import java.time.format.DateTimeFormatter

/** 「今日课表（2×2）」紧凑方格可滚动桌面小组件 */
class TodayCompactWidgetProvider : AppWidgetProvider() {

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
                val dateTitle = "${today.monthValue}/${today.dayOfMonth} ${WeekUtils.dayOfWeekName(today.dayOfWeek.value)}"
                val weekLabel = if (bundle != null) {
                    val w = WeekUtils.currentWeekIndex(bundle.schedule.startDate, today, bundle.schedule.totalWeeks)
                    "第${w}周"
                } else {
                    "课表"
                }
                val todayCourses = if (bundle != null) {
                    ScheduleWidgetData.collectCoursesForDate(bundle, today, today, nowTime)
                } else {
                    emptyList()
                }
                val tomorrowFirst = if (bundle != null && todayCourses.isEmpty()) {
                    ScheduleWidgetData.collectCoursesForDate(bundle, today.plusDays(1), today, nowTime).firstOrNull()
                } else {
                    null
                }
                val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_today_compact)
                    views.setTextViewText(R.id.tv_compact_date, dateTitle)
                    views.setTextViewText(R.id.tv_compact_week, weekLabel)

                    if (todayCourses.isEmpty()) {
                        views.setTextViewText(R.id.tv_compact_empty_title, "今日无课")
                        val sub = if (tomorrowFirst != null) {
                            "明早 ${tomorrowFirst.startTime.format(timeFmt)} ${tomorrowFirst.courseName}"
                        } else {
                            "好好休息吧"
                        }
                        views.setTextViewText(R.id.tv_compact_empty_sub, sub)
                    }

                    val serviceIntent = Intent(context, TodayCompactWidgetService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    views.setRemoteAdapter(R.id.lv_compact_courses, serviceIntent)
                    views.setEmptyView(R.id.lv_compact_courses, R.id.layout_compact_empty)

                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openAppPending = PendingIntent.getActivity(
                        context,
                        widgetId + 30000,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_compact_header, openAppPending)
                    views.setOnClickPendingIntent(R.id.layout_compact_empty, openAppPending)
                    views.setPendingIntentTemplate(R.id.lv_compact_courses, openAppPending)

                    appWidgetManager.updateAppWidget(widgetId, views)
                    appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.lv_compact_courses)
                }
            } catch (_: Throwable) {
                // 静默兜底
            } finally {
                pendingResult.finish()
            }
        }
    }
}
