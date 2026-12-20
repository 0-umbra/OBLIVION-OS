# OBLIVION OS — Carbon & Platinum workstation

**PR:** [#9](https://github.com/0-umbra/OBLIVION-OS/pull/9), `arena/e837348b-oblivion-os` → original base `arena/13e90639-oblivion-os` (`5d0c75fdc8fb06e7fd350c77fd2e23eaaf7d74b8`). This work starts from the PiP/signing audit at `02c191e3514ea2f82ca43ad2c6c0891247e40122`.

## Architecture and startup

`MainActivity` previously wrote `show_shortcuts_first=true` when the user visited Shortcuts, then read it to decide what a subsequent Activity should open. This coupled browsing history to startup. Ordinary launch now opens the original Containers desktop, ignoring that legacy preference. The app does not delete the preference or change stored container data. Explicit in-app launches (including the guest profile editor and file-manager entry) still work. Android's FragmentManager restores the live back stack when an Activity is recreated, so a theme change or restored task does not discard intentional page history.

The toolbar gear opens Settings inside the workstation shell. Sidebar and content scroll separately. The left column uses 25% of normal width and 30% below 600dp (with a width cap on large screens); labels may wrap rather than requiring a grid. Back pops existing detail/page history; Home clears that history and restores the full-width wallpaper desktop with the original selector and launch control. The sidebar Containers page reuses the same `ContainersFragment`, not a second container manager. Shortcuts, Input Controls, and Settings likewise use their existing data and actions. Diagnostics and About are actual pages; Diagnostics shares its clear/export code with the retained guest-side dialog, and About opens the existing legal content inline. Confirmations and Android document/share pickers remain appropriately modal.

Settings categories are scroll targets on one continuous form instead of six mutually hidden panels. The existing settings IDs, save paths, wallpaper editor, and application preferences remain in use. Color/locale recreation restores the workstation rather than re-launching through a preference.

## Visual system and branding

- Graphite `#282A2D`, Platinum `#D5D0C5` and Warm White `#F4F1EA` are the foundation. Light uses paper-like surfaces and dark uses graphite with platinum ink. Cool steel and restrained semantic colors are reserved for focus, feedback and status; the previous periwinkle surfaces are no longer used in the workstation palette.
- Sidebar navigation uses original 24-unit outline glyphs at consistent stroke weight; existing guest-side and specialized editor icons are not being replaced with fake or unrelated controls. Panels use fine outlines and modest radii. Wallpaper-facing elements retain a dark backing for legibility on custom media.
- Static contrast calculations for the sidebar tokens: light labels **7.03:1**, light selected **11.76:1**, dark labels **7.85:1**, dark selected **11.60:1**. Text on the solid platinum action fill is **9.88:1**. These verify the token pairs, not every possible foreground/background combination.
- Default wallpaper is a static slate-to-carbon gradient. Custom image/video import, preview, trim, decode and fallback still use the existing media code. Home and Shortcuts retain playback. The known ARM64 redroid video-frame limitation is not reclassified as a handset defect.
- **Logo selection is pending.** The existing emblem, wordmark and launcher icon remain unchanged. The user's 20-logo reference remains the selection sheet; no concept has been promoted to final branding. Symbol, wordmark lockup, app icon and light/dark exports follow the selected concept in a later pass.

## Motion

The motion helper uses short, cancellable View animations: button press squeeze; sidebar selection and page slide/fade; a sliding Settings category marker; one reveal per scrolled settings section; a bounded two-pass Diagnostics loading shimmer; a settings-save check; dialog enter/exit fades; container-picker expansion feedback; and a one-shot Storage percentage count-up. Storage scan callbacks are coalesced instead of queuing a render for each file. Toggles retain native checked-state feedback. Reduce Motion is saved in Settings → System and also respects Android's animator preference where available. Reduced motion skips nonessential transitions; content and feedback remain visible. No continuously animating wallpaper effect or sticky book-bar animation was added.

## Verification and scope

The original contrast tests were retained and updated to gate the Carbon & Platinum anchors instead of the retired periwinkle palette. All Gradle unit tests passed in the [signed build](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/job/156293438218). XML parsing, Python compilation, `git diff --check`, and rejection of the historical clipped ring captures also passed locally.

| Exact signed APK test | Result | Evidence |
|---|---|---|
| Fresh startup and restart after Shortcuts; all six destinations; separate Back/Home; Diagnostics share; inline legal notices | Passed on ARM64 redroid | [Workstation job](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/job/156294245245) · [PNG captures and logs](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/artifacts/17376357736) |
| Light/dark; Activity recreation; appearance and Reduce Motion persistence; compact and expanded landscape; independently scrolling panes | Passed on scoped Android UI test | [Same captured workstation run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/job/156294245245) |
| Existing v35 → redesign install | `adb install -r` passed; install timestamp, selected container, and Wine `C:` marker survived. Fresh RootFS provisioning and Wine remained functional in the runtime tests. | [Update evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/artifacts/17376032280) |
| PiP | Two direct launcher returns; same Wine process and live desktop, verified Win32 touch/cursor/key input | [PiP evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/artifacts/17376522152) |
| Android software IME → Win32 | Rendered test IME typed `orbit42`, Enter reached Win32, Back hid IME and cleared the desktop | [Keyboard evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651723072/artifacts/17375854188) |
| Storage Info | Light and dark at 1600×720 and 960×720; complete 195×195 rendered ring and Android Back in all four cases. Numeric contrast at least 13.96:1 light and 13.10:1 dark. | [Storage evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651723072/artifacts/17376468179) |
| Custom image wallpaper | DocumentsUI picker, preview, Apply, stored bytes and cold-restart persistence passed. Video decode and trim are not re-certified in this redesign run. | [Wallpaper evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50652077229/artifacts/17376218558) |

**Signed APK:** [artifact `17376352000`](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50651366114/artifacts/17376352000), built from `973a8030a0b63d16a6d5a68cb85fe2fa4efed813`. `com.oblivion.os`, version code 35/name 11.3, `arm64-v8a` only. Signature and alignment verified. Original signer SHA-256 `de0f9048300e9a660cd4d560d9a210de9b78d9d599a93a8c1ebf044f403209db`; raw APK SHA-256 `f089d0d5e5629d2f3fafed87c2f9091cbc82277e6b64e6044c3d34ea72690e80`. This earlier build is the one used for the supplemental keyboard, Storage Info, and wallpaper replays above.

**Latest signed APK (includes unchecked toggle contrast fix):** [artifact `17375839554`](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50652671283/artifacts/17375839554), source `1f96586248739e042d47c335a109bc090d850d86`, raw APK SHA-256 `2fb726f9d2bed98e396d2ed951d4ec8f1bcd93cb92f8867436908205822544f0`. Same package, ABI, version and original signer. The first attempt was rate-limited by Maven Central; the [retry](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50652671283) passed signing, unit tests and alignment. Its exact bytes also passed [in-place update](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50652671283/artifacts/17376906800) and [two interactive PiP returns](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50652671283/artifacts/17376749364). The final [workstation replay and PNG captures](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50652671283/artifacts/17376827541) also passed all six destinations, Back/Home, fresh and restart startup, appearance/Reduce Motion recreation, and compact/expanded viewport checks.

The scoped tests did not independently exercise every editor/mapping action, a background process death distinct from Activity recreation and cold restart, every motion effect timing, or stock IME interoperability. The full launcher suite was not rerun. The app's existing Wine/Box64/RootFS and storage/mapping implementations were not replaced.

The target Moto E13, physical performance/low-memory profiling, OEM keyboard variation and full-app animation timing are not inferred from emulator runs. Guest keyboard and PiP acceptance before this design stage remain recorded in the [input investigation](pr9-final-input-investigation.md) and [PiP/signing audit](pr9-final-pip-signing-audit.md). No uninstall, app-data clear, mock guest, or live container-data migration was used. Diagnostics clear remains a user-confirmed action, not an automatic operation.

## Captures

[Dark Settings](../screenshots/review/pr9-carbon-workstation/carbon-dark-settings.jpg) · [Light Diagnostics](../screenshots/review/pr9-carbon-workstation/carbon-light-diagnostics.jpg). These previews are scaled real emulator captures from the workstation run before the follow-up unchecked-control tint adjustment, not design mockups. See the workstation artifact for original PNGs and viewport coverage.

## Exact files changed

Changes relative to the pre-redesign audit commit (`02c191e`); this excludes unrelated local edits.

```text
M	.github/scripts/pr9_release_replay.py
A	.github/scripts/pr9_release_workstation.py
M	.github/scripts/pr9_storage_ring.py
M	.github/scripts/test_launcher_wallpaper.py
M	.github/workflows/pr9-compatible-apk.yml
A	.github/workflows/pr9-workstation-replay.yml
M	app/src/main/java/com/oblivion/os/ContainersFragment.java
M	app/src/main/java/com/oblivion/os/MainActivity.java
M	app/src/main/java/com/oblivion/os/SettingsFragment.java
A	app/src/main/java/com/oblivion/os/WorkspaceInfoFragment.java
D	app/src/main/java/com/oblivion/os/contentdialog/AboutDialog.java
M	app/src/main/java/com/oblivion/os/contentdialog/ContentDialog.java
A	app/src/main/java/com/oblivion/os/contentdialog/DiagnosticActions.java
M	app/src/main/java/com/oblivion/os/contentdialog/DiagnosticsDialog.java
M	app/src/main/java/com/oblivion/os/contentdialog/LegalNoticesDialog.java
M	app/src/main/java/com/oblivion/os/contentdialog/StorageInfoDialog.java
A	app/src/main/java/com/oblivion/os/core/WorkspaceMotion.java
A	app/src/main/java/com/oblivion/os/widget/WorkspaceLoadingView.java
A	app/src/main/res/anim/workspace_back.xml
A	app/src/main/res/anim/workspace_dialog_in.xml
A	app/src/main/res/anim/workspace_dialog_out.xml
A	app/src/main/res/anim/workspace_enter.xml
A	app/src/main/res/color/workspace_nav_text.xml
A	app/src/main/res/color/workspace_toggle_tint.xml
M	app/src/main/res/drawable/button_positive.xml
A	app/src/main/res/drawable/ic_workspace_about.xml
A	app/src/main/res/drawable/ic_workspace_back.xml
A	app/src/main/res/drawable/ic_workspace_containers.xml
A	app/src/main/res/drawable/ic_workspace_diagnostics.xml
A	app/src/main/res/drawable/ic_workspace_home.xml
A	app/src/main/res/drawable/ic_workspace_inputs.xml
A	app/src/main/res/drawable/ic_workspace_settings.xml
A	app/src/main/res/drawable/ic_workspace_shortcuts.xml
M	app/src/main/res/drawable/launcher_scrim.xml
M	app/src/main/res/drawable/nav_rail_item_bg.xml
M	app/src/main/res/drawable/popup_surface.xml
M	app/src/main/res/drawable/preloader_surface.xml
M	app/src/main/res/drawable/rail_glass.xml
M	app/src/main/res/drawable/settings_group.xml
M	app/src/main/res/drawable/surface_card.xml
M	app/src/main/res/drawable/surface_card_compact.xml
M	app/src/main/res/drawable/toolbox_surface.xml
M	app/src/main/res/drawable/wallpaper_fallback.xml
M	app/src/main/res/drawable/workspace_glass.xml
A	app/src/main/res/drawable/workspace_nav_item.xml
D	app/src/main/res/layout/launcher_navigation.xml
M	app/src/main/res/layout/main_activity.xml
M	app/src/main/res/layout/settings_fragment.xml
M	app/src/main/res/layout/settings_rail.xml
M	app/src/main/res/layout/settings_wallpaper.xml
A	app/src/main/res/layout/workspace_diagnostics.xml
A	app/src/main/res/layout/workstation_sidebar.xml
M	app/src/main/res/values/colors.xml
M	app/src/main/res/values/strings_workspace.xml
M	app/src/main/res/values/styles.xml
A	app/src/main/res/values/styles_workstation.xml
M	app/src/test/java/com/oblivion/os/core/ThemePaletteTest.java
A	docs/pr9-carbon-workstation-redesign.md
A	screenshots/review/pr9-carbon-workstation/carbon-dark-settings.jpg
A	screenshots/review/pr9-carbon-workstation/carbon-light-diagnostics.jpg
```
