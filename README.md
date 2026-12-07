# OBLIVION OS

**BEYOND THE BOUNDARIES OF MOBILE.**

OBLIVION OS is a native Android desktop-inspired app, not an operating-system replacement or Windows emulator. It runs inside Android without root or overlays.

## Current development

The interactive shell provides a searchable Start menu, default pinned tiles, desktop shortcuts, a taskbar and internal app windows. Calculator supports basic arithmetic; Notes stores notes locally in SQLite. Windows can be minimized, restored, closed, and maximized on larger screens. Back and Escape dismiss the Start menu or minimize the active window. A physical mouse uses Android's normal in-app pointer.

This is an incomplete Phase 1: File Explorer and Settings are not implemented. Pins are fixed defaults and cannot yet be changed or persisted as preferences. Windows cannot be moved or resized; light theme selection, wallpaper selection, and system controls are not implemented. Do not expect these features from the present build. The shell has not been verified on physical hardware.

## Technology and structure

Kotlin, native Android, Jetpack Compose, Material 3, MVVM, Gradle Kotlin DSL and a version catalog. Minimum Android 8 (API 26), target and compile API 35. JDK 17 and Android SDK 35 are needed to build. The `apps` package holds the registry and built-in apps, `window` contains window state, `viewmodel` owns UI state, and `ui` contains the desktop and theme. Notes are kept in a private local SQLite database. There are no background services.

## Build

Push a branch or open a PR against `develop`. In GitHub Actions, open the Android CI run and download `oblivion-os-debug` after a successful run. Locally run `./gradlew :app:assembleDebug :app:testDebugUnitTest` with JDK 17 and SDK 35 installed.

## Future work

Scoped-storage file access, persistent personalization, settings, movable and resizable windows, additional built-in applications, and device testing are future work. No Windows or Linux emulation, arbitrary Android app embedding, root or global overlays are planned in this phase.
