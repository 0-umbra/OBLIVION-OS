# OBLIVION OS — Phase 2: Complete PC Workspace

## Product objective

Turn OBLIVION OS into a practical, touch-first desktop workspace running as a native Android application. The experience should feel like a coherent PC desktop while respecting Android's storage, package-installation, security, and process-lifecycle rules.

Primary target: Moto E13 / Android 13, with low-memory behavior and small-screen landscape layouts treated as first-class requirements. Larger screens and physical keyboard/mouse input should be supported where practical. Budget: ₹0; no paid cloud services or APIs.

## Workstreams delivered as one coordinated milestone

### 1. Desktop shell and window management
- Refine Start menu, taskbar, desktop shortcuts, title bars, context menus, and window switching into one consistent PC interaction model.
- Preserve existing window state and user preferences.
- Support touch first; add physical mouse and keyboard affordances without requiring them.
- Avoid unnecessary background animation and excessive recomposition on low-memory devices.

### 2. Integrated browser workspace
- Keep browsing inside OBLIVION OS; do not create a separate browser application.
- Provide address/search, back/forward/reload/home, multiple tabs, bookmarks, history, downloads, find-in-page, zoom, and desktop-mode preference.
- Preserve per-tab navigation state when switching tabs, within memory limits.
- Use Android WebView honestly: Chromium-based, but not desktop Chrome; no promise of Chrome extensions or Google account sync.
- Use DownloadManager/Android-supported APIs for downloads, show truthful status, and expose downloaded files through File Explorer where access is granted.
- Restrict navigation to supported HTTP/HTTPS schemes; do not silently forward authentication cookies to unrelated hosts.

### 3. File Explorer
- Build on Android Storage Access Framework and only access files/folders the user grants.
- Provide Home, granted locations, Downloads, Documents, Pictures, Videos, Music, Recent, and relevant installer categories only where data is actually available.
- Support list/grid presentation, sorting, search, metadata, multi-selection, create folder, rename, copy/cut/paste, move, delete with confirmation, properties, and open-with.
- Context menus must reflect actual provider capabilities; disable unsupported actions instead of simulating them.
- APK installation must use Android's official confirmation flow. Windows EXE/MSI files are identified as installers but are not natively installable without a separate compatibility subsystem.

### 4. Productivity workspace
- Add a practical document/text workspace for creating, editing, saving, reopening, and organizing user-owned text documents.
- Use SAF for user-selected storage destinations and retain access only through valid Android URI permissions.
- Support keyboard navigation and sensible autosave/recovery behavior without claiming compatibility with full Microsoft Office formats unless implemented and tested.

### 5. Personalization and input
- Provide static wallpaper selection through Android's official picker, preview, fit/fill behavior, and persisted preference.
- Add an in-app animated wallpaper renderer only for explicitly supported media formats; pause rendering when obscured/backgrounded and provide a static fallback.
- Refine the virtual cursor, movable handle, independently configurable controls, layout edit/save/cancel/reset, opacity, size, and smooth scrolling.
- Do not use overlays, root, undocumented APIs, or claim system-wide mouse injection. Controls operate within the OBLIVION app.

### 6. App identity
- Use the original OBLIVION portal-like O mark, graphite background, muted violet, and restrained steel-blue accent.
- Supply adaptive launcher icon resources and preserve safe margins for Android launcher masks.
- Do not use Windows logos or third-party launcher branding.

## Engineering and acceptance requirements

- Preserve the existing Kotlin, Jetpack Compose, MVVM, DataStore, and SAF architecture unless a measured reason justifies a change.
- Keep `main` protected. Feature work belongs on a development branch and a reviewable PR targeting `develop`; PR #2 must not be retargeted or overwritten without explicit user approval.
- Add unit tests for pure state/validation logic and UI/instrumentation coverage where practical.
- GitHub Actions must run debug compilation and unit tests and publish a debug APK artifact.
- Report build/test/device verification separately. A CI pass is not proof of physical-device behavior.
- Test on Moto E13 Android 13: startup, memory behavior, navigation, downloads, SAF operations, keyboard/mouse, cursor, scrolling, wallpaper lifecycle, and screen/cutout insets.
- Do not mark a workstream complete while it contains placeholder controls, fake data, or unimplemented actions.

## Delivery approach

Treat the six workstreams as one Phase 2 product milestone, but implement them in dependency-aware increments within the same reviewed development effort. Integrate and test shared navigation, persistence, windowing, and visual language continuously so the result is coherent rather than a set of disconnected screens.

## Working-copy implementation update (2026-12-08)

Implemented in the current working copy:
- Added a Documents app with a plain-text editor, app-private draft persistence, document import through Android's Storage Access Framework, and export through the system document-creation flow.
- Registered Documents in the desktop app registry and window launcher.
- Added persistent browser bookmarks and a bounded recent browsing-history list using app preferences, with in-app list dialogs and clear-history action.
- Existing browser downloads continue to use Android DownloadManager; this is a handoff to Android's download UI rather than an in-app download manager.

## Integration update (2026-12-08, arena branch — Build C integration)

Delivered as one integrated increment on top of the baseline above:
- **Control Studio completed**: drag-and-drop preview canvas with multi-selection,
  resize handles, add/duplicate/delete, per-control styling and keybinds, undo/redo,
  Save/Cancel/Reset, one-tap Work/Gaming/Browser/Presentation presets, and profiles
  that can be applied, duplicated, renamed, deleted, imported and exported as JSON —
  all persisted in DataStore. See `docs/control-studio.md`.
- **Browser**: up to eight tabs with session persistence (URL/title/active tab),
  bookmarks and bounded history; invalid session entries are dropped safely.
- **File Explorer**: multi-select, select-all, batch copy/cut/paste and batch delete,
  gated by Storage Access Framework provider flags; sorting by name/modified/size.
- **Documents**: bounded storage with visible limits (100 documents, 200 K characters
  per document, 2 MB total) — refused saves are reported, never silently dropped.
- **Wallpaper**: animated video wallpaper with lifecycle pause and a real static
  fallback when decoding fails.
- **Low-memory posture**: bounded lists and stores everywhere (tabs, history,
  bookmarks, documents, profiles, undo history), parsed-once control layouts in the
  overlay renderer, and no per-frame JSON parsing.

Not yet implemented or verified: full rich-text/office document formats, persistent
live WebView instances per tab, cross-provider file operations, a full download
manager UI, complete display scaling, and PC application compatibility. These remain
planned work, not completed features.

Build verification: this environment cannot run Gradle (no JDK/Android SDK; Gradle and
Maven distribution hosts unreachable). Compilation and unit tests are executed by the
repository's GitHub Actions workflow on the arena branch; physical-device behavior
(Moto E13, Android 13) must be verified separately and is not claimed by CI results.
