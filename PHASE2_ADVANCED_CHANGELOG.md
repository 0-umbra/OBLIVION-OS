# OBLIVION OS — Advanced Phase 2 increment

This package is based on the preserved `OBLIVION-OS-phase2-consolidated.zip` baseline. It is a separate working copy; it does not replace that archive or modify any GitHub branch.

## Build D follow-up fixes (control studio reliability)

- Gaming preset: reworked so every control performs only meaningful in-app actions
  (click, hold-to-drag, right click, wheel up/down, Space and Escape keys). Labels name
  the action each control performs; the preset no longer implies external Android game
  compatibility, which the app does not provide.
- Browser preset: back, forward, reload, new tab, next/previous tab and zoom in/out now
  perform real supported actions inside the Web Workspace (WebView history navigation,
  reload, tab switching and zoom) instead of bare key events nothing consumed. A new
  `browser_*` control action family routes to the open browser window and is dropped
  while it is closed.
- Colour picker: controls now have a visual colour editor with live preview,
  hue/saturation/brightness sliders, a palette and a validated hex field (`#RGB`,
  `#RRGGBB`, `#AARRGGBB`). Invalid input is rejected and shown as an error. Saved
  profiles stay backward compatible: valid hex is canonicalized on load and other
  legacy colour strings keep their previous render behaviour.
- Key handling: multiple panel controls can be held at once (key combinations), key
  events carry the meta state of held Ctrl/Shift/Alt modifiers, presses capture the
  pressed control so a layout swap mid-hold still releases the original key, and every
  held key is released on cancel, panel hide and view teardown.
- Undo/redo: a drag or tap-gesture that changes nothing no longer adds a phantom undo
  step; gesture sweeps still collapse into a single step.
- Tests added for browser action routing and tab navigation, preset behavior (including
  the no-external-game-claims rule), key combinations and key-release handling, and
  invalid colour input with backward-compatible profile parsing.

## Changes in this increment

- Documents: independent local documents with create, switch, rename, delete, autosave, import and export.
- Browser: session persistence for up to eight tabs, active-tab restoration, and WebView saved-state serialization to retain each tab's navigation history where Android WebView supports it. If a saved WebView state cannot be restored, the tab falls back to its last saved URL.
- File Explorer: multi-select, select-all, batch copy/cut/paste and batch delete. Batch operations are gated by Storage Access Framework provider flags and same-provider constraints. Providers may still reject individual operations.
- Animated wallpaper: user-selected video wallpaper using Android VideoView, silent looping playback, and pause/resume tied to app lifecycle. Video format/codec support depends on the device. Static image wallpaper remains supported.
- Mouse layout: per-control visibility, normalized position, size and opacity settings for left click, right click, scroll up and scroll down, with Save, Cancel and Reset controls. The existing shared mouse panel/handle controls remain.

## Verification status

- ZIP integrity can be checked locally.
- Android compilation and unit tests were not run successfully in this environment: Gradle 8.9 was not cached and the environment could not resolve `services.gradle.org`.
- No emulator or physical-device tests were performed.
- SAF batch operations depend on provider capabilities; Android VideoView codec support varies by device.
- The mouse editor currently uses independent position sliders rather than direct drag handles on a preview canvas.

Run `./gradlew testDebugUnitTest assembleDebug` with GitHub Actions or an Android build environment before installing this build.

## OBLIVION Control Studio update
- Added one-tap built-in Work, Gaming, Browser and Presentation control layouts.
- Added user-named persistent control presets, applied with one tap.
- Expanded the control editor to create and delete up to 32 controls, set control name and label, action type, key code, independent normalized position, width/height, opacity, fill/text/border colours, border thickness, corner radius and label size.
- Added quick keybind choices for common keys plus an advanced Android key-code field.
- Extended the virtual overlay renderer to draw individually styled controls and dispatch supported in-app click, right-click, wheel and key actions.
- External application/game input injection is not provided; Android does not grant ordinary apps unrestricted input injection.
- Build and device verification remain pending.

## Integration increment (2026-12-08, arena branch)

Build C was integrated file-by-file against the develop baseline (every hunk reviewed;
no baseline functionality removed), then completed and hardened:

### Control Studio completion
- Interactive preview canvas with real gestures: tap to select, long-press to
  multi-select, drag to move (group moves for multi-selections), and a bottom-right
  handle that resizes the single selected control with its top-left corner fixed.
- Undo and Redo (bounded 40-step history; each drag/slider gesture is one step).
- Add, duplicate and delete controls (toolbar acts on the selection; each card can
  duplicate or delete itself); 32-control cap enforced.
- Profiles: save-as, apply, duplicate, rename, delete, import and export as JSON
  (versioned envelope; malformed/oversized files rejected with a message; imported
  names de-duplicated; 64-profile and 60 KB store caps).
- One-tap switching between Work, Gaming, Browser, Presentation and saved profiles.
- Editor dialog is full-bleed so no editor gesture can reach the desktop or the
  virtual-mouse overlay beneath it.
- Preview and overlay renderer share one parser (`ControlLayout`) and the same
  normalized position math, keeping layouts consistent across screen sizes.

### Correctness and honesty fixes
- Video wallpaper now falls back to the static default background on decode failure
  instead of showing a black screen.
- Documents workspace is bounded for low memory (100 documents, 200 K characters each,
  2 MB total store) with visible messages; data is never dropped silently.
- Browser session/history/bookmark entries are length-bounded; session restore drops
  invalid entries instead of crashing.
- Left-click drag-follow now triggers on the control whose action is `left`, regardless
  of its index in a custom layout.
- Profile name collision handling is truncation-safe (no infinite loops at 32 chars).
- Existing tests updated where Build C intentionally changed behavior (8-tab limit,
  documents default pin, provider-flag-gated folder copy).

### Verification
- New unit tests cover the Control Studio model (parse/migrate/clamp/cap/round-trip),
  undo/redo semantics, profile import/export validation, browser session persistence,
  and DataStore profile operations, in addition to the existing suite.
- Local Gradle execution is unavailable in this environment (no JDK/Android SDK and
  services.gradle.org, dl.google.com and Maven Central are unreachable); the Android
  build and unit tests run through GitHub Actions on this branch. Device testing on a
  Moto E13 remains pending and is reported separately from CI results.
