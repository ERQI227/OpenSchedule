package io.github.openschedule.ui.todo

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.ScheduleBundle
import kotlinx.coroutines.delay

/**
 * 「待办与通知」主页面：
 * - 顶部快捷「粘贴提取」+ 手动添加；
 * - 实时搜索框 + 顶部 3 枚分类统计卡（待办 / 课表异动 / 通知原文）；
 * - 课程色点、动态倒计时红框警示胶囊、一键写入系统时钟真闹钟、一键「标记完成」与已完成历史折叠区。
 */
@Composable
fun TodoHubScreen(
    bundle: ScheduleBundle?,
    items: List<CampusItem>,
    pendingNoticeText: String? = null,
    onConsumePendingNoticeText: () -> Unit = {},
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
    var smartPasteInitialText by remember { mutableStateOf("") }
    var editingItem by remember { mutableStateOf<CampusItem?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    // 接收来自系统选中文字（ACTION_PROCESS_TEXT）或外部分享的通知文本，直接弹出智能提取框预填解析
    LaunchedEffect(pendingNoticeText) {
        val incoming = pendingNoticeText?.trim().orEmpty()
        if (incoming.isNotBlank()) {
            smartPasteInitialText = incoming
            showSmartPasteDialog = true
            onConsumePendingNoticeText()
        }
    }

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
    // 「通知原文」汇总所有保留了原始通知文本的记录（含已提取成待办/异动的记录）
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
                        onToggleComplete = { onToggleComplete(item.id, !item.isCompleted) },
                        onShowMessage = onShowMessage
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
                                onToggleComplete = { onToggleComplete(item.id, !item.isCompleted) },
                                onShowMessage = onShowMessage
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
            initialRawText = smartPasteInitialText,
            onDismiss = {
                showSmartPasteDialog = false
                smartPasteInitialText = ""
            },
            onSave = { item ->
                onSaveItem(item)
                selectedCategory = item.category
                showSmartPasteDialog = false
                smartPasteInitialText = ""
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
            onDelete = null,
            onShowMessage = onShowMessage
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
            },
            onShowMessage = onShowMessage
        )
    }
}
