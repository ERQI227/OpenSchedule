package io.github.openschedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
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
        updateWidgets(context, appWidgetManager, appWidgetIds, goAsync())
    }

    internal fun updateWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        pendingResult: PendingResult? = null
    ) {
        if (appWidgetIds.isEmpty()) {
            pendingResult?.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? OpenScheduleApplication
                val bundle = app?.repository?.getCurrentScheduleBundleOnce()
                val campusItems = app?.repository?.getAllCampusItemsOnce().orEmpty()
                val today = LocalDate.now()
                val nowTime = LocalTime.now()
                val feed = ScheduleWidgetData.buildSmartDayFeed(
                    bundle = bundle,
                    campusItems = campusItems,
                    nowDate = today,
                    nowTime = nowTime
                )
                val d = feed.displayDate
                val datePrefix = if (feed.isShowingTomorrow) "明日 " else ""
                val dateTitle = "$datePrefix${d.monthValue}月${d.dayOfMonth}日 ${WeekUtils.dayOfWeekName(d.dayOfWeek.value)}"
                val weekLabel = if (bundle != null) {
                    val w = WeekUtils.currentWeekIndex(
                        bundle.schedule.startDate,
                        d,
                        bundle.schedule.totalWeeks,
                        bundle.schedule.weekStartDay
                    )
                    "第${w}周"
                } else {
                    "简时课表"
                }
                val palette = WidgetThemeHelper.resolve(context)

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
                    WidgetThemeHelper.applyCardBackground(
                        views = views,
                        bgViewId = R.id.iv_widget_bg,
                        palette = palette
                    )
                    views.setTextViewText(R.id.tv_widget_date, dateTitle)
                    views.setTextColor(R.id.tv_widget_date, palette.textPrimary)
                    views.setTextViewText(R.id.tv_widget_week, weekLabel)
                    views.setTextColor(R.id.tv_widget_week, palette.badgeText)
                    val countSummary = buildList {
                        add(if (feed.courses.isEmpty()) "无课" else "共${feed.courses.size}节")
                        if (feed.todos.isNotEmpty()) add("${feed.todos.size}待办")
                    }.joinToString(" · ")
                    views.setTextViewText(R.id.tv_widget_count, countSummary)
                    views.setTextColor(R.id.tv_widget_count, palette.textMuted)
                    views.setTextColor(R.id.btn_widget_refresh, palette.badgeText)

                    val isEmpty = feed.courses.isEmpty() && feed.todos.isEmpty()
                    if (isEmpty) {
                        views.setTextViewText(R.id.tv_widget_empty_title, "今明两天均无课程与待办")
                        views.setTextViewText(R.id.tv_widget_empty_sub, "好好休息或自主学习吧")
                    } else {
                        views.setTextViewText(R.id.tv_widget_empty_title, "")
                        views.setTextViewText(R.id.tv_widget_empty_sub, "")
                    }
                    views.setTextColor(R.id.tv_widget_empty_title, palette.textPrimary)
                    views.setTextColor(R.id.tv_widget_empty_sub, palette.textSecondary)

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
                        val rows = feed.courses.mapIndexed { idx, c ->
                            TodayWidgetRow.CourseRow(c, isTomorrowFirst = feed.isShowingTomorrow && idx == 0)
                        } + feed.todos.take(5).map { TodayWidgetRow.TodoRow(it) }

                        // 显式互斥控制列表与空态显隐，彻底杜绝 setEmptyView 在国产桌面上与列表重叠
                        if (rows.isEmpty()) {
                            views.setViewVisibility(R.id.lv_widget_courses, View.GONE)
                            views.setViewVisibility(R.id.layout_widget_empty, View.VISIBLE)
                        } else {
                            views.setViewVisibility(R.id.lv_widget_courses, View.VISIBLE)
                            views.setViewVisibility(R.id.layout_widget_empty, View.GONE)
                            val itemsBuilder = RemoteViews.RemoteCollectionItems.Builder()
                                .setHasStableIds(true)
                                .setViewTypeCount(1)
                            rows.forEachIndexed { idx, row ->
                                val sig = "${d}|${palette.styleSignature}|$idx|$row".hashCode().toLong() and 0x7FFFFFFFL
                                itemsBuilder.addItem((idx.toLong() shl 32) or sig, buildTodayScheduleRowView(context, row, palette))
                            }
                            views.setRemoteAdapter(R.id.lv_widget_courses, itemsBuilder.build())
                        }
                        appWidgetManager.updateAppWidget(widgetId, views)
                    } else {
                        views.setEmptyView(R.id.lv_widget_courses, R.id.layout_widget_empty)
                        bindLegacyTodayAdapter(context, appWidgetManager, widgetId, views)
                    }
                }
            } catch (e: Exception) {
                Log.e("TodayScheduleWidget", "Failed to update today 4x2 widget", e)
            } finally {
                pendingResult?.finish()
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
