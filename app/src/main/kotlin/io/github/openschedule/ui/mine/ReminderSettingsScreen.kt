package io.github.openschedule.ui.mine

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.openschedule.data.AutoMuteMode
import io.github.openschedule.data.ReminderAlertStyle
import io.github.openschedule.data.ReminderSettings
import io.github.openschedule.reminder.AutoMuteHelper
import io.github.openschedule.reminder.PlannedReminderPreview
import io.github.openschedule.reminder.ReminderKind

/** 完善版课程提醒设置页：权限与保活自检、课前提醒、每日早晚汇总、提示样式与未来 7 天提醒队列预览 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ReminderSettingsScreen(
    settings: ReminderSettings,
    upcomingReminders: List<PlannedReminderPreview>,
    isAutoMuteActive: Boolean = false,
    onBack: () -> Unit,
    onUpdateSettings: (ReminderSettings) -> Unit,
    onRefreshReminders: () -> Unit,
    onSendTestReminder: () -> Unit,
    onRestoreRingerNow: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var customMinutesText by remember(settings.minutesBefore) {
        mutableStateOf(settings.minutesBefore.toString())
    }
    var permissionRefreshTick by remember { mutableIntStateOf(0) }
    var editingSummaryTimeTarget by remember { mutableStateOf<String?>(null) } // "morning" or "evening"

    // 从系统设置页返回时自动重检权限状态
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionRefreshTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationGranted = remember(permissionRefreshTick) {
        val postGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        postGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val exactAlarmGranted = remember(permissionRefreshTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }
    val batteryUnrestricted = remember(permissionRefreshTick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionRefreshTick += 1
        if (!granted) {
            onShowMessage("未授予通知权限，可点击下方「通知权限」直达系统设置开启")
        }
    }

    fun saveAndHintIfNoPermission(updated: ReminderSettings, enableFeature: Boolean) {
        onUpdateSettings(updated)
        if (enableFeature && !notificationGranted) {
            onShowMessage("已保存提醒开关；请点击上方「通知权限」前往系统设置开启，否则到点无法响铃")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("课程提醒设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0. 闹钟通知总开关（由用户完全自主决定是否需要任何提醒通知）
            SectionTitle("闹钟通知总开关")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                SwitchSettingRow(
                    title = "启用闹钟通知提醒",
                    subtitle = if (settings.masterNotificationEnabled) {
                        "已开启，将按下方设置排期课前提醒、每日播报与待办闹钟"
                    } else {
                        "已关闭，零打扰模式（不排期任何闹钟通知，不影响桌面小组件刷新）"
                    },
                    checked = settings.masterNotificationEnabled,
                    onCheckedChange = { enable ->
                        onUpdateSettings(settings.copy(masterNotificationEnabled = enable))
                        if (enable &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }

            if (!settings.masterNotificationEnabled) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "当前无需开启通知与闹钟权限",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "如果你平时只需要看课表和桌面小组件，保持关闭即可，应用不会在后台注册任何提醒闹钟。需要课前提醒、早晚播报或待办到期提醒时，随时打开上方总开关即可按需配置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // 1. 系统权限与准时保活自检卡片
                SectionTitle("权限与准时保障")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column {
                        PermissionCheckRow(
                            icon = Icons.Default.Notifications,
                            title = "通知权限",
                            subtitle = if (notificationGranted) "已允许发送上课与待办通知" else "未开启，点击直达系统设置开启",
                            granted = notificationGranted,
                            onClick = {
                                if (!openNotificationSettings(context)) {
                                    onShowMessage("无法自动打开系统设置，请前往系统「设置 → 应用 → 简时课表 → 通知」开启")
                                }
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PermissionCheckRow(
                            icon = Icons.Default.Alarm,
                            title = "精确闹钟权限",
                            subtitle = if (exactAlarmGranted) "已开启，提醒准时送达无延迟" else "未开启可能导致提醒延迟 5~15 分钟，点击去开启",
                            granted = exactAlarmGranted,
                            onClick = {
                                if (!openExactAlarmSettings(context)) {
                                    onShowMessage("无法自动打开闹钟权限页，请在系统应用详情中放行「闹钟和提醒」")
                                }
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PermissionCheckRow(
                            icon = Icons.Default.BatteryChargingFull,
                            title = "后台电池策略",
                            subtitle = if (batteryUnrestricted) "已设为无限制，息屏不易被系统拦截" else "建议设为「无限制」以防国产系统清理后台闹钟",
                            granted = batteryUnrestricted,
                            onClick = { openBatterySettings(context) }
                        )
                    }
                }

                // 2. 单节课前提醒主开关
                SectionTitle("课前单节提醒")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column {
                        SwitchSettingRow(
                            title = "开启课前提醒",
                            subtitle = "纯本地离线调度，触发后自动滚动续排未来 7 天且重启自动恢复",
                            checked = settings.enabled,
                            onCheckedChange = { enable ->
                                saveAndHintIfNoPermission(settings.copy(enabled = enable), enable)
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SwitchSettingRow(
                            title = "仅提醒本周课程",
                            subtitle = "严格按单双周与起止周过滤，不误报非本周课程",
                            checked = settings.onlyCurrentWeek,
                            onCheckedChange = { onUpdateSettings(settings.copy(onlyCurrentWeek = it)) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SwitchSettingRow(
                            title = "跳过周末提醒",
                            subtitle = "周六、周日免打扰（不影响周一至周五课程提醒）",
                            checked = settings.skipWeekend,
                            onCheckedChange = { onUpdateSettings(settings.copy(skipWeekend = it)) }
                        )
                    }
                }

                // 3. 提前提醒时间
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "提前提醒时间（当前：提前 ${settings.minutesBefore} 分钟）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(5, 10, 15, 20, 30, 45).forEach { minutes ->
                                val selected = settings.minutesBefore == minutes
                                Surface(
                                    onClick = {
                                        customMinutesText = minutes.toString()
                                        onUpdateSettings(settings.copy(minutesBefore = minutes))
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = "${minutes}分钟",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = customMinutesText,
                                onValueChange = { text ->
                                    if (text.all { it.isDigit() } && text.length <= 3) {
                                        customMinutesText = text
                                    }
                                },
                                label = { Text("自定义提前分钟数 (1-120)") },
                                suffix = { Text("分钟") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    val parsed = customMinutesText.toIntOrNull()?.coerceIn(1, 120) ?: 15
                                    customMinutesText = parsed.toString()
                                    onUpdateSettings(settings.copy(minutesBefore = parsed))
                                }
                            ) {
                                Text("应用")
                            }
                        }
                    }
                }

                // 4. 每日早晚课表汇总播报
                SectionTitle("每日课表汇总")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column {
                        SummaryScheduleRow(
                            icon = Icons.Default.WbSunny,
                            title = "今日课程早间播报",
                            subtitle = "每天 ${settings.morningSummaryTime} 汇总当天全部课程与首节教室（无课不打扰）",
                            timeText = settings.morningSummaryTime,
                            checked = settings.morningSummaryEnabled,
                            onToggle = { enable ->
                                saveAndHintIfNoPermission(settings.copy(morningSummaryEnabled = enable), enable)
                            },
                            onClickTime = { editingSummaryTimeTarget = "morning" }
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SummaryScheduleRow(
                            icon = Icons.Default.Bedtime,
                            title = "明日课程晚间预告",
                            subtitle = "每晚 ${settings.eveningPreviewTime} 预告次日课程与早八提醒（次日无课不打扰）",
                            timeText = settings.eveningPreviewTime,
                            checked = settings.eveningPreviewEnabled,
                            onToggle = { enable ->
                                saveAndHintIfNoPermission(settings.copy(eveningPreviewEnabled = enable), enable)
                            },
                            onClickTime = { editingSummaryTimeTarget = "evening" }
                        )
                    }
                }

                // 5. 提醒样式选择（与全局一致的分段胶囊样式）
                SectionTitle("提醒提示样式")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ReminderAlertStyle.entries.forEach { style ->
                                    val selected = settings.alertStyle == style
                                    Surface(
                                        onClick = { onUpdateSettings(settings.copy(alertStyle = style)) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 9.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = style.label,
                                                fontSize = 12.5.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = "每种提示样式使用独立通知渠道，切换后立即生效。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 6. 即将触发的提醒队列预览（未来 7 天）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SectionTitle("即将提醒预览（未来 7 天）")
                    TextButton(onClick = onRefreshReminders) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("校准排期")
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (upcomingReminders.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (settings.enabled || settings.morningSummaryEnabled || settings.eveningPreviewEnabled) {
                                    "未来 7 天内暂无需要提醒的课程"
                                } else {
                                    "尚未开启课前提醒或每日播报，开启后将在此展示接下来的排期"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            upcomingReminders.forEachIndexed { idx, item ->
                                UpcomingReminderItemRow(item)
                                if (idx < upcomingReminders.lastIndex) {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }

                // 7. 测试通知按钮
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    onClick = {
                        if (!notificationGranted) {
                            onShowMessage("尚未授予通知权限，请先点击上方「通知权限」前往系统设置开启")
                        } else {
                            onSendTestReminder()
                        }
                    }
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("发送一条测试提醒（按当前样式）")
                }
            }

            // 8. 上课自动静音（独立于通知弹窗总开关，可单独开启）
            val dndGranted = remember(permissionRefreshTick) {
                AutoMuteHelper.hasDndPolicyAccess(context)
            }
            SectionTitle("上课自动静音")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SwitchSettingRow(
                        title = "上课自动静音 / 仅震动",
                        subtitle = "上课时自动切静音或震动，下课自动恢复原响铃（独立于通知提醒）",
                        checked = settings.autoMuteEnabled,
                        onCheckedChange = { enable ->
                            if (enable && !dndGranted) {
                                onShowMessage("请先在下方授予「勿扰模式访问权限」，否则系统禁止自动静音")
                            }
                            onUpdateSettings(settings.copy(autoMuteEnabled = enable))
                        }
                    )

                    if (settings.autoMuteEnabled || isAutoMuteActive) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PermissionCheckRow(
                            icon = Icons.Default.NotificationsOff,
                            title = "勿扰模式访问权限",
                            subtitle = if (dndGranted) "已授权，可自动切换震动或静音" else "必选权限：点击前往系统设置授予简时课表权限",
                            granted = dndGranted,
                            onClick = { AutoMuteHelper.openDndPolicySettings(context) }
                        )

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "上课静音方式",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AutoMuteMode.entries.forEach { mode ->
                                        val selected = settings.autoMuteMode == mode
                                        Surface(
                                            onClick = { onUpdateSettings(settings.copy(autoMuteMode = mode)) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(9.dp),
                                            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 9.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = mode.label,
                                                    fontSize = 12.5.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SwitchSettingRow(
                            title = "自动合并连堂课",
                            subtitle = "课间间隔不超过 25 分钟时不反复切回响铃，待连堂结束再恢复",
                            checked = settings.autoMuteMergeContinuous,
                            onCheckedChange = { merge ->
                                onUpdateSettings(settings.copy(autoMuteMergeContinuous = merge))
                            }
                        )

                        if (isAutoMuteActive) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                OutlinedButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = onRestoreRingerNow
                                ) {
                                    Text("当前处于自动静音中 · 立即恢复响铃")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // 早晚汇总时间编辑弹窗
    editingSummaryTimeTarget?.let { target ->
        val isMorning = target == "morning"
        val current = if (isMorning) settings.morningSummaryTime else settings.eveningPreviewTime
        SummaryTimePickerDialog(
            title = if (isMorning) "设置早间播报时间" else "设置晚间预告时间",
            initialTime = current,
            presets = if (isMorning) listOf("07:00", "07:20", "07:30", "08:00") else listOf("20:30", "21:00", "21:30", "22:00"),
            onDismiss = { editingSummaryTimeTarget = null },
            onConfirm = { picked ->
                val updated = if (isMorning) {
                    settings.copy(morningSummaryTime = picked)
                } else {
                    settings.copy(eveningPreviewTime = picked)
                }
                onUpdateSettings(updated)
                editingSummaryTimeTarget = null
            }
        )
    }
}

@Composable
private fun PermissionCheckRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val okColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) okColor else warnColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "已开启",
                tint = okColor,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "去开启",
                    tint = warnColor,
                    modifier = Modifier.size(18.dp)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SummaryScheduleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    timeText: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    onClickTime: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(checked = checked, onCheckedChange = onToggle)
        }

        Surface(
            onClick = onClickTime,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "播报时间",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "修改时间",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun UpcomingReminderItemRow(item: PlannedReminderPreview) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (badgeBg, badgeFg) = when (item.kind) {
        ReminderKind.CLASS_BEFORE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ReminderKind.MORNING_SUMMARY -> if (isDark) {
            Color(0xFF451A03) to Color(0xFFFDE68A)
        } else {
            Color(0xFFFEF3C7) to Color(0xFF92400E)
        }
        ReminderKind.EVENING_PREVIEW -> if (isDark) {
            Color(0xFF1E1B4B) to Color(0xFFC7D2FE)
        } else {
            Color(0xFFE0E7FF) to Color(0xFF3730A3)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(badgeBg)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
            Text(
                text = item.kind.badge,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = badgeFg
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = item.triggerTimeLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummaryTimePickerDialog(
    title: String,
    initialTime: String,
    presets: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var timeText by remember(initialTime) { mutableStateOf(initialTime) }
    val valid = Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(timeText.trim())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = timeText.trim() == preset,
                            onClick = { timeText = preset },
                            label = { Text(preset) }
                        )
                    }
                }
                OutlinedTextField(
                    value = timeText,
                    onValueChange = { if (it.length <= 5) timeText = it },
                    label = { Text("自定义时间 (HH:mm)") },
                    placeholder = { Text("例如：07:30") },
                    isError = !valid,
                    supportingText = if (!valid) {
                        { Text("请按 24 小时制输入，如 07:30 或 21:30") }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                shape = RoundedCornerShape(10.dp),
                onClick = { onConfirm(timeText.trim()) }
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun launchSettingsWithFallback(context: Context, vararg intents: Intent): Boolean {
    val isActivity = context is android.app.Activity
    for (intent in intents) {
        if (!isActivity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (launched) return true
    }
    return false
}

private fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }

private fun openNotificationSettings(context: Context): Boolean {
    val candidates = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    putExtra("app_package", context.packageName)
                    putExtra("app_uid", context.applicationInfo.uid)
                }
            )
        }
        add(appDetailsIntent(context))
    }
    return launchSettingsWithFallback(context, *candidates.toTypedArray())
}

private fun openExactAlarmSettings(context: Context): Boolean {
    val candidates = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            )
            add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        }
        add(appDetailsIntent(context))
    }
    return launchSettingsWithFallback(context, *candidates.toTypedArray())
}

private fun openBatterySettings(context: Context) {
    launchSettingsWithFallback(
        context,
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        appDetailsIntent(context)
    )
}
