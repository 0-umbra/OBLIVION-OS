# OBLIVION OS premium integration — PR #9

## Source baseline

The Drive parts `OBLIVION-part-00`, `-01` and `-02` were verified individually against Drive metadata before concatenation. The reconstructed 202,734,989-byte ZIP matched the original MD5 `3b4ed77f923a1de064c22368741551c4` and passed `unzip -tq`. Its SHA-256 is `e579519903c5298a6bdc2ac554e32568a87328cdb83d3dc155f24a626c8c5f8e`.

Against the requested branch tip `18e8d4def87b8eebf1c0141541bc333759eb4336`, the ZIP held 1,425 files and changed or added only `SessionEdgeDrawers.java`, `xserver_display_activity.xml`, `strings_workspace.xml`, `ic_session_handle.xml`, and `session_handle_surface.xml`. Other shared files matched Git blob-for-blob. The ZIP did not contain the Gladio and Vortek gitlinks; the branch keeps its pinned submodules. All five ZIP changes were imported verbatim in `6ee01d6` before further changes. No runtime engine, persistent container schema, mappings, or signing configuration was replaced.

## What to try

- **Settings → System → Theme palette**: choose from 20 distinct light/dark palette pairs. Carbon & Platinum is the existing default; Champagne Graphite matches the reference’s charcoal and warm gold. Switch Light/Dark before opening the gallery to preview that mode. The palette and previous mode are saved independently.
- **Settings → System → OBLIVION OS mark**: twenty new vectors plus the original emblem. Save Settings to apply a staged choice. The mark appears in the desktop toolbar and in-app headers, including About. A supporting Android launcher can pin a separate branded home shortcut; Android's manifest app icon remains fixed. The cold-start splash uses the app's fixed brand, not a user preference before launch.
- **Settings → System → Animation intensity**: Standard, Gentle, or Off. Reduce Motion and the platform animator switch override the choice. This covers the app's custom transitions, not the launcher’s or guest OS’s own effects.
- **Running session**: drag the three-line handle, or tap it to open the real Input Controls and Session panels together. Tap again or use Back to dismiss the pair. The handle persists normalized positions and is clamped to the cutout-safe region. Side panels each occupy no more than a third of the viewport; the center is not covered by a modal scrim. Closing via the handle/Back avoids intercepting guest clicks.
- Shared flat surfaces, controls, popups, list selection, and semantic accents are used by existing launcher and configuration screens (including container creation, editor tabs, diagnostics and session). Specialized editors retain their existing workflows; this is not a replacement of every layout or of the native Win32 guest UI.

## Build and tests

The [guarded workflow](https://github.com/0-umbra/OBLIVION-OS/actions/workflows/pr9-compatible-apk.yml) archives the exact branch source and pinned submodule contents, runs Gradle, requires the existing signer, verifies APK signature and alignment, and runs ARM64 cloud replays. Local resource XML, palette contrast and distinct logo catalogue tests are separate from Android runtime evidence. Physical Moto E13 testing remains out of scope.

### Signed delivery

- [Complete source ZIP, including pinned runtime submodule contents](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/artifacts/17500315489) and [signed debug APK](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/artifacts/17500580063), from `f964cc218da84dd9bc57924b24c5539ceeb838f5`. The published source ZIP passed the archive integrity check in CI. The subsequent PR commit adds this delivery record only.
- APK: `com.oblivion.os`, `arm64-v8a`, version code 35 / name 11.3. Raw APK SHA-256 `5135978c9bdad6cea89b1b5c1848b5681274e3a539c2488d860d99b06801c01f`. Original signing certificate SHA-256 `de0f9048300e9a660cd4d560d9a210de9b78d9d599a93a8c1ebf044f403209db`.

### Final results

The [guarded build and all four ARM64 runtime jobs](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483) passed. All runtime jobs verified or recorded the digest of the exact published APK. Local checks included parsing all 198 application resource XML files, palette contrast and emblem catalog tests, reproducible resource generation, Python compilation and `git diff --check`. The earlier candidate's drawer-dismissal crash was fixed before the APK above was built.

| Test | Evidence |
|---|---|
| Fresh and cold-restart desktop, all six real destinations, Back/Home, Diagnostics share, legal notices, independent scrolling at compact and expanded sizes | [Workstation screenshots and logs](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/artifacts/17499688154) |
| Real Forest Graphite and Aperture choices, skin visibly applied, both choices retained after restart; dark appearance and Reduce Motion after Activity recreation | [Same workstation runs](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/job/157272418116) |
| Same-signer in-place install preserved first install time, selected container and Wine `C:` marker | [Update evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/artifacts/17499804095) |
| Movable handle, on-disk normalized position, simultaneous open and Back dismissal, two interactive PiP returns to the same Wine process, rendered frame changes and actual Win32 mouse/keyboard input | [Session and PiP evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/artifacts/17500411951) |
| Touchable Android test IME sent `orbit42` followed by Enter to the Win32 edit control; Back dismissed the IME | [Keyboard evidence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50945266483/artifacts/17498344377) |

Limits: no physical phone or Android Go performance benchmark, no independent pixel audit of every palette and specialized screen, no full launcher wallpaper media or guest compatibility matrix, and no stock-IME interoperability certification. The previously known ARM redroid video-wallpaper playback limitation is not reclassified. The report’s Android validation used disposable container state; it did not uninstall a user’s app or clear their data.
