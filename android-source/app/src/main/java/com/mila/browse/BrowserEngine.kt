package com.mila.browse

import android.app.Activity
import android.app.DownloadManager
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal const val DEFAULT_PROFILE_ID = "default"
internal const val STORAGE_PERMISSION_REQUEST = 4107

private val HOME_GRADIENTS = listOf(
    0xFF082F49.toInt() to 0xFF67E8F9.toInt(), 0xFF312E81.toInt() to 0xFFC4B5FD.toInt(),
    0xFF4A044E.toInt() to 0xFFF9A8D4.toInt(), 0xFF7C2D12.toInt() to 0xFFFED7AA.toInt(),
    0xFF365314.toInt() to 0xFFD9F99D.toInt(), 0xFF172554.toInt() to 0xFF93C5FD.toInt(),
    0xFF134E4A.toInt() to 0xFF99F6E4.toInt(), 0xFF581C87.toInt() to 0xFFE9D5FF.toInt(),
    0xFF7F1D1D.toInt() to 0xFFFECACA.toInt(), 0xFF713F12.toInt() to 0xFFFEF08A.toInt(),
    0xFF164E63.toInt() to 0xFFA5F3FC.toInt(), 0xFF3F3F46.toInt() to 0xFFE4E4E7.toInt(),
    0xFF365314.toInt() to 0xFFBBF7D0.toInt(), 0xFF701A75.toInt() to 0xFFF5D0FE.toInt(),
    0xFF1E3A8A.toInt() to 0xFFC7D2FE.toInt(), 0xFF7C2D12.toInt() to 0xFFFDE68A.toInt(),
    0xFF0F172A.toInt() to 0xFFCBD5E1.toInt(), 0xFF831843.toInt() to 0xFFFFE4E6.toInt(),
    0xFF14532D.toInt() to 0xFFDCFCE7.toInt(), 0xFF4C1D95.toInt() to 0xFFDDD6FE.toInt(),
)

internal data class BrowserProfile(
    val id: String,
    val label: String,
    val color: Int,
)

internal enum class BrowserSection {
    BROWSER, TABS, PROFILES, CREATE_PROFILE, TOOLS, DOWNLOADS,
    SETTINGS, CUSTOMIZATIONS, SITE_INFO, FIND, SCRIPTS, SCRIPT_EDITOR,
}

internal data class UserScript(
    val id: String,
    val name: String,
    val code: String,
    val hosts: List<String>,
    val enabled: Boolean,
)

internal data class DownloadItem(
    val id: Long,
    val title: String,
    val status: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val reason: Int,
)

private data class PendingBrowserDownload(
    val url: String,
    val userAgent: String?,
    val contentDisposition: String?,
    val mimeType: String?,
    val cookie: String?,
)

internal class BrowserTab(
    val id: String,
    val profileId: String,
    val storageProfileId: String,
    val isPrivate: Boolean,
    val isPopup: Boolean,
    val downloads: SharedDownloadCoordinator,
    val webView: WebView,
) {
    var url by mutableStateOf("about:blank")
    var title by mutableStateOf("New tab")
    var progress by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var preview by mutableStateOf<Bitmap?>(null)
}

internal class BrowserPreferences(context: Context) {
    private val store = context.getSharedPreferences("mila_browse", Context.MODE_PRIVATE)

    fun profiles(): List<BrowserProfile> {
        val jsonText = store.getString("profiles", null) ?: return listOf(defaultProfile())
        return runCatching {
            val json = JSONArray(jsonText)
            val loaded = buildList {
                for (i in 0 until json.length()) {
                    val item = json.optJSONObject(i) ?: continue
                    val id = item.optString("id").trim()
                    val label = item.optString("label").trim()
                    if (id.isNotEmpty() && label.isNotEmpty() && id != DEFAULT_PROFILE_ID) {
                        add(BrowserProfile(id, label, item.optInt("color", 0xFF6750A4.toInt())))
                    }
                }
            }
            listOf(defaultProfile()) + loaded.distinctBy { it.id }
        }.getOrDefault(listOf(defaultProfile()))
    }

    fun saveProfiles(profiles: List<BrowserProfile>) {
        val json = JSONArray()
        profiles.filterNot { it.id == DEFAULT_PROFILE_ID }.forEach {
            json.put(JSONObject().put("id", it.id).put("label", it.label).put("color", it.color))
        }
        store.edit().putString("profiles", json.toString()).apply()
    }

    fun activeProfile(profiles: List<BrowserProfile>): String {
        val saved = store.getString("active_profile", DEFAULT_PROFILE_ID)
        return profiles.firstOrNull { it.id == saved }?.id ?: DEFAULT_PROFILE_ID
    }

    fun setActiveProfile(id: String) {
        store.edit().putString("active_profile", id).apply()
    }

    fun pendingPrivateProfileCleanup(): Set<String> =
        store.getStringSet("private_profiles_pending_cleanup", emptySet())?.toSet().orEmpty()

    fun markPrivateProfilePendingCleanup(id: String) {
        val updated = pendingPrivateProfileCleanup() + id
        store.edit().putStringSet("private_profiles_pending_cleanup", updated).apply()
    }

    fun finishPrivateProfileCleanup(id: String) {
        val updated = pendingPrivateProfileCleanup() - id
        store.edit().putStringSet("private_profiles_pending_cleanup", updated).apply()
    }

    fun lastUrl(profileId: String): String? = store.getString("last_url_$profileId", null)

    fun saveLastUrl(profileId: String, url: String) {
        store.edit().putString("last_url_$profileId", url).apply()
    }

    fun wallpaperIndex(): Int = store.getInt("wallpaper_index", 0).coerceIn(0, 19)
    fun saveWallpaperIndex(value: Int) { store.edit().putInt("wallpaper_index", value.coerceIn(0, 19)).apply() }
    fun paletteIndex(): Int = store.getInt("ui_palette_index", 0).coerceIn(0, 19)
    fun savePaletteIndex(value: Int) { store.edit().putInt("ui_palette_index", value.coerceIn(0, 19)).apply() }
    fun searchEngine(): String = store.getString("search_engine", "Google") ?: "Google"
    fun saveSearchEngine(value: String) { store.edit().putString("search_engine", value).apply() }

    private fun defaultProfile() = BrowserProfile(DEFAULT_PROFILE_ID, "Personal", 0xFF6750A4.toInt())
}

/** One repository for scripts from every profile; execution remains domain-scoped. */
internal class UserScriptRepository(context: Context) {
    private val store = context.getSharedPreferences("mila_user_scripts", Context.MODE_PRIVATE)

    fun all(): List<UserScript> = runCatching {
        val json = JSONArray(store.getString("scripts", "[]"))
        buildList {
            for (i in 0 until json.length()) {
                val item = json.optJSONObject(i) ?: continue
                val hostsJson = item.optJSONArray("hosts") ?: JSONArray()
                val hosts = buildList {
                    for (j in 0 until hostsJson.length()) {
                        hostsJson.optString(j).trim().lowercase().takeIf(String::isNotEmpty)?.let(::add)
                    }
                }
                val code = item.optString("code")
                if (code.isNotBlank()) {
                    add(UserScript(
                        id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                        name = item.optString("name").ifBlank { "User script" },
                        code = code,
                        hosts = hosts.distinct(),
                        enabled = item.optBoolean("enabled", false),
                    ))
                }
            }
        }
    }.getOrDefault(emptyList())

    fun save(script: UserScript) {
        val all = all().filterNot { it.id == script.id } + script
        persist(all)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        persist(all().map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun delete(id: String) {
        persist(all().filterNot { it.id == id })
    }

    fun matching(url: String): List<UserScript> {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return emptyList()
        val host = uri.host?.lowercase().orEmpty()
        if (uri.scheme !in setOf("http", "https") || host.isBlank() ||
            host == "mila.local" || host.endsWith(".local") || isAuthenticationUrl(uri)
        ) {
            return emptyList()
        }
        return all().filter { script ->
            script.enabled && script.hosts.any { allowed ->
                val rule = allowed.removePrefix("*.")
                host == rule || (allowed.startsWith("*.") && host.endsWith(".$rule"))
            }
        }
    }

    private fun persist(scripts: List<UserScript>) {
        val json = JSONArray()
        scripts.forEach { script ->
            val hosts = JSONArray()
            script.hosts.map { it.trim().lowercase() }.filter(String::isNotEmpty).distinct().forEach(hosts::put)
            json.put(JSONObject()
                .put("id", script.id)
                .put("name", script.name)
                .put("code", script.code)
                .put("hosts", hosts)
                .put("enabled", script.enabled))
        }
        store.edit().putString("scripts", json.toString()).apply()
    }

    private fun isAuthenticationUrl(uri: Uri): Boolean {
        val host = uri.host.orEmpty().lowercase()
        val path = uri.path.orEmpty().lowercase()
        return host == "accounts.google.com" ||
            host == "oauth2.googleapis.com" ||
            host == "login.microsoftonline.com" ||
            host == "auth.openai.com" ||
            (host == "github.com" && path.startsWith("/login/oauth")) ||
            listOf("/oauth", "/signin", "/sign-in", "/authorize", "/login", "/log-in", "/auth/")
                .any { marker -> path.contains(marker) }
    }
}

/** This is the sole download queue for the entire app, shared by all profiles and tabs. */
internal class SharedDownloadCoordinator(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(DownloadManager::class.java)

    fun enqueue(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        cookie: String?,
    ): Long? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("http", "https")) return null
        return runCatching {
            val filename = URLUtil.guessFileName(url, contentDisposition, mimeType)
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .take(120)
                .ifBlank { "download" }
            val request = DownloadManager.Request(uri)
                .setTitle(filename)
                .setDescription("Downloaded by Mila Browse")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "Mila Browse/$filename",
                )
            mimeType?.takeIf(String::isNotBlank)?.let(request::setMimeType)
            userAgent?.takeIf(String::isNotBlank)?.let { request.addRequestHeader("User-Agent", it) }
            cookie?.takeIf(String::isNotBlank)?.let { request.addRequestHeader("Cookie", it) }
            manager.enqueue(request)
        }.getOrNull()
    }

    fun list(): List<DownloadItem> {
        val mask = DownloadManager.STATUS_PENDING or DownloadManager.STATUS_RUNNING or
            DownloadManager.STATUS_PAUSED or DownloadManager.STATUS_SUCCESSFUL or
            DownloadManager.STATUS_FAILED
        val cursor = manager.query(DownloadManager.Query().setFilterByStatus(mask)) ?: return emptyList()
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(DownloadItem(
                        id = c.long(DownloadManager.COLUMN_ID),
                        title = c.string(DownloadManager.COLUMN_TITLE),
                        status = c.int(DownloadManager.COLUMN_STATUS),
                        downloadedBytes = c.long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                        totalBytes = c.long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                        reason = c.int(DownloadManager.COLUMN_REASON),
                    ))
                }
            }.reversed()
        }
    }

    fun open(context: Context, id: Long) {
        val uri = manager.getUriForDownloadedFile(id) ?: return
        val mime = manager.getMimeTypeForDownloadedFile(id) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.int(column: String): Int = getInt(getColumnIndexOrThrow(column))
    private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column)).orEmpty()
}

/** Keeps WebViews alive while tabs or app sections are switched. */
internal class BrowserWebViewHost(context: Context) : FrameLayout(context) {
    init {
        setBackgroundColor(android.graphics.Color.WHITE)
        clipChildren = true
        clipToPadding = true
    }

    fun show(webView: WebView?, visible: Boolean) {
        if (!visible || webView == null) {
            removeAllViews()
            visibility = View.INVISIBLE
            return
        }
        if (childCount == 1 && getChildAt(0) === webView) {
            visibility = View.VISIBLE
            webView.visibility = View.VISIBLE
            return
        }
        removeAllViews() // Detach, but do not destroy, the previous tab's WebView.
        (webView.parent as? ViewGroup)?.removeView(webView)
        addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        visibility = View.VISIBLE
        webView.visibility = View.VISIBLE
        webView.onResume()
    }

    fun detach() {
        removeAllViews()
    }
}

/** Owns all WebViews, profile isolation, tab lifetime, private-session cleanup and navigation. */
internal class BrowserController(private val context: Context) {
    private val preferences = BrowserPreferences(context)
    val scripts = UserScriptRepository(context)
    val downloads = SharedDownloadCoordinator(context)
    val multiProfileSupported: Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    val profiles = mutableStateListOf<BrowserProfile>().apply { addAll(if (multiProfileSupported) preferences.profiles() else preferences.profiles().take(1)) }
    val tabs = mutableStateListOf<BrowserTab>()
    var activeProfileId by mutableStateOf(
        if (multiProfileSupported) preferences.activeProfile(profiles) else DEFAULT_PROFILE_ID
    )
        private set
    var activeTabId by mutableStateOf("")
        private set
    var section by mutableStateOf(BrowserSection.BROWSER)
    var notice by mutableStateOf<String?>(null)
    var wallpaperIndex by mutableIntStateOf(preferences.wallpaperIndex())
        private set
    var paletteIndex by mutableIntStateOf(preferences.paletteIndex())
        private set
    var searchEngine by mutableStateOf(preferences.searchEngine())
        private set

    private var privateStorageProfileId: String? = null
    private val pendingDownloads = ArrayDeque<PendingBrowserDownload>()
    private var storagePermissionRequestInFlight = false

    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == activeTabId }

    val privateModeActive: Boolean
        get() = tabs.any { it.isPrivate && it.storageProfileId == privateStorageProfileId }

    init {
        cleanupStalePrivateProfiles()
        val initial = profiles.firstOrNull { it.id == activeProfileId }?.id ?: DEFAULT_PROFILE_ID
        activeProfileId = initial
        createTab(profileId = initial, url = preferences.lastUrl(initial), activate = true)
    }

    fun createTab(
        profileId: String = activeProfileId,
        url: String? = null,
        private: Boolean = false,
        popup: Boolean = false,
        activate: Boolean = true,
    ): BrowserTab? {
        if (private && !multiProfileSupported) {
            notice = "Private mode needs an Android System WebView with isolated-profile support. Update System WebView and try again."
            return null
        }
        if (profileId != DEFAULT_PROFILE_ID && !multiProfileSupported) {
            notice = "Isolated profiles are not supported by the installed System WebView."
            return null
        }
        val privateName = if (private) {
            privateStorageProfileId ?: "mila_private_${UUID.randomUUID().toString().replace("-", "")}"
                .also { privateStorageProfileId = it }
        } else null
        val storageProfile = privateName ?: profileId
        if (private && privateName != null) {
            preferences.markPrivateProfilePendingCleanup(privateName)
        }
        val webView = WebView(context)
        if (storageProfile != DEFAULT_PROFILE_ID) {
            ProfileStore.getInstance().getOrCreateProfile(storageProfile)
            WebViewCompat.setProfile(webView, storageProfile)
        }
        val tab = BrowserTab(
            id = UUID.randomUUID().toString(),
            profileId = profileId,
            storageProfileId = storageProfile,
            isPrivate = private,
            isPopup = popup,
            downloads = downloads,
            webView = webView,
        )
        if (activate) activeTab?.let(::capturePreview)
        tabs.add(tab)
        configureWebView(tab)
        if (activate) {
            activeTabId = tab.id
            webView.post { capturePreview(tab) }
        }
        if (!url.isNullOrBlank() && url != "about:blank") {
            webView.loadUrl(url)
        } else {
            webView.loadDataWithBaseURL(
                "https://mila.local/",
                homePageHtml(),
                "text/html",
                "UTF-8",
                null,
            )
        }
        return tab
    }

    private fun enqueueBrowserDownload(
        coordinator: SharedDownloadCoordinator,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        cookie: String?,
    ) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownloads.addLast(PendingBrowserDownload(url, userAgent, contentDisposition, mimeType, cookie))
            if (!storagePermissionRequestInFlight) {
                val activity = context as? Activity
                if (activity == null) {
                    notice = "Storage permission must be granted from the browser activity."
                } else {
                    storagePermissionRequestInFlight = true
                    activity.requestPermissions(
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        STORAGE_PERMISSION_REQUEST,
                    )
                    notice = "Allow storage access to save downloads on this Android version."
                }
            }
            return
        }
        val id = coordinator.enqueue(url, userAgent, contentDisposition, mimeType, cookie)
        notice = if (id != null) "Download added to Mila Browse downloads." else "This download could not be started."
    }

    fun onStoragePermissionResult(granted: Boolean) {
        storagePermissionRequestInFlight = false
        val queued = pendingDownloads.toList()
        pendingDownloads.clear()
        if (!granted) {
            notice = "Storage access was denied. No queued files were downloaded."
            return
        }
        val accepted = queued.count { item ->
            downloads.enqueue(item.url, item.userAgent, item.contentDisposition, item.mimeType, item.cookie) != null
        }
        notice = when {
            queued.isEmpty() -> null
            accepted == 0 -> "The queued downloads could not be started."
            else -> "$accepted download(s) added to the shared downloads queue."
        }
    }

    private fun configureWebView(tab: BrowserTab) {
        val view = tab.webView
        view.setBackgroundColor(android.graphics.Color.WHITE)
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            safeBrowsingEnabled = true
        }
        val profileCookies = cookieManager(view)
        profileCookies.setAcceptCookie(true)
        profileCookies.setAcceptThirdPartyCookies(view, true)

        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val cookies = runCatching { cookieManager(view).getCookie(url) }.getOrNull()
            enqueueBrowserDownload(tab.downloads, url, userAgent, contentDisposition, mimeType, cookies)
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val host = uri.host.orEmpty().lowercase()
                if (host == "accounts.google.com" || host == "oauth2.googleapis.com") {
                    openExternal(uri)
                    if (tab.isPopup) closeTab(tab.id)
                    return true
                }
                if (uri.scheme !in setOf("http", "https", "about", "data", "blob")) {
                    openExternal(uri)
                    return true
                }
                return false
            }

            override fun onPageStarted(v: WebView, url: String, favicon: Bitmap?) {
                tab.url = url
                tab.loading = true
                tab.progress = 0
                tab.error = null
            }

            override fun onPageFinished(v: WebView, url: String) {
                tab.url = url
                tab.title = v.title?.takeIf(String::isNotBlank) ?: Uri.parse(url).host ?: "New tab"
                tab.loading = false
                tab.progress = 100
                tab.error = null
                if (!tab.isPrivate && url.startsWith("http")) {
                    preferences.saveLastUrl(tab.profileId, url)
                }
                scripts.matching(url).forEach { script ->
                    val quotedCode = JSONObject.quote(script.code)
                    v.evaluateJavascript(
                        "(function(){try{(0,eval)($quotedCode)}catch(e){console.error('Mila user script failed',e)}})();",
                        null,
                    )
                }
                capturePreview(tab)
            }

            override fun onReceivedError(
                v: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    tab.loading = false
                    tab.error = error.description?.toString() ?: "The page could not be loaded."
                }
            }

            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                recoverRenderer(tab)
                return true
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, newProgress: Int) {
                tab.progress = newProgress.coerceIn(0, 100)
                tab.loading = newProgress < 100
            }

            override fun onReceivedTitle(v: WebView, title: String?) {
                title?.takeIf(String::isNotBlank)?.let { tab.title = it }
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message,
            ): Boolean {
                if (!isUserGesture) return false
                val popup = createTab(
                    profileId = tab.profileId,
                    private = tab.isPrivate,
                    popup = true,
                    activate = true,
                ) ?: return false
                val transport = resultMsg.obj as? WebView.WebViewTransport
                if (transport == null) {
                    closeTab(popup.id)
                    return false
                }
                transport.webView = popup.webView
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                tabs.firstOrNull { it.webView === window }?.let { closeTab(it.id) }
            }
        }
    }

    private fun cookieManager(view: WebView): CookieManager =
        if (multiProfileSupported) WebViewCompat.getProfile(view).getCookieManager()
        else CookieManager.getInstance()

    private fun openExternal(uri: Uri) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            notice = "No external browser or app can open this link."
        }
    }

    private fun capturePreview(tab: BrowserTab) {
        val view = tab.webView
        if (view.width <= 0 || view.height <= 0) {
            runCatching {
                val bitmap = Bitmap.createBitmap(480, 300, Bitmap.Config.RGB_565)
                val canvas = Canvas(bitmap)
                canvas.drawColor(android.graphics.Color.WHITE)
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.DKGRAY
                    textSize = 24f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                }
                canvas.drawText("Mila Browse", 24f, 58f, paint)
                paint.textSize = 18f
                paint.color = android.graphics.Color.GRAY
                canvas.drawText(Uri.parse(tab.url).host ?: "New tab", 24f, 96f, paint)
                tab.preview = bitmap
            }
            return
        }
        view.post {
            runCatching {
                val bitmap = Bitmap.createBitmap(480, 300, Bitmap.Config.RGB_565)
                val canvas = Canvas(bitmap)
                canvas.scale(480f / view.width, 300f / view.height)
                view.draw(canvas)
                tab.preview = bitmap
            }
        }
    }

    private fun homePageHtml(): String {
        val (start, end) = HOME_GRADIENTS[wallpaperIndex.coerceIn(0, HOME_GRADIENTS.lastIndex)]
        val startHex = "#%06X".format(0xFFFFFF and start)
        val endHex = "#%06X".format(0xFFFFFF and end)
        return """
            <!doctype html>
            <html><head>
              <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
              <meta name="color-scheme" content="light">
              <style>
                * { box-sizing: border-box; }
                html, body { min-height: 100%; margin: 0; }
                body {
                  min-height: 100vh; display: grid; place-items: center;
                  padding: 28px; color: #17212b; font-family: sans-serif;
                  background: linear-gradient(138deg, $startHex 0%, $endHex 100%);
                }
                main { width: min(100%, 420px); text-align: center; }
                .mark { font-size: 54px; margin-bottom: 12px; }
                h1 { font-size: 28px; margin: 0 0 8px; }
                p { margin: 0; line-height: 1.5; color: #293746; }
                .hint { margin-top: 22px; font-size: 13px; opacity: .8; }
              </style>
            </head><body><main>
              <div class="mark">🐿</div>
              <h1>Mila Browse</h1>
              <p>Your browsing space, ready when you are.</p>
              <p class="hint">Search or enter a website address above.</p>
            </main></body></html>
        """.trimIndent()
    }

    fun navigate(input: String) {
        val destination = resolveDestination(input)
        if (destination.isBlank()) return
        val tab = activeTab ?: createTab() ?: return
        tab.error = null
        tab.webView.loadUrl(destination)
    }

    private fun resolveDestination(input: String): String {
        val value = input.trim()
        if (value.isEmpty()) return ""
        if (value.startsWith("https://", true) || value.startsWith("http://", true)) return value
        val domain = Regex("(?i)^(?:(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9-]{2,63}|localhost)(?::\\d{1,5})?(?:[/?#].*)?$")
        if (domain.matches(value)) return "https://$value"
        val encoded = Uri.encode(value)
        return when (searchEngine) {
            "DuckDuckGo" -> "https://duckduckgo.com/?q=$encoded"
            "Bing" -> "https://www.bing.com/search?q=$encoded"
            else -> "https://www.google.com/search?q=$encoded"
        }
    }

    fun activateTab(id: String) {
        val selected = tabs.firstOrNull { it.id == id } ?: return
        activeTab?.let(::capturePreview)
        activeTabId = selected.id
        selected.webView.post { capturePreview(selected) }
        section = BrowserSection.BROWSER
    }

    fun dismissNotice() {
        notice = null
    }

    fun back() {
        activeTab?.webView?.let { if (it.canGoBack()) it.goBack() }
    }

    fun forward() {
        activeTab?.webView?.let { if (it.canGoForward()) it.goForward() }
    }

    fun reload() {
        activeTab?.webView?.reload()
    }

    fun closeTab(id: String) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        destroyWebView(tab.webView, tab.isPrivate)
        tabs.remove(tab)
        if (activeTabId == id) {
            val next = tabs.lastOrNull { !it.isPrivate } ?: tabs.lastOrNull()
            activeTabId = next?.id.orEmpty()
            next?.webView?.post { capturePreview(next) }
        }
        if (tab.isPrivate && tabs.none { it.isPrivate && it.storageProfileId == tab.storageProfileId }) {
            clearPrivateProfile(tab.storageProfileId)
            if (privateStorageProfileId == tab.storageProfileId) privateStorageProfileId = null
        }
        if (tabs.isEmpty()) createTab(profileId = activeProfileId)
    }

    fun openPrivateMode() {
        if (!multiProfileSupported) {
            notice = "Private mode is unavailable because this Android System WebView does not support isolated profiles."
            return
        }
        createTab(private = true)
        section = BrowserSection.BROWSER
    }

    fun exitPrivateMode() {
        val privateTabs = tabs.filter { it.isPrivate }
        val names = privateTabs.map { it.storageProfileId }.distinct()
        privateTabs.forEach { destroyWebView(it.webView, clearPrivate = true) }
        tabs.removeAll { it.isPrivate }
        names.forEach(::clearPrivateProfile)
        privateStorageProfileId = null
        if (activeTabId.isBlank() || tabs.none { it.id == activeTabId }) {
            activeTabId = tabs.lastOrNull { !it.isPrivate }?.id.orEmpty()
        }
        if (tabs.isEmpty()) createTab(profileId = activeProfileId)
        section = BrowserSection.BROWSER
        notice = "Private tabs closed. Their in-memory browsing session was cleared."
    }

    private fun clearPrivateProfile(profileId: String) {
        if (!multiProfileSupported || profileId == DEFAULT_PROFILE_ID) return
        runCatching {
            // The profile is already loaded in this process: clear site data now,
            // then let the next fresh process delete the profile before reloading it.
            val profile = ProfileStore.getInstance().getProfile(profileId)
            val cookieManager = profile?.getCookieManager()
            cookieManager?.removeAllCookies { cookieManager.flush() }
            profile?.getWebStorage()?.deleteAllData()
        }
        preferences.markPrivateProfilePendingCleanup(profileId)
    }

    private fun cleanupStalePrivateProfiles() {
        if (!multiProfileSupported) return
        val store = ProfileStore.getInstance()
        preferences.pendingPrivateProfileCleanup().forEach { profileId ->
            val deletion = runCatching { store.deleteProfile(profileId) }
            if (deletion.isSuccess) {
                // true means removed; false means it was already absent.
                preferences.finishPrivateProfileCleanup(profileId)
            }
        }
    }

    private fun destroyWebView(webView: WebView, clearPrivate: Boolean = false) {
        runCatching {
            webView.stopLoading()
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            if (clearPrivate) {
                webView.clearHistory()
                webView.clearCache(true)
                webView.clearFormData()
            }
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeAllViews()
            webView.destroy()
        }
    }

    private fun recoverRenderer(tab: BrowserTab) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        val wasActive = activeTabId == tab.id
        val oldUrl = tab.url.takeIf { it.startsWith("http") }
        val profile = tab.profileId
        val private = tab.isPrivate
        val popup = tab.isPopup
        destroyWebView(tab.webView, clearPrivate = false)
        tabs.removeAt(index)
        val replacement = createTab(profileId = profile, url = oldUrl, private = private, popup = popup, activate = wasActive)
        if (replacement != null) notice = "A page renderer stopped unexpectedly. The tab was restored."
        if (tabs.isEmpty()) createTab(profileId = activeProfileId)
    }

    fun switchProfile(profileId: String) {
        if (profileId != DEFAULT_PROFILE_ID && !multiProfileSupported) return
        if (profiles.none { it.id == profileId }) return
        activeProfileId = profileId
        preferences.setActiveProfile(profileId)
        val existing = tabs.lastOrNull { !it.isPrivate && it.profileId == profileId }
        if (existing != null) activateTab(existing.id) else createTab(profileId = profileId)
        section = BrowserSection.BROWSER
    }

    fun createProfile(label: String, color: Int) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        if (!multiProfileSupported) {
            notice = "Update Android System WebView to enable isolated profiles."
            return
        }
        val profile = BrowserProfile("mila_${UUID.randomUUID().toString().replace("-", "")}", clean, color)
        profiles.add(profile)
        preferences.saveProfiles(profiles)
        switchProfile(profile.id)
    }

    fun saveWallpaper(index: Int) {
        wallpaperIndex = index.coerceIn(0, 19)
        preferences.saveWallpaperIndex(wallpaperIndex)
        tabs.filter { it.url == "https://mila.local/" }.forEach { tab ->
            tab.webView.loadDataWithBaseURL(
                "https://mila.local/", homePageHtml(), "text/html", "UTF-8", null,
            )
        }
    }

    fun savePalette(index: Int) {
        paletteIndex = index.coerceIn(0, 19)
        preferences.savePaletteIndex(paletteIndex)
    }

    fun saveSearchEngine(engine: String) {
        if (engine !in setOf("Google", "Bing", "DuckDuckGo")) return
        searchEngine = engine
        preferences.saveSearchEngine(engine)
    }

    fun saveScript(script: UserScript) {
        scripts.save(script)
    }

    fun onPause() {
        tabs.forEach { runCatching { it.webView.onPause() } }
    }

    fun onResume() {
        tabs.forEach { runCatching { it.webView.onResume() } }
    }

    fun dispose() {
        val privateIds = tabs.filter { it.isPrivate }.map { it.storageProfileId }.distinct()
        tabs.toList().forEach { destroyWebView(it.webView, clearPrivate = it.isPrivate) }
        tabs.clear()
        privateIds.forEach(::clearPrivateProfile)
        privateStorageProfileId = null
    }
}
