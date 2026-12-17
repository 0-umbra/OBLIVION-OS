# OBLIVION OS UI/UX architecture and redesign map

## Ownership boundary

OBLIVION OS owns the Android shell, navigation, container and shortcut management, configuration forms, input-control tools, file management, diagnostics, dialogs, loading/error feedback, and the controls layered over the runtime display. Wine owns the rendered Windows desktop and Windows application interfaces. The redesign therefore changes the Android product surfaces and the safely injected default guest wallpaper; it does not skin, replace, or alter Windows applications.

## Functionality map

| Product area | Owned surfaces and states | Preserved behavior |
|---|---|---|
| Opening and identity | Android 12+ splash, launcher/adaptive/monochrome icons, drawer header, About identity | Existing application ID, launch flow, and startup installation flow |
| Application shell | Toolbar, responsive drawer, workspace/support navigation groups, fragment transitions | Containers, Shortcuts, Input Controls, Settings, Diagnostics, and About destinations |
| Containers | Floating intro/action strip, responsive one/two-column reference rows over the live wallpaper (name, runtime summary, ready pill, selected ring), primary Launch pill + overflow management, scrollable first-container empty state | Launch, file manager, edit, duplicate, remove, storage information |
| Container editor | Create/edit welcome state, essentials card, scrollable Wine/components/environment/drives/advanced sections, validation, cancel/create/save action dock, loading state | Every prior field ID, value mapping, compatibility default, container JSON field, registry update, and asynchronous creation path |
| Shortcuts and files | Grid/list cards, location navigation, generic and shortcut empty states, paste action | Run/open, settings, copy/cut/paste, remove, location, favorites, folders, list/grid modes |
| Input | Profile workspace, pointer/opacity settings, import/export, controls editor, external-controller list and bindings | Profile persistence, editor behavior, mappings, gamepad input, import/download/export |
| Settings | Intro, grouped Mouse, Controllers, MIDI, Interface, System, and Advanced cards; persistent save dock | All preference keys and defaults except the explicitly requested new-user light appearance default; runtime versions and reinstall actions remain intact |
| Runtime host | Guest display plus redesigned OBLIVION navigation drawer, preload/download feedback, task/process/active-window/diagnostic tools | X server, Wine, Box64, graphics, audio, clipboard, PiP, controls, task manager, and launch sequencing |
| Dialog system | Shared title/message/content/actions surface plus configuration, storage, download, diagnostics, task, install, help, and confirmation content | Existing callbacks, choices, destructive confirmations, import/install flows, and legal attribution |
| Feedback | Branded preloader, focused field validation, empty cards, startup/diagnostic errors, progress indicators | Existing error handling and diagnostic collection |

## Design system

The palette is extracted pixel-for-pixel from the Zalith Launcher 2 reference screenshots (Drive folder "Zalith launcher 2 references"). Dark tokens (the primary system): accent `#BFC2FF` (periwinkle, from the Launch / Add Game Folder buttons), on-accent `#272B60` (the Launch label), selected surface `#444559` (the All(2) pill, Release chip, and Download pill), primary text `#E4E1EC`, secondary text `#B2B2C3`, label `#C7C5D0`, strong border `#46464F`, status badge `#E8B9D5` on `#47263C`, void background `#0E0D14`, surface `#17141F`, elevated `#1F1D2B`, control `#252334`, outline `#3A3848`. Home surfaces layered over the wallpaper are the translucent scrims `#B814121E` (cards/rows) and `#590E0D14` (status band). The light theme uses neutral cool greys (`#F2F2F6` / `#FAFAFC` / `#17171F` / `#5C5C6A`) — never warm ivory — with the same periwinkle accent family and a deeper indigo `#5A5FCB` for control contrast. Semantic success/warning/error colors are unchanged functional tokens. Espresso, Copper, and Ivory are fully removed from user-facing UI; `ThemePaletteTest` pins the exact reference hexes, contrast ratios, and the absence of both rejected palettes and legacy ocean tones.

Touch controls target at least 48 dp. Typography uses a compact 12/13/15/18 sp hierarchy with sans-serif-medium titles and buttons, rounded 10–14 dp surfaces (pill-shaped accent buttons), restrained one-pixel outlines, and no expensive blur or shadow stack. Navigation and fragment changes use short platform fades only. The launcher runs in sticky-immersive full screen (`AppUtils.hideSystemUI`, reapplied on every window-focus regain), so the system bars and gesture indicator stay hidden while the app is active and only peek transiently on swipe.

## Original identity assets

The **Horizon Crest** is an original open-hexagon emblem combining a mountain summit, moonlit sun, horizon, and reflected lake, rendered in the reference palette (periwinkle `#BFC2FF`, moon `#E4E1EC`, indigo `#5A5FCB` on void `#14121E`). Its editable source is `artwork/oblivion_horizon_emblem.svg`; Android uses a transparent vector at `res/drawable/ic_oblivion_emblem.xml`, transparent density-specific legacy icons, an adaptive foreground (0.68 safe-zone fit), and a monochrome icon. Splash and logo PNGs are recolored to the same palette with no opaque bounding box. No Zalith Launcher logo, artwork, or branding is used anywhere.

## Default guest wallpaper mechanism

`WineThemeManager` already owns the safe asset-to-BMP path. Built-in wallpaper IDs resolve under `app/src/main/assets/wallpapers/`, are rendered to the guest cache, and are referenced through Wine's desktop registry entry. `wallpaper-1` now contains an original 1920×1080 mountain, lake, forest, blue-sky, and morning-light landscape. Its config opts into aspect-preserving `cover` rendering. Decode sampling and a display-matched output cap keep the packaged high-resolution source from becoming an excessive transient allocation on the target device.

A built-in wallpaper revision is included only in the runtime cache key. Existing containers using the default ID regenerate the updated packaged wallpaper on next launch; custom wallpapers and persisted container configuration are not changed.

## Home screen live wallpaper

The Android home surface (Containers workspace) floats its intro and container cards over `widget/WallpaperView`, a live backdrop that renders the packaged default wallpaper with a slow drift. The view now sits at activity level behind the transparent toolbar so the wallpaper runs full-bleed (including the status-bar band) and is shown only while the Containers fragment is visible. Integration treatment: a constant 14% dim plus a pre-built 132 dp top gradient scrim seat the floating panels and keep white chrome legible — both allocation-free and drawn only while frames run. It is Zalith-style decoration for the Android shell only and never touches the guest desktop. Memory behavior: bounds-checked decode downsampled to at most 1600 px in RGB_565 with one shared bitmap slot, no decode on low-RAM devices, animation stop with a retained static frame on `TRIM_MEMORY_RUNNING_LOW`, full recycle to a plain void wash on `TRIM_MEMORY_BACKGROUND`, and a frame cap of about 25 fps that halts whenever the view is not shown.

## Responsive and performance decisions

- Container cards use one column on phone portrait widths and two columns at 600 dp or wider.
- Core screen padding increases on wide/landscape layouts; the runtime drawer uses a compact landscape header.
- Long editors and settings remain single scrolling surfaces to minimize fragment/object churn, with horizontally scrollable section tabs where necessary.
- Images are static/vector where possible. The only looping animation is the bounded home live wallpaper (see above); there are no blur layers or large card shadow allocations.
- The full-HD wallpaper is sampled for the current guest display and rendered at up to 1080 pixels high; picker thumbnails are separately bounded.
- Runtime binaries, RootFS relocation, packaged compatibility components, container data, defaults unrelated to appearance, and compatibility identifiers are outside the redesign and remain unchanged.

## Legal and compatibility

The About surface keeps the Winlator LGPL-2.1 attribution and third-party project credits. Internal names required by native loading, Wine registry compatibility, GLX behavior, service stability, and upstream component download endpoints remain unchanged. New user-generated exports and logs use an `OBLIVION OS` public folder name; no existing files are deleted or migrated.
