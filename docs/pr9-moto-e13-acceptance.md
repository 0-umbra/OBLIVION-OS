# Physical Moto E13 acceptance checklist — PR #9

**Status: not run on a handset.** Record the tested APK build commit, Android/Moto software version, update source version, free storage, and date. Capture screenshots or short screen recordings and the in-app Diagnostics log with timestamps. Use test files and a spare container for destructive checks.

| Check | Pass evidence |
| --- | --- |
| In-place update and data | Back up important files first. Record container names and one known file/hash per container. Install the signed APK **over** the old one; do not uninstall or clear data. If Android rejects the update, record the error and stop. Reopen existing containers and confirm names, drives, settings and fixture hashes are unchanged. |
| Original and prepared wallpapers | Import a compatible H.264 MP4 (e.g. 480p24), then a detailed clip that needs preparation (e.g. 1080p60). For both, record visible motion in **Preview and Home** and confirm the source file is unchanged. Diagnostics should distinguish original playback from a prepared copy. |
| Blur and display | For both clips, check 0%, 25%, and 50% in Preview and Home. At 0%, look for correct aspect ratio and no stretch; at 25% and 50%, confirm blur changes while frames still advance. Return to 0% and verify it stays sharp. |
| Resume, display wake and restart | Background for 30 seconds, return; switch the screen off and wake; restart the app. In each case record several seconds of actual motion after returning, not just a poster or a “playing” label. |
| Memory pressure | With no unsaved guest work, reproduce pressure by switching between ordinary apps. If using a lab ADB connection, optionally send `adb shell am send-trim-memory com.oblivion.os RUNNING_CRITICAL`; record if Android rejects or does not deliver it. Look for a temporary still without loss of the applied wallpaper, then resumed frame changes once pressure clears. Record the hold/recovery timestamps and any watchdog or decoder errors; do not require recovery while Android still reports low memory. |
| Input inside Windows | Verify virtual cursor movement and clicks; type a known line in a guest editor using the on-screen keyboard. In a controlled guest gamepad tester, exercise A press/release, left-stick right/up, and return to center. Record the **guest** readings separately from Android pairing or binding UI. |
| File Manager | In the spare container create a test folder; copy and move the fixture, rename it, test a conflict and Cancel, and delete only the test copy. Compare the surviving file's hash and verify File Manager reopens while the session stays alive. |
| Stability and cleanup | Run wallpaper playback and a representative guest session for at least 30 minutes. Repeat input and file checks, note heat/memory warnings and any unexpected exits, then close and reopen the container. Record whether the original data and applied wallpaper remain intact. |

**Release evidence:** mark each row Pass, Fail, or Not run. For a failure, include the exact build, reproduction steps, last known moving frame or delivered input, and the applicable Diagnostics excerpt. Emulator and redroid results cannot satisfy this checklist.
