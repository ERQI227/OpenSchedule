package io.github.openschedule.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat
import io.github.openschedule.MainActivity
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.R
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 「今日课表（2×2）」紧凑列表数据源（支持课程 + 今日/24h 待办联动） */
class TodayCompactWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TodayCompactRemoteViewsFactory(applicationContext)
}

internal sealed class CompactWidgetRow {
    data class CourseRow(
        val item: WidgetCourseItem,
        val isTomorrowFirst: Boolean = false
    ) : CompactWidgetRow()
    data class TodoRow(val item: WidgetTodoItem) : CompactWidgetRow()
}

private val compactTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun buildCompactWidgetRowView(context: Context, row: CompactWidgetRow): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_today_compact_item)
    when (row) {
        is CompactWidgetRow.CourseRow -> {
            val item = row.item
            val isFinished = item.status == WidgetClassStatus.FINISHED
            views.setTextViewText(R.id.tv_compact_course_name, item.courseName)
            views.setInt(R.id.iv_compact_color_bar, "setColorFilter", item.colorInt)

            val statusPrefix = when {
                row.isTomorrowFirst -> if (item.startTime.hour < 12) "明早 · " else "明日首节 · "
                item.status == WidgetClassStatus.IN_PROGRESS -> "上课中 · "
                item.status == WidgetClassStatus.NEXT -> "下节 · "
                else -> ""
            }
            val meta = buildString {
                append(statusPrefix)
                append(item.startTime.format(compactTimeFmt))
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
            val secondaryColor = when {
                row.isTomorrowFirst -> ContextCompat.getColor(context, R.color.widget_status_next_text)
                item.status == WidgetClassStatus.IN_PROGRESS -> ContextCompat.getColor(context, R.color.widget_status_active_text)
                item.status == WidgetClassStatus.NEXT -> ContextCompat.getColor(context, R.color.widget_status_next_text)
                item.status == WidgetClassStatus.FINISHED -> ContextCompat.getColor(context, R.color.widget_text_muted)
                else -> ContextCompat.getColor(context, R.color.widget_text_secondary)
            }
            views.setTextColor(R.id.tv_compact_course_name, primaryColor)
            views.setTextColor(R.id.tv_compact_meta, secondaryColor)
            views.setOnClickFillInIntent(
                R.id.widget_compact_item_root,
                Intent().putExtra(MainActivity.EXTRA_TARGET_TAB, 0)
            )
        }

        is CompactWidgetRow.TodoRow -> {
            val todo = row.item
            views.setTextViewText(R.id.tv_compact_course_name, "待办 · ${todo.title}")
            views.setInt(R.id.iv_compact_color_bar, "setColorFilter", todo.colorInt)
            val meta = buildList {
                add(todo.dueLabel)
                if (todo.courseName.isNotBlank()) add(todo.courseName)
            }.joinToString(" · ")
            views.setTextViewText(R.id.tv_compact_meta, meta)
            views.setTextColor(
                R.id.tv_compact_course_name,
                ContextCompat.getColor(context, R.color.widget_text_primary)
            )
            views.setTextColor(
                R.id.tv_compact_meta,
                ContextCompat.getColor(
                    context,
                    if (todo.isOverdue) R.color.widget_status_active_text else R.color.widget_status_next_text
                )
            )
            views.setOnClickFillInIntent(
                R.id.widget_compact_item_root,
                Intent().putExtra(MainActivity.EXTRA_TARGET_TAB, 2)
            )
        }
    }
    return views
}

private class TodayCompactRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var rows: List<CompactWidgetRow> = emptyList()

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
            CompactWidgetRow.CourseRow(item, isTomorrowFirst = feed.isShowingTomorrow && idx == 0)
        }
        val todoRows = feed.todos
            .take(4)
            .map { CompactWidgetRow.TodoRow(it) }
        rows = courseRows + todoRows
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_today_compact_item)
        return buildCompactWidgetRowView(context, row)
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
