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
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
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
    private lateinit var engineFailureText: TextView
    private lateinit var historyDatabase: BrowserHistoryDatabase
    private val historyExecutor = Executors.newSingleThreadExecutor()
    private var diagnosticReportText: TextView? = null

    private var canGoBack = false
    private var canGoForward = false
    private var currentUrl: String? = null
    private var crashDialogShown = false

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
        val translateButton = createToolbarButton("翻译", "本地离线文本翻译")
        translateButton.setOnClickListener { showLocalTranslation() }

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
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                progressBar.progress = progress
            }
        })

        session.open((application as SentryApplication).geckoRuntime)
        browserView.setSession(session)

        // Start on the browser's own home screen instead of forcing a demo website to open.
        showHomePanel()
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

    private fun showLocalTranslation() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(18))
            setBackgroundColor(Color.rgb(245, 248, 252))
        }

        fun sectionLabel(value: String): TextView = TextView(this).apply {
            text = value
            textSize = 12f
            setTextColor(Color.rgb(104, 120, 142))
            setPadding(0, dp(4), 0, dp(8))
        }

        fun panel(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(226, 232, 241))
            }
        }

        val intro = TextView(this).apply {
            text = "无需把文本发送到翻译网站。模型下载后，翻译过程在设备本机完成。"
            textSize = 13f
            setTextColor(Color.rgb(83, 101, 125))
            setPadding(dp(2), 0, dp(2), dp(14))
        }
        page.addView(intro)

        page.addView(sectionLabel("原文"))
        val inputPanel = panel()
        val sourceInput = EditText(this).apply {
            hint = "粘贴或输入需要翻译的内容…"
            minLines = 5
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            textSize = 16f
            setTextColor(Color.rgb(35, 49, 68))
            setHintTextColor(Color.rgb(157, 169, 185))
            background = ColorDrawable(Color.TRANSPARENT)
            setPadding(0, dp(4), 0, dp(4))
        }
        val inputTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val count = TextView(this).apply {
            text = "0 / 5000"
            textSize = 11f
            setTextColor(Color.rgb(135, 148, 166))
        }
        val pasteButton = TextView(this).apply {
            text = "粘贴"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(40, 83, 132))
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.rgb(238, 244, 251))
                cornerRadius = dp(10).toFloat()
            }
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val copied = if (clipboard.hasPrimaryClip()) {
                    clipboard.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty()
                } else ""
                if (copied.isNotBlank()) sourceInput.setText(copied)
            }
        }
        inputTools.addView(count, LinearLayout.LayoutParams(0, dp(34), 1f))
        inputTools.addView(pasteButton)
        inputPanel.addView(sourceInput)
        inputPanel.addView(inputTools)
        page.addView(inputPanel)
        sourceInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, countBefore: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, countAfter: Int) {
                count.text = "${s?.length ?: 0} / 5000"
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val languageRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
        }
        val sourceLanguage = TextView(this).apply {
            text = "自动识别"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(57, 75, 99))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(226, 232, 241))
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val direction = TextView(this).apply {
            text = "  →  "
            textSize = 17f
            setTextColor(Color.rgb(91, 124, 163))
        }
        val targetLanguage = TextView(this).apply {
            text = "简体中文"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(34, 75, 119))
            background = GradientDrawable().apply {
                setColor(Color.rgb(232, 241, 251))
                cornerRadius = dp(10).toFloat()
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        languageRow.addView(sourceLanguage)
        languageRow.addView(direction)
        languageRow.addView(targetLanguage)
        page.addView(languageRow)

        val status = TextView(this).apply {
            text = "首次翻译某种语言时，需要下载对应的本地模型；之后可在本机翻译。"
            textSize = 12f
            setTextColor(Color.rgb(112, 128, 149))
            setPadding(dp(2), 0, dp(2), dp(10))
        }
        page.addView(status)

        val translateAction = Button(this).apply {
            text = "开始翻译"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(35, 72, 116), Color.rgb(55, 105, 157))
            ).apply { cornerRadius = dp(13).toFloat() }
            elevation = dp(2).toFloat()
        }
        page.addView(translateAction, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(50)
        ))

        val outputHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(18), 0, dp(8))
        }
        val resultLabel = TextView(this).apply {
            text = "翻译结果"
            textSize = 13f
            setTextColor(Color.rgb(72, 89, 111))
        }
        val copyButton = TextView(this).apply {
            text = "复制结果"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(40, 83, 132))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.rgb(238, 244, 251))
                cornerRadius = dp(9).toFloat()
            }
        }
        outputHeader.addView(resultLabel, LinearLayout.LayoutParams(0, dp(32), 1f))
        outputHeader.addView(copyButton)
        page.addView(outputHeader)

        val outputPanel = panel()
        val output = TextView(this).apply {
            text = "译文将在这里显示"
            textSize = 15f
            setTextColor(Color.rgb(35, 49, 68))
            setPadding(0, dp(4), 0, dp(8))
            setTextIsSelectable(true)
            minHeight = dp(76)
        }
        outputPanel.addView(output)
        page.addView(outputPanel)
        copyButton.setOnClickListener {
            val result = output.text.toString()
            if (result.isNotBlank() && result != "译文将在这里显示") {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("翻译结果", result))
                Toast.makeText(this, "译文已复制", Toast.LENGTH_SHORT).show()
            }
        }

        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(page)
        }
        val dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .setNegativeButton("关闭", null)
            .create()

        translateAction.setOnClickListener {
            val textToTranslate = sourceInput.text.toString().trim()
            if (textToTranslate.isBlank()) {
                sourceInput.error = "请先输入或粘贴文字"
                return@setOnClickListener
            }
            if (textToTranslate.length > 5000) {
                sourceInput.error = "单次最多翻译 5000 个字符"
                return@setOnClickListener
            }
            translateAction.isEnabled = false
            translateAction.text = "正在翻译…"
            status.text = "正在识别原文语言…"
            output.text = "请稍候…"
            val identifier = LanguageIdentification.getClient()
            identifier.identifyLanguage(textToTranslate)
                .addOnSuccessListener { sourceCode ->
                    val translateSource = TranslateLanguage.fromLanguageTag(sourceCode)
                    if (sourceCode == "und" || translateSource == null ||
                        !TranslateLanguage.getAllLanguages().contains(translateSource)) {
                        status.text = "无法识别或暂不支持该语言，请检查原文。"
                        output.text = "暂时无法翻译"
                        translateAction.isEnabled = true
                        translateAction.text = "重新翻译"
                        identifier.close()
                        return@addOnSuccessListener
                    }
                    if (translateSource == TranslateLanguage.CHINESE) {
                        output.text = "检测到原文已经是中文。"
                        status.text = "无需翻译"
                        translateAction.isEnabled = true
                        translateAction.text = "开始翻译"
                        identifier.close()
                        return@addOnSuccessListener
                    }
                    sourceLanguage.text = Locale(sourceCode).getDisplayLanguage(Locale.CHINESE)
                    status.text = "正在准备本地语言模型…"
                    val options = TranslatorOptions.Builder()
                        .setSourceLanguage(translateSource)
                        .setTargetLanguage(TranslateLanguage.CHINESE)
                        .build()
                    val translator = Translation.getClient(options)
                    val conditions = DownloadConditions.Builder().requireWifi().build()
                    translator.downloadModelIfNeeded(conditions)
                        .addOnSuccessListener {
                            status.text = "正在设备本机翻译…"
                            translator.translate(textToTranslate)
                                .addOnSuccessListener { translated ->
                                    output.text = translated
                                    status.text = "翻译完成 · 结果由本机生成"
                                    translateAction.isEnabled = true
                                    translateAction.text = "重新翻译"
                                    translator.close()
                                    identifier.close()
                                }
                                .addOnFailureListener { error ->
                                    status.text = "翻译失败：${error.localizedMessage ?: "未知错误"}"
                                    output.text = "请稍后重试"
                                    translateAction.isEnabled = true
                                    translateAction.text = "重新翻译"
                                    translator.close()
                                    identifier.close()
                                }
                        }
                        .addOnFailureListener { error ->
                            status.text = "本地模型下载失败，请连接 Wi-Fi 后重试。"
                            output.text = "模型尚未准备好"
                            translateAction.isEnabled = true
                            translateAction.text = "重新翻译"
                            translator.close()
                            identifier.close()
                        }
                }
                .addOnFailureListener { error ->
                    status.text = "语言识别失败：${error.localizedMessage ?: "未知错误"}"
                    output.text = "请检查网络或稍后重试"
                    translateAction.isEnabled = true
                    translateAction.text = "重新翻译"
                    identifier.close()
                }
        }

        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.rgb(245, 248, 252)))
        dialog.window?.setLayout(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT
        )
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
