package io.github.openschedule.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime

/** 「今日课表」小组件 ListView 远程列表数据源 */
class TodayScheduleWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TodayCourseRemoteViewsFactory(applicationContext)
}

private class TodayCourseRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var items: List<WidgetCourseItem> = emptyList()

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
        val views = RemoteViews(context.packageName, R.layout.widget_today_course_item)
        val item = items.getOrNull(position) ?: return views

        val isFinished = item.status == WidgetClassStatus.FINISHED
        views.setTextViewText(R.id.tv_item_course_name, item.courseName)
        views.setInt(R.id.iv_course_color_bar, "setColorFilter", item.colorInt)

        val meta = buildString {
            append(item.timeSummary)
            if (item.location.isNotBlank()) append(" · @${item.location}")
            if (item.teacher.isNotBlank()) append(" · ${item.teacher}")
        }
        views.setTextViewText(R.id.tv_item_meta, meta)

        val primaryColor = ContextCompat.getColor(
            context,
            if (isFinished) R.color.widget_text_muted else R.color.widget_text_primary
        )
        val secondaryColor = ContextCompat.getColor(
            context,
            if (isFinished) R.color.widget_text_muted else R.color.widget_text_secondary
        )
        views.setTextColor(R.id.tv_item_course_name, primaryColor)
        views.setTextColor(R.id.tv_item_meta, secondaryColor)

        when (item.status) {
            WidgetClassStatus.IN_PROGRESS -> {
                views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                views.setTextViewText(R.id.tv_item_status, "上课中")
                views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_status_active_text))
            }
            WidgetClassStatus.NEXT -> {
                views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                views.setTextViewText(R.id.tv_item_status, "下一节")
                views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_status_next_text))
            }
            WidgetClassStatus.FINISHED -> {
                views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                views.setTextViewText(R.id.tv_item_status, "已结束")
                views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_text_muted))
            }
            WidgetClassStatus.UPCOMING -> {
                views.setViewVisibility(R.id.tv_item_status, View.GONE)
            }
        }

        // 点击列表项打开主应用
        views.setOnClickFillInIntent(R.id.widget_course_item_root, Intent())
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
