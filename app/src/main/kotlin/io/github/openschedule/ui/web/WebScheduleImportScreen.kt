package io.github.openschedule.ui.web

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.openschedule.data.SafeStreamReader

/**
 * 教务网页直导入口页：
 * 启动独立纯原生 [WebScheduleImportActivity] 浏览与登录教务系统，
 * 彻底绕开 Compose 嵌套 WebView 导致的输入法反向输入与焦点错位问题，并支持本地 HTML 文件导入。
 */
@Composable
fun WebScheduleImportScreen(
    onExtractedDomJson: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf("") }

    val webImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val tempPath = data?.getStringExtra(WebScheduleImportActivity.EXTRA_DOM_JSON_PATH)
            val fallbackJson = data?.getStringExtra(WebScheduleImportActivity.EXTRA_DOM_JSON).orEmpty()
            scope.launch {
                val rawJson = withContext(Dispatchers.IO) {
                    WebScheduleImportActivity.readAndDeleteTempPayload(context, tempPath) ?: fallbackJson
                }
                if (rawJson.isNotBlank()) {
                    onExtractedDomJson(rawJson)
                }
            }
        }
    }

    val htmlFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    SafeStreamReader.readUtf8WithLimit(context, uri)
                }
                val html = readResult.getOrNull()
                if (!html.isNullOrBlank()) {
                    val tempPath = withContext(Dispatchers.IO) {
                        WebScheduleImportActivity.writeTempPayload(context, "local_input.html", html)
                    }
                    if (tempPath != null) {
                        webImportLauncher.launch(
                            WebScheduleImportActivity.createIntent(context, localHtmlFilePath = tempPath)
                        )
                    } else {
                        onShowMessage("无法缓存所选网页文件，请重试")
                    }
                } else {
                    onShowMessage(readResult.exceptionOrNull()?.message ?: "无法读取所选 HTML 文件")
                }
            }
        }
    }

    fun launchBrowser() {
        val trimmed = urlInput.trim()
        val normalized = when {
            trimmed.isEmpty() -> null
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
        webImportLauncher.launch(
            WebScheduleImportActivity.createIntent(context, initialUrl = normalized)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "教务网页直导（100% 零错字）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "使用全屏原生浏览器访问学校教务网，输入账号密码零错位，登录后一键从网页表格抓取原始课程文本。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("学校教务系统网址") },
                    placeholder = { Text("例如：jwxt.xxx.edu.cn（也可进浏览器后再填）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { launchBrowser() }),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { launchBrowser() },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("打开教务浏览器")
                    }
                    OutlinedButton(
                        onClick = { htmlFilePicker.launch(arrayOf("text/html", "application/xhtml+xml", "*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("本地HTML")
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("使用步骤", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("1. 输入学校教务系统网址后点击「打开教务浏览器」（兼容 http / https 校园网）；", style = MaterialTheme.typography.bodySmall)
                Text("2. 在全屏浏览器中登录教务账号，进入「学生个人课表 / 本学期课表」页面；", style = MaterialTheme.typography.bodySmall)
                Text("3. 点击底部「一键提取当前页课表」，自动返回核对并新建课表入库。", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "提示：若学校教务网仅支持电脑端排版，可勾选浏览器顶部「桌面版」；登录账号密码仅在本地与学校教务网直连，本应用绝不保存或上传。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
