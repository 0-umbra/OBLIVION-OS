# PC File Manager stability verification

## Audited PR #9 baseline

The pre-change PR head was `654c5d235f5f46c3447ece4d403e5cd74611f1d6` (an evidence-only commit on top of `9bdf1c8db883bb7d5aabf3cdab2c8a1ca0e256bb`). PR #9 remains on `arena/e837348b-oblivion-os` → `arena/13e90639-oblivion-os`. No PR was merged. PR #8 remained at `5d0c75fdc8fb06e7fd350c77fd2e23eaaf7d74b8` and PR #7 at `dc327e6776f3c3b58eff75dd2540293e4142a19f`.

| Baseline check | Evidence |
| --- | --- |
| Portrait and landscape Create/Edit Save; launcher video motion, restart, full-color 0% blur, image quality and restoration; Android About and Legal Notices | [Android 13 UI suite](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50266033030) |
| Real Windows File Manager About in an OBLIVION OS container | [Native ARM64 Android job](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50266032721); [device screenshot and Win32 control evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50265566913/artifacts/17212816855) |
| Upstream installer label and actual pre-download dialog | `Steam (Legacy) - Upstream installer` in `wine_startmenu.json`; [desktop prompt evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50260324278/artifacts/17209672891) |
| Normal debug APK assembly and JVM tests, signing metadata and zipalign | [Android CI baseline](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50266032728) |

## Changes and preservation

- Android's container browser previously forwarded ordinary documents via the same `exec_path` as a Windows executable. It now explicitly launches the shell desktop and starts the File Manager, which sends the document to a separate Windows process. That process checks the Wine association and invokes `ShellExecuteExW` with UI fallback disabled; it shows a useful warning when no suitable handler exists. An application launch result is not proof that the app can render that format.
- The File Manager is built from the public MIT-licensed WFM source, with its upstream credits and its existing CDIO dependency. It runs in Wine. The original executable, Wine and Box64 packages, registry namespace and prefix/install locations remain in place. Startup publishes the new verified executable beside the old one and never replaces an unknown file. If installation is blocked, the app uses legacy WFM instead of resetting the prefix.
- Public WFM source audit found an unbounded extension-to-30-character-buffer copy while rendering the file list, a size mismatch in the ListView type buffer, a fixed search buffer, and a worker that borrowed clipboard storage a second action could free. The source build bounds those copies and gives the file worker its own snapshot. These are concrete defects, not proof that they caused every reported device crash.
- A launcher status after the guest window maps is no longer treated as the Wine session's status. Android monitors the prefix separately and leaves it alone if the monitor fails. A WFM window closes its own process; the Android session Exit action still owns deliberate container shutdown.
- In the Windows file list, right-click or hold for the menu. **Select** enters touch selection; tap to toggle later items. **Clear Selection** or Esc leaves that mode. Keyboard actions route to the same operations when the file list has focus. A cut retains source data until a successful move. Paste defaults to no overwrite, refuses self/descendant folder moves, and only offers replacement for files; folders are never implicitly merged. Large operations run off the WFM UI thread and show item progress. Delete is permanent, confirmed, and does not follow Windows reparse points. There is no undo or external/system clipboard integration for file transfers.

## Physical Moto E13 checklist

Use the normal ARM64 APK from Android CI, not the x86 launcher-only artifact. Do not clear data. If the debug signing certificate differs from the installed app, Android will refuse an update; stop instead of uninstalling the existing copy. Back up any test documents and use a throwaway folder for destructive tests.

1. Run Create and Edit in both orientations, retaining an existing container and its saved drives, wallpaper, Wine version and theme.
2. Open File Manager via the session menu several times, navigate folders, open two windows, then close one. Confirm other Windows apps remain responsive. Exit through the Android session menu and relaunch the same container.
3. Open an actual text document and the original PDF that showed the issue. If the PDF has no handler, record the warning and confirm the desktop survives. With a Windows PDF reader installed and associated, confirm that its window renders the PDF rather than only opening an installer or viewer shell. Record reader version, Wine and Box64 preset, Android build and the APK commit.
4. Right-click with a mouse or virtual cursor and use touch hold. Test Copy/Cut/Paste and multi-selection across folders, conflicts, cancellation, immutable source data, invalid descendant moves, rename with extension retained, and confirmed deletion. Test mapped storage and a large file if available.
5. If a failure occurs, export Diagnostics before exiting or restarting. Record the file extension, whether the Open action came from the Android browser or Windows WFM, the active reader and any `OBLIVION-Startup` / `SESSION` log entries. Avoid sharing private file paths or documents unless needed.

## Native ARM64 document comparison

[The side-by-side run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278055779) booted separate disposable ARM64 Android/redroid instances. Both launched the guest through the Android file browser's activity and intent extras. It used the pre-change APK from run `50266032728` and the fixed APK at `f7b166d`.

| Case | Observed result |
| --- | --- |
| Pre-change APK, representative real PDF | Returned to the Android launcher without choosing Exit. Diagnostics record `Guest launcher exited; exitCode=0` and `Closing container: Wine session wait exitCode=0`. This reproduces the unexpected session close, not a native crash or the exact Moto E13 report. [Screen and diagnostics](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278055779/artifacts/17218593211) |
| Fixed APK, same PDF | The guest reported that no Windows app was associated, remained open, and returned to the launcher only after the test chose Exit. PDF bytes were unchanged. No PDF rendering was verified. [Screens and diagnostics](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278055779/artifacts/17217278540) |
| Fixed APK, actual TXT | The associated Windows app displayed the fixture text; the test verified the on-screen contents, not just process launch. Android Exit returned to the launcher. [Same evidence bundle](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278055779/artifacts/17217278540) |

The [normal ARM64 artifact build](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278357318) passed debug assembly, JVM tests, package ID `com.oblivion.os`, ABI `arm64-v8a`, signature verification and ZIP alignment. CI used its configured fallback debug-keystore cache; this is not a release-signed build.

The [native ARM64 File Manager run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278357215) at `d818201` also passed: actual File Manager About; long-extension listing and selection; repeated/concurrent guest WFM processes and window closure while Notepad stayed open; cross-folder batch copy and cut/paste via File Manager commands; real context-menu capture; and Android Exit. [Guest PNGs and Win32 probe report](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50278357215/artifacts/17219291151). The probe does not simulate physical touch, the virtual cursor or every conflict-dialog button.

## Focused conflict and Notepad verification

- The real **Replace**, **Keep Both**, and **Cancel** buttons were exercised for both copy and move. In each case the probe opens the actual conflict dialog, captures it, clicks the visible button, waits for the worker, and verifies exact source, original destination and `collision (2).txt` contents or absence as applicable. [Desktop screenshots and logs](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50281959835/artifacts/17219093035) · [Native ARM64 screenshots and probe report](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50283444376/artifacts/17220879098).
- The desktop Notepad error was resolved in the **test fixture**, not the launcher: import a text association into the disposable prefix's merged classes registry, then require the actual fixture bytes displayed by the Windows edit control rather than matching a window title. The [passing desktop run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50281959835) also covers the PDF warning and close/reopen without closing Notepad. Native ARM64 uses the normal association and passes its own document and Android Exit checks.
- The native Android touch harness achieved long-press, outside-tap dismissal and two-item touch selection. The [third attempt's evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50283444376/artifacts/17220229304) shows that selected-row contrast prevented OCR from reacquiring the filename, not that the guest file was missing. The harness now reuses the previously observed row coordinates for the next gesture. Only count subsequent touch steps as verified when their file and UI assertions pass.
