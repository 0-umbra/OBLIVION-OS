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

The **Windows guest dialogs (desktop Wine)** workflow loads the shipped WFM and its original `libcdio.dll`, invokes the actual WFM About command and reads the three visible Win32 controls. It saves an on-screen capture alongside the runtime log. This test does not substitute an Android dialog for the guest, but neither does it certify Box64 or the Android-hosted Wine desktop. On an ARM64 Android device, open the session menu → **Open OBLIVION OS File Manager**, then Help → About. Verify all three lines fit, open the Start Menu legal entry, close the File Manager without ending the session, and relaunch the same container. Also verify the guest wallpaper is unchanged by Android wallpaper edits and persists across a container relaunch.

The branding audit covers Android resources/dialogs, launcher/session/Windows menus and bundled guest archives. Legal names, Wine registry and runtime identifiers and upstream download URLs remain intact. The optional Add-on Setup audit below is separate from WFM.

### Capture the actual Android-hosted ARM64 dialog

1. Use the `oblivion-os-debug` Android CI artifact from the PR, not the launcher-only screenshots APK. On a connected ARM64 Android device, launch a disposable container and use its automatic File Manager window. If necessary, press Android Back to open the session drawer and select **Open OBLIVION OS File Manager**.
2. Inside Windows, use **Help → About** or **About** in the File Manager's window menu. Leave the real dialog open; do not use Android About or the Start Menu legal text as substitutes.
3. From the matching checkout run `python3 tools/capture_arm64_file_manager_about.py ./arm64-evidence` (add `--serial` for multiple devices). It checks the device/app ABI, foreground Windows display activity and active container's WFM digest, then captures the actual screen. If Tesseract is installed, it checks the three expected lines. A nonzero result from OCR requires manual inspection of the saved screenshot, not a declaration that the check passed. Record the APK commit and Wine/Box64 version with the evidence.

The optional **File Manager About in ARM64 Android** workflow attempts the same check on a disposable native ARM64 redroid Android instance. Its host [capability probe](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50260144240) established Android binderfs availability but no KVM; that probe did not run Android or Wine. An APK build or an Android boot alone does not satisfy the guest About check.

## Add-on Setup audit

The Wine Start Menu's **Steam (Legacy) - Upstream installer** link runs the stock `Z:/opt/apps/winaddons.exe` from `rootfs_patches.tzst`, with `-n "Steam (Legacy)" -d "Steam" -e "steam.exe"`. The stock binary is identified by SHA-256 `86df6eb477100d29b8f58ff013bd1b64849840b72a761256d85ef1aba002f6a2`. With the shipped arguments, desktop Wine opened a visible, process-owned **Winlator Addon Setup** dialog whose body starts with “Winlator will automatically download and install the Steam (Legacy).” The check captured it and used **Cancel**, without accepting installation. See the [desktop Wine screenshots and runtime log](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50260324278/artifacts/17209672891). It is an optional installer prompt, not part of either About dialog.

The [upstream add-ons repository](https://github.com/brunodev85/winlator-addons) publishes the payloads, but the audit did not identify the utility's buildable source or a license permitting this executable to be modified and redistributed. The app's LGPL notice does not by itself establish terms for this separate utility. The safe change made here is to label the OBLIVION-owned shortcut; the executable, attribution, arguments, and upstream download endpoint are unchanged. To customize the utility itself, first establish the source and applicable permissions, then rebuild only its UI text and retain the upstream credits and license notices. Do not patch the opaque installer on the basis of the resource strings alone.
