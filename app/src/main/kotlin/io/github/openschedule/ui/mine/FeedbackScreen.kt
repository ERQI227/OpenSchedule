package io.github.openschedule.ui.mine

import android.Manifest
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.openschedule.BuildConfig
import io.github.openschedule.widget.NextClassWidgetProvider
import io.github.openschedule.widget.TodayCompactWidgetProvider
import io.github.openschedule.widget.TodayScheduleWidgetProvider

private const val FEEDBACK_EMAIL = "jskb227@163.com"
private const val GITHUB_NEW_ISSUE_URL = "https://github.com/ERQI227/OpenSchedule/issues/new"

/** 预留第三方免登录在线反馈表单地址（如飞书多维表格表单 / 腾讯兔小巢），填入链接后页面自动展示入口 */
private const val ONLINE_FEEDBACK_FORM_URL = ""

private enum class FeedbackCategory(
    val label: String,
    val githubLabel: String,
    val placeholder: String,
    val tip: String
) {
    WEB_IMPORT(
        label = "教务导入适配",
        githubLabel = "web-import",
        placeholder = "例如：XX 大学（正方 / 强智 / 青果 / 树维教务），登录后无法识别或某类课程漏提……",
        tip = "建议注明学校名称、教务系统类型及出现异常的页面表现；若通过邮件发送，可顺手附上脱敏截图或保存的课表网页。"
    ),
    OCR(
        label = "OCR 识图不准",
        githubLabel = "ocr",
        placeholder = "例如：截图来自教务网页/小程序，哪些周次、教室、连堂或教师姓名识别有偏差……",
        tip = "建议说明截图来源与具体误识别位置；若通过邮件发送，附上原图会大幅加快优化速度。"
    ),
    REMINDER_WIDGET(
        label = "提醒与小组件",
        githubLabel = "reminder-widget",
        placeholder = "例如：课前提醒未按时弹出，或某尺寸桌面小组件未随课表自动刷新……",
        tip = "建议保留下方「附带脱敏运行环境信息」，便于排查国产系统后台限制与小组件刷新策略。"
    ),
    BUG(
        label = "界面与 Bug",
        githubLabel = "bug",
        placeholder = "请描述出现问题的页面、具体操作步骤以及期望的正常效果……",
        tip = "越具体的复现步骤越能帮助快速定位并修复问题。"
    ),
    FEATURE(
        label = "功能建议",
        githubLabel = "enhancement",
        placeholder = "希望简时课表新增或优化哪些功能？欢迎聊聊你的实际使用场景……",
        tip = "欢迎提出任何有助于提升日常查课、导入与提醒体验的想法。"
    )
}

/** 「问题反馈与建议」二级页面：场景分类、脱敏环境诊断与多通道零后端提交 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FeedbackScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedCategory by rememberSaveable { mutableStateOf(FeedbackCategory.WEB_IMPORT) }
    var summary by rememberSaveable { mutableStateOf("") }
    var detail by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var includeDiagnostics by rememberSaveable { mutableStateOf(true) }
    var expandDiagnostics by rememberSaveable { mutableStateOf(false) }

    val diagnosticsText = remember(context) { buildSanitizedDiagnostics(context) }

    fun buildSubject(): String {
        val cleanSummary = summary.trim()
        return if (cleanSummary.isNotBlank()) {
            "[简时课表][${selectedCategory.label}] $cleanSummary"
        } else {
            "[简时课表][${selectedCategory.label}] 用户反馈"
        }
    }

    fun buildBody(): String {
        return buildString {
            appendLine("【反馈类型】${selectedCategory.label}")
            if (summary.trim().isNotBlank()) {
                appendLine("【问题概要】${summary.trim()}")
            }
            appendLine()
            appendLine("【详细描述】")
            val cleanDetail = detail.trim()
            appendLine(if (cleanDetail.isNotBlank()) cleanDetail else "（请在此补充具体描述、复现步骤或截图）")
            if (contact.trim().isNotBlank()) {
                appendLine()
                appendLine("【联系方式（可选）】${contact.trim()}")
            }
            if (includeDiagnostics) {
                appendLine()
                appendLine("【脱敏运行环境】")
                append(diagnosticsText)
            }
        }.trimEnd()
    }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun sendViaEmail() {
        val subject = buildSubject()
        val body = buildBody()
        val mailtoUri = Uri.parse(
            "mailto:$FEEDBACK_EMAIL?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
        )
        val intent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(FEEDBACK_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        val launched = runCatching {
            context.startActivity(Intent.createChooser(intent, "选择邮箱应用发送反馈"))
            true
        }.getOrDefault(false)

        if (!launched) {
            copyToClipboard("简时课表反馈内容", "$subject\n\n$body")
            onShowMessage("未检测到本机邮箱应用，已复制反馈内容，可手动发至 $FEEDBACK_EMAIL")
        }
    }

    fun openGitHubIssue() {
        val title = buildSubject()
        val body = buildBody()
        val issueUrl = "$GITHUB_NEW_ISSUE_URL" +
            "?title=${Uri.encode(title)}" +
            "&labels=${Uri.encode(selectedCategory.githubLabel)}" +
            "&body=${Uri.encode(body)}"
        val launched = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(issueUrl)))
            true
        }.getOrDefault(false)
        if (!launched) {
            copyToClipboard("简时课表反馈内容", "$title\n\n$body")
            onShowMessage("无法打开浏览器，已将反馈内容复制到剪贴板")
        }
    }

    fun openOnlineForm() {
        if (ONLINE_FEEDBACK_FORM_URL.isBlank()) return
        val fullText = "${buildSubject()}\n\n${buildBody()}"
        copyToClipboard("简时课表反馈内容", fullText)
        val launched = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ONLINE_FEEDBACK_FORM_URL)))
            true
        }.getOrDefault(false)
        if (launched) {
            onShowMessage("已复制反馈内容，打开表单后可直接粘贴")
        } else {
            onShowMessage("无法打开浏览器，已复制反馈内容到剪贴板")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("问题反馈与建议") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. 反馈类型选择
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "反馈类型",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FeedbackCategory.entries.forEach { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = { selectedCategory = category },
                                label = { Text(category.label) }
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = selectedCategory.tip,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // 2. 反馈内容输入
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "反馈内容",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = summary,
                        onValueChange = { if (it.length <= 60) summary = it },
                        label = { Text("一句话概括（选填）") },
                        placeholder = { Text("如：XX大学教务导入漏课 / 小组件未刷新") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = detail,
                        onValueChange = { if (it.length <= 1000) detail = it },
                        label = { Text("详细描述") },
                        placeholder = { Text(selectedCategory.placeholder) },
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(12.dp),
                        supportingText = {
                            Text(
                                text = "${detail.length} / 1000",
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contact,
                        onValueChange = { if (it.length <= 80) contact = it },
                        label = { Text("联系方式（选填）") },
                        placeholder = { Text("邮箱 / QQ / 微信等，方便需要时向你核对细节") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 3. 脱敏设备运行环境（可开关 + 可展开预览）
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { includeDiagnostics = !includeDiagnostics }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "附带脱敏运行环境信息",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "仅含版本号、机型、系统及权限/小组件状态，绝不含课表数据",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = includeDiagnostics,
                            onCheckedChange = { includeDiagnostics = it }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandDiagnostics = !expandDiagnostics }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (expandDiagnostics) "收起环境信息预览" else "预览将附带的环境信息",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = if (expandDiagnostics) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    AnimatedVisibility(visible = expandDiagnostics) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                        ) {
                            Text(
                                text = diagnosticsText,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }

            // 4. 提交渠道
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "选择发送方式",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    // 主推荐通道：邮件直发（免 GitHub 账号、可附截图）
                    Button(
                        onClick = { sendViaEmail() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("发送邮件反馈（推荐，可附截图）")
                    }

                    // 预留：如后续配置了第三方免登录表单 URL，则自动展示
                    if (ONLINE_FEEDBACK_FORM_URL.isNotBlank()) {
                        FilledTonalButton(
                            onClick = { openOnlineForm() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("打开在线免登录反馈表单")
                        }
                    }

                    // 开源通道：GitHub Issue 自动预填
                    FilledTonalButton(
                        onClick = { openGitHubIssue() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("前往 GitHub Issue 提交（自动预填）")
                    }

                    // 离线兜底：一键复制完整反馈内容 / 收件邮箱
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                copyToClipboard("简时课表反馈内容", "${buildSubject()}\n\n${buildBody()}")
                                onShowMessage("已复制完整反馈内容到剪贴板")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("复制反馈全文")
                        }
                        OutlinedButton(
                            onClick = {
                                copyToClipboard("开发者反馈邮箱", FEEDBACK_EMAIL)
                                onShowMessage("已复制收件邮箱：$FEEDBACK_EMAIL")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("复制邮箱")
                        }
                    }

                    // 开发者邮箱与隐私承诺
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "收件邮箱：$FEEDBACK_EMAIL\n简时课表纯本地运行，不会在后台收集任何信息；反馈内容仅在你主动点击发送后由你选择的工具发出。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

/** 采集纯脱敏的运行环境信息（绝不读取任何课程或个人隐私） */
private fun buildSanitizedDiagnostics(context: Context): String {
    val notificationGranted = runCatching {
        val postGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        postGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }.getOrDefault(false)

    val exactAlarmGranted = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }.getOrDefault(false)

    val batteryUnrestricted = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    val widgetSummary = runCatching {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val today4x2 = manager.getAppWidgetIds(ComponentName(appContext, TodayScheduleWidgetProvider::class.java)).size
        val today2x2 = manager.getAppWidgetIds(ComponentName(appContext, TodayCompactWidgetProvider::class.java)).size
        val next2x2 = manager.getAppWidgetIds(ComponentName(appContext, NextClassWidgetProvider::class.java)).size
        "今日4x2($today4x2) / 今日2x2($today2x2) / 下节课2x2($next2x2)"
    }.getOrDefault("未获取")

    val deviceModel = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { !it.isNullOrBlank() }
        .distinct()
        .joinToString(" ")

    return buildString {
        appendLine("- 应用版本：v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
        appendLine("- 设备型号：$deviceModel")
        appendLine("- 系统版本：Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine(
            "- 提醒权限：通知(${if (notificationGranted) "已开启" else "未开启"}) / " +
                "精确闹钟(${if (exactAlarmGranted) "已允许" else "未允许"}) / " +
                "电池策略(${if (batteryUnrestricted) "无限制" else "受系统优化"})"
        )
        append("- 桌面小组件：$widgetSummary")
    }
}
