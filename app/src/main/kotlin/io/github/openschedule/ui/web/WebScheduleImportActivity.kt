package io.github.openschedule.ui.web

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.data.ThemeMode
import io.github.openschedule.ocr.web.WebTimetableParser
import java.io.File

/**
 * 100% 纯原生 Android View 教务系统浏览器 Activity（不挂载 Compose AndroidComposeView）：
 * - 彻底根治 Compose 嵌套 WebView 时国产输入法光标重置导致输入倒序（如 255 -> 552）的系统级兼容性问题；
 * - 完整处理高校教务网登录后白屏：支持 window.open / target="_blank" 跳回本页、校园网自签名 SSL 证书确认、
 *   HTTP/HTTPS 混合内容放行、JS 弹窗接管与 Cookie 实时落盘；
 * - 点击底部「一键提取当前页课表」通过 ActivityResult 返回原始 DOM JSON 回到主应用解析入库。
 */
class WebScheduleImportActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_URL = "extra_initial_url"
        const val EXTRA_LOCAL_HTML = "extra_local_html"
        const val EXTRA_LOCAL_HTML_PATH = "extra_local_html_path"
        const val EXTRA_DOM_JSON = "extra_dom_json"
        const val EXTRA_DOM_JSON_PATH = "extra_dom_json_path"

        private const val CACHE_DIR_NAME = "web_import"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

        fun createIntent(
            context: Context,
            initialUrl: String? = null,
            localHtml: String? = null,
            localHtmlFilePath: String? = null
        ): Intent = Intent(context, WebScheduleImportActivity::class.java).apply {
            if (!initialUrl.isNullOrBlank()) putExtra(EXTRA_INITIAL_URL, initialUrl)
            if (!localHtmlFilePath.isNullOrBlank()) {
                putExtra(EXTRA_LOCAL_HTML_PATH, localHtmlFilePath)
            } else if (!localHtml.isNullOrBlank()) {
                // 仅当短文本时才直接走 Extra；超长文本请先调用 writeTempPayload 传路径以防 Binder 1MB 崩溃
                putExtra(EXTRA_LOCAL_HTML, localHtml)
            }
        }

        /** 将大段 HTML / DOM JSON 写入应用私有缓存文件，避免通过 Intent Extra 触发 TransactionTooLargeException */
        fun writeTempPayload(context: Context, fileName: String, content: String): String? = runCatching {
            val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(dir, safeName)
            file.writeText(content, Charsets.UTF_8)
            file.absolutePath
        }.getOrNull()

        /** 安全读取并删除由 writeTempPayload 写入的临时缓存文件（仅限本应用 cacheDir/web_import 目录内） */
        fun readAndDeleteTempPayload(context: Context, path: String?): String? {
            if (path.isNullOrBlank()) return null
            return runCatching {
                val allowedDir = File(context.cacheDir, CACHE_DIR_NAME).canonicalFile
                val target = File(path).canonicalFile
                if (!target.path.startsWith(allowedDir.path + File.separator)) return null
                if (!target.exists() || target.length() > 5L * 1024L * 1024L) return null
                val text = target.readText(Charsets.UTF_8)
                target.delete()
                text
            }.getOrNull()
        }
    }

    private lateinit var webView: WebView
    private lateinit var urlEdit: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var errorBanner: TextView
    private lateinit var extractBtn: Button
    private var isDesktopMode: Boolean = false
    private var isDarkMode: Boolean = false

    private data class BrowserPalette(
        val rootBg: Int,
        val barBg: Int,
        val inputBg: Int,
        val stroke: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val hintText: Int,
        val primaryBg: Int,
        val primaryText: Int,
        val errorBg: Int,
        val errorText: Int
    )

    private lateinit var palette: BrowserPalette

    private fun resolveDarkTheme(): Boolean {
        val mode = (application as? OpenScheduleApplication)?.appPreferences?.themeMode?.value
            ?: ThemeMode.FOLLOW_SYSTEM
        return when (mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.FOLLOW_SYSTEM -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun buildPalette(dark: Boolean): BrowserPalette = if (dark) {
        BrowserPalette(
            rootBg = Color.parseColor("#0F172A"),
            barBg = Color.parseColor("#1E293B"),
            inputBg = Color.parseColor("#0F172A"),
            stroke = Color.parseColor("#334155"),
            textPrimary = Color.parseColor("#F8FAFC"),
            textSecondary = Color.parseColor("#CBD5E1"),
            hintText = Color.parseColor("#64748B"),
            primaryBg = Color.parseColor("#3B82F6"),
            primaryText = Color.WHITE,
            errorBg = Color.parseColor("#450A0A"),
            errorText = Color.parseColor("#FCA5A5")
        )
    } else {
        BrowserPalette(
            rootBg = Color.WHITE,
            barBg = Color.parseColor("#F5F7FA"),
            inputBg = Color.WHITE,
            stroke = Color.parseColor("#CBD5E1"),
            textPrimary = Color.parseColor("#1F2937"),
            textSecondary = Color.parseColor("#374151"),
            hintText = Color.parseColor("#9CA3AF"),
            primaryBg = Color.parseColor("#1D4ED8"),
            primaryText = Color.WHITE,
            errorBg = Color.parseColor("#FEE2E2"),
            errorText = Color.parseColor("#991B1B")
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        isDarkMode = resolveDarkTheme()
        palette = buildPalette(isDarkMode)
        enableEdgeToEdge(
            statusBarStyle = if (isDarkMode) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (isDarkMode) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
        )
        super.onCreate(savedInstanceState)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (this@WebScheduleImportActivity::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.rootBg)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // 适配状态栏与导航栏安全区
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // 1. 顶部地址栏
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(4))
            setBackgroundColor(palette.barBg)
        }

        val closeBtn = createCompactActionButton("返回") { finish() }

        urlEdit = EditText(this).apply {
            hint = "输入教务网址（如 jwxt.xxx.edu.cn）"
            setSingleLine(true)
            textSize = 14f
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.hintText)
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(palette.inputBg)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), palette.stroke)
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    loadFromAddressBar()
                    true
                } else {
                    false
                }
            }
        }

        val goBtn = createPrimaryCompactButton("前往") { loadFromAddressBar() }

        topBar.addView(closeBtn)
        topBar.addView(urlEdit)
        topBar.addView(goBtn)
        root.addView(topBar)

        // 2. 次级控制条（后退 / 刷新 / 桌面版切换）
        val controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(6))
            setBackgroundColor(palette.barBg)
        }
        val backBtn = createCompactActionButton("← 后退") {
            if (webView.canGoBack()) webView.goBack()
        }
        val reloadBtn = createCompactActionButton("刷新") {
            errorBanner.visibility = View.GONE
            webView.reload()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        }
        val desktopCheck = CheckBox(this).apply {
            text = "桌面版"
            textSize = 13f
            setTextColor(palette.textSecondary)
            buttonTintList = ColorStateList.valueOf(palette.primaryBg)
            isChecked = isDesktopMode
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
            setOnCheckedChangeListener { _, checked ->
                isDesktopMode = checked
                webView.settings.userAgentString = if (checked) DESKTOP_USER_AGENT else null
                if (!webView.url.isNullOrBlank()) webView.reload()
            }
        }
        controlBar.addView(backBtn)
        controlBar.addView(reloadBtn)
        controlBar.addView(desktopCheck)
        root.addView(controlBar)

        // 3. 加载进度条
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(palette.primaryBg)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3))
        }
        root.addView(progressBar)

        // 4. 错误提示条
        errorBanner = TextView(this).apply {
            visibility = View.GONE
            setBackgroundColor(palette.errorBg)
            setTextColor(palette.errorText)
            textSize = 12f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(errorBanner)

        // 5. 纯原生全屏 WebView
        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(true)
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                    return !(scheme == "http" || scheme == "https")
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    errorBanner.visibility = View.GONE
                    if (!url.isNullOrBlank() && url.startsWith("http", ignoreCase = true) && !urlEdit.hasFocus()) {
                        urlEdit.setText(url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    CookieManager.getInstance().flush()
                    progressBar.visibility = View.GONE
                    if (!url.isNullOrBlank() && url.startsWith("http", ignoreCase = true) && !urlEdit.hasFocus()) {
                        urlEdit.setText(url)
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        val desc = error?.description?.toString().orEmpty()
                        errorBanner.text = "页面加载失败（$desc），请确认已连接校园网或勾选「桌面版」后点刷新重试"
                        errorBanner.visibility = View.VISIBLE
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?
                ) {
                    if (handler == null) return
                    AlertDialog.Builder(this@WebScheduleImportActivity)
                        .setTitle("网站证书提示")
                        .setMessage("当前校园教务站点证书未受系统默认信任（高校内网常见）：\n${error?.url ?: view?.url.orEmpty()}\n\n确认这是您学校的官方教务网址后可继续访问。")
                        .setPositiveButton("继续访问") { _, _ -> handler.proceed() }
                        .setNegativeButton("取消") { _, _ -> handler.cancel() }
                        .setOnCancelListener { handler.cancel() }
                        .show()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (newProgress in 1..99) {
                        progressBar.visibility = View.VISIBLE
                        progressBar.progress = newProgress
                    } else {
                        progressBar.visibility = View.GONE
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val mainWeb = view ?: return false
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val tempWeb = WebView(this@WebScheduleImportActivity).apply {
                        settings.javaScriptEnabled = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                popup: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUrl = request?.url?.toString()
                                if (!targetUrl.isNullOrBlank() && targetUrl.startsWith("http", ignoreCase = true)) {
                                    mainWeb.loadUrl(targetUrl)
                                }
                                popup?.destroy()
                                return true
                            }
                        }
                    }
                    transport.webView = tempWeb
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onJsAlert(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    if (result == null) return false
                    AlertDialog.Builder(this@WebScheduleImportActivity)
                        .setTitle("教务页面提示")
                        .setMessage(message.orEmpty())
                        .setPositiveButton("确定") { _, _ -> result.confirm() }
                        .setOnCancelListener { result.cancel() }
                        .show()
                    return true
                }

                override fun onJsConfirm(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    if (result == null) return false
                    AlertDialog.Builder(this@WebScheduleImportActivity)
                        .setTitle("教务页面确认")
                        .setMessage(message.orEmpty())
                        .setPositiveButton("确定") { _, _ -> result.confirm() }
                        .setNegativeButton("取消") { _, _ -> result.cancel() }
                        .setOnCancelListener { result.cancel() }
                        .show()
                    return true
                }
            }
        }
        root.addView(webView)

        // 6. 底部固定提取按钮
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
            setBackgroundColor(palette.barBg)
        }
        extractBtn = Button(this).apply {
            text = "一键提取当前页课表"
            textSize = 15f
            setTextColor(palette.primaryText)
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(palette.primaryBg)
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46)
            )
            setOnClickListener { extractCurrentPageTimetable() }
        }
        bottomBar.addView(extractBtn)
        root.addView(bottomBar)

        setContentView(root)

        // 加载初始网址或本地 HTML（优先从安全缓存文件读取，避免 Binder TransactionTooLargeException）
        val localHtmlFromFile = readAndDeleteTempPayload(this, intent.getStringExtra(EXTRA_LOCAL_HTML_PATH))
        val localHtml = localHtmlFromFile ?: intent.getStringExtra(EXTRA_LOCAL_HTML)
        val initialUrl = intent.getStringExtra(EXTRA_INITIAL_URL)
        when {
            !localHtml.isNullOrBlank() -> {
                urlEdit.setText("本地课表网页")
                webView.loadDataWithBaseURL("https://localhost/", localHtml, "text/html", "UTF-8", null)
            }
            !initialUrl.isNullOrBlank() -> {
                urlEdit.setText(initialUrl)
                webView.loadUrl(initialUrl)
            }
        }
    }

    private fun loadFromAddressBar() {
        val raw = urlEdit.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            Toast.makeText(this, "请先输入学校教务系统网址", Toast.LENGTH_SHORT).show()
            return
        }
        val target = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            raw
        } else {
            "https://$raw"
        }
        urlEdit.setText(target)
        urlEdit.clearFocus()
        hideKeyboard()
        errorBanner.visibility = View.GONE
        webView.loadUrl(target)
        webView.requestFocus()
    }

    private fun extractCurrentPageTimetable() {
        extractBtn.isEnabled = false
        extractBtn.text = "正在提取网页课表..."
        webView.evaluateJavascript(WebTimetableParser.DOM_EXTRACTION_JS) { rawJson ->
            extractBtn.isEnabled = true
            extractBtn.text = "一键提取当前页课表"
            val payload = rawJson ?: ""
            // 大段 DOM JSON 走私有缓存文件回传，彻底避免 Intent Binder 1MB 上限崩溃
            val resultIntent = Intent().apply {
                val tempPath = writeTempPayload(this@WebScheduleImportActivity, "dom_result.json", payload)
                if (tempPath != null) {
                    putExtra(EXTRA_DOM_JSON_PATH, tempPath)
                } else {
                    putExtra(EXTRA_DOM_JSON, payload)
                }
            }
            setResult(RESULT_OK, resultIntent)
            finish()
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(urlEdit.windowToken, 0)
    }

    private fun createCompactActionButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(palette.textPrimary)
            setPadding(dp(10), 0, dp(10), 0)
            minWidth = 0
            minimumWidth = 0
            background = GradientDrawable().apply {
                setColor(palette.inputBg)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), palette.stroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(34)
            )
            setOnClickListener { onClick() }
        }

    private fun createPrimaryCompactButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(palette.primaryText)
            setPadding(dp(14), 0, dp(14), 0)
            minWidth = 0
            minimumWidth = 0
            background = GradientDrawable().apply {
                setColor(palette.primaryBg)
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(38)
            )
            setOnClickListener { onClick() }
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    override fun onDestroy() {
        if (this::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }
}
