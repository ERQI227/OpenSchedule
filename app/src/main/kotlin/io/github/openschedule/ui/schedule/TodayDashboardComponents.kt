package io.github.openschedule.ui.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.ResolvedCourseSession
import io.github.openschedule.core.model.WeekUtils
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
internal fun HeroStatusCard(
    isViewingToday: Boolean,
    isHoliday: Boolean,
    totalCount: Int,
    finishedCount: Int,
    focusItem: ResolvedCourseSession?,
    focusStatus: DashboardSessionStatus?,
    focusColorHex: String?,
    tomorrowFirst: ResolvedCourseSession?,
    nowTime: LocalTime,
    isDark: Boolean,
    onClickCourse: (ResolvedCourseSession) -> Unit
) {
    val accent = focusColorHex?.let { parseColorSafe(it) } ?: MaterialTheme.colorScheme.primary
    val containerColor = MaterialTheme.colorScheme.surface
    val borderColor = if (focusStatus == DashboardSessionStatus.IN_PROGRESS) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (isDark) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (focusItem != null) {
                    Modifier.clickable { onClickCourse(focusItem) }
                } else {
                    Modifier
                }
            )
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            // 左侧一课一色状态色条
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(if (isDark) darkenForDarkMode(accent) else accent)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!isViewingToday) {
                    val firstTomorrow = focusItem
                    Text(
                        text = "明日概览",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (firstTomorrow != null) {
                        Text(
                            text = "明日共 $totalCount 节课 · 首节 ${firstTomorrow.startTimeStr}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${firstTomorrow.course.name}${if (firstTomorrow.location.isNotBlank()) " · @${firstTomorrow.location}" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = if (isHoliday) "明日放假停课" else "明日无课",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "暂无排课安排，可自由规划时间",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (focusItem != null && focusStatus == DashboardSessionStatus.IN_PROGRESS) {
                    val totalMins = ChronoUnit.MINUTES.between(focusItem.startTime, focusItem.endTime).coerceAtLeast(1)
                    val elapsedMins = ChronoUnit.MINUTES.between(focusItem.startTime, nowTime).coerceIn(0, totalMins)
                    val remainMins = (totalMins - elapsedMins).coerceAtLeast(1)
                    val progress = (elapsedMins.toFloat() / totalMins.toFloat()).coerceIn(0f, 1f)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A))
                            )
                            Text(
                                text = "正在上课 · 距离下课还有 ${formatDurationMinutes(remainMins)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
                            )
                        }
                        Text(
                            text = "${finishedCount + 1}/$totalCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = focusItem.course.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${focusItem.startTimeStr}-${focusItem.endTimeStr}" +
                            (if (focusItem.location.isNotBlank()) " · @${focusItem.location}" else "") +
                            (if (focusItem.teacher.isNotBlank()) " · ${focusItem.teacher}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else if (focusItem != null && focusStatus == DashboardSessionStatus.NEXT) {
                    val waitMins = ChronoUnit.MINUTES.between(nowTime, focusItem.startTime).coerceAtLeast(1)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "下节课 · 还有 ${formatDurationMinutes(waitMins)} 开始",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "已完成 $finishedCount/$totalCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = focusItem.course.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${focusItem.session.timeLabel()}（${focusItem.startTimeStr}-${focusItem.endTimeStr}）" +
                            (if (focusItem.location.isNotBlank()) " · @${focusItem.location}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = when {
                            isHoliday -> "今日放假停课"
                            totalCount > 0 -> "今日 $totalCount 节课已全部结束"
                            else -> "今日无课"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val tomorrowHint = if (tomorrowFirst != null) {
                        "明日首节：${tomorrowFirst.startTimeStr} ${tomorrowFirst.course.name}" +
                            if (tomorrowFirst.location.isNotBlank()) "（@${tomorrowFirst.location}）" else ""
                    } else {
                        "明天也暂无排课，好好休息吧"
                    }
                    Text(
                        text = tomorrowHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun TimelineCourseRow(
    item: ResolvedCourseSession,
    status: DashboardSessionStatus,
    accentColor: Color,
    nowTime: LocalTime,
    isViewingToday: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    isDark: Boolean,
    onClick: () -> Unit
) {
    val isFinished = status == DashboardSessionStatus.FINISHED
    val isInProgress = status == DashboardSessionStatus.IN_PROGRESS
    val isNext = status == DashboardSessionStatus.NEXT
    val barColor = when {
        isFinished -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
        isDark -> darkenForDarkMode(accentColor)
        else -> accentColor
    }
    val dotColor = when {
        isInProgress -> if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
        isNext -> MaterialTheme.colorScheme.primary
        isFinished -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    }
    val lineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

    val (badgeText, badgeBg, badgeFg) = when {
        !isViewingToday -> Triple(
            item.session.timeLabel(),
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        isInProgress -> {
            val remain = ChronoUnit.MINUTES.between(nowTime, item.endTime).coerceAtLeast(1)
            Triple(
                "上课中 · 剩${formatDurationMinutes(remain)}",
                if (isDark) Color(0xFF14532D) else Color(0xFFDCFCE7),
                if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D)
            )
        }
        isNext -> {
            val wait = ChronoUnit.MINUTES.between(nowTime, item.startTime).coerceAtLeast(1)
            Triple(
                "下节课 · ${formatDurationMinutes(wait)}后",
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        isFinished -> Triple(
            "已结束",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
        else -> Triple(
            "待上课",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top
    ) {
        // 左侧时间刻度
        Column(
            modifier = Modifier
                .width(48.dp)
                .padding(top = 6.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = item.startTimeStr,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isFinished) FontWeight.Medium else FontWeight.Bold,
                color = if (isFinished) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = item.endTimeStr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
            )
        }

        // 中间时间轴竖线与节点圆点
        Column(
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(10.dp)
                    .background(if (isFirst) Color.Transparent else lineColor)
            )
            Box(
                modifier = Modifier
                    .size(if (isInProgress || isNext) 11.dp else 8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .background(if (isLast) Color.Transparent else lineColor)
            )
        }

        // 右侧带一课一色色条的课程卡片
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(14.dp),
            color = if (isFinished) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = BorderStroke(
                width = if (isInProgress) 1.5.dp else 1.dp,
                color = if (isInProgress) {
                    dotColor.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 2.dp)
        ) {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                Box(
                    modifier = Modifier
                        .width(5.dp)
                        .fillMaxHeight()
                        .background(barColor)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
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
                            color = if (isFinished) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        item.overrideBadge?.let { ovBadge ->
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = ovBadge,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = badgeText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeFg,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = item.location.ifBlank { "未设地点" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.teacher.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = item.teacher,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text(
                        text = "${item.session.timeLabel()} · ${WeekUtils.formatWeeks(item.session.weeks)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun DashboardTodoCard(
    item: CampusItem,
    nowMillis: Long,
    isDark: Boolean,
    onToggleComplete: () -> Unit,
    onClick: () -> Unit
) {
    val dueMillis = item.dueAtMillis
    val isOverdue = dueMillis != null && dueMillis < nowMillis
    val dueLabel = remember(dueMillis, nowMillis) {
        formatDashboardDueHint(dueMillis, nowMillis)
    }
    val dueColor = if (isOverdue) {
        if (isDark) Color(0xFFFCA5A5) else Color(0xFFDC2626)
    } else {
        if (isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleComplete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (item.isCompleted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = "完成待办",
                    tint = if (item.isCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(parseColorSafe(item.colorHex))
                    )
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val meta = buildList {
                    if (item.courseName.isNotBlank()) add(item.courseName)
                    if (dueLabel.isNotBlank()) add(dueLabel)
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (dueLabel.isNotBlank()) dueColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun formatDurationMinutes(totalMinutes: Long): String {
    val safe = totalMinutes.coerceAtLeast(1)
    val h = safe / 60
    val m = safe % 60
    return when {
        h > 0 && m > 0 -> "${h}小时${m}分"
        h > 0 -> "${h}小时"
        else -> "${m}分钟"
    }
}

private fun formatDashboardDueHint(dueMillis: Long?, nowMillis: Long): String {
    if (dueMillis == null) return ""
    val zone = ZoneId.systemDefault()
    val dueDt = Instant.ofEpochMilli(dueMillis).atZone(zone)
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val hm = dueDt.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
    val diffMins = (dueMillis - nowMillis) / 60_000L
    return when {
        diffMins < 0 -> "已逾期（${dueDt.monthValue}/${dueDt.dayOfMonth} $hm）"
        diffMins < 60 -> "剩 ${diffMins.coerceAtLeast(1)} 分钟 · $hm 截止"
        dueDt.toLocalDate() == today -> "今天 $hm 截止（剩 ${formatDurationMinutes(diffMins)}）"
        dueDt.toLocalDate() == today.plusDays(1) -> "明天 $hm 截止"
        else -> "${dueDt.monthValue}月${dueDt.dayOfMonth}日 $hm 截止"
    }
}
