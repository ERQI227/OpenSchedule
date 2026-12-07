package io.github.openschedule.ui.mine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.CourseOverride
import io.github.openschedule.core.model.CourseOverrideType
import io.github.openschedule.core.model.ScheduleAdjustment
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleDateResolver
import io.github.openschedule.core.model.WeekUtils
import io.github.openschedule.ui.schedule.ExtraClassOverrideDialog
import java.time.LocalDate

/** 节假日放假停课 / 调休补课管理二级页（一次配置，全链路联动周课表、今日课表、小组件、提醒与 .ics） */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AdjustmentSettingsScreen(
    bundle: ScheduleBundle?,
    onBack: () -> Unit,
    onSaveAdjustment: (ScheduleAdjustment) -> Unit,
    onDeleteAdjustment: (Long) -> Unit,
    onSaveCourseOverride: (CourseOverride) -> Unit = {},
    onDeleteCourseOverride: (Long) -> Unit = {}
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showExtraClassDialog by remember { mutableStateOf(false) }
    val adjustments = bundle?.adjustments.orEmpty()
    val courseOverrides = bundle?.courseOverrides.orEmpty()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("调休与单节临时微调") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "添加放假或调休")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "intro_card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "全链路同步生效",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "设置「放假停课」或「调休补课」（如周日补上原周一的课）后，周课表、今日课表、桌面小组件、课前提醒和 .ics 日历导出都会自动同步更新。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (adjustments.isEmpty()) {
                item(key = "empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.EventBusy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "当前课表暂未设置放假或调休",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "点击右下角「+」即可添加国庆/五一调休或临时停课",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(adjustments, key = { "${it.id}-${it.date}" }) { item ->
                    val parsedDate = runCatching { LocalDate.parse(item.date) }.getOrNull()
                    val resolved = if (bundle != null && parsedDate != null) {
                        ScheduleDateResolver.resolveDay(bundle, parsedDate)
                    } else {
                        null
                    }
                    val isHoliday = item.type == AdjustmentType.HOLIDAY
                    val (badgeBg, badgeFg) = if (isHoliday) {
                        if (isDark) Color(0xFF450A0A) to Color(0xFFFCA5A5) else Color(0xFFFEE2E2) to Color(0xFFB91C1C)
                    } else {
                        if (isDark) Color(0xFF172554) to Color(0xFF93C5FD) else Color(0xFFDBEAFE) to Color(0xFF1D4ED8)
                    }
                    val dateTitle = if (parsedDate != null) {
                        "${parsedDate.year}年${parsedDate.monthValue}月${parsedDate.dayOfMonth}日（${WeekUtils.dayOfWeekName(parsedDate.dayOfWeek.value)}）"
                    } else {
                        item.date
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(badgeBg)
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = resolved?.badgeLabel ?: if (isHoliday) "休" else "调休",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeFg
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dateTitle,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = resolved?.detailLabel ?: item.note.ifBlank {
                                        if (isHoliday) "放假停课" else "调休补课"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteAdjustment(item.id) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除规则",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // 单节临时微调区（仅当日换教室/改节次、单次停课、临时加课）
            item(key = "overrides_header") {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "单节临时调课 / 停课 / 加课（${courseOverrides.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "也可在周课表/今日课表点击任意课程快速操作",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { showExtraClassDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("临时加课")
                    }
                }
            }

            if (courseOverrides.isEmpty()) {
                item(key = "overrides_empty") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "暂无单节临时微调记录。点击右上角「临时加课」或在课表点击单节课即可设置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(courseOverrides, key = { "ov_${it.id}" }) { ov ->
                    val (badgeText, badgeBg, badgeFg) = when (ov.type) {
                        CourseOverrideType.CANCEL_ONCE -> Triple(
                            "停课",
                            if (isDark) Color(0xFF450A0A) else Color(0xFFFEE2E2),
                            if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                        )
                        CourseOverrideType.MODIFY_ONCE -> Triple(
                            "临调",
                            if (isDark) Color(0xFF172554) else Color(0xFFDBEAFE),
                            if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
                        )
                        CourseOverrideType.EXTRA_ONCE -> Triple(
                            "加课",
                            if (isDark) Color(0xFF064E3B) else Color(0xFFD1FAE5),
                            if (isDark) Color(0xFF6EE7B7) else Color(0xFF047857)
                        )
                    }
                    val detailText = buildString {
                        append(ov.date)
                        val nodeDesc = when {
                            ov.newStartNode != null -> " · 第${ov.newStartNode}-${ov.newEndNode ?: ov.newStartNode}节"
                            ov.targetStartNode != null -> " · 第${ov.targetStartNode}-${ov.targetEndNode ?: ov.targetStartNode}节"
                            else -> ""
                        }
                        append(nodeDesc)
                        if (ov.newLocation.isNotBlank()) append(" · ${ov.newLocation}")
                        if (ov.note.isNotBlank()) append(" · ${ov.note}")
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(badgeBg)
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = badgeText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeFg
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ov.courseName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteCourseOverride(ov.id) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "撤销微调",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }

    if (showAddDialog) {
        AddAdjustmentDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { adj ->
                onSaveAdjustment(adj)
                showAddDialog = false
            }
        )
    }

    if (showExtraClassDialog) {
        ExtraClassOverrideDialog(
            knownCourses = bundle?.courses.orEmpty(),
            maxNodes = bundle?.schedule?.maxNodesPerDay ?: 12,
            onDismiss = { showExtraClassDialog = false },
            onConfirm = { ov ->
                onSaveCourseOverride(ov)
                showExtraClassDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddAdjustmentDialog(
    onDismiss: () -> Unit,
    onConfirm: (ScheduleAdjustment) -> Unit
) {
    var type by remember { mutableStateOf(AdjustmentType.HOLIDAY) }
    var targetDate by remember { mutableStateOf(LocalDate.now()) }
    var useSourceDate by remember { mutableStateOf(true) }
    var sourceDate by remember { mutableStateOf(LocalDate.now().minusDays(2)) }
    var sourceDayOfWeek by remember { mutableIntStateOf(1) }
    var note by remember { mutableStateOf("") }

    var pickingTargetDate by remember { mutableStateOf(false) }
    var pickingSourceDate by remember { mutableStateOf(false) }

    val quickNotes = if (type == AdjustmentType.HOLIDAY) {
        listOf("国庆放假", "五一放假", "元旦放假", "清明放假", "端午放假", "校运会停课")
    } else {
        listOf("国庆调休", "五一调休", "中秋调休", "补课安排")
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val holidayBg = if (isDark) Color(0xFF450A0A) else Color(0xFFFEE2E2)
    val holidayFg = if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    val swapBg = if (isDark) Color(0xFF172554) else Color(0xFFDBEAFE)
    val swapFg = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text("添加放假 / 调休规则", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 高辨识度语义分段切换（放假停课=暖红强调，调休补课=海蓝强调）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isHolidaySelected = type == AdjustmentType.HOLIDAY
                    Surface(
                        onClick = { type = AdjustmentType.HOLIDAY },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isHolidaySelected) holidayBg else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            width = if (isHolidaySelected) 1.5.dp else 1.dp,
                            color = if (isHolidaySelected) holidayFg.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 11.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.EventBusy,
                                contentDescription = null,
                                tint = if (isHolidaySelected) holidayFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "放假停课",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isHolidaySelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isHolidaySelected) holidayFg else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    val isSwapSelected = type == AdjustmentType.SWAP_DAY
                    Surface(
                        onClick = { type = AdjustmentType.SWAP_DAY },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSwapSelected) swapBg else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            width = if (isSwapSelected) 1.5.dp else 1.dp,
                            color = if (isSwapSelected) swapFg.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 11.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = null,
                                tint = if (isSwapSelected) swapFg else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "调休补课",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSwapSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSwapSelected) swapFg else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                AdjustmentDatePickerRow(
                    label = if (type == AdjustmentType.HOLIDAY) "放假日期" else "补课日期（实际去上课那天）",
                    date = targetDate,
                    onClick = { pickingTargetDate = true }
                )

                if (type == AdjustmentType.SWAP_DAY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(true to "按原日期（含单双周）", false to "按本周星期几").forEach { (opt, label) ->
                            val selected = useSourceDate == opt
                            Surface(
                                onClick = { useSourceDate = opt },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = if (selected) null else BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                )
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (useSourceDate) {
                        AdjustmentDatePickerRow(
                            label = "被补课的原日期（如放假那天的周一）",
                            date = sourceDate,
                            onClick = { pickingSourceDate = true }
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            (1..7).forEach { dow ->
                                val selected = sourceDayOfWeek == dow
                                Surface(
                                    onClick = { sourceDayOfWeek = dow },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    border = if (selected) null else BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                    )
                                ) {
                                    Text(
                                        text = WeekUtils.dayOfWeekName(dow),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { if (it.length <= 30) note = it },
                    label = { Text("备注（选填）") },
                    placeholder = { Text(if (type == AdjustmentType.HOLIDAY) "如：国庆放假" else "如：国庆调休补周一课") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickNotes.forEach { preset ->
                        val isPresetActive = note == preset
                        Surface(
                            onClick = { note = preset },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isPresetActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = if (isPresetActive) null else BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            )
                        ) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isPresetActive) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isPresetActive) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(10.dp),
                onClick = {
                    val adj = if (type == AdjustmentType.HOLIDAY) {
                        ScheduleAdjustment(
                            date = targetDate.toString(),
                            type = AdjustmentType.HOLIDAY,
                            note = note.trim().ifBlank { "节假日放假" }
                        )
                    } else {
                        ScheduleAdjustment(
                            date = targetDate.toString(),
                            type = AdjustmentType.SWAP_DAY,
                            sourceDate = if (useSourceDate) sourceDate.toString() else null,
                            sourceDayOfWeek = if (useSourceDate) sourceDate.dayOfWeek.value else sourceDayOfWeek,
                            note = note.trim().ifBlank { "调休补课" }
                        )
                    }
                    onConfirm(adj)
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (pickingTargetDate) {
        ChineseDatePickerDialog(
            title = if (type == AdjustmentType.HOLIDAY) "选择放假日期" else "选择补课日期",
            initialDate = targetDate,
            onDismiss = { pickingTargetDate = false },
            onConfirm = {
                targetDate = it
                pickingTargetDate = false
            }
        )
    }

    if (pickingSourceDate) {
        ChineseDatePickerDialog(
            title = "选择被补课的原日期",
            initialDate = sourceDate,
            onDismiss = { pickingSourceDate = false },
            onConfirm = {
                sourceDate = it
                pickingSourceDate = false
            }
        )
    }
}

@Composable
private fun AdjustmentDatePickerRow(
    label: String,
    date: LocalDate,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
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
            Icon(
                imageVector = Icons.Default.CalendarMonth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${date.year}年${date.monthValue}月${date.dayOfMonth}日（${WeekUtils.dayOfWeekName(date.dayOfWeek.value)}）",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
