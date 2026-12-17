# Verifying the launcher and Wine session

The Android launcher, the guest desktop (`explorer.exe`), and the guest File Explorer (`wfm.exe`) are separate. Closing File Explorer should leave the Windows desktop and other guest programs running. **Exit** in the Android session menu should stop the container and return to the launcher without restarting Android or the app process. The upstream WFM binary and its own branding are unchanged; **File Explorer** and **File Explorer – About and Legal** are OBLIVION OS entry points.

## What CI can verify

- **Android CI** assembles the normal `arm64-v8a` debug APK, runs JVM unit tests, and verifies its package metadata, signature and alignment. This does not run Wine.
- **UI Screenshots** uses a separate x86_64, API 33 launcher-only APK. The populated home uses an app-private fixture on a disposable emulator, not a booted container. The workflow tests opening and dismissing Wallpaper Preview, About, Legal Notices and Diagnostics, then returning to the same Wallpaper pane. It also captures a smaller landscape viewport with an emulated cutout if available. APKs from this job are not meant for device testing.

## Physical ARM64 device checklist

Use the normal `oblivion-os-debug` artifact from Android CI. Update in place if Android accepts the existing debug signature; do not clear app data just to run this checklist. Note the device, Android version, ABI, graphics driver, Wine and Box64 version, and APK commit.

| Check | Expected result |
| --- | --- |
| Launch the container desktop, open File Explorer, open Notepad, then close File Explorer using its **X** and separately using its **File → Exit**. Repeat after reopening File Explorer from the session menu. | Only File Explorer closes each time. The desktop and Notepad still respond. No launcher restart. |
| Confirm **Exit** from the Android session menu, then launch the same container again. Repeat with a different container. | Exit returns to the existing launcher. Relaunch has no stuck preloader, no fixed-socket collision, and uses the selected container's files. |
| Back out of startup, confirm cancel, and immediately retry. On a disposable prefix, test a Wine update and cancel/complete a new custom Wine installation. | Shutdown releases the runtime lease. Failed or cancelled install does not overwrite a container or publish an incomplete Wine pattern. An update relaunches only after shutdown and prefix finalization. |
| Launch a shortcut. Background/resume, lock/unlock, then exit with MIDI/audio active if available. | Guest visibility and back navigation recover. The session does not get killed merely for changing focus; after session Exit, audio and MIDI connections release. |
| Choose a launcher image and a video (up to 1080p); preview and cancel, then apply and relaunch. Move/remove the source and try again. | Unapplied changes leave the saved background alone. Applied media survives relaunch with the document grant. A lost document falls back to static art. Video uses a muted loop only on the visible launcher home/Shortcuts or an explicit preview, and releases its decoder when hidden. |
| Save different guest desktop images in containers A and B. Cancel a replacement in A; duplicate A and replace the copy's image. Rotate or recreate the editor with the document picker open. | Each container uses its own saved image. Cancelling leaves the prior wallpaper unchanged. Changes to the copy do not leak into A or the Android launcher. |
| Inspect landscape with the cutout on both sides; swipe to reveal transient Android bars. Open and close a dialog, use the visible and system Back, and check the Settings category and rail. | Wallpaper fills the window rather than reserving a black strip. Controls avoid the cutout, transient bars do not reflow the layout, and Back returns to the prior screen. |

## If closing File Explorer still fails

Export **Diagnostics → Export logs** before clearing anything. Note which close action was used, whether the Wine desktop was still visible, and the time of the failure. If available, also collect the relevant Android crash-buffer excerpt (`adb logcat -b crash -d`) and whether `adb shell pidof com.oblivion.os` changed across the event. Review exported text before sharing it.

Compare the File Explorer unmap event, the Box64/Wine launcher exit code, the `wineserver` wait status, and any Android `FATAL EXCEPTION` or native signal. A File Explorer unmap alone is not an Android or Wine crash. The old code could restart Android's app process after launcher exit; that source finding does not establish the cause or ordering of the previously reported failure.
