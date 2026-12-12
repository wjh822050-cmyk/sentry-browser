package org.sentrybrowser

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var addressBar: EditText
    private lateinit var suggestionAdapter: ArrayAdapter<String>
    private lateinit var suggestionPopup: PopupWindow
    private val suggestionHandler = Handler(Looper.getMainLooper())
    private val suggestionExecutor = Executors.newSingleThreadExecutor()
    private var suggestionRequestId = 0
    private var suppressSuggestions = false
    private lateinit var session: GeckoSession
    private lateinit var browserView: GeckoView
    private lateinit var homePanel: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var backButton: Button
    private lateinit var forwardButton: Button
    private lateinit var translateButton: Button
    private lateinit var engineFailureText: TextView
    private lateinit var historyDatabase: BrowserHistoryDatabase
    private val historyExecutor = Executors.newSingleThreadExecutor()
    private var diagnosticReportText: TextView? = null

    private var canGoBack = false
    private var canGoForward = false
    private var currentUrl: String? = null
    private var crashDialogShown = false
    private var translationPort: WebExtension.Port? = null
    private var browserSessionOpened = false
    private var translationStage = "扩展尚未安装或网页脚本尚未启动"
    private val translationEvents = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var lastTranslationTexts: List<String> = emptyList()
    private var lastTranslationLocations: List<String> = emptyList()
    private fun updateTranslationStage(stage: String) {
        translationStage = stage
        translationEvents.add("${System.currentTimeMillis()}: $stage")
        while (translationEvents.size > 80) translationEvents.removeAt(0)
    }

    private fun showTranslationDiagnostic(reason: String, failedText: String? = null, error: Throwable? = null) {
        updateTranslationStage("翻译失败：$reason")
        val history = synchronized(translationEvents) { translationEvents.joinToString("\\n") }
        val failed = failedText?.takeIf { it.isNotBlank() }?.let { "\\n\\n失败文本：\\n$it" }.orEmpty()
        val errorDetail = error?.let { "\\n\\n异常：${it.javaClass.simpleName}: ${it.localizedMessage ?: "无详细错误信息"}" }.orEmpty()
        val allTexts = if (lastTranslationTexts.isEmpty()) "未取得网页正文文本" else lastTranslationTexts.mapIndexed { i, value ->
            val location = lastTranslationLocations.getOrNull(i)?.let { " [$it]" }.orEmpty()
            "${i + 1}.$location $value"
        }.joinToString("\\n")
        val report = "哨兵浏览器网页翻译诊断\\n版本：0.4.6\\n网页：${currentUrl ?: "未知"}\\n当前阶段：$translationStage\\n失败原因：$reason$errorDetail$failed\\n\\n本次提取的网页文本（${lastTranslationTexts.size} 段）：\\n$allTexts\\n\\n通信与处理事件：\\n$history"
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            AlertDialog.Builder(this).setTitle("网页翻译诊断").setMessage(report)
                .setPositiveButton("关闭", null)
                .setNeutralButton("复制完整诊断") { _, _ ->
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Sentry Browser translation diagnostics", report))
                    Toast.makeText(this, "完整翻译诊断已复制", Toast.LENGTH_SHORT).show()
                }.show()
        }
    }
    private var translationBridgeReady = false
    private var pageTranslationInProgress = false
    private var translationRequestPending = false
    private val translationConnectionHandler = Handler(Looper.getMainLooper())
    private val translationConnectionTimeout = Runnable {
        if (translationRequestPending && !translationBridgeReady) {
            translationRequestPending = false
            updateTranslationStage("等待网页脚本连接超时")
            val host = runCatching { android.net.Uri.parse(currentUrl).host }.getOrNull() ?: "未知"
            showTranslationDiagnostic("等待网页脚本连接超时；请检查扩展脚本是否启动、后台端口是否建立、nativeReady/bridgeReady 是否完成。")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(246, 248, 252))
        }

        val navigationBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(8))
            setBackgroundColor(Color.rgb(242, 245, 250))
        }

        backButton = createToolbarButton("后退", "后退")
        forwardButton = createToolbarButton("前进", "前进")
        val homeButton = createToolbarButton("主页", "主页")
        val reloadButton = createToolbarButton("刷新", "刷新")
        val historyButton = createToolbarButton("历史", "浏览历史记录")
        translateButton = createToolbarButton("翻译网页", "仅翻译当前正在浏览的网页正文")
        translateButton.visibility = View.GONE
        translateButton.setOnClickListener { requestPageTranslation() }

        backButton.isEnabled = false
        forwardButton.isEnabled = false
        backButton.setOnClickListener {
            if (canGoBack) session.goBack()
        }
        forwardButton.setOnClickListener {
            if (canGoForward) session.goForward()
        }
        homeButton.setOnClickListener { goHome() }
        reloadButton.setOnClickListener {
            if (currentUrl != null) session.reload(GeckoSession.LOAD_FLAGS_NONE)
        }
        historyButton.setOnClickListener { showHistory() }

        listOf(backButton, forwardButton, homeButton, reloadButton, historyButton, translateButton).forEach { button ->
            navigationBar.addView(
                button,
                LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
            )
        }

        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(12))
            setBackgroundColor(Color.rgb(242, 245, 250))
        }

        val addressField = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(220, 227, 237))
            }
            setPadding(dp(12), 0, dp(8), 0)
        }

        val searchMark = TextView(this).apply {
            text = "⌕"
            textSize = 27f
            setTextColor(Color.rgb(105, 124, 148))
            gravity = Gravity.CENTER
        }
        addressField.addView(searchMark, LinearLayout.LayoutParams(dp(28), dp(48)))

        addressBar = EditText(this).apply {
            hint = "输入网址或搜索内容"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_GO
            textSize = 15f
            setTextColor(Color.rgb(35, 49, 68))
            setHintTextColor(Color.rgb(151, 163, 180))
            background = ColorDrawable(Color.TRANSPARENT)
            setPadding(dp(6), 0, dp(6), 0)
        }

        suggestionAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        val suggestionList = ListView(this).apply {
            adapter = suggestionAdapter
            dividerHeight = dp(1)
            setOnItemClickListener { _, _, position, _ ->
                val selected = suggestionAdapter.getItem(position).orEmpty()
                if (selected.isNotBlank()) {
                    suggestionPopup.dismiss()
                    suppressSuggestions = true
                    addressBar.setText(selected)
                    addressBar.setSelection(selected.length)
                    suppressSuggestions = false
                    loadAddress()
                }
            }
        }
        suggestionPopup = PopupWindow(suggestionList, dp(280), dp(240), false).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.WHITE))
            setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED)
            elevation = dp(8).toFloat()
        }
        addressBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!suppressSuggestions) requestSearchSuggestions(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val goButton = createToolbarButton("打开", "打开网址或搜索")
        stylePrimaryButton(goButton)
        goButton.setOnClickListener { loadAddress() }

        addressField.addView(
            addressBar,
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )
        addressRow.addView(
            addressField,
            LinearLayout.LayoutParams(0, dp(50), 1f).apply {
                marginEnd = dp(9)
            }
        )
        addressRow.addView(
            goButton,
            LinearLayout.LayoutParams(dp(72), dp(48))
        )

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            isIndeterminate = false
            progressDrawable = LayerDrawable(
                arrayOf(
                    GradientDrawable().apply {
                        setColor(Color.rgb(226, 233, 243))
                        cornerRadius = dp(4).toFloat()
                    },
                    ClipDrawable(
                        GradientDrawable(
                            GradientDrawable.Orientation.LEFT_RIGHT,
                            intArrayOf(Color.rgb(40, 77, 120), Color.rgb(76, 130, 181))
                        ).apply {
                            cornerRadius = dp(4).toFloat()
                        },
                        Gravity.LEFT,
                        ClipDrawable.HORIZONTAL
                    )
                )
            ).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
            visibility = View.GONE
        }

        val browserContainer = FrameLayout(this)
        browserView = GeckoView(this).apply {
            visibility = View.INVISIBLE
        }
        homePanel = createHomePanel()

        browserContainer.addView(
            browserView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        browserContainer.addView(
            homePanel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(navigationBar)
        root.addView(addressRow)
        root.addView(
            progressBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(5)
            ).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
            }
        )
        root.addView(
            browserContainer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        setContentView(root)
        historyDatabase = BrowserHistoryDatabase(this)

        session = GeckoSession()
        // GeckoView requires a content delegate before the session is opened.
        session.setContentDelegate(object : GeckoSession.ContentDelegate {
            override fun onCrash(session: GeckoSession) {
                (application as SentryApplication).recordDiagnostic(
                    "GeckoView content process crashed while a page was open."
                )
                showEngineFailure("浏览引擎内容进程发生崩溃。诊断记录已保存在本机。")
            }

            override fun onKill(session: GeckoSession) {
                (application as SentryApplication).recordDiagnostic(
                    "GeckoView content process was killed by the system."
                )
                showEngineFailure("浏览引擎内容进程被系统终止。诊断记录已保存在本机。")
            }

            override fun onTitleChange(session: GeckoSession, title: String?) {
                val safeTitle = title?.trim().orEmpty()
                if (safeTitle.isNotEmpty()) {
                    val pageUrl = currentUrl.orEmpty()
                    historyExecutor.execute { historyDatabase.updateTitleForUrl(pageUrl, safeTitle) }
                }
            }
        })

        session.setNavigationDelegate(object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                this@MainActivity.canGoBack = canGoBack
                backButton.isEnabled = canGoBack
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                this@MainActivity.canGoForward = canGoForward
                forwardButton.isEnabled = canGoForward
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                // This first version has one tab, so open target=_blank links in the current tab.
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    val uri = request.uri
                    if (uri.startsWith("https://", ignoreCase = true) ||
                        uri.startsWith("http://", ignoreCase = true)
                    ) {
                        openInCurrentTab(uri)
                    }
                    return GeckoResult.deny()
                }
                return null
            }
        })

        session.setProgressDelegate(object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                translateButton.visibility = View.GONE
                // A navigation invalidates the previous document's translation
                // port and any queued/in-flight request.
                translationPort = null
                translationBridgeReady = false
                translationRequestPending = false
                pageTranslationInProgress = false
                translationConnectionHandler.removeCallbacks(translationConnectionTimeout)
                if (url == "about:blank") {
                    showHomePanel()
                } else {
                    currentUrl = url
                    if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                        historyExecutor.execute { historyDatabase.addVisit(url, url) }
                    }
                    suppressSuggestions = true
                    addressBar.setText(url)
                    addressBar.setSelection(addressBar.text.length)
                    suppressSuggestions = false
                    homePanel.visibility = View.GONE
                    browserView.visibility = View.VISIBLE
                }
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                progressBar.visibility = View.GONE
                progressBar.progress = 0
                translateButton.visibility = if (success && currentUrl?.let {
                    it.startsWith("https://", true) || it.startsWith("http://", true)
                } == true) View.VISIBLE else View.GONE
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                progressBar.progress = progress
            }
        })

        // Attach the view first, but do not open the session until the built-in
        // translation extension and its session-scoped native message delegate
        // have both been registered. This prevents the first content script from
        // racing ahead of the native messaging endpoint.
        browserView.setSession(session)
        showHomePanel()
        installPageTranslationExtension()
    }

    private fun createHomePanel(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(250, 251, 254), Color.rgb(237, 242, 249))
            )
            engineFailureText = TextView(this@MainActivity).apply {
                textSize = 14f
                setTextColor(Color.rgb(185, 28, 28))
                gravity = Gravity.CENTER
                visibility = View.GONE
                setPadding(dp(20), dp(18), dp(20), 0)
            }
            addView(engineFailureText)

            val reportView = TextView(this@MainActivity).apply {
                textSize = 11f
                setTextColor(Color.rgb(185, 28, 28))
                setTextIsSelectable(true)
                visibility = View.GONE
                setPadding(dp(20), dp(16), dp(20), 0)
            }
            diagnosticReportText = reportView
            addView(reportView)
        }
    }

    override fun onStart() {
        super.onStart()
        (application as SentryApplication).markActivityStarted()
    }

    override fun onStop() {
        (application as SentryApplication).markActivityStopped()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val report = (application as SentryApplication).consumeDiagnosticReport()
        diagnosticReportText?.let { view ->
            if (!report.isNullOrBlank()) {
                view.text = "检测到运行异常。以下是本机保存的诊断记录：\n\n$report"
                view.visibility = View.VISIBLE
            } else {
                view.visibility = View.GONE
            }
        }
        if (!report.isNullOrBlank() && !crashDialogShown && !isFinishing) {
            crashDialogShown = true
            AlertDialog.Builder(this)
                .setTitle("哨兵浏览器检测到上次异常退出")
                .setMessage("浏览器上次运行未能正常结束。已保存本机诊断记录，可复制后提供给开发者定位问题。\n\n" + report.takeLast(6000))
                .setPositiveButton("知道了", null)
                .setNeutralButton("复制诊断记录") { _, _ ->
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Sentry Browser crash report", report))
                }
                .show()
        }
    }

    private fun showEngineFailure(message: String) {
        runOnUiThread {
            engineFailureText.text = message
            engineFailureText.visibility = View.VISIBLE
            homePanel.visibility = View.VISIBLE
            browserView.visibility = View.INVISIBLE
            progressBar.visibility = View.GONE
        }
    }

    private fun createToolbarButton(label: String, description: String): Button {
        return Button(this).apply {
            text = label
            contentDescription = description
            isAllCaps = false
            minWidth = 0
            minHeight = 0
            stateListAnimator = null
            setPadding(dp(2), 0, dp(2), 0)
            textSize = 13f
            setTextColor(Color.rgb(49, 65, 87))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(224, 231, 240))
            }
            elevation = dp(1).toFloat()
        }
    }

    private fun stylePrimaryButton(button: Button) {
        button.stateListAnimator = null
        button.textSize = 14f
        button.setTextColor(Color.WHITE)
        button.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.rgb(30, 58, 95), Color.rgb(48, 91, 137))
        ).apply {
            cornerRadius = dp(14).toFloat()
        }
        button.elevation = dp(2).toFloat()
    }

    private fun loadAddress() {
        val raw = addressBar.text.toString().trim()
        if (raw.isEmpty()) return

        val target = when {
            raw.startsWith("https://", ignoreCase = true) ||
                raw.startsWith("http://", ignoreCase = true) -> raw
            raw.contains('.') && !raw.contains(' ') -> "https://$raw"
            else -> "https://duckduckgo.com/?q=" +
                URLEncoder.encode(raw, StandardCharsets.UTF_8.name())
        }

        openInCurrentTab(target)
    }

    private fun requestSearchSuggestions(query: String) {
        suggestionHandler.removeCallbacksAndMessages(null)
        val trimmed = query.trim()
        suggestionRequestId += 1
        val requestId = suggestionRequestId

        if (trimmed.length < 2 || trimmed.contains("://") ||
            (trimmed.contains('.') && !trimmed.contains(' '))) {
            suggestionAdapter.clear()
            suggestionPopup.dismiss()
            return
        }

        suggestionAdapter.clear()
        suggestionAdapter.add("正在获取相关搜索…")
        suggestionAdapter.notifyDataSetChanged()
        if (addressBar.hasFocus() && addressBar.isShown) {
            suggestionPopup.width = addressBar.width.coerceAtLeast(dp(240))
            suggestionPopup.showAsDropDown(addressBar)
        }

        suggestionHandler.postDelayed({
            suggestionExecutor.execute {
                val suggestions = fetchSearchSuggestions(trimmed)
                runOnUiThread {
                    if (isFinishing || isDestroyed || requestId != suggestionRequestId ||
                        addressBar.text.toString().trim() != trimmed) return@runOnUiThread

                    suggestionAdapter.clear()
                    suggestionAdapter.addAll(suggestions)
                    suggestionAdapter.notifyDataSetChanged()
                    if (suggestions.isNotEmpty() && addressBar.hasFocus() && addressBar.isShown) {
                        suggestionPopup.width = addressBar.width.coerceAtLeast(dp(240))
                        suggestionPopup.showAsDropDown(addressBar)
                    } else {
                        suggestionPopup.dismiss()
                    }
                }
            }
        }, 300L)
    }

    private fun fetchSearchSuggestions(query: String): List<String> {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())

        // Google returns a simple [query, [suggestions]] response. Use it first,
        // then fall back to DuckDuckGo if the first provider is unavailable.
        val googleSuggestions = readSuggestionResponse(
            URL("https://suggestqueries.google.com/complete/search?client=firefox&q=$encoded")
        ) { body ->
            val values = JSONArray(body).optJSONArray(1) ?: JSONArray()
            buildList {
                for (index in 0 until values.length()) {
                    val phrase = values.optString(index).trim()
                    if (phrase.isNotEmpty() && !contains(phrase)) add(phrase)
                    if (size >= 8) break
                }
            }
        }
        if (googleSuggestions.isNotEmpty()) return googleSuggestions

        val bingSuggestions = readSuggestionResponse(
            URL("https://api.bing.com/osjson.aspx?query=$encoded")
        ) { body ->
            val values = JSONArray(body).optJSONArray(1) ?: JSONArray()
            buildList {
                for (index in 0 until values.length()) {
                    val phrase = values.optString(index).trim()
                    if (phrase.isNotEmpty() && !contains(phrase)) add(phrase)
                    if (size >= 8) break
                }
            }
        }
        if (bingSuggestions.isNotEmpty()) return bingSuggestions

        return readSuggestionResponse(URL("https://duckduckgo.com/ac/?q=$encoded&type=list")) { body ->
            val values = JSONArray(body)
            buildList {
                for (index in 0 until values.length()) {
                    val phrase = values.optJSONObject(index)?.optString("phrase").orEmpty().trim()
                    if (phrase.isNotEmpty() && !contains(phrase)) add(phrase)
                    if (size >= 8) break
                }
            }
        }
    }

    private fun readSuggestionResponse(url: URL, parser: (String) -> List<String>): List<String> {
        var connection: HttpURLConnection? = null
        return try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 8.1; SentryBrowser) AppleWebKit/537.36")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            parser(body)
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    private fun installPageTranslationExtension() {
        val controller = (application as SentryApplication).geckoRuntime.webExtensionController
        controller.ensureBuiltIn("resource://android/assets/sentry_translate_v2/", "page-translation@sentrybrowser.local").accept(
            { extension ->
                if (extension == null) {
                    updateTranslationStage("内置翻译扩展安装返回空结果")
                    runOnUiThread {
                        Toast.makeText(this, "网页翻译组件安装失败，请重启应用后重试。", Toast.LENGTH_LONG).show()
                    }
                    return@accept
                }
                updateTranslationStage("内置扩展已安装，正在注册原生消息代理")
                // Native messaging is owned by the extension background context.
                // Content scripts communicate with that background script using runtime messages.
                extension.setMessageDelegate(
                    object : WebExtension.MessageDelegate {
                        override fun onConnect(port: WebExtension.Port) {
                            runOnUiThread { updateTranslationStage("已触发原生 onConnect") }
                            // Register the response handler before sending a queued request.
                            // Otherwise a fast content-script response can arrive before the
                            // delegate is attached and the page text is silently discarded.
                            port.setDelegate(object : WebExtension.PortDelegate {
                                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                                    val payload = message as? JSONObject ?: return
                                    when (payload.optString("type")) {
                                        "contentReady" -> runOnUiThread { updateTranslationStage("网页脚本已收到 nativeReady，双向通信已建立") }
                                        "bridgeReady" -> runOnUiThread {
                                            updateTranslationStage("已收到网页脚本 bridgeReady")
                                            if (translationPort === port) {
                                                translationBridgeReady = true
                                                if (translationRequestPending) {
                                                    translationConnectionHandler.removeCallbacks(translationConnectionTimeout)
                                                    translationRequestPending = false
                                                    pageTranslationInProgress = true
                                                    runCatching { port.postMessage(JSONObject().put("type", "translatePage")) }
                                                        .onFailure {
                                                            translationBridgeReady = false
                                                            translationPort = null
                                                            pageTranslationInProgress = false
                                                            Toast.makeText(this@MainActivity, "网页翻译连接中断，请刷新网页后重试。", Toast.LENGTH_LONG).show()
                                                        }
                                                }
                                            }
                                        }
                                        "bridgeDiagnostic" -> {
                                            val reason = payload.optString("reason", "网页翻译通信失败")
                                            val detail = payload.optString("detail", "")
                                            runOnUiThread { showTranslationDiagnostic("$reason；阶段：${payload.optString("stage", "未知")}；详情：$detail") }
                                        }
                                        "pageText" -> {
                                            runOnUiThread { updateTranslationStage("网页正文已传到 Android 原生端") }
                                            val array = payload.optJSONArray("texts") ?: return
                                            val texts = ArrayList<String>(array.length())
                                            for (index in 0 until array.length()) {
                                                val value = array.optString(index).trim()
                                                if (value.isNotEmpty()) texts.add(value)
                                            }
                                            val locations = payload.optJSONArray("locations")
                                            val locationList = ArrayList<String>()
                                            if (locations != null) {
                                                for (index in 0 until locations.length()) locationList.add(locations.optString(index))
                                            }
                                            lastTranslationLocations = locationList
                                            runOnUiThread { translatePageTextNodes(port, texts) }
                                        }
                                    }
                                }

                                override fun onDisconnect(port: WebExtension.Port) {
                                    runOnUiThread { updateTranslationStage("原生消息端口已断开") }
                                    if (translationPort === port) {
                                        translationPort = null
                                        translationBridgeReady = false
                                        pageTranslationInProgress = false
                                    }
                                }
                            })
                            translationPort = port
                            translationBridgeReady = false
                            // Confirm that the native delegate is attached. The content
                            // script retries if this acknowledgement does not arrive.
                            runCatching { port.postMessage(JSONObject().put("type", "nativeReady")) }
                                .onFailure {
                                    translationPort = null
                                    translationBridgeReady = false
                                }
                        }
                    },
                    "sentry-browser"
                )
                runOnUiThread { updateTranslationStage("扩展安装完成，后台原生消息代理已注册，等待网页脚本") }
                // Open the session only after the extension's native message
                // delegate is registered. No reload is needed because no page has
                // been loaded before this point.
                openBrowserSession()
            },
            { error ->
                runOnUiThread {
                    updateTranslationStage("内置翻译扩展安装失败：${error?.javaClass?.simpleName ?: "未知错误"}：${error?.localizedMessage ?: "无详细信息"}")
                    Toast.makeText(this, "网页翻译组件加载失败：${error?.localizedMessage ?: "未知错误"}", Toast.LENGTH_LONG).show()
                    // Keep ordinary browsing available even if translation setup fails.
                    openBrowserSession()
                }
            }
        )
    }

    private fun openBrowserSession() {
        if (browserSessionOpened) return
        browserSessionOpened = true
        session.open((application as SentryApplication).geckoRuntime)
        updateTranslationStage("翻译消息代理已注册，浏览器会话已启动")
    }

    private fun requestPageTranslation() {
        val pageUrl = currentUrl
        if (pageUrl.isNullOrBlank() ||
            !(pageUrl.startsWith("https://", true) || pageUrl.startsWith("http://", true))) {
            translateButton.visibility = View.GONE
            return
        }
        val port = translationPort
        if (port == null || !translationBridgeReady) {
            translationRequestPending = true
            updateTranslationStage("用户点击翻译，正在等待网页脚本建立连接")
            translationConnectionHandler.removeCallbacks(translationConnectionTimeout)
            translationConnectionHandler.postDelayed(translationConnectionTimeout, 10000)
            Toast.makeText(this, "正在连接网页翻译…", Toast.LENGTH_SHORT).show()
            return
        }
        if (pageTranslationInProgress) {
            Toast.makeText(this, "正在翻译当前网页，请稍候。", Toast.LENGTH_SHORT).show()
            return
        }
        pageTranslationInProgress = true
        updateTranslationStage("连接已建立，已发送网页翻译请求")
        translationRequestPending = false
        runCatching { port.postMessage(JSONObject().put("type", "translatePage")) }
            .onFailure {
                pageTranslationInProgress = false
                translationRequestPending = true
                translationPort = null
                translationBridgeReady = false
                Toast.makeText(this, "网页翻译连接中断，请刷新网页后重试。", Toast.LENGTH_LONG).show()
            }
    }

    private fun translatePageTextNodes(port: WebExtension.Port, sourceTexts: List<String>) {
        if (!pageTranslationInProgress) return
        val texts = ArrayList<String>()
        var totalCharacters = 0
        for (value in sourceTexts) {
            val text = value.trim()
            if (text.length < 2 || text.length > 800) continue
            if (texts.size >= 100 || totalCharacters + text.length > 10000) break
            texts.add(text)
            totalCharacters += text.length
        }
        if (texts.isEmpty()) {
            updateTranslationStage("网页脚本已响应，但没有提取到正文文本")
            pageTranslationInProgress = false
            showTranslationDiagnostic("网页脚本已响应，但未提取到可翻译文本；可能是页面正文为空、文本被过滤、页面使用受限框架或内容尚未加载。")
            return
        }

        lastTranslationTexts = texts.toList()
        lastTranslationLocations = emptyList()
        updateTranslationStage("已收到网页正文（${texts.size} 段，${texts.sumOf { it.length }} 字符），开始识别语言")
        val identifier = LanguageIdentification.getClient()
        identifier.identifyLanguage(texts.take(12).joinToString(" "))
            .addOnSuccessListener { sourceCode ->
                val sourceLanguage = TranslateLanguage.fromLanguageTag(sourceCode)
                if (sourceCode == "und" || sourceLanguage == null ||
                    !TranslateLanguage.getAllLanguages().contains(sourceLanguage)) {
                    identifier.close()
                    pageTranslationInProgress = false
                    showTranslationDiagnostic("无法识别网页主要语言（识别结果：$sourceCode）；可能是文本过短、混合语言或文本内容不足。")
                    return@addOnSuccessListener
                }
                if (sourceLanguage == TranslateLanguage.CHINESE) {
                    identifier.close()
                    pageTranslationInProgress = false
                    Toast.makeText(this, "当前网页已经是中文，无需翻译。", Toast.LENGTH_SHORT).show()
                    return@addOnSuccessListener
                }
                identifier.close()
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(sourceLanguage)
                    .setTargetLanguage(TranslateLanguage.CHINESE)
                    .build()
                updateTranslationStage("语言识别成功，准备下载或加载本地翻译模型")
                val translator = Translation.getClient(options)
                val conditions = DownloadConditions.Builder().requireWifi().build()
                Toast.makeText(this, "正在准备本地翻译模型…", Toast.LENGTH_SHORT).show()
                translator.downloadModelIfNeeded(conditions)
                    .addOnSuccessListener {
                        updateTranslationStage("本地翻译模型已就绪，正在逐段翻译")
                        val translated = ArrayList<String>(texts.size)
                        fun translateNext(index: Int) {
                            if (index >= texts.size) {
                                runCatching {
                                    port.postMessage(
                                        JSONObject()
                                            .put("type", "translated")
                                            .put("translations", JSONArray(translated))
                                    )
                                }
                                translator.close()
                                pageTranslationInProgress = false
                                Toast.makeText(this, "网页翻译完成。", Toast.LENGTH_SHORT).show()
                                return
                            }
                            translator.translate(texts[index])
                                .addOnSuccessListener { result ->
                                    translated.add(result)
                                    translateNext(index + 1)
                                }
                                .addOnFailureListener {
                                    translator.close()
                                    pageTranslationInProgress = false
                                    runCatching { port.postMessage(JSONObject().put("type", "translationError")) }
                                    showTranslationDiagnostic("第 ${index + 1}/${texts.size} 段翻译失败。", failedText = texts[index], error = it)
                                }
                        }
                        translateNext(0)
                    }
                    .addOnFailureListener {
                        translator.close()
                        pageTranslationInProgress = false
                        showTranslationDiagnostic("本地翻译模型下载或加载失败；当前下载策略要求 Wi-Fi。", error = it)
                    }
            }
            .addOnFailureListener {
                identifier.close()
                pageTranslationInProgress = false
                showTranslationDiagnostic("语言识别服务执行失败。", error = it)
            }
    }

    private fun showHistory() {
        historyExecutor.execute {
            val entries = runCatching { historyDatabase.getRecentHistory(100) }.getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val builder = AlertDialog.Builder(this).setTitle("浏览历史")
                if (entries.isEmpty()) {
                    builder.setMessage("还没有浏览记录。访问网页后，记录会自动保存在本机。")
                } else {
                    val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    val labels = entries.map { entry ->
                        val title = entry.title.ifBlank { entry.url }
                        "$title\n${entry.url}\n${formatter.format(Date(entry.visitedAt))}"
                    }.toTypedArray()
                    builder.setItems(labels) { _, which ->
                        entries.getOrNull(which)?.let { openInCurrentTab(it.url) }
                    }
                }
                builder.setNegativeButton("关闭", null)
                builder.setNeutralButton("清空记录") { _, _ ->
                    historyExecutor.execute {
                        runCatching { historyDatabase.clearHistory() }
                        runOnUiThread {
                            Toast.makeText(this, "浏览历史已清空", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                builder.show()
            }
        }
    }

    private fun openInCurrentTab(uri: String) {
        homePanel.visibility = View.GONE
        browserView.visibility = View.VISIBLE
        currentUrl = uri
        session.loadUri(uri)
    }

    private fun goHome() {
        showHomePanel()
        session.loadUri("about:blank")
    }

    private fun showHomePanel() {
        currentUrl = null
        translateButton.visibility = View.GONE
        suppressSuggestions = true
        addressBar.setText("")
        suppressSuggestions = false
        suggestionAdapter.clear()
        suggestionPopup.dismiss()
        homePanel.visibility = View.VISIBLE
        browserView.visibility = View.INVISIBLE
        progressBar.visibility = View.GONE
        progressBar.progress = 0
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density + 0.5f).toInt()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (canGoBack) {
            session.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        translationConnectionHandler.removeCallbacksAndMessages(null)
        suggestionHandler.removeCallbacksAndMessages(null)
        suggestionRequestId += 1
        suggestionExecutor.shutdownNow()
        if (::historyDatabase.isInitialized) {
            historyExecutor.execute { historyDatabase.close() }
            historyExecutor.shutdown()
        }
        if (::session.isInitialized) {
            browserView.releaseSession()
            session.close()
        }
        super.onDestroy()
    }
}
