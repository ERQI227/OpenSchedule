package io.github.openschedule

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.data.ThemeMode
import io.github.openschedule.ui.MainViewModel
import io.github.openschedule.ui.mine.ImportExportTab
import io.github.openschedule.ui.mine.MineSubPage
import io.github.openschedule.ui.mine.MineTabRoot
import io.github.openschedule.ui.schedule.ScheduleImageExporter
import io.github.openschedule.ui.schedule.TodayScheduleScreen
import io.github.openschedule.ui.schedule.WeekScheduleScreen
import io.github.openschedule.ui.theme.OpenScheduleTheme
import io.github.openschedule.ui.todo.TodoHubScreen
import io.github.openschedule.widget.ScheduleWidgetUpdater

private data class IncomingRouteRequest(
    val id: Long,
    val tabIndex: Int,
    val mineSubPage: MineSubPage = MineSubPage.HOME,
    val importExportTab: ImportExportTab = ImportExportTab.OCR
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as OpenScheduleApplication
        MainViewModel.Factory(
            repository = app.repository,
            appPreferences = app.appPreferences,
            reminderScheduler = app.reminderScheduler,
            ocrProvider = app.ocrProvider,
            onRefreshWidgets = { ScheduleWidgetUpdater.refreshAll(app) }
        )
    }

    private var pendingRoute by mutableStateOf<IncomingRouteRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIncomingShareIntent(intent)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose {}
            }
            OpenScheduleTheme(darkTheme = darkTheme) {
                OpenScheduleRoot(
                    viewModel = viewModel,
                    pendingRoute = pendingRoute,
                    onConsumePendingRoute = { pendingRoute = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        val requestedTab = intent.getIntExtra(EXTRA_TARGET_TAB, -1)
        if (requestedTab in 0..3) {
            pendingRoute = IncomingRouteRequest(
                id = System.nanoTime(),
                tabIndex = requestedTab
            )
            return
        }
        if (intent.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val mime = intent.type.orEmpty()
        if (uri != null && mime.startsWith("image/")) {
            lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) { decodeSampledBitmap(uri, maxSide = 2400) }
                if (bitmap != null) {
                    pendingRoute = IncomingRouteRequest(
                        id = System.nanoTime(),
                        tabIndex = 3,
                        mineSubPage = MineSubPage.IMPORT_EXPORT,
                        importExportTab = ImportExportTab.OCR
                    )
                    viewModel.runOcrOnBitmap(bitmap)
                }
            }
        } else if (uri != null && (mime.contains("json") || mime.startsWith("text/"))) {
            lifecycleScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (!text.isNullOrBlank()) {
                    pendingRoute = IncomingRouteRequest(
                        id = System.nanoTime(),
                        tabIndex = 3,
                        mineSubPage = MineSubPage.IMPORT_EXPORT,
                        importExportTab = ImportExportTab.JSON
                    )
                    viewModel.parseJsonForPreview(text)
                }
            }
        }
    }

    /** 异步安全降采样解码外部分享图片，防止超大原图导致主线程卡顿或 OOM */
    private fun decodeSampledBitmap(uri: Uri, maxSide: Int): android.graphics.Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val rawMax = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        if (rawMax > maxSide) {
            while (rawMax / (sampleSize * 2) >= maxSide) {
                sampleSize *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }.getOrNull()

    companion object {
        const val EXTRA_TARGET_TAB = "extra_target_tab"
    }
}

@Composable
private fun OpenScheduleRoot(
    viewModel: MainViewModel,
    pendingRoute: IncomingRouteRequest?,
    onConsumePendingRoute: () -> Unit
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val startPage by viewModel.startPage.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()

    // 按用户在「更多 -> 启动页面设置」选择的默认首页初始化
    var selectedTab by rememberSaveable { mutableIntStateOf(viewModel.startPage.value.tabIndex) }
    var mineSubPage by rememberSaveable { mutableStateOf(MineSubPage.HOME) }
    var importExportTab by rememberSaveable { mutableStateOf(ImportExportTab.OCR) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportImageRequest by remember { mutableStateOf<Triple<ScheduleBundle, Int, Boolean>?>(null) }
    var isExportingImage by remember { mutableStateOf(false) }

    val allSchedules by viewModel.allSchedules.collectAsStateWithLifecycle()
    val currentBundle by viewModel.currentBundle.collectAsStateWithLifecycle()
    val campusItems by viewModel.campusItems.collectAsStateWithLifecycle()
    val selectedWeek by viewModel.selectedWeek.collectAsStateWithLifecycle()
    val displaySettings by viewModel.displaySettings.collectAsStateWithLifecycle()
    val reminderSettings by viewModel.reminderSettings.collectAsStateWithLifecycle()
    val upcomingReminders by viewModel.upcomingReminders.collectAsStateWithLifecycle()
    val jsonInput by viewModel.jsonInputText.collectAsStateWithLifecycle()
    val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
    val importStrategy by viewModel.selectedImportStrategy.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    LaunchedEffect(pendingRoute?.id) {
        pendingRoute?.let { req ->
            selectedTab = req.tabIndex
            mineSubPage = req.mineSubPage
            importExportTab = req.importExportTab
            onConsumePendingRoute()
        }
    }

    LaunchedEffect(toastMessage) {
        toastMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    val navItems = listOf(
        "今日课表" to Icons.Default.Today,
        "课表" to Icons.Default.CalendarMonth,
        "待办" to Icons.Default.NotificationsNone,
        "我的" to Icons.Default.Person
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                navItems.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = {
                            // 从「我的」子页切换至其他 Tab，或从其他 Tab 切回「我的」，或再次点击「我的」，均重置回到「我的」主页
                            if (selectedTab != index || index == 3) {
                                mineSubPage = MineSubPage.HOME
                            }
                            selectedTab = index
                        },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
        ) {
            when (selectedTab) {
                0 -> TodayScheduleScreen(
                    bundle = currentBundle,
                    selectedWeek = selectedWeek,
                    campusItems = campusItems,
                    onSaveCourse = viewModel::saveCourse,
                    onDeleteCourse = viewModel::deleteCourse,
                    onToggleTodoComplete = viewModel::toggleCampusItemCompleted,
                    onOpenTodoTab = { selectedTab = 2 }
                )

                1 -> WeekScheduleScreen(
                    bundle = currentBundle,
                    allSchedules = allSchedules,
                    selectedWeek = selectedWeek,
                    displaySettings = displaySettings,
                    onSelectWeek = viewModel::selectWeek,
                    onSwitchSchedule = viewModel::switchSchedule,
                    onSaveCourse = viewModel::saveCourse,
                    onDeleteCourse = viewModel::deleteCourse,
                    onExportLongImage = { b, week, dark ->
                        exportImageRequest = Triple(b, week, dark)
                    }
                )

                2 -> TodoHubScreen(
                    bundle = currentBundle,
                    items = campusItems,
                    onSaveItem = viewModel::saveCampusItem,
                    onToggleComplete = viewModel::toggleCampusItemCompleted,
                    onDeleteItem = viewModel::deleteCampusItem,
                    onClearCompleted = viewModel::clearCompletedCampusItems,
                    onShowMessage = viewModel::showToast
                )

                3 -> MineTabRoot(
                    subPage = mineSubPage,
                    importExportTab = importExportTab,
                    onNavigateSubPage = { mineSubPage = it },
                    onSelectImportExportTab = { importExportTab = it },
                    bundle = currentBundle,
                    allSchedules = allSchedules,
                    selectedWeek = selectedWeek,
                    displaySettings = displaySettings,
                    reminderSettings = reminderSettings,
                    upcomingReminders = upcomingReminders,
                    themeMode = themeMode,
                    startPage = startPage,
                    updateCheckState = updateCheckState,
                    jsonInput = jsonInput,
                    importPreview = importPreview,
                    importStrategy = importStrategy,
                    ocrState = ocrState,
                    onSetShowNonCurrentWeek = viewModel::setShowNonCurrentWeekCourses,
                    onSetShowWeekend = viewModel::setShowWeekend,
                    onSelectThemeMode = viewModel::setThemeMode,
                    onSelectStartPage = viewModel::setStartPage,
                    onCheckUpdate = viewModel::checkForUpdate,
                    onDismissUpdateDialog = viewModel::dismissUpdateDialog,
                    onUpdateStartDate = viewModel::updateStartDate,
                    onUpdateTotalWeeks = viewModel::updateTotalWeeks,
                    onSetCurrentWeek = viewModel::setCurrentWeekAndCalibrateStartDate,
                    onUpdateWeekStartDay = viewModel::updateWeekStartDay,
                    onUpdateTimeSlots = viewModel::updateTimeSlots,
                    onResetDefaultTimeSlots = viewModel::resetDefaultTimeSlots,
                    onUpdateReminderSettings = viewModel::updateReminderSettings,
                    onRefreshReminders = viewModel::refreshReminders,
                    onSendTestReminder = viewModel::sendTestReminder,
                    onSaveAdjustment = viewModel::saveAdjustment,
                    onDeleteAdjustment = viewModel::deleteAdjustment,
                    onSwitchSchedule = viewModel::switchSchedule,
                    onCreateSchedule = viewModel::createSchedule,
                    onRenameSchedule = viewModel::renameSchedule,
                    onDeleteSchedule = viewModel::deleteSchedule,
                    onSaveCourse = viewModel::saveCourse,
                    onDeleteCourse = viewModel::deleteCourse,
                    onJsonTextChange = viewModel::updateJsonInput,
                    onParseJson = viewModel::parseJsonForPreview,
                    onSelectImportStrategy = viewModel::setImportStrategy,
                    onConfirmJsonImport = viewModel::confirmJsonImport,
                    onBuildNativeExport = viewModel::buildNativeExportJson,
                    onBuildShiGuangExport = viewModel::buildShiGuangExportJson,
                    onBuildIcsExport = viewModel::buildIcsExport,
                    onShowMessage = viewModel::showToast,
                    onRunOcr = viewModel::runOcrOnBitmap,
                    onImportFromWebDom = viewModel::importFromWebDomJson,
                    onClearOcrResults = viewModel::clearOcrResults,
                    onSelectOcrDraft = viewModel::selectOcrDraft,
                    onSetOcrFilter = viewModel::setOcrFilter,
                    onShiftOcrDays = viewModel::shiftOcrDays,
                    onUpdateOcrDraft = viewModel::updateOcrDraft,
                    onSplitOcrDraft = viewModel::splitOcrDraft,
                    onDeleteOcrDraft = viewModel::deleteOcrDraft,
                    onCommitOcrDrafts = viewModel::commitOcrDraftsToSchedule
                )
            }
        }
    }

    // 导出高清课表长图弹窗（支持浅色 / 深色风格，保存到相册或调起系统分享）
    exportImageRequest?.let { (targetBundle, targetWeek, initialDark) ->
        var useDarkStyle by remember(targetBundle.schedule.id, targetWeek, initialDark) {
            mutableStateOf(initialDark)
        }
        val fileBaseName = "OpenSchedule_${targetBundle.schedule.name}_W$targetWeek"
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")

        AlertDialog(
            onDismissRequest = { if (!isExportingImage) exportImageRequest = null },
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = "导出第 $targetWeek 周课表长图",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "离线渲染 1440px 高清课表（含本周调休标记与作息时间），适合设为锁屏壁纸或分享给同学。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 等宽居中分段风格选择卡（选中态高辨识度）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val styles = listOf(false to "浅色清爽", true to "深色护眼")
                        styles.forEach { (darkOpt, label) ->
                            val selected = useDarkStyle == darkOpt
                            Surface(
                                onClick = { useDarkStyle = darkOpt },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = if (selected) null else BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 11.dp, horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 紧凑操作行
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isExportingImage,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                isExportingImage = true
                                scope.launch {
                                    val res = withContext(Dispatchers.Default) {
                                        val bmp = ScheduleImageExporter.renderWeekBitmap(
                                            bundle = targetBundle,
                                            week = targetWeek,
                                            showWeekend = displaySettings.showWeekend,
                                            darkMode = useDarkStyle
                                        )
                                        try {
                                            ScheduleImageExporter.shareImage(context, bmp, "$fileBaseName.png")
                                        } finally {
                                            bmp.recycle()
                                        }
                                    }
                                    isExportingImage = false
                                    exportImageRequest = null
                                    res.onFailure { err ->
                                        viewModel.showToast("分享课表图片失败：${err.message}")
                                    }
                                }
                            }
                        ) {
                            Text("分享图片")
                        }
                        Button(
                            enabled = !isExportingImage,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                isExportingImage = true
                                scope.launch {
                                    val res = withContext(Dispatchers.Default) {
                                        val bmp = ScheduleImageExporter.renderWeekBitmap(
                                            bundle = targetBundle,
                                            week = targetWeek,
                                            showWeekend = displaySettings.showWeekend,
                                            darkMode = useDarkStyle
                                        )
                                        try {
                                            ScheduleImageExporter.saveToGallery(context, bmp, "$fileBaseName.png")
                                        } finally {
                                            bmp.recycle()
                                        }
                                    }
                                    isExportingImage = false
                                    exportImageRequest = null
                                    res.onSuccess { path ->
                                        viewModel.showToast("已保存到 $path")
                                    }.onFailure { err ->
                                        viewModel.showToast("保存课表图片失败：${err.message}")
                                    }
                                }
                            }
                        ) {
                            Text(if (isExportingImage) "生成中..." else "保存到相册")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isExportingImage,
                    onClick = { exportImageRequest = null }
                ) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}
