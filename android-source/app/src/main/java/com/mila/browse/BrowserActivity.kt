package com.mila.browse

import android.app.DownloadManager
import android.graphics.Color as AndroidColor
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.materialkolor.material3.rememberDynamicColorScheme
import java.util.UUID

private val PROFILE_COLORS = listOf(
    0xFF6750A4, 0xFF006C4C, 0xFF0061A4, 0xFF9C4146, 0xFF7D5260,
    0xFF725C00, 0xFF006874, 0xFF435E91, 0xFF386A20, 0xFF984061,
    0xFF805610, 0xFF51467A, 0xFF006A60, 0xFF8C4A00, 0xFF4F5D7A,
    0xFF934B2D, 0xFF5B5D10, 0xFF3C6470, 0xFF654A70, 0xFF8A3F70,
).map { Color(it) }

private val WALLPAPERS = listOf(
    listOf(Color(0xFF082F49), Color(0xFF0E7490), Color(0xFF67E8F9)),
    listOf(Color(0xFF312E81), Color(0xFF6D28D9), Color(0xFFC4B5FD)),
    listOf(Color(0xFF4A044E), Color(0xFFBE185D), Color(0xFFF9A8D4)),
    listOf(Color(0xFF7C2D12), Color(0xFFEA580C), Color(0xFFFED7AA)),
    listOf(Color(0xFF365314), Color(0xFF65A30D), Color(0xFFD9F99D)),
    listOf(Color(0xFF172554), Color(0xFF1D4ED8), Color(0xFF93C5FD)),
    listOf(Color(0xFF134E4A), Color(0xFF0D9488), Color(0xFF99F6E4)),
    listOf(Color(0xFF581C87), Color(0xFFA855F7), Color(0xFFE9D5FF)),
    listOf(Color(0xFF7F1D1D), Color(0xFFDC2626), Color(0xFFFECACA)),
    listOf(Color(0xFF713F12), Color(0xFFCA8A04), Color(0xFFFEF08A)),
    listOf(Color(0xFF164E63), Color(0xFF0891B2), Color(0xFFA5F3FC)),
    listOf(Color(0xFF3F3F46), Color(0xFF71717A), Color(0xFFE4E4E7)),
    listOf(Color(0xFF365314), Color(0xFF15803D), Color(0xFFBBF7D0)),
    listOf(Color(0xFF701A75), Color(0xFFC026D3), Color(0xFFF5D0FE)),
    listOf(Color(0xFF1E3A8A), Color(0xFF4338CA), Color(0xFFC7D2FE)),
    listOf(Color(0xFF7C2D12), Color(0xFFB45309), Color(0xFFFDE68A)),
    listOf(Color(0xFF0F172A), Color(0xFF334155), Color(0xFFCBD5E1)),
    listOf(Color(0xFF831843), Color(0xFFE11D48), Color(0xFFFFE4E6)),
    listOf(Color(0xFF14532D), Color(0xFF16A34A), Color(0xFFDCFCE7)),
    listOf(Color(0xFF4C1D95), Color(0xFF7C3AED), Color(0xFFDDD6FE)),
)
private val UI_PALETTES = PROFILE_COLORS

class BrowserActivity : ComponentActivity() {
    private lateinit var browser: BrowserController
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.WHITE
        window.navigationBarColor = AndroidColor.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        browser = BrowserController(this)
        setContent { MilaBrowseApp(browser) }
    }
    override fun onPause() { if (::browser.isInitialized) browser.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); if (::browser.isInitialized) browser.onResume() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STORAGE_PERMISSION_REQUEST && ::browser.isInitialized) {
            browser.onStoragePermissionResult(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
        }
    }
    override fun onDestroy() { if (::browser.isInitialized) browser.dispose(); super.onDestroy() }
}

@Composable
private fun MilaBrowseApp(browser: BrowserController) {
    val scheme = rememberDynamicColorScheme(seedColor = UI_PALETTES[browser.paletteIndex], isDark = isSystemInDarkTheme())
    var address by remember(browser) { mutableStateOf(browser.activeTab?.url?.takeUnless { it == "about:blank" }.orEmpty()) }
    var profileName by remember { mutableStateOf("") }
    var profileColor by remember { mutableIntStateOf(PROFILE_COLORS.first().toArgb()) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var findText by remember { mutableStateOf("") }
    var refreshDownloads by remember { mutableIntStateOf(0) }
    var refreshScripts by remember { mutableIntStateOf(0) }
    var editingScript by remember { mutableStateOf<UserScript?>(null) }
    val tab = browser.activeTab
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(browser.activeTabId, tab?.url) {
        address = tab?.url?.takeUnless { it == "about:blank" }.orEmpty()
    }
    fun go() {
        val value = address
        focus.clearFocus(force = true)
        keyboard?.hide()
        browser.navigate(value)
    }
    BackHandler(true) {
        when {
            browser.section == BrowserSection.SCRIPT_EDITOR -> browser.section = BrowserSection.SCRIPTS
            browser.section != BrowserSection.BROWSER -> browser.section = BrowserSection.BROWSER
            tab?.webView?.canGoBack() == true -> browser.back()
            browser.privateModeActive -> browser.exitPrivateMode()
        }
    }

    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Header(
                    browser.profiles.firstOrNull { it.id == browser.activeProfileId }?.label ?: "Personal",
                    tab?.isPrivate == true,
                    browser.privateModeActive,
                    { browser.createTab(); browser.section = BrowserSection.BROWSER },
                    { if (tab?.isPrivate == true || browser.privateModeActive) browser.exitPrivateMode() else browser.openPrivateMode() },
                )
                if (browser.section == BrowserSection.BROWSER) {
                    OutlinedTextField(
                        address, { address = it },
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        singleLine = true, shape = RoundedCornerShape(26.dp),
                        placeholder = { Text("Search or enter address") },
                        leadingIcon = { Text("⌕", fontSize = 22.sp) },
                        trailingIcon = { TextButton(onClick = ::go) { Text("Go") } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                        keyboardActions = KeyboardActions(onGo = { go() }),
                    )
                    BrowserActions(
                        tab?.webView?.canGoBack() == true, tab?.webView?.canGoForward() == true,
                        browser.tabs.size, { browser.back() }, { browser.forward() }, { browser.reload() },
                        { browser.section = BrowserSection.TABS }, { browser.section = BrowserSection.TOOLS },
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (browser.section) {
                        BrowserSection.BROWSER -> BrowserSurface(browser)
                        BrowserSection.TABS -> TabsScreen(browser)
                        BrowserSection.PROFILES -> ProfilesScreen(browser) { showProfileDialog = true }
                        BrowserSection.TOOLS -> ToolsScreen(
                            { browser.section = BrowserSection.FIND }, { browser.section = BrowserSection.SITE_INFO },
                            { browser.section = BrowserSection.DOWNLOADS }, { browser.section = BrowserSection.SCRIPTS },
                            { browser.createTab(); browser.section = BrowserSection.BROWSER },
                            { browser.openPrivateMode() }, { browser.section = BrowserSection.TABS },
                            { browser.section = BrowserSection.PROFILES }, { browser.section = BrowserSection.CUSTOMIZATIONS },
                        )
                        BrowserSection.DOWNLOADS -> DownloadsScreen(browser, refreshDownloads) { refreshDownloads++ }
                        BrowserSection.SETTINGS -> SettingsScreen(browser,
                            { browser.section = BrowserSection.CUSTOMIZATIONS },
                            { browser.section = BrowserSection.SCRIPTS },
                            { browser.section = BrowserSection.DOWNLOADS },
                        )
                        BrowserSection.CUSTOMIZATIONS -> CustomizationsScreen(browser)
                        BrowserSection.SITE_INFO -> SiteInfoScreen(tab)
                        BrowserSection.FIND -> FindScreen(findText, {
                            findText = it
                            if (it.isBlank()) tab?.webView?.clearMatches() else tab?.webView?.findAllAsync(it)
                        }, { tab?.webView?.findNext(false) }, { tab?.webView?.findNext(true) }) {
                            tab?.webView?.clearMatches()
                            findText = ""
                            browser.section = BrowserSection.BROWSER
                        }
                        BrowserSection.SCRIPTS -> ScriptsScreen(
                            browser.scripts.all().also { refreshScripts },
                            { editingScript = null; browser.section = BrowserSection.SCRIPT_EDITOR },
                            { editingScript = it; browser.section = BrowserSection.SCRIPT_EDITOR },
                            { script, enabled -> browser.scripts.setEnabled(script.id, enabled); refreshScripts++ },
                            { browser.scripts.delete(it.id); refreshScripts++ },
                        )
                        BrowserSection.SCRIPT_EDITOR -> ScriptEditorScreen(editingScript,
                            { browser.section = BrowserSection.SCRIPTS },
                            { browser.saveScript(it); refreshScripts++; browser.section = BrowserSection.SCRIPTS },
                        )
                        BrowserSection.CREATE_PROFILE -> ProfilesScreen(browser) { showProfileDialog = true }
                    }
    
                }
                browser.notice?.let { message ->
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { browser.dismissNotice() }) { Text("Dismiss", color = MaterialTheme.colorScheme.inversePrimary) }
                    }
                }
                BottomBar(browser.section) { browser.section = it }
            }
        }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("Create profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(profileName, { profileName = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Profile name") })
                    Text("Choose a profile colour", style = MaterialTheme.typography.titleSmall)
                    ProfileColorPills(profileColor) { profileColor = it }
                }
            },
            confirmButton = {
                TextButton(enabled = profileName.isNotBlank(), onClick = {
                    browser.createProfile(profileName, profileColor)
                    profileName = ""
                    showProfileDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showProfileDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(profile: String, private: Boolean, hasPrivateSessions: Boolean, onNewTab: () -> Unit, onPrivate: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFF34A853), Color(0xFFFBBC05), Color(0xFFEA4335)))), contentAlignment = Alignment.Center) {
            Text("🐿", fontSize = 23.sp)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text("Mila Browse", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(if (private) "Private browsing" else profile, style = MaterialTheme.typography.labelSmall, color = if (private) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onNewTab) { Text("+ Tab") }
        TextButton(onClick = onPrivate) { Text(if (hasPrivateSessions) "Exit private" else "Private") }
    }
}

@Composable
private fun BrowserActions(back: Boolean, forward: Boolean, count: Int, goBack: () -> Unit, goForward: () -> Unit, reload: () -> Unit, tabs: () -> Unit, tools: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = goBack, enabled = back) { Text("‹ Back") }
        TextButton(onClick = goForward, enabled = forward) { Text("Forward ›") }
        TextButton(onClick = reload) { Text("↻") }
        TextButton(onClick = tabs) { Text("▦ $count") }
        TextButton(onClick = tools) { Text("Tools") }
    }
}

@Composable
private fun BrowserSurface(browser: BrowserController) {
    val tab = browser.activeTab
    Column(Modifier.fillMaxSize()) {
        if (tab?.loading == true) LinearProgressIndicator(progress = { tab.progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        else Spacer(Modifier.height(2.dp))
        Box(Modifier.fillMaxSize().background(Color.White)) {
            AndroidView(
                factory = { context -> BrowserWebViewHost(context).apply { show(tab?.webView, true) } },
                modifier = Modifier.fillMaxSize(),
                update = { host -> host.show(tab?.webView, true) },
                onRelease = { host -> host.detach() },
            )
            if (tab?.error != null) Card(Modifier.align(Alignment.TopCenter).padding(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF2E8))) {
                Column(Modifier.padding(16.dp)) {
                    Text("This page could not be loaded", fontWeight = FontWeight.SemiBold)
                    Text(tab.error.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { browser.reload() }) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(selected: BrowserSection, select: (BrowserSection) -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        BottomItem("⌂", "Browser", selected == BrowserSection.BROWSER) { select(BrowserSection.BROWSER) }
        BottomItem("▦", "Tabs", selected == BrowserSection.TABS) { select(BrowserSection.TABS) }
        BottomItem("◈", "Profiles", selected == BrowserSection.PROFILES) { select(BrowserSection.PROFILES) }
        BottomItem("⋯", "Tools", selected in setOf(BrowserSection.TOOLS, BrowserSection.DOWNLOADS, BrowserSection.SITE_INFO, BrowserSection.FIND, BrowserSection.SCRIPTS, BrowserSection.SCRIPT_EDITOR)) { select(BrowserSection.TOOLS) }
        BottomItem("⚙", "Settings", selected == BrowserSection.SETTINGS || selected == BrowserSection.CUSTOMIZATIONS) { select(BrowserSection.SETTINGS) }
    }
}
@Composable
private fun BottomItem(symbol: String, label: String, active: Boolean, click: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(13.dp)).clickable(onClick = click).padding(horizontal = 12.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(symbol, fontSize = 19.sp, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, fontSize = 10.sp, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}
@Composable
private fun SectionTitle(title: String, detail: String = "", action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun TabsScreen(browser: BrowserController) {
    SectionTitle("Tabs", browser.tabs.size.toString() + " open", "New tab") { browser.createTab() }
    if (browser.tabs.isEmpty()) EmptyState("No open tabs", "Open a new tab to start browsing.")
    else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(browser.tabs, key = { it.id }) { tab ->
            Card(Modifier.fillMaxWidth().clickable { browser.activateTab(tab.id) }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = if (tab.id == browser.activeTabId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)) {
                Column {
                    Box(Modifier.fillMaxWidth().height(124.dp).background(Color(0xFFF4F5F7)), contentAlignment = Alignment.Center) {
                        val preview = tab.preview
                        if (preview != null) Image(preview.asImageBitmap(), "Preview of " + tab.title, Modifier.fillMaxSize()) else Text("Mila Browse", color = Color(0xFF7B8490), fontWeight = FontWeight.SemiBold)
                        Text(if (tab.isPrivate) "PRIVATE" else "TAB", Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.88f)).padding(horizontal = 7.dp, vertical = 3.dp), fontSize = 9.sp, color = Color(0xFF40464F), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { browser.closeTab(tab.id) }, modifier = Modifier.align(Alignment.TopEnd)) { Text("×", color = Color(0xFF202124), fontSize = 18.sp) }
                    }
                    Column(Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
                        Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(Uri.parse(tab.url).host ?: "New tab", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfilesScreen(browser: BrowserController, create: () -> Unit) {
    SectionTitle("Profiles", "Separate browsing spaces", "Create", create)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        browser.profiles.forEach { profile ->
            Card(Modifier.fillMaxWidth().clickable { browser.switchProfile(profile.id) }, colors = CardDefaults.cardColors(containerColor = if (profile.id == browser.activeProfileId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Color(profile.color.toLong())), contentAlignment = Alignment.Center) { Text(profile.label.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(profile.label, fontWeight = FontWeight.SemiBold)
                        Text(if (profile.id == browser.activeProfileId) "Current profile" else "Switch to profile", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (profile.id == browser.activeProfileId) Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                }
            }
        }
        Text("Every profile uses the same app-wide downloads list.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
    }
}

@Composable
private fun ProfileColorPills(selected: Int, select: (Int) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxWidth().height(190.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = true,
    ) {
        items(PROFILE_COLORS.size) { index ->
            val color = PROFILE_COLORS[index]
            val chosen = color.toArgb() == selected
            Box(
                Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(50))
                    .background(color)
                    .then(
                        if (chosen) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(50))
                        else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)),
                    )
                    .clickable { select(color.toArgb()) },
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private data class Tool(val icon: String, val name: String, val detail: String, val action: () -> Unit)

@Composable
private fun ToolsScreen(
    find: () -> Unit,
    site: () -> Unit,
    downloads: () -> Unit,
    scripts: () -> Unit,
    newTab: () -> Unit,
    privateTab: () -> Unit,
    tabs: () -> Unit,
    profiles: () -> Unit,
    custom: () -> Unit,
) {
    SectionTitle("Browser tools", "Tools grouped by what you want to do")
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ToolGroup(
            "Page",
            listOf(
                Tool("⌕", "Find on page", "Search this website", find),
                Tool("ⓘ", "Site information", "Connection and page details", site),
            ),
        )
        ToolGroup(
            "Tabs and profiles",
            listOf(
                Tool("+", "New tab", "Open another page", newTab),
                Tool("◐", "Private tab", "Start an isolated session", privateTab),
                Tool("▦", "All tabs", "Two-column tab overview", tabs),
                Tool("◈", "Profiles", "Switch browsing profile", profiles),
            ),
        )
        ToolGroup(
            "Downloads and scripts",
            listOf(
                Tool("↓", "Downloads", "One queue for every profile", downloads),
                Tool("{ }", "User scripts", "Manage JavaScript and site access", scripts),
            ),
        )
        ToolGroup(
            "Appearance",
            listOf(
                Tool("✦", "Customizations", "Wallpaper and Material 3 colours", custom),
            ),
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ToolGroup(title: String, tools: List<Tool>) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 3.dp),
        )
        tools.chunked(2).forEach { rowTools ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowTools.forEach { tool ->
                    ToolCard(tool, Modifier.weight(1f))
                }
                if (rowTools.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ToolCard(tool: Tool, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth().height(112.dp).clickable(onClick = tool.action),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(tool.icon, fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
            Column {
                Text(tool.name, fontWeight = FontWeight.SemiBold)
                Text(
                    tool.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DownloadsScreen(browser: BrowserController, refresh: Int, reload: () -> Unit) {
    val context = LocalContext.current
    val downloads = remember(refresh) { browser.downloads.list() }
    SectionTitle("Downloads", "One queue for every profile", "Refresh", reload)
    if (downloads.isEmpty()) EmptyState("No downloads yet", "Downloads started from any profile appear here.")
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        items(downloads, key = { it.id }) { item ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(downloadStatus(item.status, item.reason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.totalBytes > 0 && item.status == DownloadManager.STATUS_RUNNING) LinearProgressIndicator(progress = { (item.downloadedBytes.toFloat() / item.totalBytes).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    if (item.status == DownloadManager.STATUS_SUCCESSFUL) TextButton(onClick = { browser.downloads.open(context, item.id) }) { Text("Open file") }
                }
            }
        }
    }
}
private fun downloadStatus(status: Int, reason: Int) = when (status) {
    DownloadManager.STATUS_PENDING -> "Queued"
    DownloadManager.STATUS_RUNNING -> "Downloading"
    DownloadManager.STATUS_PAUSED -> "Paused"
    DownloadManager.STATUS_SUCCESSFUL -> "Complete"
    DownloadManager.STATUS_FAILED -> "Failed (code $reason)"
    else -> "Unknown status"
}

@Composable
private fun SettingsScreen(browser: BrowserController, custom: () -> Unit, scripts: () -> Unit, downloads: () -> Unit) {
    SectionTitle("Settings", "General browser preferences")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(16.dp)) {
                Text("Search engine", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("Google", "Bing", "DuckDuckGo").forEach { engine ->
                        if (browser.searchEngine == engine) Button(onClick = { browser.saveSearchEngine(engine) }) { Text(engine) }
                        else OutlinedButton(onClick = { browser.saveSearchEngine(engine) }) { Text(engine) }
                    }
                }
            }
        }
        SettingsLink("Customizations", "Wallpaper gradients and Material 3 colours", "✦", custom)
        SettingsLink("User scripts", "Manage JavaScript and site permissions", "{ }", scripts)
        SettingsLink("Downloads", "One app-wide download list", "↓", downloads)
        Text("Profile management is under Profiles, not General Settings.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun SettingsLink(title: String, detail: String, icon: String, click: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = click), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 23.sp, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", fontSize = 22.sp)
        }
    }
}

@Composable
private fun CustomizationsScreen(browser: BrowserController) {
    SectionTitle("Customizations", "All visual settings are grouped here")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("Wallpaper gradients · 20 palettes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        PaletteGrid(browser.wallpaperIndex, WALLPAPERS) { browser.saveWallpaper(it) }
        Spacer(Modifier.height(24.dp))
        Text("Material 3 seed colours · 20 palettes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        PaletteGrid(browser.paletteIndex, UI_PALETTES.map { listOf(it, it) }) { browser.savePalette(it) }
        Spacer(Modifier.height(28.dp))
    }
}
@Composable
private fun PaletteGrid(selected: Int, palettes: List<List<Color>>, select: (Int) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxWidth().height(230.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalArrangement = Arrangement.spacedBy(11.dp), userScrollEnabled = false) {
        items(palettes.size) { index ->
            Box(Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(palettes[index])).then(if (index == selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)).clickable { select(index) }, contentAlignment = Alignment.Center) {
                if (index == selected) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SiteInfoScreen(tab: BrowserTab?) {
    SectionTitle("Site information", "Page details and connection status")
    val uri = runCatching { Uri.parse(tab?.url.orEmpty()) }.getOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tab?.title ?: "No active page", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                InfoRow("Address", tab?.url ?: "—")
                InfoRow("Website", uri?.host ?: "—")
                InfoRow("Connection", when (uri?.scheme) {
                    "https" -> "Secure HTTPS connection"
                    "http" -> "HTTP — connection is not encrypted"
                    else -> "No website loaded"
                })
                InfoRow("Profile", tab?.profileId ?: "—")
                InfoRow("Mode", if (tab?.isPrivate == true) "Private session" else "Standard")
            }
        }
    }
}
@Composable
private fun InfoRow(name: String, value: String) {
    Column {
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FindScreen(query: String, change: (String) -> Unit, previous: () -> Unit, next: () -> Unit, close: () -> Unit) {
    SectionTitle("Find on page", "Search text in the current website", "Close", close)
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(query, change, Modifier.weight(1f), singleLine = true, placeholder = { Text("Find text") })
        TextButton(onClick = previous) { Text("↑") }
        TextButton(onClick = next) { Text("↓") }
    }
}

@Composable
private fun ScriptsScreen(scripts: List<UserScript>, create: () -> Unit, edit: (UserScript) -> Unit, toggle: (UserScript, Boolean) -> Unit, delete: (UserScript) -> Unit) {
    SectionTitle("User scripts", "Run only on explicitly allowed websites", "Add script", create)
    if (scripts.isEmpty()) EmptyState("No user scripts", "Create or import a JavaScript file to get started.")
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(scripts, key = { it.id }) { script ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(script.name, fontWeight = FontWeight.SemiBold)
                            Text(script.hosts.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(script.enabled, { toggle(script, it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { edit(script) }) { Text("Edit") }
                        TextButton(onClick = { delete(script) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScriptEditorScreen(initial: UserScript?, cancel: () -> Unit, save: (UserScript) -> Unit) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var hosts by remember(initial?.id) { mutableStateOf(initial?.hosts?.joinToString(", ").orEmpty()) }
    var code by remember(initial?.id) { mutableStateOf(initial?.code.orEmpty()) }
    var enabled by remember(initial?.id) { mutableStateOf(initial?.enabled ?: false) }
    var importError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val import = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    require(bytes.size <= 512 * 1024) { "JavaScript file must be 512 KB or smaller." }
                    bytes.toString(Charsets.UTF_8)
                } ?: error("Could not open selected file.")
            }.onSuccess { code = it; importError = null }.onFailure { importError = it.message ?: "Import failed." }
        }
    }
    SectionTitle("Script editor", "JavaScript permissions are limited by allowed hostnames", "Cancel", cancel)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Script name") })
        OutlinedTextField(hosts, { hosts = it }, Modifier.fillMaxWidth(), minLines = 2, label = { Text("Allowed websites") }, supportingText = { Text("Comma-separated. Example: example.com, *.example.org") })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(enabled, { enabled = it })
            Text("Enable this script")
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { import.launch("*/*") }) { Text("Import .js") }
        }
        importError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth().heightIn(min = 240.dp), minLines = 12, label = { Text("JavaScript source") }, supportingText = { Text("Scripts are stored on-device. They only execute on allowed hosts and are skipped on detected sign-in pages.") })
        Button(
            onClick = {
                val allowed = hosts.split(',', '\n', ' ', '\t').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
                save(UserScript(initial?.id ?: UUID.randomUUID().toString(), name.trim(), code, allowed, enabled))
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = name.isNotBlank() && code.isNotBlank() && hosts.split(',', '\n', ' ', '\t').any { it.trim().isNotEmpty() },
        ) { Text("Save script") }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun EmptyState(title: String, message: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("◌", fontSize = 42.sp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}