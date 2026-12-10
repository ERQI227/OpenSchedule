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

/** 「今日课表（2×2）」紧凑方格可滚动桌面小组件 */
class TodayCompactWidgetProvider : AppWidgetProvider() {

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
                val dateTitle = "$datePrefix${d.monthValue}/${d.dayOfMonth} ${WeekUtils.dayOfWeekName(d.dayOfWeek.value)}"
                val weekLabel = if (bundle != null) {
                    val w = WeekUtils.currentWeekIndex(
                        bundle.schedule.startDate,
                        d,
                        bundle.schedule.totalWeeks,
                        bundle.schedule.weekStartDay
                    )
                    "第${w}周"
                } else {
                    "课表"
                }
                val palette = WidgetThemeHelper.resolve(context)

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_today_compact)
                    WidgetThemeHelper.applyCardBackground(
                        views = views,
                        bgViewId = R.id.iv_widget_bg,
                        palette = palette
                    )
                    views.setTextViewText(R.id.tv_compact_date, dateTitle)
                    views.setTextColor(R.id.tv_compact_date, palette.textPrimary)
                    views.setTextViewText(
                        R.id.tv_compact_week,
                        when {
                            feed.isShowingTomorrow -> "${weekLabel}·${feed.courses.size}节"
                            feed.todos.isNotEmpty() -> "${weekLabel}·${feed.todos.size}待办"
                            else -> weekLabel
                        }
                    )
                    views.setTextColor(R.id.tv_compact_week, palette.badgeText)

                    val isEmpty = feed.courses.isEmpty() && feed.todos.isEmpty()
                    if (isEmpty) {
                        views.setTextViewText(R.id.tv_compact_empty_title, "今明均无课与待办")
                        views.setTextViewText(R.id.tv_compact_empty_sub, "好好休息或自主学习吧")
                    } else {
                        views.setTextViewText(R.id.tv_compact_empty_title, "")
                        views.setTextViewText(R.id.tv_compact_empty_sub, "")
                    }
                    views.setTextColor(R.id.tv_compact_empty_title, palette.textPrimary)
                    views.setTextColor(R.id.tv_compact_empty_sub, palette.textSecondary)

                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openAppPending = PendingIntent.getActivity(
                        context,
                        widgetId + 30000,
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
                        widgetId + 35000,
                        openAppIntent,
                        templateFlags
                    )
                    views.setOnClickPendingIntent(R.id.widget_compact_header, openAppPending)
                    views.setOnClickPendingIntent(R.id.layout_compact_empty, openAppPending)
                    views.setPendingIntentTemplate(R.id.lv_compact_courses, itemTemplatePending)

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val rows = feed.courses.mapIndexed { idx, c ->
                            CompactWidgetRow.CourseRow(c, isTomorrowFirst = feed.isShowingTomorrow && idx == 0)
                        } + feed.todos.take(4).map { CompactWidgetRow.TodoRow(it) }

                        // 显式互斥控制列表与空态显隐，彻底杜绝 setEmptyView 导致空态叠在列表正中央
                        if (rows.isEmpty()) {
                            views.setViewVisibility(R.id.lv_compact_courses, View.GONE)
                            views.setViewVisibility(R.id.layout_compact_empty, View.VISIBLE)
                        } else {
                            views.setViewVisibility(R.id.lv_compact_courses, View.VISIBLE)
                            views.setViewVisibility(R.id.layout_compact_empty, View.GONE)
                            val itemsBuilder = RemoteViews.RemoteCollectionItems.Builder()
                                .setHasStableIds(true)
                                .setViewTypeCount(1)
                            rows.forEachIndexed { idx, row ->
                                val sig = "${d}|${palette.styleSignature}|$idx|$row".hashCode().toLong() and 0x7FFFFFFFL
                                itemsBuilder.addItem((idx.toLong() shl 32) or sig, buildCompactWidgetRowView(context, row, palette))
                            }
                            views.setRemoteAdapter(R.id.lv_compact_courses, itemsBuilder.build())
                        }
                        appWidgetManager.updateAppWidget(widgetId, views)
                    } else {
                        views.setEmptyView(R.id.lv_compact_courses, R.id.layout_compact_empty)
                        bindLegacyCompactAdapter(context, appWidgetManager, widgetId, views)
                    }
                }
            } catch (e: Exception) {
                Log.e("TodayCompactWidget", "Failed to update today 2x2 widget", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun bindLegacyCompactAdapter(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        views: RemoteViews
    ) {
        val serviceIntent = Intent(context, TodayCompactWidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        views.setRemoteAdapter(R.id.lv_compact_courses, serviceIntent)
        appWidgetManager.updateAppWidget(widgetId, views)
        appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.lv_compact_courses)
    }
}
