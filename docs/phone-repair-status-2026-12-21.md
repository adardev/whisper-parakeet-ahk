# Phone patch recovery status — 2026-12-21

This is a point-in-time record of the rooted Samsung A54 (SM-A546E, Android 16) and the patch repository. It records verified state and explicitly marks what still needs an on-car or reboot check.

## Verified on the phone

- KernelSU modules `nemotron-session-patches` 1.11.5 (versionCode 28), `nemotron-recents-persistence` 1.0.0, `nemotron-noogle-bootfix` 1.1, `noogle-microg` v2026.10.26, `zygisk_lsposed` 2.2.3, and `zygisksu` 1.5.3 are enabled. The `fit3_health_suite` module is enabled; its description says its routine catalog is paused because a Frida hook crashed Samsung Health.
- The boot-completed KernelSU hook ran at 21:57 on Dec 21. Its log says the framework was ready, Nemotron Core was already at its bundled version, Recents delegated One UI Home to the dedicated persistence module, the remaining four APK controllers returned `already_active`, and SystemUI was already active.
- The Zygote namespace currently exposes these patch APK hashes: SystemUI `73df730f…e8b4e`, One UI Home `3021a6e5…e76c1`, and Android Auto rail `6e14eb65…d17cd8`. Waze status reported installed stock `7c72ea9b…15655` and expected/active Zygote candidate `bcd06705…e3932`.
- Android Auto's KernelSU controller now reads a stock/candidate hash manifest and stages the candidate from the module. Its resource builder finds all four rail dimensions by name and was rebuilt against the installed 18.1 base; the result was signed with the same local debug certificate and each patched dimension was verified as 1 dp. The installed Core app is now version 2.3 (versionCode 18) and includes the same generic manifest-driven controller.
- Dark mode is currently set to `ui_night_mode=2`; `dumpsys uimode` reports night mode `yes` and `mNightModeLocked=true`. It was left dark. At the time of this snapshot Android reports `mCarModeEnabled=false`, so the current connection-to-car transition was not observable.
- WhatsApp 2.26.49.97 is installed with Nemotron WhatsApp Hooks 0.4 (versionCode 4). LSPosed logs confirm startup and readiness for settings, retention metadata, native navigation, Updates ads, deleted messages, deleted statuses, view-once copies, and visual hooks.
- Google Maps is running. The recorded crash cause was microG GServices SQLite version 4 being opened by a provider expecting version 3. The database was recovered and old DB/journal copies remain under `/data/adb/nemotron-session-patches/backup-recovery-20261221/maps-gservices/`. The latest Maps downgrade errors in the device log are from before the recovery; a Samsung MTP background-service exception appears later and is separate from Maps.

## Storage finding

The phone's `/data` volume reported 105 GB used of 106 GB, with about 1.1 GB free. The largest user-data paths are `/data/media/0/Drive` (about 81 GB, including `music` about 55 GB and `gallery` about 25 GB), `/data/local` (about 2.8 GB), and `/data/adb` (about 3.8 GB). The Drive tree contains Syncthing marker folders and user content. No personal Drive, music, gallery, WhatsApp, or other app data was removed. `pm trim-caches 10G` did not change the available space.

## Preservation

- Repository branch `nemotron-root` is at commit `0dbc86c` and matched `origin/nemotron-root` before the documentation additions in this follow-up.
- The 33 pre-existing local files under `artifacts/` (567,787,192 bytes) remain in the worktree. A second copy was made at `C:\Users\adaredu\work\phone-root-patch-preservation-20261221\repo-artifacts-copy-20261221`; all file SHA-256 values were checked against the originals. The matching inventory is `C:\Users\adaredu\work\phone-root-patch-preservation-20261221\artifacts-inventory-20261221.csv`.
- Existing LSPosed configuration/log and patch recovery copies are retained under `C:\Users\adaredu\work\phone-root-patch-preservation-20261221\` and on the phone under `/data/adb/nemotron-session-patches/backup-recovery-20261221/`.
- The source and Nemotron module APK changes are committed and pushed. Personal screenshots/videos and the locally modified full WhatsApp APK in `artifacts/` remain local and were not published to GitHub.

## Remaining verification

- Recheck the Android Auto connection while it is actually in car mode and confirm the global mode remains dark. This snapshot had no active car mode.
- Verify the boot-completed patches after a real reboot. The native KernelSU boot hook is present and ran successfully in the current session; no reboot was done during this snapshot.
- The phone storage remains critically full because the large user media tree is intact. Cache trimming recovered no measurable space. The storage finding is documented; user media and patch backups were not deleted.
