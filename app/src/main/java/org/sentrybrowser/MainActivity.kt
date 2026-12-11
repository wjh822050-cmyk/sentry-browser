package org.sentrybrowser

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class MainActivity : Activity() {
    private lateinit var addressBar: EditText
    private lateinit var session: GeckoSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 0)
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        addressBar = EditText(this).apply {
            hint = "输入网址或搜索内容"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            setText("https://www.mozilla.org/")
        }

        val goButton = Button(this).apply {
            text = "前往"
            setOnClickListener { loadAddress() }
        }

        addressBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                loadAddress()
                true
            } else {
                false
            }
        }

        toolbar.addView(
            addressBar,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        toolbar.addView(
            goButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val browserView = GeckoView(this)
        root.addView(toolbar)
        root.addView(
            browserView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        setContentView(root)

        session = GeckoSession()
        // Required GeckoView workaround (Mozilla Bug 1758212): install a content
        // delegate before opening the session so the first page is rendered.
        session.setContentDelegate(object : GeckoSession.ContentDelegate {})
        session.open((application as SentryApplication).geckoRuntime)
        browserView.setSession(session)
        session.loadUri("https://www.mozilla.org/")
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

        session.loadUri(target)
    }
}
