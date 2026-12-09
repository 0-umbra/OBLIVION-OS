package com.oblivion.os.apps

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.oblivion.os.controlstudio.CONTROL_ACTIONS
import com.oblivion.os.controlstudio.ControlItem
import com.oblivion.os.controlstudio.ControlLayout
import com.oblivion.os.controlstudio.ControlPresets
import com.oblivion.os.controlstudio.ControlProfiles
import com.oblivion.os.controlstudio.LayoutHistory
import com.oblivion.os.controlstudio.MAX_CONTROLS
import com.oblivion.os.controlstudio.MAX_LAYOUT_JSON
import com.oblivion.os.controlstudio.MAX_PROFILE_NAME
import com.oblivion.os.controlstudio.isBrowserAction
import kotlin.math.roundToInt

/** A pending canvas edit: any null field keeps the control's current value. */
private data class CanvasUpdate(val id: Int, val x: Float? = null, val y: Float? = null, val width: Float? = null, val height: Float? = null)

/**
 * OBLIVION Control Studio editor dialog.
 *
 * - Interactive preview canvas: tap to select, long-press to multi-select, drag to move
 *   (group-aware), corner handle to resize the single selected control.
 * - Add, duplicate and delete controls; per-control styling, keybind and dimensions.
 * - Undo/redo over [LayoutHistory]; Save / Cancel / Reset semantics owned by the caller.
 * - The dialog is full-bleed so no gesture can fall through to the desktop or the
 *   virtual-mouse overlay underneath it.
 */
@Composable
fun ControlStudioDialog(
    initialLayoutJson: String,
    profileNames: Set<String>,
    onReset: () -> Unit,
    onSave: (String) -> Unit,
    onSavePreset: (name: String, layoutJson: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var layout by remember(initialLayoutJson) { mutableStateOf(ControlLayout.parse(initialLayoutJson)) }
    val history = remember(initialLayoutJson) { LayoutHistory().also { it.seed(ControlLayout.parse(initialLayoutJson).toJsonString()) } }
    var canUndo by remember { mutableStateOf(history.canUndo) }
    var canRedo by remember { mutableStateOf(history.canRedo) }
    var selectedIds by remember { mutableStateOf(layout.items.take(1).map { it.id }.toSet()) }
    var savePresetOpen by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }

    fun refreshHistory() { canUndo = history.canUndo; canRedo = history.canRedo }

    fun setLayout(next: ControlLayout, continuous: Boolean = false) {
        if (next == layout) return
        val json = next.toJsonString()
        if (continuous) { history.beginGesture(); history.update(json) } else { history.commit(json) }
        layout = next
        refreshHistory()
    }

    fun endGesture() { history.endGesture(); refreshHistory() }

    fun undo() { history.undo()?.let { layout = ControlLayout.parse(it) }; selectedIds = selectedIds.filter { id -> layout.items.any { it.id == id } }.toSet(); refreshHistory() }
    fun redo() { history.redo()?.let { layout = ControlLayout.parse(it) }; selectedIds = selectedIds.filter { id -> layout.items.any { it.id == id } }.toSet(); refreshHistory() }

    fun resetToSeed() {
        val parsed = ControlLayout.parse(initialLayoutJson)
        layout = parsed
        history.seed(parsed.toJsonString())
        refreshHistory()
        selectedIds = parsed.items.take(1).map { it.id }.toSet()
        notice = null
    }

    fun cancelEditing() {
        resetToSeed()
        onDismiss()
    }

    fun applyUpdates(updates: List<CanvasUpdate>) {
        if (updates.isEmpty()) return
        val byId = updates.associateBy { it.id }
        setLayout(layout.copy(items = layout.items.map { item ->
            byId[item.id]?.let { u ->
                item.copy(
                    x = u.x ?: item.x, y = u.y ?: item.y,
                    width = u.width ?: item.width, height = u.height ?: item.height,
                )
            } ?: item
        }), continuous = true)
    }

    fun addControl() {
        if (layout.items.size >= MAX_CONTROLS) { notice = "The limit of $MAX_CONTROLS controls has been reached."; return }
        val id = layout.nextId()
        setLayout(layout.addItem(ControlItem(
            id = id, name = "New Button", label = "NEW", action = "key",
            keyCode = android.view.KeyEvent.KEYCODE_SPACE,
            x = .5f, y = .5f, width = 1f, height = 1f, size = 1f, opacity = 1f,
            fill = "#282D41", border = "#A99AE8", text = "#F0F0F2",
            borderWidth = 1.5f, radius = 8f, fontSize = 13f, visible = true,
        )))
        selectedIds = setOf(id)
        notice = null
    }

    fun duplicateSelected() {
        val targets = layout.items.filter { it.id in selectedIds }
        if (targets.isEmpty()) { notice = "Select controls to duplicate first."; return }
        var next = layout
        val newIds = mutableListOf<Int>()
        for (item in targets) {
            if (next.items.size >= MAX_CONTROLS) break
            val id = next.nextId()
            next = next.addItem(item.copy(
                id = id,
                name = (item.name + " copy").take(MAX_PROFILE_NAME),
                x = if (item.x < 0f) item.x else (item.x + .04f).coerceAtMost(1f),
                y = if (item.y < 0f) item.y else (item.y + .04f).coerceAtMost(1f),
            ))
            newIds += id
        }
        if (newIds.isEmpty()) { notice = "The limit of $MAX_CONTROLS controls has been reached."; return }
        setLayout(next)
        selectedIds = newIds.toSet()
        notice = null
    }

    fun deleteSelected() {
        val targets = layout.items.filter { it.id in selectedIds }
        if (targets.isEmpty()) { notice = "Select controls to delete first."; return }
        setLayout(layout.copy(items = layout.items.filterNot { it.id in selectedIds }))
        selectedIds = emptySet()
        notice = null
    }

    // Full-bleed dialog: the window covers the whole screen, so no editor gesture can
    // reach the desktop, windows, or the virtual-mouse overlay underneath.
    Dialog(onDismissRequest = ::cancelEditing, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Text("OBLIVION Control Studio", style = MaterialTheme.typography.titleLarge)
                Text("Tap to select · long-press for multi-select · drag to move · corner handle to resize. Keybinds are dispatched to OBLIVION's active workspace only; browser actions drive the Web Workspace while it is open.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::undo, enabled = canUndo) { Text("Undo") }
                    TextButton(onClick = ::redo, enabled = canRedo) { Text("Redo") }
                    OutlinedButton(onClick = ::addControl, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("+ Add (${layout.items.size}/$MAX_CONTROLS)") }
                    OutlinedButton(onClick = ::duplicateSelected, enabled = selectedIds.isNotEmpty(), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Duplicate") }
                    OutlinedButton(onClick = ::deleteSelected, enabled = selectedIds.isNotEmpty(), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Presets:", style = MaterialTheme.typography.labelMedium)
                    ControlPresets.names.forEach { name ->
                        TextButton(onClick = { setLayout(ControlPresets.builtin(name)); selectedIds = layout.items.take(1).map { it.id }.toSet(); notice = null }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(name) }
                    }
                    TextButton(onClick = { presetName = ""; savePresetOpen = true }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Save as profile") }
                }
                Text("Presets act only inside OBLIVION OS (for example in the Web Workspace); external Android games and apps cannot be controlled.", style = MaterialTheme.typography.labelSmall)
                ControlLayoutCanvas(
                    layout = layout,
                    selectedIds = selectedIds,
                    onTap = { id -> selectedIds = if (id == null) emptySet() else setOf(id) },
                    onToggle = { id -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id },
                    onUpdate = ::applyUpdates,
                    onGestureStart = { history.beginGesture(); refreshHistory() },
                    onGestureEnd = ::endGesture,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Preview: ${selectedIds.size} selected. Drag the bottom-right handle to resize.", style = MaterialTheme.typography.labelSmall)
                    if (selectedIds.size > 1) Text("Group move · duplicate · delete", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                notice?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    layout.items.forEach { item ->
                        key(item.id) {
                            ControlCard(
                                item = item,
                                selected = item.id in selectedIds,
                                onSelect = { selectedIds = setOf(item.id) },
                                onChange = { next -> setLayout(layout.withItem(item.id) { next }) },
                                onContinuousChange = { next -> setLayout(layout.withItem(item.id) { next }, continuous = true) },
                                onEndContinuous = ::endGesture,
                                onDuplicate = {
                                    if (layout.items.size >= MAX_CONTROLS) {
                                        notice = "The limit of $MAX_CONTROLS controls has been reached."
                                    } else {
                                        val newId = layout.nextId()
                                        setLayout(layout.addItem(item.copy(
                                            id = newId,
                                            name = (item.name + " copy").take(MAX_PROFILE_NAME),
                                            x = if (item.x < 0f) item.x else (item.x + .04f).coerceAtMost(1f),
                                            y = if (item.y < 0f) item.y else (item.y + .04f).coerceAtMost(1f),
                                        )))
                                        selectedIds = setOf(newId)
                                        notice = null
                                    }
                                },
                                onDelete = {
                                    setLayout(layout.withoutItem(item.id))
                                    selectedIds = selectedIds - item.id
                                    notice = null
                                },
                            )
                        }
                    }
                    if (layout.items.isEmpty()) Text("No controls. Add one, or load a preset.", style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::resetToSeed) { Text("Discard draft") }
                    TextButton(onClick = { onReset(); cancelEditing() }) { Text("Reset") }
                    TextButton(onClick = ::cancelEditing) { Text("Cancel") }
                    Button(onClick = {
                        val json = layout.toJsonString()
                        if (json.length > MAX_LAYOUT_JSON) { notice = "This layout is too large to save."; return@Button }
                        onSave(json)
                        onDismiss()
                    }) { Text("Save layout") }
                }
            }
        }
    }
    if (savePresetOpen) AlertDialog(
        onDismissRequest = { savePresetOpen = false },
        title = { Text("Save as profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = presetName, onValueChange = { presetName = it.take(MAX_PROFILE_NAME) }, label = { Text("Profile name") }, singleLine = true)
                Text("Profiles are saved on this device and can be applied, duplicated, renamed, imported and exported.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = {
            if (presetName.isNotBlank()) {
                onSavePreset(ControlProfiles.uniqueName(profileNames, presetName), layout.toJsonString())
                savePresetOpen = false
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { savePresetOpen = false }) { Text("Cancel") } },
    )
}

/**
 * Drag-and-drop preview of the control layout. Position math mirrors the overlay
 * renderer exactly: explicit x/y are normalized against the space left by the control's
 * own size (`px = norm * (dimension - size)`), so a layout saved from this canvas renders
 * identically relative to the screen on any display. Auto-positioned (negative) controls
 * stack against the right edge until moved or resized.
 */
@Composable
private fun ControlLayoutCanvas(
    layout: ControlLayout,
    selectedIds: Set<Int>,
    onTap: (Int?) -> Unit,
    onToggle: (Int) -> Unit,
    onUpdate: (List<CanvasUpdate>) -> Unit,
    onGestureStart: () -> Unit,
    onGestureEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val basePx = with(density) { 46.dp.toPx() }
    val marginPx = with(density) { 8.dp.toPx() }
    val spacingPx = with(density) { 4.dp.toPx() }
    val handlePx = with(density) { 18.dp.toPx() }
    val handleTouchPx = with(density) { 26.dp.toPx() }
    val latestItems by rememberUpdatedState(layout.items)
    val latestSelected by rememberUpdatedState(selectedIds)
    val latestTap by rememberUpdatedState(onTap)
    val latestToggle by rememberUpdatedState(onToggle)
    val latestUpdate by rememberUpdatedState(onUpdate)
    val latestGestureStart by rememberUpdatedState(onGestureStart)
    val latestGestureEnd by rememberUpdatedState(onGestureEnd)
    var dragMode by remember { mutableStateOf(DragMode.NONE) }
    var dragTargetIds by remember { mutableStateOf(setOf<Int>()) }
    var dragResizeId by remember { mutableStateOf<Int?>(null) }

    fun rects(items: List<ControlItem>, width: Float, height: Float): List<Pair<ControlItem, Rect>> {
        if (items.isEmpty()) return emptyList()
        val totalHeight = items.sumOf { (it.size * it.height * basePx).toDouble() }.toFloat() + spacingPx * (items.size - 1).coerceAtLeast(0)
        val stackTop = (height - totalHeight - marginPx).coerceAtLeast(marginPx)
        val side0 = items[0].size * basePx
        val stackLeft = width - side0 - marginPx
        var cursorTop = stackTop
        val result = ArrayList<Pair<ControlItem, Rect>>(items.size)
        for (item in items) {
            val side = item.size * basePx
            val controlWidth = side * item.width
            val controlHeight = side * item.height
            val left = if (item.x >= 0f) item.x * (width - controlWidth).coerceAtLeast(0f) else stackLeft
            val top = if (item.y >= 0f) item.y * (height - controlHeight).coerceAtLeast(0f) else cursorTop.coerceIn(0f, (height - controlHeight).coerceAtLeast(0f))
            cursorTop += controlHeight + spacingPx
            if (item.visible) result.add(item to Rect(left, top, left + controlWidth, top + controlHeight))
        }
        return result
    }

    fun handleRect(rect: Rect): Rect = Rect(rect.right - handlePx, rect.bottom - handlePx, rect.right, rect.bottom)

    fun hit(items: List<ControlItem>, width: Float, height: Float, x: Float, y: Float): ControlItem? =
        rects(items, width, height).lastOrNull { it.second.contains(Offset(x, y)) }?.first

    Canvas(
        modifier
            .fillMaxWidth()
            .height(210.dp)
            .background(Color(0xFF14161F), RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val items = latestItems
                        val found = hit(items, size.width.toFloat(), size.height.toFloat(), offset.x, offset.y)
                        latestTap(found?.id)
                    },
                    onLongPress = { offset ->
                        val items = latestItems
                        val found = hit(items, size.width.toFloat(), size.height.toFloat(), offset.x, offset.y)
                        if (found != null) latestToggle(found.id)
                    },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val items = latestItems
                        val found = hit(items, size.width.toFloat(), size.height.toFloat(), offset.x, offset.y)
                        if (found == null) {
                            dragMode = DragMode.NONE
                            return@detectDragGestures
                        }
                        val selected = latestSelected
                        if (found.id !in selected) latestTap(found.id)
                        val rect = rects(items, size.width.toFloat(), size.height.toFloat())
                            .firstOrNull { it.first.id == found.id }?.second ?: return@detectDragGestures
                        val singleSelected = selected.size == 1 && found.id in selected
                        dragResizeId = if (singleSelected && handleRect(rect).inflate(handleTouchPx - handlePx).contains(offset)) found.id else null
                        dragMode = if (dragResizeId != null) DragMode.RESIZE else DragMode.MOVE
                        dragTargetIds = if (dragMode == DragMode.MOVE) {
                            if (found.id in selected) selected else setOf(found.id)
                        } else setOf(found.id)
                        latestGestureStart()
                    },
                    onDrag = { change, amount ->
                        if (dragMode == DragMode.NONE) return@detectDragGestures
                        change.consume()
                        val items = latestItems
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        if (dragMode == DragMode.RESIZE) {
                            val id = dragResizeId ?: return@detectDragGestures
                            val entry = rects(items, width, height).firstOrNull { it.first.id == id } ?: return@detectDragGestures
                            val item = entry.first
                            val rect = entry.second
                            val side = item.size * basePx
                            val newWidthMult = ((rect.width + amount.x) / side).coerceIn(.55f, 2.2f)
                            val newHeightMult = ((rect.height + amount.y) / side).coerceIn(.55f, 2.2f)
                            val newWidth = newWidthMult * side
                            val newHeight = newHeightMult * side
                            // Keep the top-left corner fixed while resizing.
                            val normX = (rect.left / (width - newWidth).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val normY = (rect.top / (height - newHeight).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            latestUpdate(listOf(CanvasUpdate(id, x = normX, y = normY, width = newWidthMult, height = newHeightMult)))
                        } else {
                            val updates = rects(items, width, height)
                                .filter { it.first.id in dragTargetIds }
                                .map { (item, rect) ->
                                    val normX = ((rect.left + amount.x) / (width - rect.width).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    val normY = ((rect.top + amount.y) / (height - rect.height).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    CanvasUpdate(item.id, x = normX, y = normY)
                                }
                            if (updates.isNotEmpty()) latestUpdate(updates)
                        }
                    },
                    onDragEnd = { dragMode = DragMode.NONE; dragTargetIds = emptySet(); dragResizeId = null; latestGestureEnd() },
                    onDragCancel = { dragMode = DragMode.NONE; dragTargetIds = emptySet(); dragResizeId = null; latestGestureEnd() },
                )
            },
    ) {
        val items = latestItems
        val selected = latestSelected
        val placed = rects(items, size.width, size.height)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        for ((item, rect) in placed) {
            val alpha = (item.opacity * 255).toInt().coerceIn(0, 255)
            val fill = runCatching { android.graphics.Color.parseColor(item.fill) }.getOrDefault(android.graphics.Color.rgb(40, 45, 65))
            val border = runCatching { android.graphics.Color.parseColor(item.border) }.getOrDefault(android.graphics.Color.rgb(169, 154, 232))
            val textColor = runCatching { android.graphics.Color.parseColor(item.text) }.getOrDefault(android.graphics.Color.rgb(240, 240, 242))
            val radius = CornerRadius(item.radius.dp.toPx(), item.radius.dp.toPx())
            drawRoundRect(
                color = Color(android.graphics.Color.argb(alpha, android.graphics.Color.red(fill), android.graphics.Color.green(fill), android.graphics.Color.blue(fill))),
                topLeft = rect.topLeft, size = rect.size, cornerRadius = radius,
            )
            if (item.borderWidth > 0f) {
                drawRoundRect(
                    color = Color(android.graphics.Color.argb(alpha, android.graphics.Color.red(border), android.graphics.Color.green(border), android.graphics.Color.blue(border))),
                    topLeft = rect.topLeft, size = rect.size, cornerRadius = radius,
                    style = Stroke(width = item.borderWidth.dp.toPx()),
                )
            }
            if (item.id in selected) {
                drawRoundRect(
                    color = Color(0xFFA99AE8), topLeft = rect.topLeft, size = rect.size, cornerRadius = radius,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            labelPaint.textSize = item.fontSize.dp.toPx()
            labelPaint.color = textColor
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawText(
                    item.label.take(10),
                    rect.center.x,
                    rect.center.y - (labelPaint.ascent() + labelPaint.descent()) / 2,
                    labelPaint,
                )
            }
        }
        // Resize handle: shown only for a single selected control.
        if (selected.size == 1) {
            placed.firstOrNull { it.first.id in selected }?.let { (_, rect) ->
                val handle = handleRect(rect)
                drawRect(color = Color(0xFFA99AE8), topLeft = handle.topLeft, size = Size(handlePx, handlePx))
                drawRect(color = Color.White, topLeft = handle.topLeft, size = Size(handlePx, handlePx), style = Stroke(width = 1.5.dp.toPx()))
            }
        }
        if (placed.isEmpty()) {
            drawIntoCanvas { canvas ->
                labelPaint.textSize = 12.dp.toPx()
                labelPaint.color = android.graphics.Color.rgb(140, 140, 150)
                canvas.nativeCanvas.drawText("No visible controls", size.width / 2f, size.height / 2f, labelPaint)
            }
        }
    }
}

private enum class DragMode { NONE, MOVE, RESIZE }

@Composable
private fun ControlCard(
    item: ControlItem,
    selected: Boolean,
    onSelect: () -> Unit,
    onChange: (ControlItem) -> Unit,
    onContinuousChange: (ControlItem) -> Unit,
    onEndContinuous: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth().clickable { onSelect() },
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Switch(checked = item.visible, onCheckedChange = { onChange(item.copy(visible = it)) })
                TextButton(onClick = onDuplicate, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Duplicate") }
                TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Delete") }
            }
            OutlinedTextField(value = item.name, onValueChange = { onChange(item.copy(name = it.take(MAX_PROFILE_NAME))) }, label = { Text("Control name") }, singleLine = true)
            OutlinedTextField(value = item.label, onValueChange = { onChange(item.copy(label = it.take(10))) }, label = { Text("Displayed button label") }, singleLine = true)
            Text("Action", style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CONTROL_ACTIONS.filter { !isBrowserAction(it) }.forEach { action ->
                    TextButton(onClick = { onChange(item.copy(action = action)) }, enabled = item.action != action) { Text(action) }
                }
            }
            Text("Browser actions (Web Workspace)", style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CONTROL_ACTIONS.filter { isBrowserAction(it) }.forEach { action ->
                    TextButton(onClick = { onChange(item.copy(action = action)) }, enabled = item.action != action) { Text(action.removePrefix("browser_")) }
                }
            }
            Text("Keybind", style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    "Space" to android.view.KeyEvent.KEYCODE_SPACE, "E" to android.view.KeyEvent.KEYCODE_E,
                    "F" to android.view.KeyEvent.KEYCODE_F, "Ctrl" to android.view.KeyEvent.KEYCODE_CTRL_LEFT,
                    "Shift" to android.view.KeyEvent.KEYCODE_SHIFT_LEFT, "Esc" to android.view.KeyEvent.KEYCODE_ESCAPE,
                    "Tab" to android.view.KeyEvent.KEYCODE_TAB, "Enter" to android.view.KeyEvent.KEYCODE_ENTER,
                ).forEach { (label, code) ->
                    TextButton(onClick = { onChange(item.copy(action = "key", keyCode = code)) }, enabled = !(item.action == "key" && item.keyCode == code)) { Text(label) }
                }
            }
            OutlinedTextField(
                value = item.keyCode.toString(),
                onValueChange = { raw -> raw.toIntOrNull()?.let { code -> onChange(item.copy(action = "key", keyCode = code.coerceIn(0, 4096))) } },
                label = { Text("Android key code (advanced)") }, singleLine = true,
                enabled = item.action == "key",
            )
            ColourField("Background colour", item.fill, onChange = { onChange(item.copy(fill = it)) }, onContinuousChange = { onContinuousChange(item.copy(fill = it)) }, onEndContinuous = onEndContinuous)
            ColourField("Border colour", item.border, onChange = { onChange(item.copy(border = it)) }, onContinuousChange = { onContinuousChange(item.copy(border = it)) }, onEndContinuous = onEndContinuous)
            ColourField("Text colour", item.text, onChange = { onChange(item.copy(text = it)) }, onContinuousChange = { onContinuousChange(item.copy(text = it)) }, onEndContinuous = onEndContinuous)
            if (item.x >= 0f) {
                Text("Horizontal position"); Slider(item.x, { onContinuousChange(item.copy(x = it)) }, onValueChangeFinished = onEndContinuous, valueRange = 0f..1f)
                Text("Vertical position"); Slider(item.y, { onContinuousChange(item.copy(y = it)) }, onValueChangeFinished = onEndContinuous, valueRange = 0f..1f)
            } else {
                Text("Position: stacked (auto). Drag this control on the preview to place it.", style = MaterialTheme.typography.labelSmall)
            }
            Text("Width"); Slider(item.width, { onContinuousChange(item.copy(width = it)) }, onValueChangeFinished = onEndContinuous, valueRange = .55f..2.2f)
            Text("Height"); Slider(item.height, { onContinuousChange(item.copy(height = it)) }, onValueChangeFinished = onEndContinuous, valueRange = .55f..2.2f)
            Text("Opacity"); Slider(item.opacity, { onContinuousChange(item.copy(opacity = it)) }, onValueChangeFinished = onEndContinuous, valueRange = .1f..1f)
            Text("Border thickness"); Slider(item.borderWidth, { onContinuousChange(item.copy(borderWidth = it)) }, onValueChangeFinished = onEndContinuous, valueRange = 0f..6f)
            Text("Corner radius"); Slider(item.radius, { onContinuousChange(item.copy(radius = it)) }, onValueChangeFinished = onEndContinuous, valueRange = 0f..24f)
            Text("Label size"); Slider(item.fontSize, { onContinuousChange(item.copy(fontSize = it)) }, onValueChangeFinished = onEndContinuous, valueRange = 8f..24f)
        }
    }
}
