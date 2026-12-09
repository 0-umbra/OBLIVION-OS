# OBLIVION Control Studio

Control Studio provides in-app touch controls for OBLIVION's own desktop workspace.
It does not use Accessibility, overlays, root, or hidden APIs to inject input into unrelated Android applications.

## Opening the editor

Settings → Touch controls → **Open control layout editor**. The editor is a full-screen
dialog: its window covers the whole display, so editor gestures can never fall through to
the desktop, open windows, or the virtual-mouse overlay underneath it.

## Interactive preview canvas

- **Tap** a control to select it; **tap empty space** to clear the selection.
- **Long-press** a control to add or remove it from a multi-selection.
- **Drag** a selected control to move it. With multiple controls selected, the whole
  selection moves together as a group.
- **Resize**: with exactly one control selected, a handle appears at its bottom-right
  corner. Drag the handle to change width and height; the top-left corner stays fixed.
- Selected controls are outlined; hidden controls are not drawn and cannot be hit.

The preview uses the same math as the live overlay renderer: explicit positions are
normalized (`px = norm × (screen dimension − control size)`), so a layout saved on one
screen renders with the same relative placement on any display size. Controls that have
never been positioned ("auto") are previewed stacked against the right edge until you move
or resize them, which makes their position explicit.

## Per-control customization

Each control stores:

- Internal name and short on-screen label.
- Action (`key`, `left`, `right`, `click`, `scroll_up`, `scroll_down`).
- Android key code for `key` actions (quick chips plus an advanced raw field).
- Normalized X/Y position, independent width/height multipliers, visibility and opacity.
- Background, border and text colours, border thickness, corner radius and label size.

Controls can be added, duplicated and deleted from the toolbar (acting on the current
selection) or from each control's card. The layout holds at most 32 controls.

## Undo, redo, save, cancel, reset

- **Undo / Redo** — every discrete change is a step; a drag or slider sweep collapses
  into a single step (bounded history of 40 states).
- **Save layout** — persists the layout to DataStore and applies it.
- **Cancel** (or dismissing the dialog) — discards the draft.
- **Reset** — restores the classic four-button layout immediately.
- **Discard draft** — returns the editor to the state it opened with.
- Saving an empty layout also falls back to the classic four controls; use the
  **Control overlay** switch to hide the panel entirely.

## Presets and profiles

- One-tap built-in presets: **Work**, **Gaming**, **Browser**, **Presentation** —
  offered both in Settings and inside the editor toolbar (loading inside the editor is
  undoable and applies when you save).
- **Profiles** are user-named layouts stored in DataStore. From Settings you can
  **Apply** (one tap), **Duplicate**, **Rename**, **Delete**, **Export** a single
  profile, or **Import**/**Export all** as JSON files.
- Import accepts the export envelope (`{"format":"oblivion-control-profiles",...}`),
  a plain `{name: layout}` map, or a single bare layout. Malformed or oversized files
  are rejected with a message; imported names are de-duplicated (`Name (2)`).
- Caps: 32 controls per layout (16 KB JSON), 64 profiles, 60 KB total profile storage.

## Input scope and limitations

Virtual key actions are dispatched to OBLIVION's active in-app desktop view. An ordinary
Android app cannot globally inject arbitrary keyboard or touch events into third-party
games. External app control would require a separately reviewed, user-enabled
Android-supported mechanism and must not be represented as universally compatible.

## Manual verification checklist

1. Open Settings → Touch controls and apply each built-in preset; confirm the overlay
   changes immediately.
2. Open the editor, drag a control on the canvas, then Undo and Redo.
3. Select two controls by long-press, drag them together, then Duplicate and Delete.
4. Resize a control with the corner handle; verify the top-left stays put.
5. Add a key control, set a label and colours, then Save layout; reopen and confirm.
6. Save a named profile, Apply another profile, then restore the custom one.
7. Export profiles to a JSON file, delete the profile, import the file back.
8. Rename a profile; confirm a colliding name is refused or suffixed.
9. Verify normalized positions and dimensions on phone and larger display sizes.
10. Confirm no editor gesture reaches the desktop or panel controls underneath.
