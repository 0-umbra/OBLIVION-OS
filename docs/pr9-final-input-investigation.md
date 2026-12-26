# PR #9 — final input and Picture-in-Picture investigation

> Historical snapshot. See the [later PiP and signing audit](pr9-final-pip-signing-audit.md) for the diagnosed overlap, interactive PiP pass and an APK signed with the original key. The keyboard evidence below remains valid.

**Verdict: NOT READY.** The launcher still did not expand the pinned guest in the observed test, two interactive round trips are not established, and the available rebuild is not signed with the v35 candidate’s key. No handset result is claimed. [PR #9](https://github.com/0-umbra/OBLIVION-OS/pull/9) remains open on its original base (`5d0c75fdc8fb06e7fd350c77fd2e23eaaf7d74b8`).

## Android software keyboard

**Confirmed application defect on v35.** A touchable Android test IME submitted `commitText("orbit42", 1)` to a native `EditText` and the control contained `orbit42`. The same IME started for `com.oblivion.os` with `inputType=0` (not a text editor); its visible text and Enter buttons dispatched Android `InputConnection` calls, but the Win32 `EDIT` did not receive the required text-and-Enter sequence. `returned=true` in the IME log is a transport acknowledgement, not guest delivery. Android 13’s fallback `BaseInputConnection` turns a multi-character commit into one `ACTION_MULTIPLE` event, and the old app consumed that event without forwarding any of the string unless it had exactly one Java character. This explains the multi-character loss without relying on an IME visibility flag. The old keyboard command also forced the IME without explicitly focusing a guest input target.

**Fix.** The guest touch surface now exposes a non-extracting Android editor connection and is the explicit focus/show target. Android’s fallback-style connection buffers composition on the Android side until it is forwarded as key events; it does not store the Wine document. OBLIVION OS forwards the whole committed string through its X keyboard path instead of swallowing multi-character commits. The change does not modify Wine, the guest prefix, controller routes, or PiP lifecycle.

**Rendering is a separate check.** The earlier stock LatinIME capture showed no visible guest keys even with the visibility bit set. The touchable test IME rendered and worked with the native editor on the same image, so redroid can composite an IME. This does not establish that every Android keyboard has the same behavior, or that stock-IME rendering alone explains the lost Wine text.

- [Exact v35 keyboard/control run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606173286/job/156152131998) · [PNG captures and IME/window dumps](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606173286/artifacts/17358575006) · [recovered IME recipient log](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606604001/job/156153219609).
- [Earlier stock-IME screenshot](../screenshots/review/pr9-final-input/v35-stock-ime-no-keys.jpg) — native redroid guest; no rendered keys. This is failure evidence, not a text-entry result.

**Passed on the exact rebuild with the test IME.** The signed APK identified below served the guest editor (`inputType=524289`, `TYPE_CLASS_TEXT | TYPE_TEXT_FLAG_NO_SUGGESTIONS`). Tapping the rendered test IME keys delivered the complete `orbit42` and Enter (`WM_CHAR 13`) to the real Win32 edit control. Android Back hid the IME, the guest drawer was accessible again, and the exposed lower desktop matched the pre-IME baseline within the probe’s image threshold. The same-host Android editor also received the text. No `adb input text` was used. The focused test IME path passes; stock LatinIME key localization/text entry and other production keyboards were not accepted by this check. The lower-region pixel differences are diagnostic only and do not identify key glyphs.

[Passing exact-APK keyboard job](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606975414/job/156154684725) · [before/visible/after-Back PNGs, Android focus/IME dumps and Win32 trace](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606975414/artifacts/17358157310) (`test-ime-guest.png`, `ime-back-restored.png`, `win32-ime.txt`, `input-control-logcat.txt`).

## Picture-in-Picture

**Passed in scoped tests:** the specifically identified OBLIVION guest task entered pinned mode. The Win32 program advanced its timer in the same PID while pinned (`216` in the first run, `220` in the later run), showing the original Wine workload survived PiP entry. SystemUI expanded the native control and then expanded OBLIVION OS in the first run. The [post-restore image](../screenshots/review/pr9-final-input/v35-after-systemui-restore.jpg) shows the original Win32 test window and guest drawer controls, not a fresh desktop. That capture alone does not establish frame advancement: the first pair of sampled frames did not demonstrate both paint states.

**Failed or incomplete:** native Android control expansion timed out in a later run, showing SystemUI expansion is not reliable on this redroid setup even without OBLIVION OS. In the separate guest replay, expansion timed out and an actual tap of the launcher’s **Return to session** still failed to restore the guest. The task dump kept guest task `#9` in `mode=pinned` while launcher `MainActivity` in task `#8` was top-resumed before and after the tap. This is a user-visible failure on the tested host, not evidence that Wine died. There is no isolated app surface or lifecycle failure requiring a PiP code change: the guest rendered after one framework expansion, and other attempts stopped before fullscreen recovery. Two consecutive returns, changing guest frames, recovered touch/cursor/keyboard and no duplicate windows remain unverified as a set. A timed-out expansion is not a pass.

- [First native control + guest run](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50605831819/job/156151106845) · [before/after screenshots and task/window logs](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50605831819/artifacts/17358335566).
- [Native control timeout](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606173286/job/156152131964) · [native control captures](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606173286/artifacts/17358395808).
- [Exact v35 launcher-return replay](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606604001/job/156153544568) · [screenshots, launcher action and task/window snapshots](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606604001/artifacts/17358590666).

## Build and scope

| | Original release candidate | Signed input test build (not an in-place update candidate) |
|---|---|---|
| Source | `80a11a75ac464a1e7266b924db64c8e4b948c1ed` | `ed5ee4c022c49b0ad8255a480c0a959d9ce222ed` |
| APK | [17356703355](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50603633808/artifacts/17356703355) | [17358590529](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606604018/artifacts/17358590529) |
| Raw SHA-256 | `c0b07584f71e79cf896ba398fc926721ed6649c189576fe34ccc327c5bec373e` | `453542093df701fb1892e5e3ecea6fbe9e7ce512f366f120d24eccc4aa39ebdc` |
| Signer SHA-256 | `de0f9048300e9a660cd4d560d9a210de9b78d9d599a93a8c1ebf044f403209db` | `eb54d6fa7f7b091e66f2a110f536436eed52ba389d82b7d66d6e19af1906af90` |

Both APKs are `com.oblivion.os`, v35/11.3, ARM64 only (`arm64-v8a`). The [successful input build job](https://github.com/0-umbra/OBLIVION-OS/actions/runs/50606604018/job/156153219965) verified package, ABI, signing and ZIP alignment. The simultaneous standalone build failed during `compressDebugAssets`; the signed artifact named above is from the successful same-source build, not the failed job. Do not try to install it over the existing differently signed candidate or uninstall/clear existing app data to make it fit.

The [earlier v35 Storage, Box64, update and scoped regression results](pr9-final-defect-closure.md) remain the baseline for that APK only. The full Android 13 suite was skipped. The app-source push also triggered the repository’s existing ARM64 guest workflow; its cancellation was not permitted. The targeted probes used disposable redroid instances, not user containers or a physical Moto E13. No user data, guest applications, RootFS, prefixes, or saved Box64 versions were cleared. The known native-redroid wallpaper limitation (no observed frame advance) still applies; Android 13 x86 video success does not resolve that environment limitation or predict handset behavior.

### Exact files changed for this investigation

- App: `app/src/main/java/com/oblivion/os/XServerDisplayActivity.java`, `app/src/main/java/com/oblivion/os/core/AppUtils.java`, `app/src/main/java/com/oblivion/os/widget/TouchpadView.java`, `app/src/main/java/com/oblivion/os/xserver/Keyboard.java`.
- Tests/CI: `.github/scripts/pr9_release_input.py`, `.github/scripts/pr9_input_probe/AndroidManifest.xml`, `.github/scripts/pr9_input_probe/Control.java`, `.github/scripts/pr9_input_probe/ProbeIme.java`, `.github/scripts/pr9_input_probe/guest.c`, `.github/scripts/pr9_input_probe/res/xml/method.xml`, `.github/workflows/pr9-input-investigation.yml`, `.github/workflows/android.yml`.
- Evidence: this report, `screenshots/review/pr9-final-input/v35-after-systemui-restore.jpg`, `screenshots/review/pr9-final-input/v35-stock-ime-no-keys.jpg`.
