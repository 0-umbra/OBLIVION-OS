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
- Action:
  - Pointer and key actions (`key`, `left`, `right`, `click`, `scroll_up`, `scroll_down`).
  - Browser actions (`browser_back`, `browser_forward`, `browser_reload`, `browser_home`,
    `browser_new_tab`, `browser_next_tab`, `browser_prev_tab`, `browser_zoom_in`,
    `browser_zoom_out`) that drive the Web Workspace while it is open: history
    navigation, reload, tab switching and zoom call the WebView's own supported
    methods. They are dropped when the browser window is closed.
- Android key code for `key` actions (quick chips plus an advanced raw field).
  Key controls press on touch and release on lift, always — including on cancel,
  panel hide and app teardown — so no key can stay stuck. Holding a modifier control
  (Ctrl, Shift, Alt) while pressing another control dispatches a real key combination,
  because dispatched key events carry the meta state of the held modifiers.
- Normalized X/Y position, independent width/height multipliers, visibility and opacity.
- Background, border and text colours, border thickness, corner radius and label size.

Colours are edited with a visual picker: a live swatch, hue/saturation/brightness
sliders, a palette and a validated hex field (`#RGB`, `#RRGGBB` or `#AARRGGBB`).
Invalid hex input is flagged and never applied; the preview canvas updates live while
you pick. Storage stays backward compatible — saved profiles keep the existing hex
format, valid values are canonicalized on load, and other legacy strings keep their
previous render behaviour.

Controls can be added, duplicated and deleted from the toolbar (acting on the current
selection) or from each control's card. The layout holds at most 32 controls.

## Undo, redo, save, cancel, reset

- **Undo / Redo** — every discrete change is a step; a drag or slider sweep collapses
  into a single step, and a gesture that changes nothing adds no step (bounded history
  of 40 states).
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
- **Work** — the pointer essentials: left, right, scroll up and scroll down.
- **Gaming** — pointer and key controls for content *inside* OBLIVION (for example
  games running in the Web Workspace): click, hold-to-drag, right click, wheel up/down,
  Space and Escape. Every label names the action the control actually performs; the
  preset does not claim compatibility with external Android games, which an ordinary
  Android app cannot inject input into.
- **Browser** — real Web Workspace actions: back, forward, reload, new tab, next tab,
  previous tab, zoom in and zoom out.
- **Presentation** — page up, page down and Escape.
- **Profiles** are user-named layouts stored in DataStore. From Settings you can
  **Apply** (one tap), **Duplicate**, **Rename**, **Delete**, **Export** a single
  profile, or **Import**/**Export all** as JSON files.
- Import accepts the export envelope (`{"format":"oblivion-control-profiles",...}`),
  a plain `{name: layout}` map, or a single bare layout. Malformed or oversized files
  are rejected with a message; imported names are de-duplicated (`Name (2)`).
- Caps: 32 controls per layout (16 KB JSON), 64 profiles, 60 KB total profile storage.

## Input scope and limitations

Virtual key actions are dispatched to OBLIVION's active in-app desktop view, and browser
actions call the Web Workspace's own navigation methods while that window is open. An
ordinary Android app cannot globally inject arbitrary keyboard or touch events into
third-party games or apps. External app control would require a separately reviewed,
user-enabled Android-supported mechanism and must not be represented as universally
compatible.

## Manual verification checklist

1. Open Settings → Touch controls and apply each built-in preset; confirm the overlay
   changes immediately.
2. Open the editor, drag a control on the canvas, then Undo and Redo. A drag that moves
   nothing must add no undo step.
3. Select two controls by long-press, drag them together, then Duplicate and Delete.
4. Resize a control with the corner handle; verify the top-left stays put.
5. Add a key control, set a label and colours, then Save layout; reopen and confirm.
6. Pick a colour with the sliders and palette, type an invalid hex value and confirm it
   is rejected, then save and re-open the layout to confirm colours persist.
7. Save a named profile, Apply another profile, then restore the custom one.
8. Export profiles to a JSON file, delete the profile, import the file back.
9. Rename a profile; confirm a colliding name is refused or suffixed.
10. Verify normalized positions and dimensions on phone and larger display sizes.
11. Confirm no editor gesture reaches the desktop or panel controls underneath.
12. With the Browser preset, open Web Workspace and confirm Back, Reload, Next/Previous
    tab and Zoom controls act on the open browser; confirm they do nothing elsewhere.
13. Hold a Ctrl key control and press an E key control; confirm the focused workspace
    receives Ctrl+E and that both keys release afterwards.
