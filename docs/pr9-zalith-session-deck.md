# PR #9 — Zalith-compatible session menu

The verified `2.9.3` archive was used as the source reference, not the launcher screenshot. The [archive and license audit](pr9-zalith-compatibility.md) records all five part checks, the reconstructed ZIP hash `927a12b33d84fe7fb2751ccc37e228ccf12bb076c7eb35fd329c53a3bf01bcf0`, ZIP integrity and the comparison of all 1,850 extracted files against the upstream tag. The original parts were left unchanged.

## Source-to-behavior map

Paths here are relative to Zalith's `ZalithLauncher/src/main/java/com/movtery/zalithlauncher/` unless noted.

| Source inspected | Behavior translated into OBLIVION |
| --- | --- |
| `ui/screens/game/GameScreen.kt` (`GameScreen`, its view model and menu composition) | Session-scoped menu state owns the handle and both panes; in-game input is gated while the menu is showing. The OBLIVION deck gates pointer targeting through the scrim and keeps Android key events on the deck while open, allowing existing guest key releases. It does not pause Wine. |
| `ui/components/Draggabble.kt` (`FloatingBall`), `ui/screens/game/elements/GameBall.kt`, `setting/GameUiSettings.kt` | First-use top-center anchor, touch-slop distinction between tap and drag, viewport clamp, save on completed drag, cancellation on interrupted gestures, closed/open glyph and opacity. OBLIVION keeps its normalized saved positions, adopts top-center only as a default, and keeps a 48–72 dp target, adjustable opacity and a reset action. No hidden-handle mode that can strand the user. |
| `ui/components/Menu.kt` (`MenuState`, `DualMenuSubscreen`, rows for actions, switches and sliders) | One state brings in two inset one-third-width panels with short opposing slides and a dimming backdrop that consumes dismissal taps. Independent scroll/touch surfaces preserve the opposite panel while making changes. The native equivalent uses the existing `WorkspaceMotion` settings and Android animation scale. |
| `ui/screens/game/elements/GameMenuSubscreen.kt` (`ControlOverview`, `ControlMouse`, `ControlGamepad`, `ControlGesture`, `GameActionContent`), `setting/ControlSettings.kt` | A fixed control-tab strip above the left content. The right session list uses grouped actions and settings, including inline handle preferences. The left adapts the useful overlap into Input, Mouse and Gestures; old gamepad bindings remain available through profile management. No swipe-to-switch tabs, matching the source pager setting. |
| `ui/screens/game/elements/ReplacementControlDialog.kt`; `ui/screens/main/control_editor/{ControlEditor,ControlEditorElements,EditorDialogs,EditorOperations}.kt`; `LayerController/.../{ControlEditor.kt,layout/ControlLayout.kt,layout/ControlLayer.kt}` | Profile selection and opening the editor are separate actions. An active profile opens the existing transactional Studio; a successful save reloads that profile into the same guest. Without an active profile, the same action opens the existing profile manager. OBLIVION retains `.icp`, key binding, shape, text/icon, opacity, move/resize, duplication, history and save/discard rather than importing Zalith's layered format. |

**License decision:** the relevant Zalith files bear GPLv3-or-later headers, the uploaded distribution includes GPLv3 and attribution terms, and OBLIVION's root license is LGPL 2.1. No Zalith implementation, assets, or build dependencies were imported. This is an original Java/Android Views implementation of the observed behavior. Design reference attribution: MovTery and the Zalith Launcher 2 contributors.

## Intentional differences and boundaries

- User-requested landscape launcher orientation is restored via `sensorLandscape`; Android may still override explicit orientation policy in some large-screen or windowed modes. The guest orientation remains untouched.
- The active XServer resolution is shown in the Display group. Fit/fill, screen effects and magnifier operate live. Changing the guest pixel resolution still requires configuring the container before launching. There is no live guest resolution restart, Minecraft hotbar or GLFW/SDL key layer, gyro feature, telemetry chart, replacement runtime, or new generalized preset manager.
- Profile and element editing use the existing editor/inspector and saved formats. The new entry does not add arbitrary per-button color/border styling or a new preset format. Shared preferences for Wine, Box64, themes, logos, wallpaper and other launcher settings are unchanged by this pass except when the user deliberately changes supported menu settings.

## Verification gate

Local XML/reference checks, Python compilation, shell syntax and palette tests passed. The first CI run (`51038684858`) stopped during `:app:compressDebugAssets` and did not emit an APK. The retry increases only the CI Gradle heap and reports asset compressor failures more precisely; it does not alter runtime asset contents or packaging formats.

The retry built and signed `com.oblivion.os` v35 / 11.3 (`arm64-v8a`) from `483198af4c03b9cac2539f94fbb70d063592e953`. [APK](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51039144658/artifacts/17538927624) and [matching pinned-submodule source ZIP](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51039144658/artifacts/17537404434). APK SHA-256: `bb8460b214eaea33487e5243560de70f2c8fb6e55d1694e6f2736d9b8ee4da5b`. [Build run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/51039144658) passed the debug build, unit tests, integrity, package, ABI, certificate and alignment checks.
