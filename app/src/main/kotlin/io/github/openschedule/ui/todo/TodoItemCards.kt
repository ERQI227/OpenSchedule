package io.github.openschedule.ui.todo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.reminder.SystemAlarmHelper
import io.github.openschedule.widget.ScheduleWidgetData
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class TodoPalette(
    val pageBg: Color,
    val cardBg: Color,
    val searchBg: Color,
    val selectedTabBg: Color,
    val selectedTabBorder: Color,
    val selectedIconBg: Color,
    val selectedIconTint: Color,
    val unselectedIconBg: Color,
    val unselectedIconTint: Color,
    val actionPillBg: Color,
    val actionPillText: Color,
    val normalBadgeBg: Color,
    val normalBadgeText: Color,
    val urgentBadgeBg: Color,
    val urgentBadgeBorder: Color,
    val urgentBadgeText: Color,
    val accentText: Color,
    val subtleBorder: Color
)

@Composable
internal fun rememberTodoPalette(): TodoPalette {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    return remember(isDark, cs) {
        if (isDark) {
            TodoPalette(
                pageBg = cs.background,
                cardBg = cs.surface,
                searchBg = Color(0xFF172235),
                selectedTabBg = Color(0xFF263449),
                selectedTabBorder = Color(0xFF94A3B8),
                selectedIconBg = Color(0xFFF1F5F9),
                selectedIconTint = Color(0xFF0F172A),
                unselectedIconBg = Color(0xFF283548),
                unselectedIconTint = Color(0xFF94A3B8),
                actionPillBg = Color(0xFF334155),
                actionPillText = Color(0xFFF8FAFC),
                normalBadgeBg = Color(0xFF283446),
                normalBadgeText = Color(0xFFCBD5E1),
                urgentBadgeBg = Color(0xFF3E1818),
                urgentBadgeBorder = Color(0xFFDC6B6B),
                urgentBadgeText = Color(0xFFFCA5A5),
                accentText = Color(0xFFCBD5E1),
                subtleBorder = cs.outlineVariant
            )
        } else {
            TodoPalette(
                pageBg = cs.background,
                cardBg = cs.surface,
                searchBg = Color.White,
                selectedTabBg = Color(0xFFEEF2F6),
                selectedTabBorder = cs.primary,
                selectedIconBg = cs.primary,
                selectedIconTint = cs.onPrimary,
                unselectedIconBg = Color(0xFFF1F5F9),
                unselectedIconTint = Color(0xFF64748B),
                actionPillBg = Color(0xFFE2E8F0),
                actionPillText = Color(0xFF0F172A),
                normalBadgeBg = Color(0xFFF1F5F9),
                normalBadgeText = Color(0xFF475569),
                urgentBadgeBg = Color(0xFFFEF2F2),
                urgentBadgeBorder = Color(0xFFFCA5A5),
                urgentBadgeText = Color(0xFFDC2626),
                accentText = Color(0xFF334155),
                subtleBorder = cs.outlineVariant
            )
        }
    }
}

@Composable
internal fun CategorySummaryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    palette: TodoPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) palette.selectedTabBg else palette.cardBg,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) palette.selectedTabBorder else palette.subtleBorder
        ),
        shadowElevation = if (selected) 1.dp else 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selected) palette.selectedIconBg else palette.unselectedIconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) palette.selectedIconTint else palette.unselectedIconTint,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = if (selected) palette.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 「通知原文」归档卡片：展示完整原始通知文本、已提取分类标签与一键复制 */
@Composable
internal fun NoticeArchiveCard(
    item: CampusItem,
    palette: TodoPalette,
    onClick: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var expanded by remember(item.id) { mutableStateOf(false) }
    val rawBody = remember(item.sourceText, item.content, item.title) {
        item.sourceText.ifBlank { item.content }.ifBlank { item.title }
    }
    val createdLabel = remember(item.createdAtMillis) {
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(item.createdAtMillis), ZoneId.systemDefault())
        dt.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
    }
    val dotColor = Color(ScheduleWidgetData.parseColorIntSafe(item.colorHex))
    val categoryHint = when (item.category) {
        CampusItemCategory.TODO -> "已提取为待办"
        CampusItemCategory.SCHEDULE_CHANGE -> "已提取为课表异动"
        CampusItemCategory.NOTICE -> "纯通知原文"
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.subtleBorder.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = item.courseName.ifBlank { item.title },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.normalBadgeBg
                ) {
                    Text(
                        text = categoryHint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.normalBadgeText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = rawBody,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) 40 else 5,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "记录于 $createdLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (rawBody.length > 90 || rawBody.lines().size > 5) {
                        Text(
                            text = if (expanded) "收起" else "展开全文",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { expanded = !expanded }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("通知原文", rawBody))
                            onShowMessage("已复制通知原文")
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = palette.actionPillBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = palette.actionPillText,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "复制原文",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.actionPillText
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CampusItemCard(
    item: CampusItem,
    nowMillis: Long,
    palette: TodoPalette,
    onClick: () -> Unit,
    onToggleComplete: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val dotColor = Color(ScheduleWidgetData.parseColorIntSafe(item.colorHex))
    val countdown = remember(item.dueAtMillis, item.isCompleted, nowMillis) {
        formatCountdownBadge(item.dueAtMillis, item.isCompleted, nowMillis)
    }
    val dateFooter = remember(item.dueAtMillis, item.createdAtMillis) {
        val zone = ZoneId.systemDefault()
        val fmt = DateTimeFormatter.ofPattern("M月d日 HH:mm")
        if (item.dueAtMillis != null) {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(item.dueAtMillis!!), zone).format(fmt)
        } else {
            "记录于 " + LocalDateTime.ofInstant(Instant.ofEpochMilli(item.createdAtMillis), zone).format(fmt)
        }
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = palette.cardBg.copy(alpha = if (item.isCompleted) 0.72f else 1f),
        border = BorderStroke(1.dp, palette.subtleBorder.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 第一行：课程色点 + 课程名  |  右侧动态倒计时胶囊
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = item.courseName.ifBlank { item.category.label },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                countdown?.let { badge ->
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (badge.isUrgent) palette.urgentBadgeBg else palette.normalBadgeBg,
                        border = if (badge.isUrgent) BorderStroke(1.dp, palette.urgentBadgeBorder) else null
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (badge.isUrgent) {
                                Icon(
                                    imageVector = Icons.Default.Alarm,
                                    contentDescription = null,
                                    tint = palette.urgentBadgeText,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = badge.label,
                                fontSize = 11.5.sp,
                                fontWeight = if (badge.isUrgent) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (badge.isUrgent) palette.urgentBadgeText else palette.normalBadgeText
                            )
                        }
                    }
                }
            }

            // 第二行：主标题、地点行与内容预览
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (item.isCompleted) 0.55f else 1f),
                textDecoration = if (item.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val contentLines = remember(item.content) { item.content.lines() }
            val locationLine = remember(contentLines) {
                contentLines.firstOrNull()?.takeIf { it.startsWith("地点：") }?.removePrefix("地点：")?.trim()
            }
            val bodyPreview = remember(contentLines, locationLine) {
                val rest = if (locationLine != null) contentLines.drop(1) else contentLines
                rest.joinToString("\n").trim()
            }

            if (!locationLine.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = locationLine,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (bodyPreview.isNotBlank() && bodyPreview != item.title) {
                Text(
                    text = bodyPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (item.category == CampusItemCategory.NOTICE) 4 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 第三行：截止时间 & 提醒标志  |  「系统闹钟」+「标记完成」胶囊按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = dateFooter,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!item.isCompleted && item.dueAtMillis != null && item.remindBeforeMinutes > 0) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = "已开启截止前提醒",
                            tint = palette.accentText,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 未完成且有明确截止时间时，支持一键写入手机系统时钟真闹钟
                    if (!item.isCompleted && item.dueAtMillis != null) {
                        Surface(
                            onClick = {
                                SystemAlarmHelper.scheduleTodoSystemAlarm(
                                    context = context,
                                    title = item.title,
                                    dueAtMillis = item.dueAtMillis!!,
                                    remindBeforeMinutes = item.remindBeforeMinutes
                                ).onSuccess(onShowMessage)
                                    .onFailure { onShowMessage(it.message ?: "无法拉起系统时钟") }
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = palette.normalBadgeBg
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AlarmAdd,
                                    contentDescription = "写入系统时钟闹钟",
                                    tint = palette.normalBadgeText,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "系统闹钟",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.normalBadgeText
                                )
                            }
                        }
                    }

                    if (item.category != CampusItemCategory.NOTICE || item.isCompleted) {
                        Surface(
                            onClick = onToggleComplete,
                            shape = RoundedCornerShape(20.dp),
                            color = if (item.isCompleted) palette.normalBadgeBg else palette.actionPillBg
                        ) {
                            Text(
                                text = if (item.isCompleted) "恢复待办" else "标记完成",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (item.isCompleted) palette.normalBadgeText else palette.actionPillText,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class CountdownBadge(
    val label: String,
    val isUrgent: Boolean
)

private fun formatCountdownBadge(
    dueAtMillis: Long?,
    isCompleted: Boolean,
    nowMillis: Long
): CountdownBadge? {
    if (dueAtMillis == null || isCompleted) return null
    val diffMinutes = (dueAtMillis - nowMillis) / 60_000L
    if (diffMinutes <= 0) {
        val overMinutes = -diffMinutes
        val text = when {
            overMinutes < 60 -> "已逾期 ${overMinutes.coerceAtLeast(1)} 分"
            overMinutes < 1440 -> "已逾期 ${overMinutes / 60} 小时"
            else -> "已逾期 ${overMinutes / 1440} 天"
        }
        return CountdownBadge(label = text, isUrgent = true)
    }
    val days = diffMinutes / 1440
    val hours = (diffMinutes % 1440) / 60
    val mins = diffMinutes % 60
    return if (diffMinutes < 1440) {
        val label = if (hours > 0) "还剩 $hours 小时 $mins 分" else "还剩 ${mins.coerceAtLeast(1)} 分钟"
        CountdownBadge(label = label, isUrgent = true)
    } else {
        val label = if (hours > 0) "还剩 $days 天 $hours 小时" else "还剩 $days 天"
        CountdownBadge(label = label, isUrgent = false)
    }
}
