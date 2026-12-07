# OBLIVION OS

**BEYOND THE BOUNDARIES OF MOBILE.**

OBLIVION OS is a native Android app exploring a lightweight PC-like desktop workspace. It runs inside Android: it is not an operating system replacement, does not run Windows, and does not use root.

## Phase 0

The initial shell provides a responsive dark desktop, a taskbar, a live local clock and date, and an interactive Start menu. Tap or click Start to toggle the menu; Android Back and a physical keyboard's Escape key close it. Android handles the physical mouse pointer inside the app. The interface supports touch, mouse clicks and normal keyboard focus navigation. The menu describes what is planned rather than presenting nonfunctional apps or controls.

There are no internal windows or functional desktop applications yet. OBLIVION OS does not embed other Android apps, draw overlays, emulate Windows or Linux, or provide background services. System information is limited to the shell identity and clock; it does not claim to control device settings. The dark theme is the active experience; a light color scheme is prepared but not yet exposed as a setting. Layout and input have not yet been validated on every device.

## Technology

Kotlin, native Android, Jetpack Compose and Material 3, MVVM, Gradle Kotlin DSL and a version catalog. Minimum Android 8.0 (API 26); compile/target API 35. JDK 17 and Android SDK 35 are required to build. There is no persistence or network dependency in the app.

## Structure

- `app/src/main/java/com/oblivion/os/MainActivity.kt`: entry point
- `ui/desktop`: desktop, Start menu, taskbar and clock
- `ui/theme`: colors and theme
- `model`: immutable desktop state
- `viewmodel`: state and interactions
- `app/src/test`: state unit tests
- `.github/workflows/android.yml`: build and test workflow

Components remain close to the screen until a real need for more modules or abstractions arises.

## Build using GitHub Actions

Push a branch or open a pull request against `develop`. In GitHub, open **Actions → Android CI**, select the run, and download **oblivion-os-debug** under Artifacts after a successful run. The workflow also runs on manual dispatch. A debug APK is intended for testing, not production distribution. Locally, with JDK 17 and SDK 35 installed, run `./gradlew :app:assembleDebug :app:testDebugUnitTest`.

## Future directions

Later phases may investigate a genuine internal window manager and functional built-in apps such as Notes, Calculator, a text editor, image viewer and a storage-access-aware file explorer. These are goals, not current capabilities; Android sandbox and permission limitations will apply.
