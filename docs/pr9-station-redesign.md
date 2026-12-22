# PR #9 — workstation visual correction

## Reference and design decisions

The user-supplied [before photo](../screenshots/review/pr9-station/user-supplied-before.jpg) is the installed OBLIVION OS home, not the target. It shows a full-bleed high-contrast wallpaper, independent brand tile, one large floating launcher stack, and a sparse horizontal destination strip. The change replaces that composition rather than lifting those components into another corner.

I revisited the verified Zalith 2.9.3 archive (see [integrity and licensing audit](pr9-zalith-compatibility.md)). The observations below are from the UI definitions that render the reference, not a claim of running the upstream APK:

- `MainScreen.kt`: short, persistent top bar; common icon geometry, title bound to navigation, short groups of right-hand actions, distinct task strip. Adapted as a bounded header with a line of separation and a consistent action icon family.
- `LauncherScreen.kt`, `HomeGrid.kt`, `HomeCards.kt`: dense home content in a grid and contextual action menu, version/account selection separated from the primary play action, small typography steps between metadata and titles. OBLIVION uses an original wallpaper bay and selected-container console, with no account, game/version or server cards borrowed from Zalith.
- `SettingsScreen.kt`, `_Navigation.kt`: category navigation next to content; active selection remains visible as the content changes. Content motion is directional and route-specific rather than animating all the chrome. OBLIVION retains its own reduced-motion gates and route history, with new wide labeled navigation and a compact icon rail on narrow screens.
- `ControlEditor.kt`, `ControlEditorElements.kt`, `EditorDialogs.kt`: central editing surface, grouped tools and contextual inspectors. OBLIVION uses a neutral canvas and grouped tool bands; edit, preview and draft persistence are still the same native `.icp` workflow.
- Zalith dialog and popup layouts use smaller localized action clusters with a stable title and separated content/actions. OBLIVION applies flatter section headings, shared compact surface edges and restrained highlights. No Zalith branding, code, assets or dependencies were imported.

## Implementation boundaries

Split landscape/tablet desktop; stacked portrait; weighted compact tabs; a sidebar on expanded home and workspaces; a slimmer icon rail on narrow workspaces. Wallpaper is rendered in its own bay on Home, with a legibility wash behind the caption only. The live console separates selected name, resolution, Wine build, phase, and the existing launch/return and configuration actions. Existing container choice and dock preferences are retained and bounded inside the new console; PiP still uses the existing top-clearance rule. Launcher orientation can follow the device; Wine and editor orientation are unchanged.

The common tool surfaces, section lines, secondary typography and icons now cover the container library and form, shortcuts, input/profile management, Studio, settings, wallpaper, theme and mark galleries, download progress, diagnostics/log surface, shared dialogs/popups and guest panes/handle. This is not a new download manager or a rewrite of every legacy nested dialog. No changes to Wine, Box64, RootFS, mappings, saved profile formats, signed app identity, or guest event dispatch were made by the visual correction.
