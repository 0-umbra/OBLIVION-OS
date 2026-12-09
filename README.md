# OBLIVION OS

**BEYOND THE BOUNDARIES OF MOBILE.**

OBLIVION OS is a native Android desktop-inspired app, not an operating-system replacement or Windows emulator. It runs inside Android without root or overlays.

## Current development

The interactive shell includes a searchable Start menu, customizable pinned tiles, desktop shortcuts, a taskbar and internal app windows. Web Workspace is an internal Android WebView with up to eight tabs, address/search, navigation, zoom, persistent tab URL/title/active-tab session metadata, bookmarks, bounded history and Android DownloadManager handoff on Android 10+. Tab switching recreates the WebView, so in-page back/forward history, scroll position and form state are not retained across tab switches. Downloads, especially authenticated downloads, may fail; check Android Downloads for status. The search home uses DuckDuckGo, a third-party website. Calculator and Notes remain available in All Applications for existing users but are no longer default desktop shortcuts or pins; Notes stores notes locally in SQLite. File Explorer uses Android's folder picker and can only access folders explicitly granted by the user. It supports filtering, name/modified/size sorting, opening, information, multi-selection with provider-gated batch copy/cut/paste and delete, and provider-permitted folder creation, rename and deletion; confirmation is required for deletion. Copy and move require the same document provider and provider capability flags; cross-provider transfers, application listing and installer handoff are not implemented. The Documents workspace manages multiple local plain-text documents with autosave, rename, delete, import and export; storage is bounded (100 documents, 200 K characters each, 2 MB total) and limits are reported instead of silently discarding data. It is not a full office suite and does not provide DOCX/PDF editing. Settings offers theme, image and animated video wallpaper selection — a video that cannot be decoded falls back to the static default background. DataStore retains preferences, pinned apps, the chosen folder, the active control layout and saved control profiles; folder and wallpaper access depend on Android document-provider permissions.

OBLIVION Control Studio (Settings → Touch controls) is the customizable control overlay: an interactive preview canvas with tap/long-press multi-selection, drag-to-move (group moves for selections), corner resize handles, add/duplicate/delete, per-control background/border/text colours, opacity, dimensions and keybinds, undo and redo, Save/Cancel/Reset, one-tap Work, Gaming, Browser and Presentation presets, and user profiles that can be applied, duplicated, renamed, deleted and exchanged between installs as JSON imports/exports. The editor is a full-screen dialog, so its gestures cannot reach the desktop or the overlay underneath, and every control and keybind operates only inside OBLIVION OS. See [Control Studio](docs/control-studio.md).

On larger screens restored windows can be moved by the title and resized from the bottom-right handle; phones use maximized windows. Back and Escape dismiss the Start menu or minimize the active window. A physical mouse uses Android's normal in-app pointer. This remains a draft: device-specific touch, document providers, permission revocation, wallpaper display and window behavior require real-device verification. There are no Android shutdown or restart controls.

## Technology and structure

Kotlin, native Android, Jetpack Compose, Material 3, MVVM, Gradle Kotlin DSL and a version catalog. Minimum Android 8 (API 26), target and compile API 35. JDK 17 and Android SDK 35 are needed to build. The `apps` package holds the registry and built-in apps, `controlstudio` contains the Control Studio layout/profile model and undo history, `window` contains window state, `viewmodel` owns UI state, `data` stores preferences, and `ui` contains the desktop and theme. Notes are kept in a private local SQLite database. There are no background services.

For the PC compatibility evaluation and Android productivity boundaries, see [PC compatibility and workspace research](docs/pc-compatibility.md).

## Build

Push a branch or open a PR against `develop`. In GitHub Actions, open the Android CI run and download `oblivion-os-debug` after a successful run. Locally run `./gradlew :app:assembleDebug :app:testDebugUnitTest` with JDK 17 and SDK 35 installed.

No Windows or Linux emulation, arbitrary Android app embedding, root or global overlays are included.

## Desktop controls

The app requests landscape and hides system bars with Android's transient immersive mode. Swipe from an edge to reveal system navigation; OBLIVION OS cannot disable it. The desktop respects display cutouts. Select an icon with one click or tap; double-click or double-tap to launch. The Start menu also launches apps directly. Right-click an empty desktop area for desktop settings. On larger screens, restore a window and drag its title bar or resize at the lower-right corner. Double-click the title bar to maximize or restore. Escape dismisses Start or minimizes the active window; Alt+Tab cycles app windows if Android delivers the shortcut to the app. None of these controls operate outside the app. Mouse, cutout, gesture-navigation and device-specific behavior still require physical-device testing.

## Touch-controlled virtual mouse

Virtual Mouse is enabled by default and can be changed under Settings → Touch controls. Swipe anywhere inside the desktop to move the cursor; tap to click and double-tap to double-click. Hold and release for right-click; hold and then move to drag. Two fingers scroll. An optional left/right-side panel offers L, R and scroll controls; hold L and move with another finger to drag. Direct Touch mode disables cursor interception. Cursor size, shape and sensitivity and desktop appearance controls are saved locally. Android-owned pickers, keyboard, dialogs and separate popup windows may require direct touch; gesture, cutout and provider behavior still needs device verification.

The external Browser, Downloads and Android Settings shortcuts in Start open separate Android activities when available; the internal Web Workspace is launched from the application list or desktop shortcut. Those shortcuts do not provide internal browser or download manager windows. Recent apps are collected only during the current session. App and game discovery are explicitly unavailable; no Windows compatibility runtime or game installer is included. Pin preferences explicitly saved by an existing user are preserved, including Calculator and Notes pins.
