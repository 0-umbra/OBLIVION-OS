package com.oblivion.os.web

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.util.Base64
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.viewmodel.WebViewModel

@Composable
fun WebWorkspace(model: WebViewModel = viewModel()) {
    val context = LocalContext.current
    val active = model.state.active
    var message by remember { mutableStateOf<String?>(null) }
    var address by remember(active.id) { mutableStateOf(active.url) }
    var canBack by remember(active.id) { mutableStateOf(false) }
    var canForward by remember(active.id) { mutableStateOf(false) }
    var loading by remember(active.id) { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var library by remember { mutableStateOf<String?>(null) }
    val browserPrefs = remember { context.getSharedPreferences("oblivion_browser", Context.MODE_PRIVATE) }
    var sessionRestored by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching {
            val restored = parseSessionTabs(browserPrefs.getString("session_tabs", null))
            if (restored.isNotEmpty())
                model.restore(restored, browserPrefs.getInt("session_active", restored.first().id))
        }
        sessionRestored = true
    }
    LaunchedEffect(model.state, sessionRestored) {
        if (sessionRestored) {
            browserPrefs.edit()
                .putString("session_tabs", encodeSessionTabs(model.state.tabs))
                .putInt("session_active", model.state.activeId)
                .apply()
        }
    }
    fun savedList(key: String): List<String> = browserPrefs.getString(key, "")!!.split("\n").filter { (it.startsWith("http://") || it.startsWith("https://")) && it.length <= 2048 }
    fun saveList(key: String, values: List<String>) { browserPrefs.edit().putString(key, values.distinct().filter { it.length <= 2048 }.take(100).joinToString("\n")).apply() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val web = remember(active.id) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            setBackgroundColor(android.graphics.Color.WHITE)
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // A desktop-style user agent does not turn Android WebView into desktop Chrome.
            settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(" Mobile", "")
        }
    }
    DisposableEffect(web, lifecycle) {
        val id = active.id
        fun persistWebViewState() {
            runCatching {
                val bundle = Bundle()
                web.saveState(bundle)
                val parcel = Parcel.obtain()
                try {
                    parcel.writeBundle(bundle)
                    browserPrefs.edit().putString("webview_state_$id", Base64.encodeToString(parcel.marshall(), Base64.NO_WRAP)).apply()
                } finally { parcel.recycle() }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) { Lifecycle.Event.ON_RESUME -> web.onResume(); Lifecycle.Event.ON_PAUSE -> { persistWebViewState(); web.onPause() }; else -> Unit }
        }
        lifecycle.addObserver(observer)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                val block = scheme != "https" && scheme != "http"
                if (block) message = "Only HTTP and HTTPS links are supported here."
                return block
            }
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                loading = true; address = url; canBack = view.canGoBack(); canForward = view.canGoForward()
                model.update(id, url, view.title ?: "Web")
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) { loading = false; message = "Page could not be loaded." }
            }
            override fun onPageFinished(view: WebView, url: String) {
                loading = false; address = url; canBack = view.canGoBack(); canForward = view.canGoForward()
                model.update(id, url, view.title ?: url)
                val history = savedList("history")
                saveList("history", listOf(url) + history.filterNot { it == url })
            }
        }
        web.webChromeClient = WebChromeClient()
        web.setDownloadListener { url, userAgent, disposition, mime, _ ->
            if (Build.VERSION.SDK_INT < 29) {
                message = "Downloads in this workspace require Android 10 or newer."
            } else try {
                val uri = Uri.parse(url)
                require(uri.scheme == "https" || uri.scheme == "http")
                val name = URLUtil.guessFileName(url, disposition, mime).replace(Regex("[/\\\\]"), "_").take(180).ifBlank { "download" }
                val request = DownloadManager.Request(uri).setTitle(name)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                if (!mime.isNullOrBlank()) request.setMimeType(mime)
                if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
                // Do not forward cookies to a potentially redirected download host.
                context.getSystemService(DownloadManager::class.java).enqueue(request)
                message = "Download queued with Android. Check Downloads for status; signed-in downloads may require the external browser."
            } catch (_: Exception) { message = "Could not start this download." }
        }
        val restored = runCatching {
            val encoded = browserPrefs.getString("webview_state_$id", null) ?: return@runCatching false
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            val parcel = Parcel.obtain()
            try { parcel.unmarshall(bytes, 0, bytes.size); parcel.setDataPosition(0); val bundle = parcel.readBundle(WebView::class.java.classLoader) ?: Bundle(); web.restoreState(bundle) != null } finally { parcel.recycle() }
        }.getOrDefault(false)
        if (!restored) web.loadUrl(active.url)
        // Browser overlay controls (`browser_*` actions) route to the open workspace and
        // call the WebView's own supported methods; they are dropped while it is closed.
        val handler: (BrowserCommand) -> Unit = { command ->
            when (command) {
                BrowserCommand.BACK -> if (web.canGoBack()) web.goBack()
                BrowserCommand.FORWARD -> if (web.canGoForward()) web.goForward()
                BrowserCommand.RELOAD -> web.reload()
                BrowserCommand.HOME -> { web.loadUrl(WEB_HOME); address = WEB_HOME }
                BrowserCommand.NEW_TAB -> model.add()
                BrowserCommand.NEXT_TAB -> model.nextTab()
                BrowserCommand.PREV_TAB -> model.prevTab()
                BrowserCommand.ZOOM_IN -> web.zoomIn()
                BrowserCommand.ZOOM_OUT -> web.zoomOut()
            }
        }
        model.browserTarget = handler
        onDispose {
            if (model.browserTarget === handler) model.browserTarget = null
            persistWebViewState()
            lifecycle.removeObserver(observer)
            web.stopLoading(); (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.webChromeClient = null; web.webViewClient = WebViewClient(); web.destroy()
        }
    }
    fun navigate() {
        val url = webAddress(address)
        if (url != null) { message = null; web.loadUrl(url) }
        else message = "Enter an HTTP or HTTPS address or a search."
    }
    var actionsOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(38.dp).background(MaterialTheme.colorScheme.surfaceVariant).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            model.state.tabs.forEach { tab ->
                TextButton(onClick = { model.select(tab.id) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.widthIn(max = 160.dp)) {
                    Text(if (tab.id == active.id) "• ${tab.title}" else tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (model.state.tabs.size > 1) TextButton(onClick = { model.close(tab.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("×") }
            }
            TextButton(onClick = model::add, enabled = model.state.tabs.size < 8, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("+ tab") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 420.dp
            Column {
                Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { web.goBack() }, enabled = canBack, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("‹") }
                    TextButton(onClick = { web.goForward() }, enabled = canForward, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("›") }
                    if (!compact) {
                        TextButton(onClick = { web.reload() }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("↻") }
                        TextButton(onClick = { web.loadUrl(WEB_HOME) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("⌂") }
                    }
                    BasicTextField(value = address, onValueChange = { address = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { navigate() }),
                        modifier = Modifier.weight(1f).height(34.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 7.dp),
                        decorationBox = { inner -> Box { if (address.isBlank()) Text("Address or search", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); inner() } })
                    TextButton(onClick = { navigate() }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(38.dp)) { Text("Go") }
                    Box {
                        TextButton(onClick = { actionsOpen = true }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("⋮") }
                        DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                            if (compact) {
                                DropdownMenuItem(text = { Text("Reload") }, onClick = { actionsOpen = false; web.reload() })
                                DropdownMenuItem(text = { Text("Home") }, onClick = { actionsOpen = false; web.loadUrl(WEB_HOME) })
                            }
                            DropdownMenuItem(text = { Text("Zoom out") }, onClick = { actionsOpen = false; web.zoomOut() })
                            DropdownMenuItem(text = { Text("Zoom in") }, onClick = { actionsOpen = false; web.zoomIn() })
                            DropdownMenuItem(text = { Text("Downloads") }, onClick = {
                                actionsOpen = false
                                try { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                                catch (_: ActivityNotFoundException) { message = "Android Downloads is unavailable." }
                                catch (_: SecurityException) { message = "Android Downloads is unavailable." }
                            })
                            DropdownMenuItem(text = { Text("Add bookmark") }, onClick = {
                                actionsOpen = false
                                saveList("bookmarks", listOf(active.url) + savedList("bookmarks"))
                                message = "Bookmark saved."
                            })
                            DropdownMenuItem(text = { Text("Bookmarks") }, onClick = { actionsOpen = false; library = "bookmarks" })
                            DropdownMenuItem(text = { Text("History") }, onClick = { actionsOpen = false; library = "history" })
                            DropdownMenuItem(text = { Text("Clear web data") }, onClick = { actionsOpen = false; confirmClear = true })
                        }
                    }
                }
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) }
        AndroidView(factory = { web }, modifier = Modifier.fillMaxWidth().weight(1f))
    }
    library?.let { key ->
        val entries = savedList(key)
        AlertDialog(onDismissRequest = { library = null }, title = { Text(if (key == "bookmarks") "Bookmarks" else "Browsing history") },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (entries.isEmpty()) Text("Nothing saved yet.")
                entries.forEach { item -> TextButton(onClick = { web.loadUrl(item); address = item; library = null }, modifier = Modifier.fillMaxWidth()) { Text(item, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
            } }, confirmButton = { TextButton(onClick = { library = null }) { Text("Close") } },
            dismissButton = { if (key == "history") TextButton(onClick = { saveList(key, emptyList()); library = null }) { Text("Clear history") } })
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Clear web data?") }, text = { Text("Clear this tab's navigation history and WebView cache and cookies for all sites? Website storage is not cleared.") }, confirmButton = { TextButton(onClick = { web.clearHistory(); web.clearCache(true); CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); canBack = false; canForward = false; message = "History and cache cleared; cookie removal requested."; confirmClear = false }) { Text("Clear") } }, dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}
