package com.oblivion.os.controlstudio

/**
 * Bounded snapshot history backing the Control Studio editor's Undo and Redo.
 *
 * - [commit] records a discrete change (add, delete, field edit, preset load).
 * - [beginGesture]/[update]/[endGesture] collapse a continuous change (drag or slider
 *   sweep) into a single undo step, so undoing a drag moves the control back to where
 *   the gesture started instead of frame by frame.
 *
 * Pure Kotlin: state is plain, so tests drive it directly. The editor mirrors [canUndo]
 * and [canRedo] into Compose state after every operation.
 */
class LayoutHistory(private val limit: Int = DEFAULT_LIMIT) {

    private val past = ArrayDeque<String>()
    private val future = ArrayDeque<String>()
    private var gestureOpen = false
    private var gestureRecorded = false

    var present: String = ""
        private set

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Starts a fresh history at [state]; clears undo and redo. */
    fun seed(state: String) {
        past.clear()
        future.clear()
        present = state
        gestureOpen = false
        gestureRecorded = false
    }

    /** Records [next] as a discrete change, clearing the redo stack. */
    fun commit(next: String) {
        if (next == present) return
        if (gestureOpen) endGesture()
        pushBoundary()
        present = next
        future.clear()
    }

    /**
     * Opens one undo boundary for a continuous gesture; no-op if already open. The
     * boundary is only recorded once the gesture actually changes the state, so a drag
     * that starts and ends without moving anything adds no phantom undo step.
     */
    fun beginGesture() {
        if (gestureOpen) return
        gestureRecorded = false
        future.clear()
        gestureOpen = true
    }

    /** Applies the latest state inside an open gesture without adding an undo step. */
    fun update(next: String) {
        if (!gestureOpen) { commit(next); return }
        if (next == present) return
        if (!gestureRecorded) { pushBoundary(); gestureRecorded = true }
        present = next
    }

    /** Closes the current gesture boundary. */
    fun endGesture() { gestureOpen = false; gestureRecorded = false }

    fun undo(): String? {
        if (past.isEmpty()) return null
        gestureOpen = false
        gestureRecorded = false
        future.addLast(present)
        present = past.removeLast()
        return present
    }

    fun redo(): String? {
        if (future.isEmpty()) return null
        gestureOpen = false
        gestureRecorded = false
        past.addLast(present)
        present = future.removeLast()
        return present
    }

    private fun pushBoundary() {
        if (present.isEmpty()) return
        past.addLast(present)
        while (past.size > limit) past.removeFirst()
    }

    companion object {
        const val DEFAULT_LIMIT = 40
    }
}
