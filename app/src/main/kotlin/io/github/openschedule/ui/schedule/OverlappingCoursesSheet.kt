package io.github.openschedule.ui.schedule

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.TimeSlot

internal data class OverlappingCourseItem(
    val course: Course,
    val session: CourseSession,
    val resolvedColorHex: String,
    val isCurrentWeek: Boolean,
    val pageWeek: Int
)

/** 拾光同款「重叠课程列表」底部抽屉：支持滑动查看同时间格本周课与未来未开课课程（斜条纹区分） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OverlappingCoursesBottomSheet(
    items: List<OverlappingCourseItem>,
    timeSlots: List<TimeSlot>,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSelectCourse: (OverlappingCourseItem) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val primaryTextBase = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1F2937)
    val secondaryTextBase = if (isDark) Color(0xFFCBD5E1) else Color(0xFF374151)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "重叠课程列表",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                textAlign = TextAlign.Center
            )

            items.forEach { item ->
                val rawColor = parseColorSafe(item.resolvedColorHex)
                val baseBg = if (isDark) darkenForDarkMode(rawColor) else rawColor
                val timeDesc = if (item.session.isCustomTime) {
                    "自定义时间 (${item.session.timeLabel()})"
                } else {
                    val startN = item.session.startNode ?: 1
                    val endN = item.session.endNode ?: startN
                    val startTime = timeSlots.firstOrNull { it.node == startN }?.startTime
                    val endTime = timeSlots.firstOrNull { it.node == endN }?.endTime
                    val clockText = if (startTime != null && endTime != null) " ($startTime-$endTime)" else ""
                    val nodeLabel = if (startN == endN) "第${startN}节" else "第${startN}-${endN}节"
                    "$nodeLabel$clockText"
                }
                val futureWeeksHint = if (!item.isCurrentWeek) {
                    val futureWeeks = item.session.weeks.filter { it > item.pageWeek }
                    val rangeStr = formatCompactWeeks(futureWeeks)
                    if (rangeStr.isNotEmpty()) " · 第${rangeStr}周" else ""
                } else {
                    ""
                }
                val teacher = item.session.teacherOverride.ifBlank { item.course.teacher }

                Surface(
                    onClick = { onSelectCourse(item) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (item.isCurrentWeek) baseBg else baseBg.copy(alpha = if (isDark) 0.28f else 0.34f),
                    shadowElevation = if (item.isCurrentWeek) 2.dp else 0.dp
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // 未开课/非本周课程叠加 45° 柔和斜条纹纹理，直观区分状态
                        if (!item.isCurrentWeek) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val stripeStep = 12.dp.toPx()
                                val stripeWidth = 4.dp.toPx()
                                val stripeColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.55f)
                                val span = size.width + size.height
                                var x = -size.height
                                while (x < span) {
                                    drawLine(
                                        color = stripeColor,
                                        start = Offset(x, size.height),
                                        end = Offset(x + size.height, 0f),
                                        strokeWidth = stripeWidth
                                    )
                                    x += stripeStep
                                }
                            }
                        }

                        val titleAlpha = if (item.isCurrentWeek) 1f else 0.58f
                        val bodyAlpha = if (item.isCurrentWeek) 0.88f else 0.52f

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.course.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryTextBase.copy(alpha = titleAlpha),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!item.isCurrentWeek) {
                                    Text(
                                        text = "未开课",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = primaryTextBase.copy(alpha = 0.55f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "时间：$timeDesc$futureWeeksHint",
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryTextBase.copy(alpha = bodyAlpha)
                            )
                            if (item.session.location.isNotBlank()) {
                                Text(
                                    text = "地点：${item.session.location}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextBase.copy(alpha = bodyAlpha)
                                )
                            }
                            if (teacher.isNotBlank()) {
                                Text(
                                    text = "老师：$teacher",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextBase.copy(alpha = bodyAlpha)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatCompactWeeks(weeks: List<Int>): String {
    if (weeks.isEmpty()) return ""
    val sorted = weeks.distinct().sorted()
    val ranges = mutableListOf<String>()
    var start = sorted.first()
    var prev = start
    for (i in 1 until sorted.size) {
        val cur = sorted[i]
        if (cur == prev + 1) {
            prev = cur
        } else {
            ranges += if (start == prev) "$start" else "$start-$prev"
            start = cur
            prev = cur
        }
    }
    ranges += if (start == prev) "$start" else "$start-$prev"
    return ranges.joinToString(",")
}
