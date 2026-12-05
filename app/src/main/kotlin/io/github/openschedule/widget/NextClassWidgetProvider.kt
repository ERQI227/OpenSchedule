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
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? OpenScheduleApplication
                val bundle = app?.repository?.getCurrentScheduleBundleOnce()
                val snapshot = ScheduleWidgetData.findNextClass(bundle)

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_next_class)
                    views.setTextViewText(R.id.tv_next_badge, snapshot.badgeText)
                    views.setTextViewText(R.id.tv_next_week, snapshot.weekLabel)
                    views.setTextViewText(R.id.tv_next_course_name, snapshot.courseName)
                    views.setTextViewText(R.id.tv_next_time, snapshot.timeLine)
                    views.setInt(R.id.iv_next_color_bar, "setColorFilter", snapshot.colorInt)

                    if (snapshot.locationLine.isNotBlank()) {
                        views.setViewVisibility(R.id.tv_next_location, View.VISIBLE)
                        views.setTextViewText(R.id.tv_next_location, snapshot.locationLine)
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
                pendingResult.finish()
            }
        }
    }
}
