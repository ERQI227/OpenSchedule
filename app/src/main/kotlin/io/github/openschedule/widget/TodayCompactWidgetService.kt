package io.github.openschedule.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 「今日课表（2×2）」紧凑列表数据源 */
class TodayCompactWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TodayCompactRemoteViewsFactory(applicationContext)
}

private class TodayCompactRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var items: List<WidgetCourseItem> = emptyList()
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    override fun onCreate() {
        reloadData()
    }

    override fun onDataSetChanged() {
        reloadData()
    }

    private fun reloadData() {
        val app = context.applicationContext as? OpenScheduleApplication ?: return
        val bundle = runCatching {
            runBlocking { app.repository.getCurrentScheduleBundleOnce() }
        }.getOrNull()
        items = if (bundle != null) {
            ScheduleWidgetData.collectCoursesForDate(bundle, LocalDate.now(), LocalDate.now(), LocalTime.now())
        } else {
            emptyList()
        }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_today_compact_item)
        val item = items.getOrNull(position) ?: return views

        val isFinished = item.status == WidgetClassStatus.FINISHED
        views.setTextViewText(R.id.tv_compact_course_name, item.courseName)
        views.setInt(R.id.iv_compact_color_bar, "setColorFilter", item.colorInt)

        val statusPrefix = when (item.status) {
            WidgetClassStatus.IN_PROGRESS -> "上课中 · "
            WidgetClassStatus.NEXT -> "下节 · "
            else -> ""
        }
        val meta = buildString {
            append(statusPrefix)
            append(item.startTime.format(timeFmt))
            if (item.location.isNotBlank()) {
                append(" ")
                append(item.location)
            }
        }
        views.setTextViewText(R.id.tv_compact_meta, meta)

        val primaryColor = ContextCompat.getColor(
            context,
            if (isFinished) R.color.widget_text_muted else R.color.widget_text_primary
        )
        val secondaryColor = when (item.status) {
            WidgetClassStatus.IN_PROGRESS -> ContextCompat.getColor(context, R.color.widget_status_active_text)
            WidgetClassStatus.NEXT -> ContextCompat.getColor(context, R.color.widget_status_next_text)
            WidgetClassStatus.FINISHED -> ContextCompat.getColor(context, R.color.widget_text_muted)
            WidgetClassStatus.UPCOMING -> ContextCompat.getColor(context, R.color.widget_text_secondary)
        }
        views.setTextColor(R.id.tv_compact_course_name, primaryColor)
        views.setTextColor(R.id.tv_compact_meta, secondaryColor)

        views.setOnClickFillInIntent(R.id.widget_compact_item_root, Intent())
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
