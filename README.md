# OBLIVION OS

**BEYOND THE BOUNDARIES OF MOBILE.**

OBLIVION OS is a native Android desktop-inspired app, not an operating-system replacement or Windows emulator. It runs inside Android without root or overlays.

## Current development

The interactive shell includes a searchable Start menu, customizable pinned tiles, desktop shortcuts, a taskbar and internal app windows. Calculator supports basic arithmetic; Notes stores notes locally in SQLite. File Explorer uses Android's folder picker and can only access folders explicitly granted by the user. Settings offers theme and document-picker wallpaper selection. DataStore retains preferences, pinned apps and the chosen folder; folder and wallpaper access depend on Android document-provider permissions.

On larger screens restored windows can be moved by the title and resized from the bottom-right handle; phones use maximized windows. Back and Escape dismiss the Start menu or minimize the active window. A physical mouse uses Android's normal in-app pointer. This remains a draft: device-specific touch, document providers, permission revocation, wallpaper display and window behavior require real-device verification. There are no Android shutdown or restart controls.

## Technology and structure

Kotlin, native Android, Jetpack Compose, Material 3, MVVM, Gradle Kotlin DSL and a version catalog. Minimum Android 8 (API 26), target and compile API 35. JDK 17 and Android SDK 35 are needed to build. The `apps` package holds the registry and built-in apps, `window` contains window state, `viewmodel` owns UI state, `data` stores preferences, and `ui` contains the desktop and theme. Notes are kept in a private local SQLite database. There are no background services.

## Build

Push a branch or open a PR against `develop`. In GitHub Actions, open the Android CI run and download `oblivion-os-debug` after a successful run. Locally run `./gradlew :app:assembleDebug :app:testDebugUnitTest` with JDK 17 and SDK 35 installed.

No Windows or Linux emulation, arbitrary Android app embedding, root or global overlays are included.

## Desktop controls

The app requests landscape and hides system bars with Android's transient immersive mode. Swipe from an edge to reveal system navigation; OBLIVION OS cannot disable it. The desktop respects display cutouts. Select an icon with one click or tap; double-click or double-tap to launch. The Start menu also launches apps directly. Right-click an empty desktop area for desktop settings. On larger screens, restore a window and drag its title bar or resize at the lower-right corner. Double-click the title bar to maximize or restore. Escape dismisses Start or minimizes the active window; Alt+Tab cycles app windows if Android delivers the shortcut to the app. None of these controls operate outside the app. Mouse, cutout, gesture-navigation and device-specific behavior still require physical-device testing.

## Touch-controlled virtual mouse

Virtual Mouse is enabled by default and can be changed under Settings → Touch controls. Swipe the on-screen touchpad to move the in-app cursor; tap the pad to click, double-tap to double-click, and hold the pad for right-click. Swipe with two fingers to scroll. Tap **Hold to drag**, move on the pad, then tap **Release drag** to release. Touches outside the pad still work directly, so Android's keyboard and system gestures remain usable. Direct Touch mode hides the virtual mouse and pad. The pointer never controls other apps and requires no overlay permission. Android-owned pickers, keyboard, dialogs and separate popup windows may require direct touch; provider and device behavior need physical testing.
