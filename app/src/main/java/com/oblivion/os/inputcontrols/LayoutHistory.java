package com.oblivion.os.inputcontrols;

import java.util.ArrayDeque;

/** Bounded editor-only checkpoints, never written to a guest profile. */
public final class LayoutHistory {
    private static final int LIMIT = 24;
    private final ArrayDeque<String> past = new ArrayDeque<>();
    private final ArrayDeque<String> future = new ArrayDeque<>();
    private final String original;
    private String current;

    public LayoutHistory(String original) { this.original = current = original; }
    public boolean isDirty() { return !original.equals(current); }
    public boolean canUndo() { return !past.isEmpty(); }
    public boolean canRedo() { return !future.isEmpty(); }
    public String original() { return original; }

    public void record(String next) {
        if (current.equals(next)) return;
        if (past.size() == LIMIT) past.removeFirst();
        past.addLast(current);
        future.clear();
        current = next;
    }

    public String undo() {
        if (canUndo()) {
            future.addLast(current);
            current = past.removeLast();
        }
        return current;
    }

    public String redo() {
        if (canRedo()) {
            past.addLast(current);
            current = future.removeLast();
        }
        return current;
    }
}
