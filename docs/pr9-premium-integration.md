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
