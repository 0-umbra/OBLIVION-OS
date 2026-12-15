# OBLIVION OS

**A Windows compatibility environment for Android — built on Winlator.**

![OBLIVION OS Horizon Crest](assets/oblivion/banner.png)

OBLIVION OS is an ARM64-only Android application that lets you run Windows x86_64 applications with Wine and Box86/Box64. It is a distinct product experience built from the open-source [Winlator](https://github.com/brunodev85/winlator) project (LGPL-2.1). The Android interface, identity, and default wallpaper are designed for OBLIVION OS; the underlying Wine, Box64, graphics, audio, container-format, and compatibility stack remains intentionally compatible with upstream.

## Features

- Run Windows (x86_64) applications inside Android: Wine + Box64, Box86-style compatibility, and an ARM64-native stack — no root or overlays required.
- Multiple graphics paths (Vortek, Gladio, Zink, VirGL, Turnip), DXVK, VKD3D, and the CNC DDraw wrapper for Windows games.
- Per-app containers and shortcuts with individual graphics, audio, screen-effect and environment overrides.
- Configurable input controls (games, joysticks, keyboards) and an input-controls profile editor.
- Foreground service, wake-lock handling, Picture-in-Picture, task manager, and container file manager.
- OBLIVION OS identity: a bright warm-ivory workspace, optional low-glare dark theme, original Horizon Crest emblem, responsive cards, launcher icons, splash screen, and mountain-lake guest wallpaper.


## Independent application identity

OBLIVION OS is a completely separate Android application from the upstream Winlator app:

- **Application ID / namespace:** `com.oblivion.os` (not `com.winlator`).
- **Coexistence:** installing or updating OBLIVION OS never replaces Winlator; it installs as its own app with its own data directory (`/data/data/com.oblivion.os/`). Winlator installations and data are not migrated or modified.
- **Visibility:** the visible app name remains **OBLIVION OS** (with the original Horizon Crest emblem and bright ocean, teal, green, gold, and slate design system).
- **Intentional upstream references preserved:** Wine registry keys (`Software\Winlator\...`), the native library name (`winlator`, loaded via `System.loadLibrary("winlator")`), internal wake-lock / notification tag strings, the GLX vendor string (`Winlator`), the internal CMake/build identifiers (`winlator`, `project(Winlator)`), and the upstream runtime download URLs are internal compatibility identifiers and are unchanged.
- **Native JNI bridge:** all 77 JNI exports were renamed from `Java_com_winlator_*` to `Java_com_oblivion_os_*` and verified to match the `com.oblivion.os` Java classes 1:1.
- **Submodules:** the pinned upstream submodules (`gladio` @ `95b09fa`, `vortek` @ `4e0d790`) are preserved at their pinned revisions and are not modified; their upstream vendored path defines are intentionally untouched (they are not compiled by this app — the app builds its own copies under `app/src/main/cpp/`).

## Honest status

Target device: Motorola Moto E13 / Android 13 / Unisoc T606 / Mali-G57 MP1 / 8 GB RAM. **No Windows game is guaranteed to run on this hardware.** GPU driver support, performance, memory usage, thermal behaviour and battery impact must be measured on the target device. Turnip (Adreno) will not help on Mali. Stability, low memory usage and compatibility on the Moto E13 are prioritised over visual effects.

## Build

Requirements: JDK 17, Android SDK 35 (build-tools 35.0.0, platform android-35), NDK `24.0.8215888`, CMake `3.22.1`, and ARM64 architecture support.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The debug APK is generated at `app/build/outputs/apk/debug/*-debug.apk`. CI runs the same commands and publishes the APK as the `oblivion-os-debug` artifact.

## Debug signing and update compatibility

Debug APKs are installed on the device as apps, so they must be signed with a stable certificate or consecutive installs cannot update the previous installation (the Package Installer reports a signature-mismatch, which on some devices stalls at "Installing...").

- **Local builds:** no configuration needed. The default AGP debug keystore (`~/.android/debug.keystore`) persists across local builds and is stable.
- **CI builds:** the workflow produces update-compatible APKs by sourcing debug-only signing material from the repository, never from git:
  - **Primary:** a repository secret carries a base64-encoded debug-only keystore (`DEBUG_KEYSTORE_BASE64`, plus optional `DEBUG_KEYSTORE_PASSWORD` / `DEBUG_KEY_ALIAS` / `DEBUG_KEY_PASSWORD`). Create it once:
    ```sh
    keytool -genkeypair -alias debug -keystore debug.keystore \
      -storepass <password> -keypass <password> -validity 10000 -genkeyonly \
      -dname "CN=OBLIVION OS CI Debug, O=OBLIVION OS, C=IN"
    base64 -w0 debug.keystore   # paste into the DEBUG_KEYSTORE_BASE64 secret
    ```
  - **Fallback (best-effort, not a guarantee):** a persistent, non-committed GitHub Actions cache holds the standard AGP debug keystore. The first fallback run generates a fresh keystore; later runs restore the same one. If the cache is evicted or the save is skipped, a fresh keystore is generated and APKs will no longer be update-compatible — check that the cache is listed in the Actions UI ("Actions caches") after a run, or simply create the secret above and use the primary path, which is deterministic.
- The workflow prints the APK certificate fingerprint (SHA-256/MD5), `versionCode`/`versionName`, and runs `zipalign`/`apksigner`/`aapt2` verification on every build, and fails before uploading if the APK is not valid. No signing material is ever committed to this repository.
- Debug APKs are intentionally **not** minified/obfuscated (`minifyEnabled false`), keeping the debug build comparable to a release build in the packaged files while remaining debuggable.

## Source integration

The Android application vendored in this repository is a snapshot of the upstream `winlator-app` submodule at commit `d8a1a25084afa1530e76cf2739b8aa730624b7f3` (branch `main`). The following upstream submodules are preserved as Git submodules with pinned revisions:

| Submodule | Pinned commit |
|-----------|----------------|
| `gladio`   | `95b09faae04ffa23c604c25f1754550cf8155177` |
| `vortek`   | `4e0d790ef8afee4766b40e194bc82d2505d5ea0f` |

The upstream `winlator` root repository also ships `installable_components/` and `wine_addons/` directories, which are **not bundled into the APK**. The app downloads them at runtime from the upstream repository over the network (see `GeneralComponents.java`, `WineUtils.java`, `InputControlsFragment.java`); the official upstream download URLs are preserved.

Do not merge or rewrite the vendored app blindly. To update the app, re-sync it from the upstream `winlator-app` repository at a pinned commit and review the changes.

## Credits and third-party apps

This project is a rebranded distribution of [Winlator](https://github.com/brunodev85/winlator), © their authors, distributed under the LGPL-2.1-or-later (see `LICENSE`).

Credits: GLIBC Patches by Termux Pacman · Wine (winehq.org) · Box86/Box64 by ptitSeb · Mesa (Turnip/Zink/VirGL) · DXVK · VKD3D · CNC DDraw · Gladio · Vortek

This project is provided as-is with no warranty. Users are responsible for lawfully obtained Windows games and their rights.

## License

LGPL-2.1-or-later (see `LICENSE`). Third-party components are described above. See the About dialog in the app for credits.
