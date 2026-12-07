package com.oblivion.os.ui.desktop

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import com.oblivion.os.data.DesktopPreferences
import com.oblivion.os.viewmodel.PreferencesViewModel
import com.oblivion.os.ui.theme.*
import com.oblivion.os.viewmodel.DesktopViewModel
import com.oblivion.os.viewmodel.WindowViewModel
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun DesktopScreen(preferences: PreferencesViewModel, settings: DesktopPreferences, viewModel: DesktopViewModel = viewModel(), windows: WindowViewModel = viewModel()) {
    val menuOpen = viewModel.state.isStartMenuOpen
    val active = windows.state.activeId
    BackHandler(enabled = menuOpen || active != null) {
        if (menuOpen) viewModel.closeStartMenu() else active?.let(windows::minimize)
    }
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && (menuOpen || active != null)) {
            if (menuOpen) viewModel.closeStartMenu() else active?.let(windows::minimize)
            true
        } else false
    }.background(Brush.linearGradient(listOf(Color(0xFF202133), Graphite, Color(0xFF182333))))) {
        val compact = maxWidth < 600.dp
        val workspaceWidth = maxWidth
        val workspaceHeight = (maxHeight - 64.dp).coerceAtLeast(1.dp)
        val density = LocalDensity.current
        val widthPx = with(density) { workspaceWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { workspaceHeight.toPx() }.coerceAtLeast(1f)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Wallpaper(settings.wallpaper)
                Column(Modifier.align(Alignment.TopStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("OBLIVION OS", color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 13.sp)
                    AppRegistry.apps.forEach { app ->
                        TextButton(onClick = { windows.open(app.id); viewModel.closeStartMenu() }, modifier = Modifier.widthIn(min = 96.dp).heightIn(min = 48.dp)) {
                            Text("${app.icon}  ${app.name}")
                        }
                    }
                }
                windows.state.windows.filter { !it.minimized }.forEach { window ->
                    val app = AppRegistry.find(window.appId)
                    if (app != null) {
                        val size = if (compact || window.maximized) Modifier.fillMaxSize() else Modifier.offset(x = workspaceWidth * window.bounds.x, y = workspaceHeight * window.bounds.y).width(workspaceWidth * window.bounds.width).height(workspaceHeight * window.bounds.height)
                        Surface(modifier = size.padding(if (compact || window.maximized) 0.dp else 8.dp).border(1.dp, Violet, RoundedCornerShape(8.dp)).clickable { windows.open(app.id) }, color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(8.dp)) {
                            Column {
                                Row(Modifier.fillMaxWidth().height(52.dp).background(Color(0xFF282A37)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("${app.icon}   ${app.name}", color = Color.White, modifier = Modifier.weight(1f).fillMaxHeight().then(if (!compact && !window.maximized) Modifier.pointerInput(app.id, widthPx, heightPx) {
                                        detectDragGestures(onDragStart = { windows.open(app.id) }) { change, amount -> change.consume(); windows.move(app.id, amount.x / widthPx, amount.y / heightPx) }
                                    } else Modifier).padding(top = 14.dp))
                                    TextButton(onClick = { windows.minimize(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text("—") }
                                    if (!compact) TextButton(onClick = { windows.maximize(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text(if (window.maximized) "❐" else "□") }
                                    TextButton(onClick = { windows.close(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text("×", fontSize = 22.sp) }
                                }
                                Box(Modifier.weight(1f)) {
                                    when (app.id) { "calculator" -> CalculatorScreen(); "notes" -> NotesScreen(); "settings" -> SettingsScreen(preferences, settings); "files" -> FilesScreen(preferences, settings.folder) }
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
                    StartMenu(Modifier.align(Alignment.BottomStart).padding(8.dp).widthIn(max = 520.dp).fillMaxWidth(), settings, preferences::pin, onOpen = { windows.open(it); viewModel.closeStartMenu() })
                }
            }
            Taskbar(menuOpen, viewModel::toggleStartMenu, windows)
        }
    }
}

@Composable
private fun Wallpaper(uri: String?) {
    val context = LocalContext.current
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
private fun StartMenu(modifier: Modifier, settings: DesktopPreferences, onPin: (String, Boolean) -> Unit, onOpen: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var power by remember { mutableStateOf(false) }
    Surface(modifier.border(1.dp, Color(0xFF535366), RoundedCornerShape(12.dp)), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.heightIn(max = 480.dp)) {
            Column(Modifier.width(if (expanded) 120.dp else 52.dp).padding(vertical = 8.dp)) {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(if (expanded) "‹  Collapse" else "☰") }
                Text(if (expanded) "  Local user" else "  ◉", modifier = Modifier.height(48.dp))
                TextButton(onClick = { onOpen("settings") }, contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(if (expanded) "⚙  Settings" else "⚙") }
                TextButton(onClick = { power = !power }, contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(if (expanded) "⏻  Power" else "⏻") }
            }
            Column(Modifier.weight(1f).padding(8.dp).verticalScroll(rememberScrollState())) {
                Text("OBLIVION OS", color = Violet, fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                if (power) Text("Device power controls are managed by Android.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(query, { query = it }, label = { Text("Search apps") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("APPLICATIONS", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                val results = AppRegistry.search(query)
                if (results.isEmpty()) Text("No matching apps", modifier = Modifier.padding(vertical = 16.dp), color = Muted)
                results.forEach { app ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onOpen(app.id) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) { Text("${app.icon}  ${app.name}", modifier = Modifier.fillMaxWidth()) }
                        TextButton(onClick = { onPin(app.id, app.id !in settings.pins) }, contentPadding = PaddingValues(horizontal = 2.dp)) { Text(if (app.id in settings.pins) "Unpin" else "Pin", fontSize = 11.sp) }
                    }
                }
                if (query.isBlank()) {
                    Text("PINNED", color = Muted, fontSize = 11.sp)
                    AppRegistry.apps.filter { it.id in settings.pins }.forEach { app ->
                        OutlinedButton(onClick = { onOpen(app.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("${app.icon}  ${app.name}") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Taskbar(menuOpen: Boolean, toggle: () -> Unit, windows: WindowViewModel) {
    Row(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF171720)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = toggle, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.height(48.dp)) { Text(if (menuOpen) "× Start" else "◉ Start") }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            windows.state.windows.forEach { window ->
                val app = AppRegistry.find(window.appId)
                if (app != null) TextButton(onClick = { if (windows.state.activeId == app.id && !window.minimized) windows.minimize(app.id) else windows.open(app.id) }, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) {
                    Text(app.icon, color = if (windows.state.activeId == app.id) Violet else Muted, fontSize = 22.sp)
                }
            }
        }
        Clock()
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
