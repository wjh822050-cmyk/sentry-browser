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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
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
    private data class BrowserTab(val id:Int,val session:GeckoSession,var url:String?=null,var title:String="新标签页",var canGoBack:Boolean=false,var canGoForward:Boolean=false)
    private val tabs= mutableListOf<BrowserTab>()
    private var activeTab:BrowserTab?=null
    private var nextTabId=1
    private lateinit var tabBar:LinearLayout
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

        listOf(backButton, forwardButton, homeButton, reloadButton, historyButton).forEach { button ->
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

        val tabScroll=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false; setBackgroundColor(Color.rgb(242,245,250)) }
        tabBar=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(dp(10),dp(3),dp(10),dp(7)) }
        tabScroll.addView(tabBar,HorizontalScrollView.LayoutParams(HorizontalScrollView.LayoutParams.WRAP_CONTENT,HorizontalScrollView.LayoutParams.WRAP_CONTENT))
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
        root.addView(tabScroll)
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

        createTab(true)
        showHomePanel()
    }

    private fun configureTabSession(tab: BrowserTab) {
        val session = tab.session
        // GeckoView requires a content delegate before the session is opened.
        session.setContentDelegate(object : GeckoSession.ContentDelegate {
            override fun onCrash(session: GeckoSession) {
                (application as SentryApplication).recordDiagnostic(
                    "GeckoView content process crashed while a page was open."
                )
                if (activeTab?.id == tab.id) showEngineFailure("浏览引擎内容进程发生崩溃。诊断记录已保存在本机。")
            }

            override fun onKill(session: GeckoSession) {
                (application as SentryApplication).recordDiagnostic(
                    "GeckoView content process was killed by the system."
                )
                if (activeTab?.id == tab.id) showEngineFailure("浏览引擎内容进程被系统终止。诊断记录已保存在本机。")
            }

            override fun onTitleChange(session: GeckoSession, title: String?) {
                val safeTitle = title?.trim().orEmpty()
                if (safeTitle.isNotEmpty()) {
                    tab.title = safeTitle
                    if (activeTab?.id == tab.id) refreshTabBar()
                    val pageUrl = tab.url.orEmpty()
                    historyExecutor.execute { historyDatabase.updateTitleForUrl(pageUrl, safeTitle) }
                }
            }
        })

        // Handle HTML <select> controls through GeckoView's prompt delegate.
        // This is required for country/region selectors and other site dropdowns.
        session.setPromptDelegate(object : GeckoSession.PromptDelegate {
            override fun onChoicePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ChoicePrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val choices = mutableListOf<GeckoSession.PromptDelegate.ChoicePrompt.Choice>()
                val labels = mutableListOf<String>()
                val enabled = mutableListOf<Boolean>()

                fun appendChoices(
                    entries: Array<GeckoSession.PromptDelegate.ChoicePrompt.Choice>,
                    depth: Int
                ) {
                    entries.forEach { choice ->
                        // Snapshot the GeckoView cross-module property once.
                        // Kotlin cannot smart-cast public API properties from another module.
                        val childItems = choice.items
                        when {
                            choice.separator -> {
                                choices.add(choice)
                                labels.add("────────")
                                enabled.add(false)
                            }
                            childItems != null -> {
                                choices.add(choice)
                                labels.add("  ".repeat(depth) + choice.label)
                                enabled.add(false)
                                appendChoices(childItems, depth + 1)
                            }
                            else -> {
                                choices.add(choice)
                                labels.add("  ".repeat(depth) + choice.label)
                                enabled.add(!choice.disabled)
                            }
                        }
                    }
                }

                appendChoices(prompt.choices, 0)
                if (choices.isEmpty()) {
                    result.complete(prompt.dismiss())
                    return result
                }

                val adapter = object : ArrayAdapter<String>(
                    this@MainActivity,
                    android.R.layout.simple_list_item_single_choice,
                    labels
                ) {
                    override fun areAllItemsEnabled(): Boolean = false
                    override fun isEnabled(position: Int): Boolean =
                        enabled.getOrNull(position) == true
                }

                val initialSelected = choices.indexOfFirst {
                    it.selected && it.items == null && !it.separator
                }
                var selectedIndex = initialSelected
                val title = prompt.title?.takeIf { it.isNotBlank() }
                    ?: prompt.message?.takeIf { it.isNotBlank() }
                    ?: "请选择"

                val builder = AlertDialog.Builder(this@MainActivity)
                    .setTitle(title)

                when (prompt.type) {
                    GeckoSession.PromptDelegate.ChoicePrompt.Type.MENU -> {
                        builder.setAdapter(adapter) { dialog, which ->
                            if (enabled.getOrNull(which) == true) {
                                result.complete(prompt.confirm(choices[which]))
                                dialog.dismiss()
                            }
                        }
                        builder.setNegativeButton("取消") { _, _ ->
                            if (!prompt.isComplete) result.complete(prompt.dismiss())
                        }
                    }
                    GeckoSession.PromptDelegate.ChoicePrompt.Type.SINGLE -> {
                        builder.setSingleChoiceItems(adapter, initialSelected) { _, which ->
                            if (enabled.getOrNull(which) == true) selectedIndex = which
                        }
                        builder.setPositiveButton("确定") { _, _ ->
                            if (selectedIndex in choices.indices &&
                                enabled.getOrNull(selectedIndex) == true
                            ) {
                                result.complete(prompt.confirm(choices[selectedIndex]))
                            } else {
                                result.complete(prompt.dismiss())
                            }
                        }
                        builder.setNegativeButton("取消") { _, _ ->
                            if (!prompt.isComplete) result.complete(prompt.dismiss())
                        }
                    }
                    GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE -> {
                        val checked = BooleanArray(choices.size) { index ->
                            choices[index].selected && enabled[index]
                        }
                        builder.setMultiChoiceItems(labels.toTypedArray(), checked) { dialog, which, isChecked ->
                            if (enabled.getOrNull(which) == true) {
                                checked[which] = isChecked
                            } else {
                                (dialog as AlertDialog).listView.setItemChecked(which, checked[which])
                            }
                        }
                        builder.setPositiveButton("确定") { _, _ ->
                            val selected = choices.indices
                                .filter { enabled[it] && checked[it] }
                                .map { choices[it] }
                                .toTypedArray()
                            result.complete(prompt.confirm(selected))
                        }
                        builder.setNegativeButton("取消") { _, _ ->
                            if (!prompt.isComplete) result.complete(prompt.dismiss())
                        }
                    }
                    else -> {
                        result.complete(prompt.dismiss())
                        return result
                    }
                }

                val dialog = builder.create()
                dialog.setOnCancelListener {
                    if (!prompt.isComplete) result.complete(prompt.dismiss())
                }
                dialog.show()
                return result
            }
        })

        session.setNavigationDelegate(object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tab.canGoBack = canGoBack
                if (activeTab?.id == tab.id) { this@MainActivity.canGoBack = canGoBack; backButton.isEnabled = canGoBack }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tab.canGoForward = canGoForward
                if (activeTab?.id == tab.id) { this@MainActivity.canGoForward = canGoForward; forwardButton.isEnabled = canGoForward }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                if (!uri.startsWith("https://", true) && !uri.startsWith("http://", true)) return null
                val created = createTab(switchTo = true)
                return GeckoResult<GeckoSession>().also { it.complete(created.session) }
            }
        })

        session.setProgressDelegate(object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                if (url == "about:blank") {
                    tab.url = null
                    tab.title = "新标签页"
                    if (activeTab?.id == tab.id) {
                        showHomePanel()
                        refreshTabBar()
                    }
                } else {
                    tab.url = url
                    if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                        historyExecutor.execute { historyDatabase.addVisit(url, url) }
                    }
                    if (activeTab?.id == tab.id) {
                        currentUrl = url
                        suppressSuggestions = true
                        addressBar.setText(url)
                        addressBar.setSelection(addressBar.text.length)
                        suppressSuggestions = false
                        homePanel.visibility = View.GONE
                        browserView.visibility = View.VISIBLE
                    }
                }
                if (activeTab?.id == tab.id) progressBar.visibility = View.VISIBLE
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (activeTab?.id == tab.id) { progressBar.visibility = View.GONE; progressBar.progress = 0 }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                if (activeTab?.id == tab.id) progressBar.progress = progress
            }
        })

        session.open((application as SentryApplication).geckoRuntime)
    }

    private fun createTab(switchTo:Boolean):BrowserTab {
        val tab=BrowserTab(nextTabId++,GeckoSession())
        tabs.add(tab)
        configureTabSession(tab)
        if(switchTo) switchToTab(tab)
        return tab
    }

    private fun switchToTab(tab:BrowserTab) {
        if(activeTab?.id==tab.id) return
        if(activeTab!=null) browserView.releaseSession()
        activeTab=tab
        browserView.setSession(tab.session)
        canGoBack=tab.canGoBack; canGoForward=tab.canGoForward
        backButton.isEnabled=canGoBack; forwardButton.isEnabled=canGoForward
        currentUrl=tab.url
        if(tab.url.isNullOrBlank()) showHomePanel() else {
            suppressSuggestions=true; addressBar.setText(tab.url); addressBar.setSelection(addressBar.text.length); suppressSuggestions=false
            homePanel.visibility=View.GONE; browserView.visibility=View.VISIBLE
        }
        refreshTabBar()
    }

    private fun closeTab(tab:BrowserTab) {
        if(tabs.size==1) {
            tab.session.loadUri("about:blank"); tab.url=null; tab.title="新标签页"; showHomePanel(); refreshTabBar(); return
        }
        val index=tabs.indexOf(tab); val wasActive=activeTab?.id==tab.id
        if(wasActive) browserView.releaseSession()
        tabs.remove(tab); tab.session.close()
        if(wasActive) { val next=tabs.getOrNull(index.coerceAtMost(tabs.lastIndex)) ?: tabs.last(); activeTab=null; switchToTab(next) }
        else refreshTabBar()
    }

    private fun refreshTabBar() {
        if(!::tabBar.isInitialized) return
        tabBar.removeAllViews()
        tabs.forEach { tab ->
            val chip=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
                background=GradientDrawable().apply { setColor(if(activeTab?.id==tab.id) Color.rgb(220,232,247) else Color.WHITE); cornerRadius=dp(10).toFloat(); setStroke(dp(1),Color.rgb(220,227,237)) }
            }
            val label=Button(this).apply { text=tab.title.take(14); isAllCaps=false; minWidth=0; minHeight=0; textSize=12f; setTextColor(Color.rgb(49,65,87)); setBackgroundColor(Color.TRANSPARENT); setPadding(dp(10),0,dp(4),0); setOnClickListener { switchToTab(tab) } }
            val close=Button(this).apply { text="×"; isAllCaps=false; minWidth=dp(32); minHeight=dp(36); textSize=18f; setTextColor(Color.rgb(100,116,139)); setBackgroundColor(Color.TRANSPARENT); setOnClickListener { closeTab(tab) } }
            chip.addView(label); chip.addView(close)
            tabBar.addView(chip,LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,dp(38)).apply { marginEnd=dp(6) })
        }
        tabBar.addView(createToolbarButton("+","新建标签页").apply { setOnClickListener { createTab(true) } },LinearLayout.LayoutParams(dp(42),dp(38)))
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
        val tab=activeTab ?: createTab(true)
        tab.url=uri
        tab.session.loadUri(uri)
    }

    private fun goHome() {
        showHomePanel()
        activeTab?.session?.loadUri("about:blank")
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
            activeTab?.session?.goBack()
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
        if (activeTab != null) browserView.releaseSession()
        tabs.forEach { it.session.close() }
        tabs.clear()
        super.onDestroy()
    }
}
