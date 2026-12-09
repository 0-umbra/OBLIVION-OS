package com.oblivion.os.ui.desktop

import android.graphics.BitmapFactory
import android.widget.VideoView
import android.media.MediaPlayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.content.Intent
import android.content.ActivityNotFoundException
import android.app.DownloadManager
import android.provider.Settings
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.apps.AppRegistry
import com.oblivion.os.apps.CalculatorScreen
import com.oblivion.os.apps.NotesScreen
import com.oblivion.os.apps.SettingsScreen
import com.oblivion.os.apps.FilesScreen
import com.oblivion.os.apps.DocumentsScreen
import com.oblivion.os.web.WebWorkspace
import com.oblivion.os.data.DesktopPreferences
import com.oblivion.os.viewmodel.PreferencesViewModel
import com.oblivion.os.ui.theme.*
import com.oblivion.os.viewmodel.DesktopViewModel
import com.oblivion.os.viewmodel.WindowViewModel
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopScreen(preferences: PreferencesViewModel, settings: DesktopPreferences, viewModel: DesktopViewModel = viewModel(), windows: WindowViewModel = viewModel()) {
    val menuOpen = viewModel.state.isStartMenuOpen
    val active = windows.state.activeId
    val focus = remember { FocusRequester() }
    var selected by remember { mutableStateOf<String?>(null) }
    var contextMenu by remember { mutableStateOf(false) }
    var contextPosition by remember { mutableStateOf(IntOffset.Zero) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(enabled = menuOpen || active != null) {
        if (menuOpen) viewModel.closeStartMenu() else active?.let(windows::minimize)
    }
    Box(Modifier.fillMaxSize()) {
        DefaultWallpaper()
        Wallpaper(settings.wallpaper)
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Tab && it.isAltPressed && windows.state.windows.isNotEmpty()) { viewModel.closeStartMenu(); windows.cycle(); true } else
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && (menuOpen || active != null)) {
            if (menuOpen) viewModel.closeStartMenu() else active?.let(windows::minimize)
            true
        } else false
    }.focusRequester(focus).focusable()) {
        val compact = maxWidth < 500.dp || maxHeight < 260.dp
        val workspaceWidth = maxWidth
        val workspaceHeight = (maxHeight - 52.dp).coerceAtLeast(1.dp)
        val density = LocalDensity.current
        val widthPx = with(density) { workspaceWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { workspaceHeight.toPx() }.coerceAtLeast(1f)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                val position = event.changes.first().position
                                contextPosition = IntOffset(position.x.toInt(), position.y.toInt())
                                contextMenu = true
                            }
                        }
                    }
                }.clickable { selected = null; viewModel.closeStartMenu() })
                Box(Modifier.offset { contextPosition }) {
                    DropdownMenu(expanded = contextMenu, onDismissRequest = { contextMenu = false }) {
                        DropdownMenuItem(text = { Text("Desktop settings") }, onClick = { contextMenu = false; windows.open("settings") })
                    }
                }
                DesktopShortcuts(selected, settings, onSelect = { selected = it }, onLaunch = { windows.open(it); viewModel.closeStartMenu() })
                windows.state.windows.filter { !it.minimized }.forEach { window ->
                    val app = AppRegistry.find(window.appId)
                    if (app != null) {
                        val size = if (compact || window.maximized) Modifier.fillMaxSize() else Modifier.offset(x = workspaceWidth * window.bounds.x, y = workspaceHeight * window.bounds.y).width(workspaceWidth * window.bounds.width).height(workspaceHeight * window.bounds.height)
                        Surface(modifier = size.pointerInput(app.id, active) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type == PointerEventType.Press && active != app.id) windows.open(app.id)
                                }
                            }
                        }.padding(if (compact || window.maximized) 0.dp else 8.dp).border(1.dp, Violet, RoundedCornerShape(8.dp)).clickable { windows.open(app.id) }, color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(8.dp)) {
                            Column {
                                Row(Modifier.fillMaxWidth().height(52.dp).background(if (active == app.id) Color(0xFF4C4B83) else Color(0xFF343544)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("${app.icon}   ${app.name}", color = Color.White, modifier = Modifier.weight(1f).fillMaxHeight().combinedClickable(onClick = { windows.open(app.id) }, onDoubleClick = { if (!compact) windows.maximize(app.id) }).then(if (!compact && !window.maximized) Modifier.pointerInput(app.id, widthPx, heightPx) {
                                        detectDragGestures(onDragStart = { windows.open(app.id) }) { change, amount -> change.consume(); windows.move(app.id, amount.x / widthPx, amount.y / heightPx) }
                                    } else Modifier).padding(top = 14.dp))
                                    TextButton(onClick = { windows.minimize(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text("—", color = Color.White) }
                                    if (!compact) TextButton(onClick = { windows.maximize(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text(if (window.maximized) "❐" else "□", color = Color.White) }
                                    TextButton(onClick = { windows.close(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text("×", color = Color.White, fontSize = 22.sp) }
                                }
                                Box(Modifier.fillMaxWidth().weight(1f)) {
                                    when (app.id) { "calculator" -> CalculatorScreen(); "notes" -> NotesScreen(); "settings" -> SettingsScreen(preferences, settings); "files" -> FilesScreen(preferences, settings.folder); "web" -> WebWorkspace(); "documents" -> DocumentsScreen() }
                                    if (!compact && !window.maximized) Text("◢", color = Violet, modifier = Modifier.align(Alignment.BottomEnd).size(36.dp).pointerInput(app.id, widthPx, heightPx) {
                                        detectDragGestures(onDragStart = { windows.open(app.id) }) { change, amount -> change.consume(); windows.resize(app.id, amount.x / widthPx, amount.y / heightPx) }
                                    }.padding(8.dp))
                                }
                            }
                        }
                    }
                }
                if (menuOpen) {
                    Box(Modifier.fillMaxSize().clickable { viewModel.closeStartMenu() })
                    StartMenu(Modifier.align(Alignment.BottomStart).padding(8.dp).widthIn(max = 520.dp).fillMaxWidth(), settings, windows.recent, preferences::pin, onOpen = { windows.open(it); viewModel.closeStartMenu() })
                }
            }
            Taskbar(menuOpen, viewModel::toggleStartMenu, windows, settings.taskbarScale)
        }
    }
    }
}

@Composable
private fun DefaultWallpaper() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(brush = Brush.verticalGradient(listOf(Color(0xFF243D61), Color(0xFF6980A5), Color(0xFF9A9EB7))))
        drawCircle(Color(0x55DED5E8), radius = size.minDimension * .16f, center = Offset(size.width * .72f, size.height * .28f))
        val distant = Path().apply {
            moveTo(0f, size.height * .65f)
            cubicTo(size.width * .25f, size.height * .32f, size.width * .45f, size.height * .70f, size.width, size.height * .49f)
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        drawPath(distant, Color(0xFF445D70))
        val foreground = Path().apply {
            moveTo(0f, size.height * .79f)
            cubicTo(size.width * .35f, size.height * .47f, size.width * .58f, size.height * .91f, size.width, size.height * .66f)
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        drawPath(foreground, Color(0xFF2B4351))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopShortcuts(selected: String?, settings: DesktopPreferences, onSelect: (String) -> Unit, onLaunch: (String) -> Unit) {
    Column(Modifier.padding(start = 8.dp, top = 6.dp).width(96.dp * settings.iconScale).fillMaxHeight().verticalScroll(rememberScrollState())) {
        AppRegistry.apps.filter { it.desktopShortcut }.forEach { app ->
            Column(
                modifier = Modifier.fillMaxWidth().height(70.dp * settings.iconScale)
                    .background(if (selected == app.id) Color(0x775B6CA8) else Color.Transparent, RoundedCornerShape(4.dp))
                    .combinedClickable(onClickLabel = "Select ${app.name}", onClick = { onSelect(app.id) }, onDoubleClick = { onLaunch(app.id) })
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) { onLaunch(app.id); true } else false
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(Modifier.size(34.dp * settings.iconScale).background(Color(0xFF454D78), RoundedCornerShape(7.dp)).border(1.dp, Color(0xFF9EA9D0), RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                    Text(app.icon, color = Color.White, fontSize = 22.sp * settings.iconScale)
                }
                Text(app.name, color = Color.White, fontSize = 11.sp * settings.desktopTextScale, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Wallpaper(uri: String?) {
    val context = LocalContext.current
    if (uri?.startsWith("video:") == true) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val videoUri = remember(uri) { Uri.parse(uri.removePrefix("video:")) }
        val player = remember(uri) { mutableStateOf<VideoView?>(null) }
        // On decode failure nothing is drawn, so the static DefaultWallpaper behind this
        // layer remains visible instead of a black screen.
        var videoFailed by remember(uri) { mutableStateOf(false) }
        DisposableEffect(lifecycle, uri) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) { Lifecycle.Event.ON_RESUME -> player.value?.start(); Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> player.value?.pause(); else -> Unit }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer); player.value?.stopPlayback(); player.value = null }
        }
        if (!videoFailed) AndroidView(factory = { ctx -> VideoView(ctx).apply {
            setVideoURI(videoUri); tag = videoUri.toString()
            setOnPreparedListener { mp: MediaPlayer -> mp.isLooping = true; mp.setVolume(0f, 0f); start() }
            setOnErrorListener { _, _, _ -> videoFailed = true; true }
            player.value = this
        } }, modifier = Modifier.fillMaxSize(), update = { view -> if (view.tag != videoUri.toString()) { view.tag = videoUri.toString(); view.setVideoURI(videoUri) } })
        return
    }
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, uri) {
        value = if (uri == null) null else withContext(Dispatchers.IO) {
            try {
                val parsed = Uri.parse(uri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                context.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }?.asImageBitmap()
            } catch (_: Exception) { null }
        }
    }
    image?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

@Composable
private fun StartMenu(modifier: Modifier, settings: DesktopPreferences, recent: List<String>, onPin: (String, Boolean) -> Unit, onOpen: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var power by remember { mutableStateOf(false) }
    var launchError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    fun openExternal(intent: Intent) {
        try { context.startActivity(intent); launchError = null }
        catch (_: ActivityNotFoundException) { launchError = "No Android app is available for this action." }
        catch (_: SecurityException) { launchError = "Android did not permit this action." }
    }
    Surface(modifier.border(1.dp, Color(0xFF7784AE), RoundedCornerShape(6.dp)), shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Column(Modifier.heightIn(max = 360.dp)) {
            Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF404D78), Color(0xFF555384)))).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(Color(0xFF8292BD), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("◉", color = Color.White) }
                Spacer(Modifier.width(10.dp))
                Column { Text("OBLIVION OS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp); Text("Local workspace", color = Color(0xFFDEDDF0), fontSize = 11.sp) }
            }
            Row(Modifier.weight(1f, fill = false)) {
                Column(Modifier.weight(1f).padding(8.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(query, { query = it }, label = { Text("Search apps") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("ALL APPLICATIONS", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                    val results = AppRegistry.search(query)
                    if (results.isEmpty()) Text("No matching apps", modifier = Modifier.padding(8.dp), color = Muted)
                    results.forEach { app ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onOpen(app.id) }, modifier = Modifier.weight(1f).heightIn(min = 42.dp), contentPadding = PaddingValues(horizontal = 4.dp)) { Text("${app.icon}  ${app.name}", modifier = Modifier.fillMaxWidth(), maxLines = 1, fontSize = 14.sp * settings.menuTextScale) }
                            TextButton(onClick = { onPin(app.id, app.id !in settings.pins) }, contentPadding = PaddingValues(horizontal = 2.dp)) { Text(if (app.id in settings.pins) "Unpin" else "Pin", fontSize = 11.sp) }
                        }
                    }
                }
                Column(Modifier.width(150.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp).verticalScroll(rememberScrollState())) {
                    if (recent.isNotEmpty() && query.isBlank()) {
                        Text("RECENT", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                        recent.mapNotNull(AppRegistry::find).forEach { app ->
                            TextButton(onClick = { onOpen(app.id) }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("${app.icon}  ${app.name}", maxLines = 1) }
                        }
                        HorizontalDivider()
                    }
                    Text("PINNED", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                    AppRegistry.apps.filter { it.id in settings.pins }.forEach { app ->
                        TextButton(onClick = { onOpen(app.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), contentPadding = PaddingValues(horizontal = 4.dp)) { Text("${app.icon}  ${app.name}", maxLines = 1, fontSize = 14.sp * settings.menuTextScale) }
                    }
                    HorizontalDivider()
                    TextButton(onClick = { onOpen("files") }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("▣  Files") }
                    TextButton(onClick = { openExternal(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)) }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("◉  Browser") }
                    TextButton(onClick = { openExternal(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("↓  Downloads") }
                    TextButton(onClick = { openExternal(Intent(Settings.ACTION_SETTINGS)) }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("⚙  Android settings", maxLines = 1) }
                    launchError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Text("App & game discovery: not available", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { onOpen("settings") }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("⚙  Settings", fontSize = 14.sp * settings.menuTextScale) }
                    TextButton(onClick = { power = !power }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) { Text("⏻  Power", fontSize = 14.sp * settings.menuTextScale) }
                    if (power) Text("Use Android's device controls to power off or restart.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Taskbar(menuOpen: Boolean, toggle: () -> Unit, windows: WindowViewModel, scale: Float) {
    Row(Modifier.fillMaxWidth().height(52.dp).background(Brush.verticalGradient(listOf(Color(0xFF484E78), Color(0xFF24283D)))).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = toggle, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.height(44.dp), colors = ButtonDefaults.buttonColors(containerColor = if (menuOpen) Color(0xFF6860A3) else Color(0xFF514B83)), shape = RoundedCornerShape(6.dp)) { Text("◉  Start", color = Color.White) }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            windows.state.windows.forEach { window ->
                val app = AppRegistry.find(window.appId)
                if (app != null) TextButton(onClick = { windows.taskbarClick(app.id) }, modifier = Modifier.height(44.dp).widthIn(min = 48.dp, max = 135.dp).background(if (windows.state.activeId == app.id) Color(0xFF64639C) else Color(0xFF32374F), RoundedCornerShape(4.dp)), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("${app.icon}  ${app.name}", maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White, fontSize = 12.sp * scale)
                }
            }
        }
        Box(Modifier.background(Color(0xFF353F5C), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) { Clock() }
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay((60_000L - System.currentTimeMillis() % 60_000L).coerceAtLeast(1L)); now = ZonedDateTime.now() } }
    Column(horizontalAlignment = Alignment.End) {
        Text(now.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), color = Color.White, fontSize = 13.sp)
        Text(now.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), color = Muted, fontSize = 10.sp, maxLines = 1)
    }
}
