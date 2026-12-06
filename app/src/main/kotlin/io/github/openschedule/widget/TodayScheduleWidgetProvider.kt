package io.github.openschedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
                val urgentTodos = app?.repository?.getAllCampusItemsOnce()
                    ?.let { ScheduleWidgetData.collectUrgentTodos(it) }
                    .orEmpty()
                val tomorrowCourses = if (bundle != null && todayCourses.isEmpty() && urgentTodos.isEmpty()) {
                    ScheduleWidgetData.collectCoursesForDate(bundle, today.plusDays(1), today, nowTime)
                } else {
                    emptyList()
                }

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
                    views.setTextViewText(R.id.tv_widget_date, dateTitle)
                    views.setTextViewText(R.id.tv_widget_week, weekLabel)
                    val countSummary = buildList {
                        add(if (todayCourses.isEmpty()) "无课" else "共${todayCourses.size}节")
                        if (urgentTodos.isNotEmpty()) add("${urgentTodos.size}待办")
                    }.joinToString(" · ")
                    views.setTextViewText(R.id.tv_widget_count, countSummary)

                    // 空态文案（今天无课且无待办时预告明天首节课）
                    if (todayCourses.isEmpty() && urgentTodos.isEmpty()) {
                        views.setTextViewText(R.id.tv_widget_empty_title, "今天没有课程与待办")
                        val firstTomorrow = tomorrowCourses.firstOrNull()
                        val sub = if (firstTomorrow != null) {
                            "明日共 ${tomorrowCourses.size} 节 · 首节 ${firstTomorrow.courseName}（${firstTomorrow.timeSummary}）"
                        } else {
                            "好好休息或自主学习吧"
                        }
                        views.setTextViewText(R.id.tv_widget_empty_sub, sub)
                    }

                    // 点击抬头、空态或列表项打开主应用（列表项通过 FillInIntent 区分今日课表 / 待办 Tab）
                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openAppPending = PendingIntent.getActivity(
                        context,
                        widgetId,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    } else {
                        PendingIntent.FLAG_UPDATE_CURRENT
                    }
                    val itemTemplatePending = PendingIntent.getActivity(
                        context,
                        widgetId + 15000,
                        openAppIntent,
                        templateFlags
                    )
                    views.setOnClickPendingIntent(R.id.widget_today_header, openAppPending)
                    views.setOnClickPendingIntent(R.id.layout_widget_empty, openAppPending)
                    views.setPendingIntentTemplate(R.id.lv_widget_courses, itemTemplatePending)
                    views.setEmptyView(R.id.lv_widget_courses, R.id.layout_widget_empty)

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

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val rows = todayCourses.map { TodayWidgetRow.CourseRow(it) } +
                            urgentTodos.take(5).map { TodayWidgetRow.TodoRow(it) }
                        val itemsBuilder = RemoteViews.RemoteCollectionItems.Builder()
                            .setHasStableIds(false)
                            .setViewTypeCount(1)
                        rows.forEachIndexed { idx, row ->
                            itemsBuilder.addItem(idx.toLong(), buildTodayScheduleRowView(context, row))
                        }
                        views.setRemoteAdapter(R.id.lv_widget_courses, itemsBuilder.build())
                        appWidgetManager.updateAppWidget(widgetId, views)
                    } else {
                        bindLegacyTodayAdapter(context, appWidgetManager, widgetId, views)
                    }
                }
            } catch (_: Throwable) {
                // 静默兜底，防止异常阻塞 Launcher 更新
            } finally {
                pendingResult.finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun bindLegacyTodayAdapter(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        views: RemoteViews
    ) {
        val serviceIntent = Intent(context, TodayScheduleWidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        views.setRemoteAdapter(R.id.lv_widget_courses, serviceIntent)
        appWidgetManager.updateAppWidget(widgetId, views)
        appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.lv_widget_courses)
    }

    companion object {
        const val ACTION_REFRESH = "io.github.openschedule.widget.ACTION_REFRESH_TODAY"
    }
}
