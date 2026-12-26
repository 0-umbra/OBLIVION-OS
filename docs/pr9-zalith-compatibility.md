# PR #9 — Zalith 2.9.3 compatibility and integration

## Source gate

The existing implementation PR was open and unmerged on `arena/e837348b-oblivion-os` at `9a5a4c65537a598d663eabbdadefbd33b9b92d7c`, targeting `arena/13e90639-oblivion-os` at `5d0c75fdc8fb06e7fd350c77fd2e23eaaf7d74b8`. GitHub reported a normal open PR, not a draft. Its base and checkout matched before implementation.

The supplied Drive folder contained `ZALITH-part-00` through `ZALITH-part-04`, and no separate complete ZIP. Parts 00–03 were 94,371,840 bytes each, and part 04 was 29,372,847 bytes. All five downloaded SHA-256 hashes matched Drive's metadata. The Drive originals were not modified. Concatenating 00–04 produced `ZalithLauncher2-2.9.3.zip` (406,860,207 bytes):

- SHA-256 `927a12b33d84fe7fb2751ccc37e228ccf12bb076c7eb35fd329c53a3bf01bcf0`
- MD5 `1012d6a608458405f883be718de0469c`
- ZIP integrity test passed. Before extraction 2,395 entry paths were checked for traversal, duplicates and symlinks. The 1,850 extracted files match the path names and Git object hashes of the upstream [`2.9.3` tree](https://github.com/ZalithLauncher/ZalithLauncher2/tree/2.9.3), tag `a82ffd63b77cac3803132b953c574f49bc32d793`. The rebuilt ZIP, unmodified downloaded parts and extracted tree are outside Git in the sandbox; Drive is the durable copy of the five parts.

## Compatibility map

| Classification | Observed in Zalith 2.9.3 | OBLIVION decision |
| --- | --- | --- |
| A — directly reusable source | No source selected for direct reuse. Modules have project-level GPLv3 notices and some assets/dependencies have separate licenses. | No Zalith source, native library, UI asset, game data or legal text was added to the application or source ZIP. |
| B — navigation, themes, animation | `ui/screens/_Navigation`, typed Nav3 destinations, `ui/theme/ColorTheme`/`Theme`, optional animated transitions. Compose Material 3 and Kotlin lifecycle state. | Keep existing AppCompat navigation, semantic palette resources, and the system/Reduce Motion gates in `WorkspaceMotion`. No Compose migration. |
| B — floating handle, tabs, gestures | `GameBall`, `GameMenuSubscreen`, `FloatingBall`, `DualMenuSubscreen` and control settings. Game options use SDL input/game viewport. | Keep split XServer drawers, normalized drag positions and centre-touch routing. Add bounded size and opacity to the existing handle. Do not introduce a touch layer over the closed guest. |
| B — editing and presets | `LayerController/ControlEditor`, `ControlLayout`, observable layouts, button/joystick styles and the control editor's inspector dialogs. Kotlin serialization and Compose gesture infrastructure. | Adapt the canvas/inspector separation in the existing Java `ControlsEditorActivity`. Keep `.icp`, existing bindings, guest renderer and external controllers. Use transactional draft checkpoints rather than importing Zalith layout JSON. |
| B — settings and wallpaper | Typed settings registry backed by MMKV; `BackgroundViewModel` manages image/GIF/video and shared blur layers. | Continue using Android preferences, `HomeWallpaperStore` and bounded `WallpaperView` media/poster pipeline. Do not adopt MMKV, Coil, or Compose capture/blur dependencies. |
| B — downloads and logs | `game/download/engine` separates byte transfer, progress, batching and sinks; `LogViewScreen` reads a bounded tail with Sora/TextMate; the launcher has sharing actions. | Preserve existing runtime package installer and diagnostic storage/share paths. A future manager should expose real job state only and keep canceled or failed downloads separate from installation. Do not import the network or code-editor stacks. |
| C — separate game space only | Mojang version and asset manifests, authenticated accounts, Modrinth/CurseForge search and manifests, shader/resource-pack installation, mod-loader metadata. | Not integrated. Any future Minecraft space needs independent handling of accounts, service terms, storage and release assets; these are not Wine prefixes or configuration presets. |
| D — incompatible runtime | LWJGL and Java/SDL/native renderer modules, namespace/build and packaging assumptions, and game-specific touch injection. | Do not link or migrate. Wine, Box64, RootFS, permissions, container execution and package identity are the existing owners of those responsibilities. |

**License boundary.** The uploaded `LICENSE` is GPLv3, and source headers and the English README carry attribution and additional distribution terms. The README excludes official legal documents from the GPL grant. OBLIVION ships an LGPL 2.1 license alongside its own third-party notices. No relicensing or compatibility assumption was made: this pass independently implements interaction patterns without copying upstream code or content. Attribution for the design reference: MovTery and the Zalith Launcher 2 contributors.

## Initial compatible implementation

Control Studio adds a themed canvas, a movable tool strip, quick duplicate, drag/resize, optional snap and grid, undo/redo, reset to the saved layout, visual preview, and explicit Save/Discard. Existing label, icon, binding, type, scale, opacity, and toggle/mouse options remain live on the draft. Save commits only the layout, preserving other existing profile data; the editor does not autosave to the Wine session. The guest handle adds persistent size and opacity via a real Session action, while reusing the existing panel transitions, drag persistence and dismissal behaviour.

## Remaining work

No optional Minecraft workspace or standalone download manager was added. A complete bespoke design of all secondary forms, per-button advanced visual styling, the entire preset library, additional wallpaper fit/playback modes, configurable gestures, and expanded diagnostics search/filtering remain outside this first integration. No physical Android Go performance claim is made. The [previous review](pr9-premium-corrective-review.md) covers the existing palette, logo and centre-dismissal baseline and is not evidence for a new candidate.

## Signed candidate

- [Signed ARM64 APK](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420/artifacts/17533641353) and [exact source ZIP with pinned submodules](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420/artifacts/17532257432), built from `c80355b37864e12b2bcb38fbc2aa0ee91c8ff0d5`.
- APK SHA-256 `16170a265a3559122ce3e60ff1028d5557366314866b2ec181edf31d2e6b7c8a`. Package `com.oblivion.os`, version 11.3 (35), arm64-v8a. Existing certificate SHA-256 `de0f9048300e9a660cd4d560d9a210de9b78d9d599a93a8c1ebf044f403209db`.
- [Build and independent ARM64 runtime checks](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420). CI built `assembleDebug`, ran the unit suite, and checked signature, alignment, package, ABI and archive integrity. Local XML parsing (211 resource files), the appearance catalog tests, Python compilation and whitespace checks also passed. The initial signed attempt did not publish an APK after a dependency repository HTTP 429.
- Passed on this APK: [in-place upgrade](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420/artifacts/17533341461), [workstation routes, theme/logo proof and cold persistence](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420/artifacts/17532169574), [Wine guest centre dismissal, Back and PiP](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420/artifacts/17531444955), and [stock Android keyboard into the Wine guest](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51025412420/artifacts/17534011123).
- [Control Studio replay](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51027398834) passed on the same APK hash, after updating the test driver to dismiss the soft keyboard before tapping Confirm. It exercised adding, dragging, duplicating, undo/redo, preview, Save, Discard, and cold-persistence checks against a real `.icp` layout. The original run's Studio check stopped during profile setup and is not counted as a pass. See the [full-resolution Studio captures](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51027398834/artifacts/17532978498) and [in-repo screenshot sheet](../screenshots/review/pr9-zalith/control-studio.jpg).
- Handle size/opacity and additional Studio actions such as resizing and per-control settings were not independently replayed. The APK and source ZIP above are a matched pair; subsequent branch commits change test automation, documentation and screenshot evidence rather than Android app source.
