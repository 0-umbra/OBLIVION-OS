package com.oblivion.os.ui.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.oblivion.os.ui.theme.*
import com.oblivion.os.viewmodel.DesktopViewModel
import com.oblivion.os.viewmodel.WindowViewModel
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun DesktopScreen(viewModel: DesktopViewModel = viewModel(), windows: WindowViewModel = viewModel()) {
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
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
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
                        val size = if (compact || window.maximized) Modifier.fillMaxSize() else Modifier.fillMaxWidth(.72f).fillMaxHeight(.85f).align(Alignment.Center)
                        Surface(modifier = size.padding(if (compact || window.maximized) 0.dp else 8.dp).border(1.dp, Violet, RoundedCornerShape(8.dp)).clickable { windows.open(app.id) }, color = Panel, shape = RoundedCornerShape(8.dp)) {
                            Column {
                                Row(Modifier.fillMaxWidth().height(52.dp).background(Color(0xFF282A37)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("${app.icon}   ${app.name}", color = Color.White, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { windows.minimize(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text("—") }
                                    if (!compact) TextButton(onClick = { windows.maximize(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text(if (window.maximized) "❐" else "□") }
                                    TextButton(onClick = { windows.close(app.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) { Text("×", fontSize = 22.sp) }
                                }
                                when (app.id) { "calculator" -> CalculatorScreen(); "notes" -> NotesScreen() }
                            }
                        }
                    }
                }
                if (menuOpen) {
                    Box(Modifier.fillMaxSize().clickable { viewModel.closeStartMenu() })
                    StartMenu(Modifier.align(Alignment.BottomStart).padding(8.dp).widthIn(max = 420.dp).fillMaxWidth(), onOpen = { windows.open(it); viewModel.closeStartMenu() })
                }
            }
            Taskbar(menuOpen, viewModel::toggleStartMenu, windows)
        }
    }
}

@Composable
private fun StartMenu(modifier: Modifier, onOpen: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    Surface(modifier.border(1.dp, Color(0xFF535366), RoundedCornerShape(12.dp)), shape = RoundedCornerShape(12.dp), color = Panel) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("OBLIVION OS", color = Violet, fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(query, { query = it }, label = { Text("Search apps") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Text("APPLICATIONS", color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
            val results = AppRegistry.search(query)
            if (results.isEmpty()) Text("No matching apps", modifier = Modifier.padding(vertical = 16.dp), color = Muted)
            results.forEach { app ->
                TextButton(onClick = { onOpen(app.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("${app.icon}    ${app.name}  ·  ${app.category}", modifier = Modifier.fillMaxWidth()) }
            }
            if (query.isBlank()) {
                Text("PINNED", color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
                AppRegistry.apps.filter { it.pinnedByDefault }.forEach { app ->
                    OutlinedButton(onClick = { onOpen(app.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("${app.icon}  ${app.name}") }
                }
            }
        }
    }
}

@Composable
private fun Taskbar(menuOpen: Boolean, toggle: () -> Unit, windows: WindowViewModel) {
    Row(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF171720)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = toggle, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.height(48.dp)) { Text(if (menuOpen) "× Start" else "◉ Start") }
        windows.state.windows.forEach { window ->
            val app = AppRegistry.find(window.appId)
            if (app != null) TextButton(onClick = { if (windows.state.activeId == app.id && !window.minimized) windows.minimize(app.id) else windows.open(app.id) }, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) {
                Text(app.icon, color = if (windows.state.activeId == app.id) Violet else Muted, fontSize = 22.sp)
            }
        }
        Spacer(Modifier.weight(1f))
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
