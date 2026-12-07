package com.oblivion.os.ui.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.ui.theme.Blue
import com.oblivion.os.ui.theme.Graphite
import com.oblivion.os.ui.theme.Muted
import com.oblivion.os.ui.theme.Panel
import com.oblivion.os.ui.theme.Violet
import com.oblivion.os.viewmodel.DesktopViewModel
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun DesktopScreen(viewModel: DesktopViewModel = viewModel()) {
    val menuOpen = viewModel.state.isStartMenuOpen
    BackHandler(enabled = menuOpen) { viewModel.closeStartMenu() }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onPreviewKeyEvent {
                if (menuOpen && it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                    viewModel.closeStartMenu(); true
                } else false
            }
            .background(Brush.linearGradient(listOf(Color(0xFF191927), Graphite, Color(0xFF171D2B))))
    ) {
        val compact = maxWidth < 420.dp || maxHeight < 400.dp
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.align(Alignment.TopStart).padding(if (compact) 20.dp else 32.dp)) {
                    BrandMark()
                    Spacer(Modifier.height(22.dp))
                    Text("YOUR WORKSPACE", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("A little more room\nto think.", color = Color(0xFFF2F0F8), fontSize = if (compact) 22.sp else 30.sp, lineHeight = if (compact) 28.sp else 38.sp, fontWeight = FontWeight.Medium)
                }
                if (!compact) {
                    Text("DESKTOP  /  01", modifier = Modifier.align(Alignment.BottomEnd).padding(32.dp), color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                }
                if (menuOpen) {
                    StartMenu(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 8.dp).widthIn(max = 320.dp).fillMaxWidth())
                }
            }
            Taskbar(menuOpen, viewModel::toggleStartMenu, compact)
        }
    }
}

@Composable
private fun BrandMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).border(1.dp, Violet, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(11.dp).border(2.dp, Blue, CircleShape))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text("OBLIVION OS", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Color.White)
            Text("BEYOND THE BOUNDARIES OF MOBILE.", fontSize = 8.sp, letterSpacing = 0.7.sp, color = Muted, maxLines = 1)
        }
    }
}

@Composable
private fun StartMenu(modifier: Modifier = Modifier) {
    Surface(modifier = modifier.border(1.dp, Color(0xFF454252), RoundedCornerShape(18.dp)), shape = RoundedCornerShape(18.dp), color = Panel, tonalElevation = 0.dp) {
        Column(Modifier.padding(20.dp)) {
            Text("OBLIVION OS", color = Violet, fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("Welcome to your desktop", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text("This is the foundation of your workspace. Built-in apps and windows are planned for future phases.", style = MaterialTheme.typography.bodyMedium, color = Muted)
            Spacer(Modifier.height(16.dp))
            Text("PHASE 0  ·  DESKTOP SHELL", color = Blue, fontSize = 10.sp, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun Taskbar(menuOpen: Boolean, onToggle: () -> Unit, compact: Boolean) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF171720)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.height(48.dp).border(1.dp, if (menuOpen) Violet else Color(0xFF454252), RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = if (menuOpen) "Close Start menu" else "Open Start menu", onClick = onToggle)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(14.dp).border(2.dp, Violet, CircleShape))
            Spacer(Modifier.width(9.dp))
            Text("Start", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.weight(1f))
        if (!compact) {
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 20.dp)) {
                Text("OBLIVION OS", color = Color(0xFFE0DDEA), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("DESKTOP SHELL", color = Muted, fontSize = 9.sp)
            }
        }
        Clock()
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Wake at the next minute boundary rather than animating continuously.
            delay((60_000L - System.currentTimeMillis() % 60_000L).coerceAtLeast(1L))
            now = ZonedDateTime.now()
        }
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(now.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(now.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)), color = Muted, fontSize = 10.sp, maxLines = 1)
    }
}
