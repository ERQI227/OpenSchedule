package io.github.openschedule.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat
import io.github.openschedule.MainActivity
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime

/** 「今日课表（4×2）」小组件 ListView 远程列表数据源（课程 + 今日/24h 待办联动） */
class TodayScheduleWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TodayCourseRemoteViewsFactory(applicationContext)
}

internal sealed class TodayWidgetRow {
    data class CourseRow(
        val item: WidgetCourseItem,
        val isTomorrowFirst: Boolean = false
    ) : TodayWidgetRow()
    data class TodoRow(val item: WidgetTodoItem) : TodayWidgetRow()
}

internal fun buildTodayScheduleRowView(context: Context, row: TodayWidgetRow): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_today_course_item)
    when (row) {
        is TodayWidgetRow.CourseRow -> {
            val item = row.item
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

            when {
                row.isTomorrowFirst -> {
                    views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                    views.setTextViewText(R.id.tv_item_status, "明日首节")
                    views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_status_next_text))
                }
                item.status == WidgetClassStatus.IN_PROGRESS -> {
                    views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                    views.setTextViewText(R.id.tv_item_status, "上课中")
                    views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_status_active_text))
                }
                item.status == WidgetClassStatus.NEXT -> {
                    views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                    views.setTextViewText(R.id.tv_item_status, "下一节")
                    views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_status_next_text))
                }
                item.status == WidgetClassStatus.FINISHED -> {
                    views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
                    views.setTextViewText(R.id.tv_item_status, "已结束")
                    views.setTextColor(R.id.tv_item_status, ContextCompat.getColor(context, R.color.widget_text_muted))
                }
                else -> {
                    views.setViewVisibility(R.id.tv_item_status, View.GONE)
                }
            }

            views.setOnClickFillInIntent(
                R.id.widget_course_item_root,
                Intent().putExtra(MainActivity.EXTRA_TARGET_TAB, 0)
            )
        }

        is TodayWidgetRow.TodoRow -> {
            val todo = row.item
            views.setTextViewText(R.id.tv_item_course_name, todo.title)
            views.setInt(R.id.iv_course_color_bar, "setColorFilter", todo.colorInt)
            val meta = buildList {
                add(todo.dueLabel)
                if (todo.courseName.isNotBlank()) add(todo.courseName)
            }.joinToString(" · ")
            views.setTextViewText(R.id.tv_item_meta, meta)
            views.setTextColor(R.id.tv_item_course_name, ContextCompat.getColor(context, R.color.widget_text_primary))
            views.setTextColor(R.id.tv_item_meta, ContextCompat.getColor(context, R.color.widget_text_secondary))
            views.setViewVisibility(R.id.tv_item_status, View.VISIBLE)
            views.setTextViewText(R.id.tv_item_status, if (todo.isOverdue) "已逾期" else "待办")
            views.setTextColor(
                R.id.tv_item_status,
                ContextCompat.getColor(
                    context,
                    if (todo.isOverdue) R.color.widget_status_active_text else R.color.widget_status_next_text
                )
            )
            views.setOnClickFillInIntent(
                R.id.widget_course_item_root,
                Intent().putExtra(MainActivity.EXTRA_TARGET_TAB, 2)
            )
        }
    }
    return views
}

private class TodayCourseRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var rows: List<TodayWidgetRow> = emptyList()

    override fun onCreate() {
        reloadData()
    }

    override fun onDataSetChanged() {
        reloadData()
    }

    private fun reloadData() {
        val app = context.applicationContext as? OpenScheduleApplication ?: return
        val (bundle, campusItems) = runCatching {
            runBlocking {
                app.repository.getCurrentScheduleBundleOnce() to app.repository.getAllCampusItemsOnce()
            }
        }.getOrDefault(null to emptyList())
        val feed = ScheduleWidgetData.buildSmartDayFeed(
            bundle = bundle,
            campusItems = campusItems,
            nowDate = LocalDate.now(),
            nowTime = LocalTime.now()
        )
        val courseRows = feed.courses.mapIndexed { idx, item ->
            TodayWidgetRow.CourseRow(item, isTomorrowFirst = feed.isShowingTomorrow && idx == 0)
        }
        val todoRows = feed.todos
            .take(5)
            .map { TodayWidgetRow.TodoRow(it) }
        rows = courseRows + todoRows
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_today_course_item)
        return buildTodayScheduleRowView(context, row)
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
