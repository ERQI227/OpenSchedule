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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.openschedule.data.ThemeMode
import io.github.openschedule.ui.MainViewModel
import io.github.openschedule.ui.mine.ImportExportTab
import io.github.openschedule.ui.mine.MineSubPage
import io.github.openschedule.ui.mine.MineTabRoot
import io.github.openschedule.ui.schedule.TodayScheduleScreen
import io.github.openschedule.ui.schedule.WeekScheduleScreen
import io.github.openschedule.ui.theme.OpenScheduleTheme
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
        if (intent?.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val mime = intent.type.orEmpty()
        if (uri != null && mime.startsWith("image/")) {
            val bitmap = runCatching {
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (bitmap != null) {
                pendingRoute = IncomingRouteRequest(
                    id = System.nanoTime(),
                    tabIndex = 2,
                    mineSubPage = MineSubPage.IMPORT_EXPORT,
                    importExportTab = ImportExportTab.OCR
                )
                viewModel.runOcrOnBitmap(bitmap)
            }
        } else if (uri != null && (mime.contains("json") || mime.startsWith("text/"))) {
            val text = runCatching {
                contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                pendingRoute = IncomingRouteRequest(
                    id = System.nanoTime(),
                    tabIndex = 2,
                    mineSubPage = MineSubPage.IMPORT_EXPORT,
                    importExportTab = ImportExportTab.JSON
                )
                viewModel.parseJsonForPreview(text)
            }
        }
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

    val allSchedules by viewModel.allSchedules.collectAsStateWithLifecycle()
    val currentBundle by viewModel.currentBundle.collectAsStateWithLifecycle()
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
                            // 从「我的」子页切换至今日课表/课表，或从课表切回「我的」，或再次点击「我的」，均重置回到「我的」主页
                            if (selectedTab != index || index == 2) {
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
                    selectedWeek = selectedWeek
                )

                1 -> WeekScheduleScreen(
                    bundle = currentBundle,
                    allSchedules = allSchedules,
                    selectedWeek = selectedWeek,
                    displaySettings = displaySettings,
                    onSelectWeek = viewModel::selectWeek,
                    onSwitchSchedule = viewModel::switchSchedule,
                    onSaveCourse = viewModel::saveCourse,
                    onDeleteCourse = viewModel::deleteCourse
                )

                2 -> MineTabRoot(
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
}
