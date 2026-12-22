# PR #9: full-display wallpaper and glass integration

## Patch intake

- Repository and only working branch: `0-umbra/OBLIVION-OS`, `arena/e837348b-oblivion-os`, [PR #9](https://github.com/0-umbra/OBLIVION-OS/pull/9).
- Before editing, GitHub reported open/unmerged and the local and remote head both resolved to `8e5560debd4903887f654d47f65f0b05748bdfe8`. PR base: `5d0c75fdc8fb06e7fd350c77fd2e23eaaf7d74b8`.
- Downloaded the exact Drive attachment `OBLIVION-OS-glass-wallpaper-layout.patch` (25,691 bytes); metadata and downloaded bytes matched SHA-256 `ef206b25cb4c696fb34c90b1f8f14a35092538436a99800b8335b72e84cac550`.
- Inspected the 22 target paths and the MainActivity hunks. The supplied unified diff has no pre-image blob hashes or base commit header. Its context matched the **verified current PR head**; `git apply --check --index` passed before any edit. `git apply --index` applied all 22 files (124 insertions, 96 deletions) as commit `89c2bdf`. No conflicts, rejects, force apply or tree replacement. Follow-up adaptation is separately reviewable. Four pre-existing unrelated working-tree modifications were not staged.

## Design and preserved behavior

- `main_activity.xml` and `MainActivity`: one match-parent `WallpaperHost` is permanently below `LauncherChrome`; no fragment owns or reparents the media. Image posters center-crop; the existing video crop and decoder fallback stay in `WallpaperView`. Interactive chrome uses cutout-safe padding independently of the backdrop. Secondary pages use the same still frame for a video wallpaper; supported home/shortcuts playback uses the existing lifecycle, low-memory and decoder policies.
- `containers_fragment.xml`, launcher dock/sidebar, glass resources and toolbar styles: rounded separated surfaces; tinted on-theme backgrounds with visible transmission, contrast borders, pressed/focused/selected states. The dock keeps Containers, Shortcuts, Input Controls and Settings. Top-left branding uses the selected OBLIVION OS mark; the secondary sidebar retains the brand and navigation history. No dedicated Workspace nav destination.
- `SettingsFragment`, Settings rail and Workspace layout: settings tab **Workspace** contains the existing image/video import, apply/reset, preview, dim/blur, palettes, logos, pinning (where Android supports it), and motion controls. New still-frame switch only changes launcher playback policy, not the saved media. Guest Windows wallpaper is still separate.
- Control Studio uses a bounded static poster underneath its editor canvas and an ink wash to preserve guides and control legibility. Existing `.icp`, undo/redo, preview, Save and Discard are unchanged in the editor logic. The native two-pane session implementation and input/launch/PiP paths are untouched; only deck headers, borders, tabs and handle appearance changed. Wine, Box64, RootFS, container formats, guest input and disk storage implementation remain unchanged.
- Native compositing uses flat tints and outlines, not real-time backdrop blur. Retained wallpaper blur is the existing optional media effect with its existing caps/fallbacks. Normal activities remain `sensorLandscape`; Android can override orientation in system-controlled multi-window and PiP.

## Verification and delivery

- Local: XML parsing, Python syntax, `git diff --check`, and palette/emblem plus glass contrast tests (simulated pure black and white backdrops; not a certification of every runtime UI state).
- CI: `PR 9 compatible APK verification` builds/signs ARM64 debug with the existing authorized signer, validates signature/alignment/package/ABI, runs Java unit tests, and archives the exact checkout including pinned submodule contents. Its native Android 13 jobs install artifacts from that same build for upgrade, guest/PiP/keyboard, Control Studio, and session-deck replays. Workspace proof imports a deliberately mismatched-aspect PNG from DocumentsUI, checks stored bytes and cold restart, measures wallpaper at each edge plus tint transmission, and captures the desktop/picker/Settings/Workspace/branding dialog/dropdown/secondary navigation.
- Exact changed-file list: `git diff --name-status 8e5560debd4903887f654d47f65f0b05748bdfe8..<source-sha>`. GitHub's PR Files Changed view shows the same patch plus any later test/report-only changes from the base.
- Device limit: Android 13 ARM64 CI, not physical Android Go, display cutout, every codec/GPU, or controller certification. The historical broad-suite results and prior APK do not certify this build.
