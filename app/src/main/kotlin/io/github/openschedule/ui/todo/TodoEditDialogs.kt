package io.github.openschedule.ui.todo

import android.Manifest
import android.app.AlarmManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.openschedule.core.model.CampusItem
import io.github.openschedule.core.model.CampusItemCategory
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CoursePalette
import io.github.openschedule.core.model.NoticeSmartParser
import io.github.openschedule.reminder.SystemAlarmHelper
import io.github.openschedule.ui.mine.ChineseDatePickerDialog
import io.github.openschedule.widget.ScheduleWidgetData
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 免登录「粘贴通知智能提取」弹窗（零网络纯本地规则提取） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartPasteNoticeDialog(
    courses: List<Course>,
    initialRawText: String = "",
    onDismiss: () -> Unit,
    onSave: (CampusItem) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var rawText by remember(initialRawText) { mutableStateOf(initialRawText.take(10_000)) }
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

    LaunchedEffect(initialRawText) {
        val preset = initialRawText.trim().take(10_000)
        if (preset.isNotBlank()) {
            rawText = preset
            applySmartParse(preset)
        }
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
                            val clipText = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().take(10_000)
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
                            placeholder = {
                                Text(
                                    text = "如：6107 / 8703教室",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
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
                            WriteSystemAlarmButton(
                                title = title,
                                dueAtMillis = dueAtMillis!!,
                                remindBeforeMinutes = remindBeforeMinutes,
                                onShowMessage = onShowMessage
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
internal fun CampusItemEditDialog(
    initialItem: CampusItem?,
    defaultCategory: CampusItemCategory,
    courses: List<Course>,
    onDismiss: () -> Unit,
    onSave: (CampusItem) -> Unit,
    onDelete: (() -> Unit)?,
    onShowMessage: (String) -> Unit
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

    fun currentComputedDueMillis(): Long {
        val h = (dueHourText.toIntOrNull() ?: 23).coerceIn(0, 23)
        val m = (dueMinuteText.toIntOrNull() ?: 59).coerceIn(0, 59)
        return LocalDateTime.of(dueDate, LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
    }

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
                    placeholder = {
                        Text(
                            text = "如：第三章作业 / 晚点名",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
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

                    WriteSystemAlarmButton(
                        title = title,
                        dueAtMillis = currentComputedDueMillis(),
                        remindBeforeMinutes = remindBeforeMinutes,
                        onShowMessage = onShowMessage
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
                    val computedDue = if (hasDueDate) currentComputedDueMillis() else null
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

@Composable
private fun WriteSystemAlarmButton(
    title: String,
    dueAtMillis: Long,
    remindBeforeMinutes: Int,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            SystemAlarmHelper.scheduleTodoSystemAlarm(
                context = context,
                title = title,
                dueAtMillis = dueAtMillis,
                remindBeforeMinutes = remindBeforeMinutes
            ).onSuccess(onShowMessage)
                .onFailure { onShowMessage(it.message ?: "无法拉起系统时钟") }
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.Default.AlarmAdd,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("一键写入手机系统时钟真闹钟", style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemindBeforeSelector(
    selectedMinutes: Int,
    onSelect: (Int) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permTick by remember { mutableIntStateOf(0) }

    // 从系统设置页返回后自动重检通知/闹钟权限
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

        // 若用户选择了提前提醒但缺少通知或精确闹钟权限，当场提示并直达系统设置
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
                            val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            if (!notificationGranted) {
                                val notifyIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        putExtra("app_package", context.packageName)
                                        putExtra("app_uid", context.applicationInfo.uid)
                                    }
                                } else {
                                    appDetails
                                }
                                runCatching { context.startActivity(notifyIntent) }
                                    .onFailure { runCatching { context.startActivity(appDetails) } }
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                val alarmIntent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                runCatching { context.startActivity(alarmIntent) }
                                    .onFailure { runCatching { context.startActivity(appDetails) } }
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
