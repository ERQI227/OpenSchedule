package io.github.openschedule.ui.mine

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.openschedule.BuildConfig
import io.github.openschedule.R
import io.github.openschedule.data.StartPage
import io.github.openschedule.data.ThemeMode
import io.github.openschedule.ui.UpdateCheckState

private const val GITHUB_REPO_URL = "https://github.com/ERQI227/OpenSchedule"
private const val USER_GUIDE_URL = "https://github.com/ERQI227/OpenSchedule/blob/main/USER_GUIDE.md"

/** 「更多」页面：居中展示应用图标、版本及更新/主题/启动页/开源信息 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    themeMode: ThemeMode,
    startPage: StartPage,
    updateState: UpdateCheckState,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectStartPage: (StartPage) -> Unit,
    onOpenFeedback: () -> Unit
) {
    val context = LocalContext.current
    var showThemeDialog by remember { mutableStateOf(false) }
    var showStartPageDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showThanksDialog by remember { mutableStateOf(false) }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("更多") },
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
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // 居中应用图标 + 名称 + 版本号
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                    contentDescription = "简时课表图标",
                    modifier = Modifier.size(116.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "简时课表",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "版本：${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "开源 · 无广告 · 纯本地离线课表与校园待办",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            // 主功能卡片列表
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column {
                    MoreMenuRow(
                        icon = Icons.Default.Update,
                        title = "检查软件更新",
                        trailingText = if (updateState.isChecking) "检查中..." else null,
                        showLoading = updateState.isChecking,
                        onClick = { if (!updateState.isChecking) onCheckUpdate() }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.Default.Palette,
                        title = "主题设置",
                        trailingText = themeMode.label,
                        onClick = { showThemeDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.Default.Home,
                        title = "启动页面设置",
                        trailingText = startPage.label,
                        onClick = { showStartPageDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        title = "使用指南",
                        onClick = { openUrl(USER_GUIDE_URL) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.Default.Feedback,
                        title = "问题反馈与建议",
                        onClick = onOpenFeedback
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.Default.Code,
                        title = "本项目 GitHub 仓库",
                        onClick = { openUrl(GITHUB_REPO_URL) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.Default.Description,
                        title = "查看开源许可证",
                        onClick = { showLicenseDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MoreMenuRow(
                        icon = Icons.Default.Favorite,
                        title = "特别鸣谢",
                        onClick = { showThanksDialog = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // 主题模式选择弹窗
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("主题设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectThemeMode(mode)
                                    showThemeDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = themeMode == mode,
                                onClick = {
                                    onSelectThemeMode(mode)
                                    showThemeDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(mode.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("关闭") }
            }
        )
    }

    // 启动页面选择弹窗
    if (showStartPageDialog) {
        AlertDialog(
            onDismissRequest = { showStartPageDialog = false },
            title = { Text("启动页面设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StartPage.entries.forEach { page ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectStartPage(page)
                                    showStartPageDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = startPage == page,
                                onClick = {
                                    onSelectStartPage(page)
                                    showStartPageDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(page.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStartPageDialog = false }) { Text("关闭") }
            }
        )
    }

    // 开源许可证弹窗
    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("开源许可证与致谢") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "简时课表（OpenSchedule）为纯本地离线开源应用，集周课表、今日仪表盘、教务网页直导、端侧 PP-OCRv4 识图、校园待办与系统时钟真闹钟、节假日调休、全量 JSON/.ics/长图导出与桌面小组件于一体，不包含任何广告、账号体系或隐私追踪。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("核心依赖组件：", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "• Kotlin & kotlinx.serialization & Coroutines (Apache-2.0)\n" +
                            "• AndroidX Jetpack Compose & Material 3 (Apache-2.0)\n" +
                            "• AndroidX Room SQLite Persistence (Apache-2.0)\n" +
                            "• Microsoft ONNX Runtime (MIT) & PaddleOCR PP-OCRv4 (Apache-2.0)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("知道了") }
            }
        )
    }

    // 特别鸣谢弹窗
    if (showThanksDialog) {
        AlertDialog(
            onDismissRequest = { showThanksDialog = false },
            title = { Text("特别鸣谢") },
            text = {
                Text(
                    text = "感谢开源项目「拾光课程表（ShiGuangSchedule）」提供的优秀课表交互灵感与开放的 JSON 数据结构规范，使得课程数据可以在不同开源课表工具之间自由迁移。\n\n同时感谢每一位参与测试、提交反馈和贡献代码的同学与开发者。",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showThanksDialog = false }) { Text("关闭") }
            }
        )
    }

    // 检查更新结果弹窗
    updateState.resultDialog?.let { info ->
        AlertDialog(
            onDismissRequest = onDismissUpdateDialog,
            title = { Text(if (info.hasUpdate) "发现新版本 ${info.latestTag}" else "已是最新版本") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "当前版本：v${BuildConfig.VERSION_NAME} · 最新版本：${info.latestTag}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (info.notes.isNotBlank()) {
                        Text(text = info.notes.take(500), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                if (info.hasUpdate && info.releaseUrl.isNotBlank()) {
                    TextButton(onClick = {
                        onDismissUpdateDialog()
                        openUrl(info.releaseUrl)
                    }) {
                        Text("前往下载")
                    }
                } else {
                    TextButton(onClick = onDismissUpdateDialog) { Text("好的") }
                }
            },
            dismissButton = if (info.hasUpdate) {
                { TextButton(onClick = onDismissUpdateDialog) { Text("稍后再说") } }
            } else null
        )
    }
}

@Composable
private fun MoreMenuRow(
    icon: ImageVector,
    title: String,
    trailingText: String? = null,
    showLoading: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        if (showLoading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
