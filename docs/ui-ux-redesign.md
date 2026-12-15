# OBLIVION OS UI/UX architecture and redesign map

## Ownership boundary

OBLIVION OS owns the Android shell, navigation, container and shortcut management, configuration forms, input-control tools, file management, diagnostics, dialogs, loading/error feedback, and the controls layered over the runtime display. Wine owns the rendered Windows desktop and Windows application interfaces. The redesign therefore changes the Android product surfaces and the safely injected default guest wallpaper; it does not skin, replace, or alter Windows applications.

## Functionality map

| Product area | Owned surfaces and states | Preserved behavior |
|---|---|---|
| Opening and identity | Android 12+ splash, launcher/adaptive/monochrome icons, drawer header, About identity | Existing application ID, launch flow, and startup installation flow |
| Application shell | Toolbar, responsive drawer, workspace/support navigation groups, fragment transitions | Containers, Shortcuts, Input Controls, Settings, Diagnostics, and About destinations |
| Containers | Intro/action panel, responsive one/two-column cards, ready state, start/manage actions, first-container empty state | Launch, file manager, edit, duplicate, remove, storage information |
| Container editor | Create/edit welcome state, essentials card, scrollable Wine/components/environment/drives/advanced sections, validation, cancel/create/save action dock, loading state | Every prior field ID, value mapping, compatibility default, container JSON field, registry update, and asynchronous creation path |
| Shortcuts and files | Grid/list cards, location navigation, generic and shortcut empty states, paste action | Run/open, settings, copy/cut/paste, remove, location, favorites, folders, list/grid modes |
| Input | Profile workspace, pointer/opacity settings, import/export, controls editor, external-controller list and bindings | Profile persistence, editor behavior, mappings, gamepad input, import/download/export |
| Settings | Intro, grouped Mouse, Controllers, MIDI, Interface, System, and Advanced cards; persistent save dock | All preference keys and defaults except the explicitly requested new-user light appearance default; runtime versions and reinstall actions remain intact |
| Runtime host | Guest display plus redesigned OBLIVION navigation drawer, preload/download feedback, task/process/active-window/diagnostic tools | X server, Wine, Box64, graphics, audio, clipboard, PiP, controls, task manager, and launch sequencing |
| Dialog system | Shared title/message/content/actions surface plus configuration, storage, download, diagnostics, task, install, help, and confirmation content | Existing callbacks, choices, destructive confirmations, import/install flows, and legal attribution |
| Feedback | Branded preloader, focused field validation, empty cards, startup/diagnostic errors, progress indicators | Existing error handling and diagnostic collection |

## Design system

The default daylight system uses Warm Ivory `#F8FAFC`, White `#FFFFFF`, Soft Sky `#DCEEFF`, Ocean Blue `#3478B9`, Teal `#39AFA0`, Green `#64A878`, Gold `#E9B967`, Slate `#263547`, and Muted `#718096`. Semantic light/dark tokens are assigned in `values/styles.xml`; shared card, popup, field, action, badge, toolbox, and navigation drawables consume those tokens. The optional dark appearance uses low-glare navy surfaces while retaining the same semantic hierarchy.

Touch controls target at least 48 dp. Typography uses a compact 13/15/20–22 sp hierarchy, rounded 12–18 dp surfaces, restrained one-pixel outlines, and no expensive blur or shadow stack. Navigation and fragment changes use short platform fades only.

## Original identity assets

The **Horizon Crest** is an original open-hexagon emblem combining a mountain summit, golden sun, horizon, and reflected lake. Its editable source is `artwork/oblivion_horizon_emblem.svg`; Android uses a transparent vector at `res/drawable/ic_oblivion_emblem.xml`, transparent density-specific legacy icons, an adaptive foreground, and a monochrome icon. Header and splash wordmarks are transparent PNGs with no opaque bounding box.

## Default guest wallpaper mechanism

`WineThemeManager` already owns the safe asset-to-BMP path. Built-in wallpaper IDs resolve under `app/src/main/assets/wallpapers/`, are rendered to the guest cache, and are referenced through Wine's desktop registry entry. `wallpaper-1` now contains an original 1920×1080 mountain, lake, forest, blue-sky, and morning-light landscape. Its config opts into aspect-preserving `cover` rendering. Decode sampling and a display-matched output cap keep the packaged high-resolution source from becoming an excessive transient allocation on the target device.

A built-in wallpaper revision is included only in the runtime cache key. Existing containers using the default ID regenerate the updated packaged wallpaper on next launch; custom wallpapers and persisted container configuration are not changed.

## Responsive and performance decisions

- Container cards use one column on phone portrait widths and two columns at 600 dp or wider.
- Core screen padding increases on wide/landscape layouts; the runtime drawer uses a compact landscape header.
- Long editors and settings remain single scrolling surfaces to minimize fragment/object churn, with horizontally scrollable section tabs where necessary.
- Images are static/vector where possible. There are no blur layers, looping decorative animations, or large card shadow allocations.
- The full-HD wallpaper is sampled for the current guest display and rendered at up to 1080 pixels high; picker thumbnails are separately bounded.
- Runtime binaries, RootFS relocation, packaged compatibility components, container data, defaults unrelated to appearance, and compatibility identifiers are outside the redesign and remain unchanged.

## Legal and compatibility

The About surface keeps the Winlator LGPL-2.1 attribution and third-party project credits. Internal names required by native loading, Wine registry compatibility, GLX behavior, service stability, and upstream component download endpoints remain unchanged. New user-generated exports and logs use an `OBLIVION OS` public folder name; no existing files are deleted or migrated.
