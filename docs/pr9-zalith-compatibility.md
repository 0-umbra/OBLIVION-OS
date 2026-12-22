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
