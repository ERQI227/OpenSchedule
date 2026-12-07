package io.github.openschedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import io.github.openschedule.MainActivity
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 「下节课」2×2 紧凑型桌面小组件 */
class NextClassWidgetProvider : AppWidgetProvider() {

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
                val snapshot = ScheduleWidgetData.findNextClass(bundle)
                val palette = WidgetThemeHelper.resolve(context)

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_next_class)
                    WidgetThemeHelper.applyCardBackground(
                        views = views,
                        bgViewId = R.id.iv_widget_bg,
                        palette = palette,
                        widthPx = 260,
                        heightPx = 260,
                        cornerRadiusPx = 36f
                    )
                    views.setTextViewText(R.id.tv_next_badge, snapshot.badgeText)
                    views.setTextColor(R.id.tv_next_badge, palette.badgeText)
                    views.setInt(R.id.tv_next_badge, "setBackgroundResource", palette.badgeBgRes)
                    views.setTextViewText(R.id.tv_next_week, snapshot.weekLabel)
                    views.setTextColor(R.id.tv_next_week, palette.textMuted)
                    views.setTextViewText(R.id.tv_next_course_name, snapshot.courseName)
                    views.setTextColor(R.id.tv_next_course_name, palette.textPrimary)
                    views.setTextViewText(R.id.tv_next_time, snapshot.timeLine)
                    views.setTextColor(R.id.tv_next_time, palette.badgeText)
                    views.setInt(R.id.iv_next_color_bar, "setColorFilter", snapshot.colorInt)

                    if (snapshot.locationLine.isNotBlank()) {
                        views.setViewVisibility(R.id.tv_next_location, View.VISIBLE)
                        views.setTextViewText(R.id.tv_next_location, snapshot.locationLine)
                        views.setTextColor(R.id.tv_next_location, palette.textSecondary)
                    } else {
                        views.setViewVisibility(R.id.tv_next_location, View.GONE)
                    }

                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openAppPending = PendingIntent.getActivity(
                        context,
                        widgetId + 20000,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_next_root, openAppPending)
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } catch (_: Throwable) {
                // 静默兜底
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
