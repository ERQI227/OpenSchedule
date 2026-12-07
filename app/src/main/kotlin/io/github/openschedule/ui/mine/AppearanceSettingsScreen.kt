package io.github.openschedule.ui.mine

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.openschedule.data.DisplaySettings
import io.github.openschedule.data.WallpaperStorage
import io.github.openschedule.data.WidgetAppearanceSettings
import io.github.openschedule.data.WidgetStyleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 课表壁纸、卡片毛玻璃透明度与桌面小组件透明样式设置页 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceSettingsScreen(
    displaySettings: DisplaySettings,
    widgetAppearance: WidgetAppearanceSettings,
    onBack: () -> Unit,
    onSetWallpaperPath: (String?) -> Unit,
    onSetWallpaperDimAlpha: (Float) -> Unit,
    onSetCardOpacity: (Float) -> Unit,
    onUpdateWidgetAppearance: (WidgetAppearanceSettings) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val wallpaperBitmap by produceState<ImageBitmap?>(initialValue = null, displaySettings.wallpaperPath) {
        value = withContext(Dispatchers.IO) {
            WallpaperStorage.loadBitmap(displaySettings.wallpaperPath)?.asImageBitmap()
        }
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    WallpaperStorage.saveFromUri(context, uri)
                }
                res.onSuccess { savedPath ->
                    onSetWallpaperPath(savedPath)
                    onShowMessage("已设置课表背景壁纸")
                }.onFailure { err ->
                    onShowMessage("设置壁纸失败：${err.message ?: "请更换图片重试"}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("壁纸与小组件外观") },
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ---------- 一、课表背景壁纸与卡片毛玻璃 ----------
            SectionTitle("课表背景壁纸与卡片透明度")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 实时效果预览框
                    val previewCardAlpha = displaySettings.cardOpacity.coerceIn(0.55f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = if (isDark) {
                                        listOf(Color(0xFF1E293B), Color(0xFF0F172A))
                                    } else {
                                        listOf(Color(0xFFE0F2FE), Color(0xFFF3E8FF))
                                    }
                                )
                            )
                    ) {
                        wallpaperBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp,
                                contentDescription = "壁纸预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        if (isDark) {
                                            Color.Black.copy(alpha = displaySettings.wallpaperDimAlpha)
                                        } else {
                                            Color.White.copy(alpha = displaySettings.wallpaperDimAlpha)
                                        }
                                    )
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                Triple("高等数学A", "@教一302", Color(0xFFFFCC99)),
                                Triple("数据结构", "@实训8605", Color(0xFF99E6FF))
                            ).forEach { (name, loc, baseColor) ->
                                val cardBg = if (isDark) Color(0xFF334155) else baseColor
                                val textColor = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1F2937)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(92.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(cardBg.copy(alpha = previewCardAlpha))
                                        .border(
                                            0.8.dp,
                                            Color.White.copy(alpha = if (isDark) 0.18f else 0.6f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(10.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = textColor)
                                        Text(loc, fontSize = 10.sp, color = textColor.copy(alpha = 0.78f))
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { wallpaperPicker.launch("image/*") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (wallpaperBitmap != null) "更换壁纸" else "从相册选择壁纸")
                        }
                        if (wallpaperBitmap != null) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        WallpaperStorage.clearAll(context)
                                    }
                                    onSetWallpaperPath(null)
                                    onShowMessage("已恢复纯色默认背景")
                                }
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("恢复默认")
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    // 背景柔和遮罩滑块
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("背景柔和遮罩", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${(displaySettings.wallpaperDimAlpha * 100).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Slider(
                            value = displaySettings.wallpaperDimAlpha,
                            onValueChange = onSetWallpaperDimAlpha,
                            valueRange = 0f..0.75f
                        )
                    }

                    // 课程卡片不透明度滑块
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("课程卡片不透明度（毛玻璃感）", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${(displaySettings.cardOpacity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Slider(
                            value = displaySettings.cardOpacity,
                            onValueChange = onSetCardOpacity,
                            valueRange = 0.55f..1f
                        )
                    }
                }
            }

            // ---------- 二、现有 3 款桌面小组件透明与毛玻璃样式 ----------
            SectionTitle("桌面小组件透明与配色风格")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "统一作用于今日课表（4×2 / 2×2）与下节课（2×2）三款桌面小组件，调整后实时生效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 模拟手机桌面壁纸上的小组件实时预览（拖动滑块即时预览，松手时再下发小组件广播，防止国产桌面高频限流）
                    var draftWidgetOpacity by remember(widgetAppearance.bgOpacityPercent) {
                        mutableFloatStateOf(widgetAppearance.bgOpacityPercent.toFloat())
                    }
                    val previewLightText = when (widgetAppearance.styleMode) {
                        WidgetStyleMode.DARK, WidgetStyleMode.TRANSPARENT_LIGHT_TEXT -> true
                        WidgetStyleMode.LIGHT, WidgetStyleMode.TRANSPARENT_DARK_TEXT -> false
                        WidgetStyleMode.FOLLOW_SYSTEM -> isDark
                    }
                    val previewBgBase = when (widgetAppearance.styleMode) {
                        WidgetStyleMode.DARK, WidgetStyleMode.TRANSPARENT_LIGHT_TEXT -> Color(0xFF0F172A)
                        WidgetStyleMode.LIGHT, WidgetStyleMode.TRANSPARENT_DARK_TEXT -> Color(0xFFFFFFFF)
                        WidgetStyleMode.FOLLOW_SYSTEM -> if (isDark) Color(0xFF0F172A) else Color(0xFFFFFFFF)
                    }
                    val previewBgAlpha = (draftWidgetOpacity / 100f).coerceIn(0f, 1f)
                    val desktopGradient = if (previewLightText) {
                        listOf(Color(0xFF0F2027), Color(0xFF203A43), Color(0xFF2C5364))
                    } else {
                        listOf(Color(0xFFDDEEFF), Color(0xFFF6E7FF), Color(0xFFFFF1E6))
                    }
                    val titleFg = if (previewLightText) Color(0xFFF8FAFC) else Color(0xFF0F172A)
                    val subFg = if (previewLightText) Color(0xFFCBD5E1) else Color(0xFF475569)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(desktopGradient))
                            .padding(14.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = previewBgBase.copy(alpha = previewBgAlpha),
                            border = BorderStroke(
                                1.dp,
                                if (previewLightText) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.08f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("12/7 周一", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = titleFg)
                                    Text("第14周 · 2节课", fontSize = 11.sp, color = subFg)
                                }
                                Text("08:00 网页设计与制作 · 实训8605", fontSize = 12.sp, color = titleFg)
                                Text("14:00 数据结构 · 教二305", fontSize = 11.sp, color = subFg)
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WidgetStyleMode.entries.forEach { mode ->
                            FilterChip(
                                selected = widgetAppearance.styleMode == mode,
                                onClick = {
                                    val suggestedOpacity = when (mode) {
                                        WidgetStyleMode.TRANSPARENT_DARK_TEXT,
                                        WidgetStyleMode.TRANSPARENT_LIGHT_TEXT ->
                                            if (widgetAppearance.bgOpacityPercent > 50) 24 else widgetAppearance.bgOpacityPercent
                                        else ->
                                            if (widgetAppearance.bgOpacityPercent < 50) 92 else widgetAppearance.bgOpacityPercent
                                    }
                                    onUpdateWidgetAppearance(
                                        widgetAppearance.copy(
                                            styleMode = mode,
                                            bgOpacityPercent = suggestedOpacity
                                        )
                                    )
                                },
                                label = { Text(mode.label, fontSize = 12.sp) }
                            )
                        }
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("小组件背景不透明度", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${draftWidgetOpacity.roundToInt()}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Slider(
                            value = draftWidgetOpacity,
                            onValueChange = { draftWidgetOpacity = it },
                            onValueChangeFinished = {
                                onUpdateWidgetAppearance(
                                    widgetAppearance.copy(bgOpacityPercent = draftWidgetOpacity.roundToInt().coerceIn(0, 100))
                                )
                            },
                            valueRange = 0f..100f
                        )
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                onUpdateWidgetAppearance(
                                    widgetAppearance.copy(bgOpacityPercent = draftWidgetOpacity.roundToInt().coerceIn(0, 100))
                                )
                                onShowMessage("已向桌面小组件发送外观刷新")
                            }
                        ) {
                            Text("立即应用并刷新桌面小组件")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
