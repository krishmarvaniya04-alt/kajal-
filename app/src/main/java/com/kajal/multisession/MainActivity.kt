package com.kajal.multisession

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject

private const val C_BG = 0xFF101018.toInt()
private const val C_SURFACE = 0xFF1A1A25.toInt()
private const val C_SURFACE_2 = 0xFF242332.toInt()
private const val C_ACCENT = 0xFFFF78AE.toInt()
private const val C_TEXT = 0xFFF7F4FA.toInt()
private const val C_MUTED = 0xFFAAA5B6.toInt()

class BrowserTab(val id: String, var name: String, var url: String, var desktop: Boolean = false) {
    var web: WebView? = null
}

class MainActivity : Activity() {
    private val tabs = mutableListOf<BrowserTab>()
    private var activeId = ""
    private var counter = 0
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var tabBar: LinearLayout
    private lateinit var urlBox: EditText
    private lateinit var securityIcon: TextView
    private lateinit var holder: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var backButton: TextView
    private lateinit var forwardButton: TextView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var profileSetupFailed = false
    private val profilesSupported by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
    private val canIsolateProfiles: Boolean get() = profilesSupported && !profileSetupFailed
    private val homeUrl: String
        get() = prefs.getString("homepage", "https://chatgpt.com") ?: "https://chatgpt.com"

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = C_BG
        window.navigationBarColor = C_BG
        window.decorView.systemUiVisibility = 0
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        prefs = getSharedPreferences("kajal_browser", Context.MODE_PRIVATE)
        buildUi()
        loadTabs()
        select(activeId)
        if (!canIsolateProfiles) showProfileSupportNotice()
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
        }

    private fun iconButton(glyph: String, description: String, onClick: () -> Unit) =
        TextView(this).apply {
            text = glyph
            contentDescription = description
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(C_TEXT)
            background = rounded(C_SURFACE_2, 15)
            setOnClickListener { onClick() }
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C_BG)
            setPadding(dp(14), dp(5), dp(14), dp(5))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(10))
        }
        val mark = TextView(this).apply {
            text = "K"
            textSize = 19f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rounded(C_ACCENT, 15)
        }
        header.addView(mark, LinearLayout.LayoutParams(dp(42), dp(42)))
        val titleColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        titleColumn.addView(label("KAJAL 💕", 18f, C_TEXT, true))
        titleColumn.addView(label("PRIVATE BROWSER", 9f, C_MUTED, true))
        header.addView(titleColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(iconButton("⋮", "Browser menu") { showBrowserMenu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(header)

        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, dp(1), 0, dp(8))
        }
        tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tabScroll.addView(tabBar)
        root.addView(tabScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))

        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(C_SURFACE, 18, 0xFF302D3D.toInt())
            setPadding(dp(12), dp(3), dp(5), dp(3))
        }
        securityIcon = label("●", 12f, C_MUTED, true)
        securityIcon.gravity = Gravity.CENTER
        addressRow.addView(securityIcon, LinearLayout.LayoutParams(dp(24), dp(44)))
        urlBox = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            setTextColor(C_TEXT)
            setHintTextColor(C_MUTED)
            hint = "Search or enter website"
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(4), dp(8), dp(4), dp(8))
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSelectAllOnFocus(true)
            setOnEditorActionListener { view, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    openAddress(view.text.toString())
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(view.windowToken, 0)
                    view.clearFocus()
                    true
                } else false
            }
        }
        addressRow.addView(urlBox, LinearLayout.LayoutParams(0, dp(44), 1f))
        addressRow.addView(iconButton("⟳", "Reload page") { activeWeb()?.reload() }, LinearLayout.LayoutParams(dp(40), dp(40)))
        root.addView(addressRow)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(C_ACCENT)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(C_BG)
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))
        holder = FrameLayout(this).apply { setBackgroundColor(C_BG) }
        root.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
        backButton = iconButton("‹", "Go back") { activeWeb()?.let { if (it.canGoBack()) it.goBack() } }
        forwardButton = iconButton("›", "Go forward") { activeWeb()?.let { if (it.canGoForward()) it.goForward() } }
        val controls = listOf(
            backButton,
            forwardButton,
            iconButton("⌂", "Open home page") { activeWeb()?.loadUrl(homeUrl) },
            iconButton("☆", "Bookmark this page") { addBookmark() },
            iconButton("▣", "Open tabs") { showTabsOverview() }
        )
        controls.forEachIndexed { index, button ->
            val params = LinearLayout.LayoutParams(0, dp(44), 1f)
            if (index in 1..3) params.setMargins(dp(7), 0, dp(7), 0)
            navigation.addView(button, params)
        }
        root.addView(navigation)
        setContentView(root)
    }

    private fun toUrl(input: String): String {
        val value = input.trim()
        if (value.isEmpty()) return homeUrl
        if (value.matches(Regex("(?i)^https?://.*"))) return value
        if (!value.contains(' ') && Regex("^[\\w.-]+\\.[a-zA-Z]{2,}(:\\d+)?(/.*)?$").matches(value)) return "https://$value"
        return "https://www.google.com/search?q=" + Uri.encode(value)
    }

    private fun openAddress(value: String) {
        val destination = toUrl(value)
        activeWeb()?.loadUrl(destination) ?: run {
            activeTab()?.url = destination
            activeTab()?.let { ensureWeb(it).loadUrl(destination) }
        }
    }

    private fun updateSecurityIndicator(url: String) {
        if (!::securityIcon.isInitialized) return
        val scheme = Uri.parse(url).scheme?.lowercase()
        securityIcon.text = if (scheme == "http") "!" else "●"
        securityIcon.setTextColor(when (scheme) {
            "https" -> 0xFF67D6A1.toInt()
            "http" -> 0xFFFFC46A.toInt()
            else -> C_MUTED
        })
        securityIcon.contentDescription = when (scheme) {
            "https" -> "Secure HTTPS connection"
            "http" -> "Not secure HTTP connection"
            else -> "Address"
        }
    }

    private fun activeTab() = tabs.firstOrNull { it.id == activeId }
    private fun activeWeb(): WebView? = activeTab()?.web

    private fun loadTabs() {
        counter = prefs.getInt("counter", 0)
        try {
            prefs.getString("tabs", null)?.let { raw ->
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    tabs.add(BrowserTab(item.getString("id"), item.optString("name", "Tab ${i + 1}"),
                        item.optString("url", homeUrl), item.optBoolean("desktop", false)))
                }
            }
        } catch (_: Exception) { tabs.clear() }
        activeId = prefs.getString("active", "") ?: ""
        if (tabs.isEmpty()) createTab() else if (tabs.none { it.id == activeId }) activeId = tabs.first().id
    }

    private fun saveTabs() {
        val array = JSONArray()
        tabs.forEach { tab ->
            array.put(JSONObject().put("id", tab.id).put("name", tab.name).put("url", tab.url).put("desktop", tab.desktop))
        }
        prefs.edit().putString("tabs", array.toString()).putString("active", activeId).putInt("counter", counter).apply()
    }

    private fun createTab(url: String = homeUrl) {
        counter++
        tabs.add(BrowserTab("tab_$counter", "Tab $counter", url))
        activeId = "tab_$counter"
        saveTabs()
        renderTabs()
    }

    private fun ensureWeb(tab: BrowserTab): WebView {
        tab.web?.let { return it }
        val web = WebView(this)
        if (profilesSupported) {
            try {
                WebViewCompat.setProfile(web, "profile_${tab.id}")
            } catch (_: Exception) {
                profileSetupFailed = true
                Toast.makeText(this, "Separate tab sessions are unavailable on this WebView", Toast.LENGTH_LONG).show()
            }
        }
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.databaseEnabled = true
        web.settings.loadsImagesAutomatically = true
        web.settings.javaScriptCanOpenWindowsAutomatically = false
        web.settings.setSupportMultipleWindows(false)
        applyDesktopMode(tab, web)
        web.setDownloadListener(DownloadListener { url, userAgent, disposition, mimeType, _ ->
            downloadFile(url, userAgent, disposition, mimeType)
        })
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                tab.url = url
                if (tab.id == activeId) {
                    urlBox.setText(url)
                    updateSecurityIndicator(url)
                    progress.visibility = View.VISIBLE
                    progress.progress = 5
                }
                saveTabs()
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                tab.url = url
                if (tab.id == activeId) {
                    if (!urlBox.hasFocus()) urlBox.setText(url)
                    updateSecurityIndicator(url)
                }
                saveTabs()
            }
            override fun onPageFinished(view: WebView, url: String) {
                tab.url = url
                if (tab.id == activeId) {
                    if (!urlBox.hasFocus()) urlBox.setText(url)
                    progress.progress = 100
                    progress.postDelayed({ if (tab.id == activeId) progress.visibility = View.GONE }, 220)
                    updateNavigationButtons()
                }
                saveTabs()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) {
                if (tab.id == activeId) {
                    progress.progress = value
                    progress.visibility = if (value in 1..99) View.VISIBLE else View.GONE
                }
            }
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = callback
                return try {
                    startActivityForResult(params.createIntent(), FILE_CHOOSER_REQUEST)
                    true
                } catch (_: Exception) {
                    fileChooserCallback = null
                    false
                }
            }
        }
        tab.web = web
        web.loadUrl(tab.url)
        return web
    }

    private fun applyDesktopMode(tab: BrowserTab, web: WebView) {
        web.settings.useWideViewPort = true
        web.settings.loadWithOverviewMode = tab.desktop
        if (tab.desktop) web.settings.userAgentString = web.settings.userAgentString.replace("; wv", "").replace("Mobile", "")
    }

    private fun downloadFile(url: String, userAgent: String, disposition: String?, mimeType: String?) {
        try {
            val filename = android.webkit.URLUtil.guessFileName(url, disposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(filename).setDescription("Downloading with KAJAL Browser")
                .setMimeType(mimeType ?: "application/octet-stream").addRequestHeader("User-Agent", userAgent)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to start this download", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            fileChooserCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileChooserCallback = null
        }
    }

    private fun select(id: String) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        activeId = id
        holder.removeAllViews()
        val web = ensureWeb(tab)
        (web.parent as? ViewGroup)?.removeView(web)
        holder.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        urlBox.setText(tab.url)
        updateSecurityIndicator(tab.url)
        renderTabs()
        saveTabs()
        updateNavigationButtons()
    }

    private fun renderTabs() {
        if (!::tabBar.isInitialized) return
        tabBar.removeAllViews()
        tabs.forEach { tab ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(if (tab.id == activeId) 0xFF39283B.toInt() else C_SURFACE, 15,
                    if (tab.id == activeId) C_ACCENT else 0xFF302D3D.toInt())
                setPadding(dp(13), 0, dp(7), 0)
                setOnClickListener { select(tab.id) }
                setOnLongClickListener { showTabMenu(tab); true }
            }
            val name = label(tab.name, 12f, if (tab.id == activeId) C_TEXT else C_MUTED, tab.id == activeId)
            name.maxWidth = dp(105)
            name.maxLines = 1
            chip.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)))
            val close = TextView(this).apply {
                text = "×"
                textSize = 17f
                setTextColor(C_MUTED)
                gravity = Gravity.CENTER
                contentDescription = "Close ${tab.name}"
                setPadding(dp(8), 0, dp(3), 0)
                setOnClickListener { closeTab(tab, false) }
            }
            chip.addView(close, LinearLayout.LayoutParams(dp(27), dp(36)))
            val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
            params.setMargins(0, 0, dp(7), 0)
            tabBar.addView(chip, params)
        }
        val add = TextView(this).apply {
            text = "+"
            textSize = 22f
            setTextColor(C_ACCENT)
            gravity = Gravity.CENTER
            background = rounded(C_SURFACE_2, 15)
            contentDescription = "New tab"
            setOnClickListener { createTab(); select(activeId) }
        }
        tabBar.addView(add, LinearLayout.LayoutParams(dp(42), dp(40)))
    }

    private fun updateNavigationButtons() {
        val web = activeWeb()
        backButton.alpha = if (web?.canGoBack() == true) 1f else 0.45f
        forwardButton.alpha = if (web?.canGoForward() == true) 1f else 0.45f
    }

    private fun showBrowserMenu() {
        val options = arrayOf("New tab", "Bookmarks", "Find in page", "Share page",
            if (activeTab()?.desktop == true) "Use mobile site" else "Request desktop site",
            "Rename current tab", "Set homepage", "Privacy & session info", "Close current tab")
        AlertDialog.Builder(this).setTitle("KAJAL Browser").setItems(options) { _, index ->
            when (index) {
                0 -> { createTab(); select(activeId) }
                1 -> showBookmarks()
                2 -> findInPage()
                3 -> sharePage()
                4 -> toggleDesktopMode()
                5 -> activeTab()?.let { renameTab(it) }
                6 -> setHomepage()
                7 -> showSessionInfo()
                8 -> activeTab()?.let { closeTab(it, false) }
            }
        }.show()
    }

    private fun showTabMenu(tab: BrowserTab) {
        val actions = arrayOf("Switch to tab", "Rename tab", "Close tab", "Close tab and clear its session")
        AlertDialog.Builder(this).setTitle(tab.name).setItems(actions) { _, index ->
            when (index) {
                0 -> select(tab.id)
                1 -> renameTab(tab)
                2 -> closeTab(tab, false)
                3 -> closeTab(tab, true)
            }
        }.show()
    }

    private fun showTabsOverview() {
        if (tabs.isEmpty()) return
        val labels = tabs.map { if (it.id == activeId) "●  ${it.name}" else it.name }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Open tabs · ${tabs.size}").setItems(labels) { _, index -> select(tabs[index].id) }
            .setPositiveButton("New tab") { _, _ -> createTab(); select(activeId) }
            .setNegativeButton("Done", null).show()
    }

    private fun renameTab(tab: BrowserTab) {
        val field = EditText(this).apply { setText(tab.name); setSingleLine(true); setSelectAllOnFocus(true) }
        AlertDialog.Builder(this).setTitle("Rename tab").setView(field)
            .setPositiveButton("Save") { _, _ ->
                val value = field.text.toString().trim()
                if (value.isNotEmpty()) { tab.name = value; saveTabs(); renderTabs() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun closeTab(tab: BrowserTab, clearSession: Boolean) {
        tab.web?.let { web ->
            (web.parent as? ViewGroup)?.removeView(web)
            web.stopLoading()
            web.destroy()
        }
        tab.web = null
        tabs.remove(tab)
        if (clearSession && canIsolateProfiles) {
            try {
                val name = "profile_${tab.id}"
                ProfileStore.getInstance().getProfile(name)?.let { profile ->
                    profile.cookieManager.removeAllCookies(null)
                    profile.webStorage.deleteAllData()
                }
                ProfileStore.getInstance().deleteProfile(name)
            } catch (_: Exception) { }
        }
        if (tabs.isEmpty()) createTab()
        if (activeId == tab.id || tabs.none { it.id == activeId }) activeId = tabs.first().id
        select(activeId)
    }

    private fun addBookmark() {
        val tab = activeTab() ?: return
        val bookmarks = readBookmarks()
        val exists = (0 until bookmarks.length()).any { bookmarks.optJSONObject(it)?.optString("url") == tab.url }
        if (exists) { Toast.makeText(this, "Already in bookmarks", Toast.LENGTH_SHORT).show(); return }
        bookmarks.put(JSONObject().put("title", tab.name).put("url", tab.url))
        prefs.edit().putString("bookmarks", bookmarks.toString()).apply()
        Toast.makeText(this, "Bookmark saved", Toast.LENGTH_SHORT).show()
    }

    private fun readBookmarks() = try { JSONArray(prefs.getString("bookmarks", "[]")) } catch (_: Exception) { JSONArray() }

    private fun showBookmarks() {
        val bookmarks = readBookmarks()
        if (bookmarks.length() == 0) {
            AlertDialog.Builder(this).setTitle("Bookmarks").setMessage("Your saved pages will appear here.")
                .setPositiveButton("Done", null).show()
            return
        }
        val entries = (0 until bookmarks.length()).map { index ->
            val item = bookmarks.getJSONObject(index)
            "${item.optString("title", "Saved page")}\n${item.optString("url")}"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Bookmarks").setItems(entries) { _, index ->
            bookmarks.optJSONObject(index)?.optString("url")?.let { activeWeb()?.loadUrl(it) }
        }.setNegativeButton("Done", null).setNeutralButton("Manage") { _, _ -> manageBookmarks() }.show()
    }

    private fun manageBookmarks() {
        val bookmarks = readBookmarks()
        if (bookmarks.length() == 0) { Toast.makeText(this, "No bookmarks to remove", Toast.LENGTH_SHORT).show(); return }
        val entries = (0 until bookmarks.length()).map { "Remove · ${bookmarks.optJSONObject(it)?.optString("title", "Saved page")}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Manage bookmarks").setItems(entries) { _, index ->
            val updated = JSONArray()
            for (i in 0 until bookmarks.length()) if (i != index) updated.put(bookmarks.getJSONObject(i))
            prefs.edit().putString("bookmarks", updated.toString()).apply()
            Toast.makeText(this, "Bookmark removed", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Done", null).show()
    }

    private fun findInPage() {
        val field = EditText(this).apply { hint = "Find text on this page"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Find in page").setView(field)
            .setPositiveButton("Find") { _, _ -> activeWeb()?.findAllAsync(field.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun sharePage() {
        val tab = activeTab() ?: return
        val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, tab.url) }
        startActivity(Intent.createChooser(intent, "Share page"))
    }

    private fun toggleDesktopMode() {
        val tab = activeTab() ?: return
        tab.desktop = !tab.desktop
        tab.web?.let { applyDesktopMode(tab, it); it.reload() }
        saveTabs()
        Toast.makeText(this, if (tab.desktop) "Desktop site requested" else "Mobile site requested", Toast.LENGTH_SHORT).show()
    }

    private fun setHomepage() {
        val field = EditText(this).apply { hint = "https://example.com"; setSingleLine(true); setText(homeUrl); setSelectAllOnFocus(true) }
        AlertDialog.Builder(this).setTitle("Set homepage").setMessage("This page opens in every new tab.").setView(field)
            .setPositiveButton("Save") { _, _ ->
                val value = field.text.toString().trim()
                if (value.isNotEmpty()) { prefs.edit().putString("homepage", toUrl(value)).apply(); Toast.makeText(this, "Homepage updated", Toast.LENGTH_SHORT).show() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showSessionInfo() {
        val message = if (canIsolateProfiles) {
            "Separate WebView profiles are available on this device. Each tab uses its own profile for cookies and website storage. Closing a tab normally keeps its profile; choose ‘Close tab and clear its session’ to remove it."
        } else {
            "This device's Android System WebView does not support multiple profiles. Tabs will work, but separate website logins are not guaranteed and may share cookies. Update Android System WebView and Chrome from Google Play."
        }
        AlertDialog.Builder(this).setTitle("Privacy & sessions").setMessage(message)
            .setPositiveButton(if (canIsolateProfiles) "Clear current tab session" else "Done") { _, _ ->
                if (canIsolateProfiles) activeTab()?.let { closeTab(it, true) }
            }
            .setNegativeButton(if (canIsolateProfiles) "Done" else "Close", null).show()
    }

    private fun showProfileSupportNotice() {
        AlertDialog.Builder(this).setTitle("Check WebView support")
            .setMessage("This phone's Android System WebView may not support separate profiles yet. Tabs can still be used, but separate account sessions are not guaranteed. Update Android System WebView and Chrome in Google Play, then check Privacy & session info again.")
            .setPositiveButton("Got it", null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val web = activeWeb()
        if (web?.canGoBack() == true) web.goBack() else super.onBackPressed()
    }

    companion object { private const val FILE_CHOOSER_REQUEST = 4107 }
}
