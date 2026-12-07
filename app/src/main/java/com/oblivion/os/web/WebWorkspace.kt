package com.oblivion.os.web

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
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
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // A desktop-style user agent does not turn Android WebView into desktop Chrome.
            settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(" Mobile", "")
        }
    }
    DisposableEffect(web, lifecycle) {
        val id = active.id
        val observer = LifecycleEventObserver { _, event ->
            when (event) { Lifecycle.Event.ON_RESUME -> web.onResume(); Lifecycle.Event.ON_PAUSE -> web.onPause(); else -> Unit }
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
        web.loadUrl(active.url)
        onDispose {
            lifecycle.removeObserver(observer)
            web.stopLoading(); (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.webChromeClient = null; web.webViewClient = WebViewClient(); web.destroy()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            model.state.tabs.forEach { tab ->
                TextButton(onClick = { model.select(tab.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (tab.id == active.id) "• ${tab.title}" else tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (model.state.tabs.size > 1) TextButton(onClick = { model.close(tab.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("×") }
            }
            TextButton(onClick = model::add, enabled = model.state.tabs.size < 3) { Text("+ tab") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { web.goBack() }, enabled = canBack, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("‹") }
            TextButton(onClick = { web.goForward() }, enabled = canForward, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("›") }
            TextButton(onClick = { web.reload() }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("↻") }
            TextButton(onClick = { web.loadUrl(WEB_HOME) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("⌂") }
            OutlinedTextField(address, { address = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Address or search") })
            TextButton(onClick = { val url = webAddress(address); if (url != null) { message = null; web.loadUrl(url) } else message = "Enter an HTTP or HTTPS address or a search." }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(44.dp)) { Text("Go") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { web.zoomOut() }) { Text("− Zoom") }
            TextButton(onClick = { web.zoomIn() }) { Text("+ Zoom") }
            TextButton(onClick = {
                try { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                catch (_: ActivityNotFoundException) { message = "Android Downloads is unavailable." }
                catch (_: SecurityException) { message = "Android Downloads is unavailable." }
            }) { Text("Downloads") }
            TextButton(onClick = { confirmClear = true }) { Text("Clear history, cache & cookies") }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        AndroidView(factory = { web }, modifier = Modifier.fillMaxWidth().weight(1f))
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Clear web data?") }, text = { Text("Clear this tab's navigation history and WebView cache and cookies for all sites? Website storage is not cleared.") }, confirmButton = { TextButton(onClick = { web.clearHistory(); web.clearCache(true); CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); canBack = false; canForward = false; message = "History and cache cleared; cookie removal requested."; confirmClear = false }) { Text("Clear") } }, dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}
