package com.oblivion.os.input

/** Cursor coordinates are local to the app window, not device-global coordinates. */
data class VirtualCursor(val x: Float, val y: Float) {
    fun move(dx: Float, dy: Float, width: Float, height: Float): VirtualCursor =
        VirtualCursor((x + dx).coerceIn(0f, (width - 1f).coerceAtLeast(0f)), (y + dy).coerceIn(0f, (height - 1f).coerceAtLeast(0f)))
}
