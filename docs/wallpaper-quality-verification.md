# Wallpaper, editor and branding checks

## Android emulator

The **UI Screenshots** workflow starts an Android 13 x86_64 emulator with the real launcher and its registry/GPU JNI bridge. It does not start an ARM64 guest. Its test:

- Imports synthetic 4K/1080p PNGs via the Android document picker. The private applied files must match the original bytes. At zero blur the preview's displayed RGB stripe values are compared with those of the original, accounting for the dim overlay. This is a fixture comparison, not a general color-calibration test.
- Checks blur at 0/25/50/75/100%, corrupt-input rollback, deletion of the picked source, process restart, missing-private-media fallback and default reset.
- Imports a synthetic two-second 1080p H.264 clip. It reads four alternating blue/yellow states in **composited screen pixels** for the modal preview, on the home screen after Apply, after Home/background and same-process foregrounding, and after a force-stop/relaunch. Screenshot evidence goes into the artifact's `motion/` directory. It separately checks the low-memory poster.
- Checks the Android About display (name, existing description, version and repository), absence of the upstream brand there, and access to the preserved LGPL notices.
- Opens the real Create/Edit editor in landscape and a portrait emulator window; checks the pinned section controls and verifies saved names in container JSON after both operations. The launcher remains landscape; the editor uses the system rotation so portrait windows are not letterboxed into the landscape workspace.

## Windows File Manager

The bundled WFM 1.6 binary is retained as the migration source. Its branding overlay is reproducible with `python3 tools/brand_file_explorer.py --check` (dependencies: `pefile`, `zstandard`). The tool pins the original SHA-256 and updates only the product-name/version/integration display references, the layout of the existing `IDD_ABOUT` template, and the PE metadata for the added strings. It does not change file operations, menu command handlers, registry keys or other guest binaries. Installation replaces only the exact stock copy inside each container, with a verified atomic move; custom executables are left alone. The Windows Start Menu links to the product and its separate MIT/upstream notice; Android also exposes those notices.

The **File Manager About** workflow loads the shipped WFM and its original `libcdio.dll` in desktop Wine, invokes the actual Help → About menu and reads the three visible Win32 controls. This test does not substitute an Android dialog for the guest, but neither does it certify Box64 or the Android-hosted Wine desktop. On an ARM64 Android device, open the session menu → **Open OBLIVION OS File Manager**, then Help → About. Verify all three lines fit, open the Start Menu legal entry, close the File Manager without ending the session, and relaunch the same container. Also verify the guest wallpaper is unchanged by Android wallpaper edits and persists across a container relaunch.

The branding audit covers Android resources/dialogs, launcher/session/Windows menus and bundled guest archives. Legal names, Wine registry and runtime identifiers and upstream download URLs remain intact. The bundled upstream Add-on Setup (`winaddons.exe`, reachable through the Steam Legacy Installer entry) contains its own Winlator wording; it is a separate installer and has not been altered.
