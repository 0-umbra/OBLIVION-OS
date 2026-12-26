# PR #9 — corrective premium build

PR #9 remains open and unmerged on `arena/e837348b-oblivion-os`, against `arena/13e90639-oblivion-os` at `5d0c75fdc8fb06e7fd350c77fd2e23eaaf7d74b8`. The corrective APK and source archive were built from `b121c1f2e36010306941d994b9615c17670da706` by the [signed build and verification run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50949636113). Subsequent visual-audit tooling did not change the APK code.

- [Signed APK](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50949636113/artifacts/17502251863) — `com.oblivion.os` 11.3 (35), ARM64 only. Raw APK SHA-256: `8e3af70321bb0b7a5fb0576c448cd2133449867f8c0c89152c43d3c06e67d9c2`. The authorized signer remains `de0f9048300e9a660cd4d560d9a210de9b78d9d599a93a8c1ebf044f403209db`.
- [Exact source ZIP](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50949636113/artifacts/17502190372) — includes pinned submodules; ZIP integrity checked in CI.
- [Matched visual comparisons](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50949636113/artifacts/17502900025) — `matched-workstation-1.jpg`, `matched-workstation-2.jpg` and the original device PNGs pair eight routes on the old and new signed APKs.
- [Gallery and applied-theme proof](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50951572024/artifacts/17501908793) — a separate replay pinned to the same APK SHA-256 waited for each gallery and About surface before capturing. Its `appearance.jpg` and original PNGs show both galleries, three applied palettes, and a cold restart. Use this artifact for gallery screenshots; the initial workstation capture did not always wait for the dialog transition.
- [Session proof](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50949636113/artifacts/17501812321) — `unified-handle-two-panels.png`, `unified-handle-centre-dismissed.png`, `unified-handle-centre-dismissed-no-system-motion.png`, `centre-dismissal.jpg` and the live Win32 traces.

## What changed

The second reference informed the dark graphite surfaces, restrained champagne detailing, desktop taskbar, persistent navigation and separate container library. The desktop now has a palette-aware ridgeline background and direct workspace routes. The library has real per-container status and launch/resume/overflow actions, with the existing creation and editing workflows. Settings moves the appearance galleries above the category controls. Input Controls, Shortcuts, Diagnostics and About use the workstation treatments; Diagnostics reads the real startup log. Common dialogs and session actions use themed surfaces and controls.

The mark gallery has 20 shapes plus the original. The palette gallery has 20 selectable palettes with light and dark variants, including Carbon & Platinum. Selecting a new mark or palette persists it immediately and refreshes the workspace. Android's installed app icon and cold-start icon remain fixed; the optional branded shortcut uses the selected mark on launchers that support pinning.

One compact handle still moves and remembers its position. A tap opens Input Controls and Session at opposite edges. While open, a transparent view accepts taps between them without dimming or drawing over the guest. It remains a touch target until both closing animations actually finish, and is gone once closed. Back dismisses both panels. Reduced Motion or disabled system animations removes the transition.

## Verified on the signed APK

The build and all four ARM64 runtime jobs passed on the APK with the digest above. For the workstation comparison, the same disposable host installed the signed old APK from `50945266483` (`f964cc2`) and upgraded to the new APK without clearing the test workspace. Captures used matching landscape geometry and the same real container and starting palette.

- **Workstation:** eight matched routes (desktop, settings, containers, container editor, shortcuts, input controls, diagnostics, and About). Verified real rendered Champagne Graphite, Forest Graphite and Arctic Teal, immediate logo changes on desktop, sidebar and About, and palette and logo persistence on cold restart. Checked navigation, Diagnostics sharing, legal notices and compact/expanded layout bounds.

- **In-place upgrade:** `adb install -r` preserved first install time, selected container and the Wine `C:` marker.
- **Keyboard:** stock Android IME displayed; the touchable probe IME committed text and Enter to the Win32 editor. See [keyboard evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50949636113/artifacts/17501978156).
- **Session:** real ARM64 guest accepted both drawer controls and preserved the handle position. Centre dismissal generated no mouse or click events in the probe's Win32 editor; normal movement, click and keyboard input resumed after closing. This was exercised with system animations on and off. Back still worked. Two PiP returns restored the same interactive Wine process.
- **Local checks:** 210 application resource XML files parsed; appearance catalog and contrast tests, Python compilation and `git diff --check` passed.

The four compact [in-repository previews](../screenshots/review/pr9-premium-corrective/) are made from these same Android captures. Use the linked artifacts for full-resolution PNGs.

## Scope not certified

Cloud results are from ARM64 Android, not a physical handset. The new visual pass does not certify a bespoke redesign of every secondary editor, popup, selector or Android-owned screen. Settings and Input Controls still reuse parts of their prior forms, and the container editor and individual dialog bodies have not each had a ground-up redesign. Many use the themed shared components. An already-running guest is not restarted for a theme change; a newly opened session picks up the persisted theme. Prior redroid video-wallpaper frame-advance limitations still apply.
