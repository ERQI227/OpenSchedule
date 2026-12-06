package io.github.openschedule.ui.todo

import android.Manifest
import android.app.AlarmManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.NoticeSmartParser
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.ui.mine.ChineseDatePickerDialog
import io.github.openschedule.widget.ScheduleWidgetData
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class TodoPalette(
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
private fun rememberTodoPalette(): TodoPalette {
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

/**
 * 「待办与通知」主页面：
 * - 顶部快捷「粘贴提取」+ 手动添加；
 * - 实时搜索框 + 顶部 3 枚分类统计卡（待办 / 课表异动 / 通知原文）；
 * - 课程色点、动态倒计时红框警示胶囊、一键「标记完成」与已完成历史折叠区。
 */
@Composable
fun TodoHubScreen(
    bundle: ScheduleBundle?,
    items: List<CampusItem>,
    onSaveItem: (CampusItem) -> Unit,
    onToggleComplete: (Long, Boolean) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearCompleted: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val palette = rememberTodoPalette()
    var selectedCategory by rememberSaveable { mutableStateOf(CampusItemCategory.TODO) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showCompletedSection by rememberSaveable { mutableStateOf(false) }

    var showSmartPasteDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<CampusItem?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    // 每 30 秒自动刷新倒计时文本
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    val courses = bundle?.courses.orEmpty()
    val todoPendingCount = remember(items) {
        items.count { it.category == CampusItemCategory.TODO && !it.isCompleted }
    }
    val changePendingCount = remember(items) {
        items.count { it.category == CampusItemCategory.SCHEDULE_CHANGE && !it.isCompleted }
    }
    // 「通知原文」升级为全部原文归档：汇总所有保留了原始通知文本的记录（含已提取成待办/异动的记录）
    val noticeTotalCount = remember(items) {
        items.count { it.sourceText.isNotBlank() || it.category == CampusItemCategory.NOTICE }
    }

    val filteredByCategoryAndQuery = remember(items, selectedCategory, searchQuery) {
        val q = searchQuery.trim()
        val matchedQuery = items.filter { item ->
            q.isBlank() ||
                item.title.contains(q, ignoreCase = true) ||
                item.courseName.contains(q, ignoreCase = true) ||
                item.content.contains(q, ignoreCase = true) ||
                item.sourceText.contains(q, ignoreCase = true)
        }
        if (selectedCategory == CampusItemCategory.NOTICE) {
            matchedQuery
                .filter { it.sourceText.isNotBlank() || it.category == CampusItemCategory.NOTICE }
                .sortedByDescending { it.createdAtMillis }
        } else {
            matchedQuery.filter { it.category == selectedCategory }
        }
    }
    val activeItems = remember(filteredByCategoryAndQuery, selectedCategory) {
        if (selectedCategory == CampusItemCategory.NOTICE) {
            filteredByCategoryAndQuery
        } else {
            filteredByCategoryAndQuery.filter { !it.isCompleted }
        }
    }
    val completedItems = remember(filteredByCategoryAndQuery, selectedCategory) {
        if (selectedCategory == CampusItemCategory.NOTICE) {
            emptyList()
        } else {
            filteredByCategoryAndQuery.filter { it.isCompleted }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.pageBg)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 顶部标题栏 + 粘贴提取 / 新建按钮
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "待办与通知",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { showSmartPasteDialog = true },
                            shape = RoundedCornerShape(20.dp),
                            color = palette.actionPillBg,
                            border = BorderStroke(1.dp, palette.selectedTabBorder.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = null,
                                    tint = palette.actionPillText,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "粘贴提取",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.actionPillText
                                )
                            }
                        }

                        Surface(
                            onClick = { showCreateDialog = true },
                            shape = CircleShape,
                            color = palette.cardBg,
                            border = BorderStroke(1.dp, palette.subtleBorder)
                        ) {
                            Box(
                                modifier = Modifier.size(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "手动添加",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. 圆角搜索框
            item(key = "search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = "搜索课程、作业或关键字",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = if (searchQuery.isNotBlank()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清除搜索")
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.searchBg,
                        unfocusedContainerColor = palette.searchBg,
                        focusedBorderColor = palette.selectedTabBorder,
                        unfocusedBorderColor = palette.subtleBorder
                    )
                )
            }

            // 3. 顶部 3 枚分类统计切换卡
            item(key = "category_cards") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CategorySummaryCard(
                        icon = Icons.Default.CheckCircle,
                        title = "待办",
                        subtitle = "$todoPendingCount 件待处理",
                        selected = selectedCategory == CampusItemCategory.TODO,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedCategory = CampusItemCategory.TODO }
                    )
                    CategorySummaryCard(
                        icon = Icons.AutoMirrored.Filled.EventNote,
                        title = "课表异动",
                        subtitle = "$changePendingCount 条异动",
                        selected = selectedCategory == CampusItemCategory.SCHEDULE_CHANGE,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedCategory = CampusItemCategory.SCHEDULE_CHANGE }
                    )
                    CategorySummaryCard(
                        icon = Icons.AutoMirrored.Filled.Article,
                        title = "通知原文",
                        subtitle = "$noticeTotalCount 条原文",
                        selected = selectedCategory == CampusItemCategory.NOTICE,
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedCategory = CampusItemCategory.NOTICE }
                    )
                }
            }

            // 4. 活跃待办/异动/通知列表
            if (activeItems.isEmpty() && completedItems.isEmpty()) {
                item(key = "empty_state") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = palette.cardBg,
                        border = BorderStroke(1.dp, palette.subtleBorder.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = when (selectedCategory) {
                                    CampusItemCategory.TODO -> "当前没有待办作业或任务"
                                    CampusItemCategory.SCHEDULE_CHANGE -> "暂无课表异动记录"
                                    CampusItemCategory.NOTICE -> "暂无通知原文归档"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "复制学习通或微信群里的作业/调课消息，点击右上角「粘贴提取」即可离线自动识别课程与截止时间。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { showSmartPasteDialog = true },
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("粘贴通知提取")
                                }
                                OutlinedButton(
                                    onClick = { showCreateDialog = true },
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("手动添加")
                                }
                            }
                        }
                    }
                }
            } else if (selectedCategory == CampusItemCategory.NOTICE) {
                items(activeItems, key = { "notice_${it.id}" }) { item ->
                    NoticeArchiveCard(
                        item = item,
                        palette = palette,
                        onClick = { editingItem = item },
                        onShowMessage = onShowMessage
                    )
                }
            } else {
                items(activeItems, key = { "active_${it.id}" }) { item ->
                    CampusItemCard(
                        item = item,
                        nowMillis = nowMillis,
                        palette = palette,
                        onClick = { editingItem = item },
                        onToggleComplete = { onToggleComplete(item.id, !item.isCompleted) }
                    )
                }

                // 5. 已完成历史折叠区
                if (completedItems.isNotEmpty()) {
                    item(key = "completed_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showCompletedSection = !showCompletedSection }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "已完成（${completedItems.size}）",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    imageVector = if (showCompletedSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (showCompletedSection) {
                                TextButton(onClick = onClearCompleted) {
                                    Text("清空已完成", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    if (showCompletedSection) {
                        items(completedItems, key = { "done_${it.id}" }) { item ->
                            CampusItemCard(
                                item = item,
                                nowMillis = nowMillis,
                                palette = palette,
                                onClick = { editingItem = item },
                                onToggleComplete = { onToggleComplete(item.id, !item.isCompleted) }
                            )
                        }
                    }
                }
            }

            item(key = "bottom_pad") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showSmartPasteDialog) {
        SmartPasteNoticeDialog(
            courses = courses,
            onDismiss = { showSmartPasteDialog = false },
            onSave = { item ->
                onSaveItem(item)
                selectedCategory = item.category
                showSmartPasteDialog = false
            },
            onShowMessage = onShowMessage
        )
    }

    if (showCreateDialog) {
        CampusItemEditDialog(
            initialItem = null,
            defaultCategory = selectedCategory,
            courses = courses,
            onDismiss = { showCreateDialog = false },
            onSave = { item ->
                onSaveItem(item)
                selectedCategory = item.category
                showCreateDialog = false
            },
            onDelete = null
        )
    }

    editingItem?.let { current ->
        CampusItemEditDialog(
            initialItem = current,
            defaultCategory = current.category,
            courses = courses,
            onDismiss = { editingItem = null },
            onSave = { updated ->
                onSaveItem(updated)
                editingItem = null
            },
            onDelete = {
                onDeleteItem(current.id)
                editingItem = null
            }
        )
    }
}

@Composable
private fun CategorySummaryCard(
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
private fun NoticeArchiveCard(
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
private fun CampusItemCard(
    item: CampusItem,
    nowMillis: Long,
    palette: TodoPalette,
    onClick: () -> Unit,
    onToggleComplete: () -> Unit
) {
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

            // 第三行：截止时间 & 提醒标志  |  一键「标记完成」胶囊按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = dateFooter,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                        )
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

/** 免登录「粘贴通知智能提取」弹窗（零网络纯本地规则提取） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartPasteNoticeDialog(
    courses: List<Course>,
    onDismiss: () -> Unit,
    onSave: (CampusItem) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(CampusItemCategory.TODO) }
    var courseName by remember { mutableStateOf("") }
    var colorHex by remember { mutableStateOf("#FFCC99") }
    var title by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var dueAtMillis by remember { mutableStateOf<Long?>(null) }
    var remindBeforeMinutes by remember { mutableIntStateOf(0) }
    var parsedOnce by remember { mutableStateOf(false) }

    fun applySmartParse(input: String) {
        val draft = NoticeSmartParser.parse(rawText = input, knownCourses = courses)
        category = draft.category
        courseName = draft.courseName
        colorHex = draft.colorHex
        title = draft.title
        location = draft.locationHint.orEmpty()
        dueAtMillis = draft.dueAtMillis
        parsedOnce = input.isNotBlank()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("粘贴通知智能提取", fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "复制学习通 / 微信群通知，离线自动识别",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clipText = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clipText.isBlank()) {
                                onShowMessage("剪贴板里还没有文本内容")
                            } else {
                                rawText = clipText
                                applySmartParse(clipText)
                            }
                        }
                    ) {
                        Text("读取剪贴板")
                    }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        applySmartParse(it)
                    },
                    label = { Text("粘贴通知原文") },
                    placeholder = { Text("例如：【学习通】高等数学A 第三章作业，请于12月8日 23:59前提交……") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                AnimatedVisibility(visible = parsedOnce) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "自动识别结果（可微调）",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        // 分类微调
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CampusItemCategory.entries.forEach { cat ->
                                val selected = category == cat
                                Surface(
                                    onClick = { category = cat },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = cat.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("标题") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = location,
                            onValueChange = { location = it },
                            label = { Text("地点（选填）") },
                            placeholder = { Text("如：8703教室 / 实验楼302") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = courseName,
                            onValueChange = {
                                courseName = it
                                val matched = courses.firstOrNull { c -> c.name.equals(it.trim(), ignoreCase = true) }
                                if (matched != null) colorHex = matched.colorHex
                            },
                            label = { Text("关联课程 / 来源（选填）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        val dueSummary = remember(dueAtMillis) {
                            if (dueAtMillis == null) {
                                "未识别到明确截止时间（入库后可手动点开修改）"
                            } else {
                                val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(dueAtMillis!!), ZoneId.systemDefault())
                                "识别截止时间：${dt.format(DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm"))}"
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = dueSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }

                        if (dueAtMillis != null) {
                            RemindBeforeSelector(
                                selectedMinutes = remindBeforeMinutes,
                                onSelect = { remindBeforeMinutes = it }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = title.trim().isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                onClick = {
                    val cleanLocation = location.trim()
                    val cleanRaw = rawText.trim()
                    val finalContent = if (cleanLocation.isNotBlank() && !cleanRaw.startsWith("地点：")) {
                        "地点：$cleanLocation\n$cleanRaw"
                    } else {
                        cleanRaw
                    }
                    onSave(
                        CampusItem(
                            category = category,
                            courseName = courseName.trim(),
                            colorHex = colorHex,
                            title = title.trim(),
                            content = finalContent,
                            dueAtMillis = dueAtMillis,
                            remindBeforeMinutes = if (dueAtMillis != null) remindBeforeMinutes else 0,
                            sourceText = cleanRaw
                        )
                    )
                }
            ) {
                Text("保存入库")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 手动新建 / 编辑待办、课表异动与通知弹窗 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CampusItemEditDialog(
    initialItem: CampusItem?,
    defaultCategory: CampusItemCategory,
    courses: List<Course>,
    onDismiss: () -> Unit,
    onSave: (CampusItem) -> Unit,
    onDelete: (() -> Unit)?
) {
    val zone = ZoneId.systemDefault()
    val initDueDt = remember(initialItem?.dueAtMillis) {
        initialItem?.dueAtMillis?.let {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone)
        }
    }

    var category by remember { mutableStateOf(initialItem?.category ?: defaultCategory) }
    var courseName by remember { mutableStateOf(initialItem?.courseName ?: "") }
    var colorHex by remember { mutableStateOf(initialItem?.colorHex ?: "#FFCC99") }
    var title by remember { mutableStateOf(initialItem?.title ?: "") }
    var content by remember { mutableStateOf(initialItem?.content ?: "") }
    var hasDueDate by remember { mutableStateOf(initDueDt != null || (initialItem == null && defaultCategory == CampusItemCategory.TODO)) }
    var dueDate by remember { mutableStateOf(initDueDt?.toLocalDate() ?: LocalDate.now().plusDays(1)) }
    var dueHourText by remember { mutableStateOf((initDueDt?.hour ?: 23).toString().padStart(2, '0')) }
    var dueMinuteText by remember { mutableStateOf((initDueDt?.minute ?: 59).toString().padStart(2, '0')) }
    var remindBeforeMinutes by remember { mutableIntStateOf(initialItem?.remindBeforeMinutes ?: 0) }
    var pickingDate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (initialItem == null) "新建待办 / 通知" else "编辑详情",
                    fontWeight = FontWeight.SemiBold
                )
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "删除",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 分类分段选择
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CampusItemCategory.entries.forEach { cat ->
                        val selected = category == cat
                        Surface(
                            onClick = { category = cat },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cat.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // 2. 标题与内容
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 60) title = it },
                    label = { Text("标题") },
                    placeholder = { Text("如：第三章作业 / 实验报告3 / 更换教室") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // 3. 关联课程（支持从当前课表一键点选并继承色点）
                OutlinedTextField(
                    value = courseName,
                    onValueChange = {
                        courseName = it
                        val matched = courses.firstOrNull { c -> c.name.equals(it.trim(), ignoreCase = true) }
                        colorHex = matched?.colorHex
                            ?: if (it.isNotBlank()) CoursePalette.pickForName(it) else "#FFCC99"
                    },
                    label = { Text("关联课程（选填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (courses.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        courses.take(10).forEach { course ->
                            val selected = courseName == course.name
                            val dot = Color(ScheduleWidgetData.parseColorIntSafe(course.colorHex))
                            Surface(
                                onClick = {
                                    courseName = course.name
                                    colorHex = course.colorHex
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dot)
                                    )
                                    Text(
                                        text = course.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. 截止日期与时间
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("设置截止时间与倒计时", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Switch(checked = hasDueDate, onCheckedChange = { hasDueDate = it })
                }

                if (hasDueDate) {
                    Surface(
                        onClick = { pickingDate = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "${dueDate.year}年${dueDate.monthValue}月${dueDate.dayOfMonth}日",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = dueHourText,
                            onValueChange = { s -> dueHourText = s.filter { it.isDigit() }.take(2) },
                            label = { Text("时 (0-23)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dueMinuteText,
                            onValueChange = { s -> dueMinuteText = s.filter { it.isDigit() }.take(2) },
                            label = { Text("分 (0-59)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    RemindBeforeSelector(
                        selectedMinutes = remindBeforeMinutes,
                        onSelect = { remindBeforeMinutes = it }
                    )
                }

                // 5. 备注 / 通知详情
                OutlinedTextField(
                    value = content,
                    onValueChange = { if (it.length <= 1000) content = it },
                    label = { Text("详情备注 / 通知原文（选填）") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = title.trim().isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                onClick = {
                    val computedDue = if (hasDueDate) {
                        val h = (dueHourText.toIntOrNull() ?: 23).coerceIn(0, 23)
                        val m = (dueMinuteText.toIntOrNull() ?: 59).coerceIn(0, 59)
                        LocalDateTime.of(dueDate, LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
                    } else {
                        null
                    }
                    onSave(
                        CampusItem(
                            id = initialItem?.id ?: 0L,
                            category = category,
                            courseName = courseName.trim(),
                            colorHex = colorHex,
                            title = title.trim(),
                            content = content.trim(),
                            dueAtMillis = computedDue,
                            remindBeforeMinutes = if (computedDue != null) remindBeforeMinutes else 0,
                            isCompleted = initialItem?.isCompleted ?: false,
                            completedAtMillis = initialItem?.completedAtMillis,
                            sourceText = initialItem?.sourceText?.ifBlank { content.trim() } ?: content.trim(),
                            createdAtMillis = initialItem?.createdAtMillis ?: System.currentTimeMillis()
                        )
                    )
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (pickingDate) {
        ChineseDatePickerDialog(
            title = "选择截止日期",
            initialDate = dueDate,
            onDismiss = { pickingDate = false },
            onConfirm = {
                dueDate = it
                pickingDate = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindBeforeSelector(
    selectedMinutes: Int,
    onSelect: (Int) -> Unit
) {
    val context = LocalContext.current
    var permTick by remember { mutableIntStateOf(0) }
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permTick += 1
    }

    val notificationGranted = remember(permTick, selectedMinutes) {
        val postGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        postGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val exactAlarmGranted = remember(permTick, selectedMinutes) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    val options = listOf(
        0 to "不提醒",
        30 to "提前30分",
        60 to "提前1小时",
        180 to "提前3小时",
        1440 to "提前1天"
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "截止前本地通知提醒（默认不提醒）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (mins, label) ->
                val selected = selectedMinutes == mins
                Surface(
                    onClick = { onSelect(mins) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 若用户选择了提前提醒但缺少通知或精确闹钟权限，当场提示并支持一键授权
        if (selectedMinutes > 0 && (!notificationGranted || !exactAlarmGranted)) {
            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val warnBg = if (isDark) Color(0xFF3E2712) else Color(0xFFFFFBEB)
            val warnFg = if (isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = warnBg,
                border = BorderStroke(1.dp, warnFg.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = warnFg,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (!notificationGranted) {
                                "未开启通知权限，到点无法响铃提醒"
                            } else {
                                "未放行精确闹钟，息屏时可能延迟 5~15 分钟"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = warnFg
                        )
                    }
                    TextButton(
                        onClick = {
                            if (!notificationGranted) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            }
                                        )
                                    }
                                }
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                    )
                                }
                            }
                        }
                    ) {
                        Text("去开启", color = warnFg, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
