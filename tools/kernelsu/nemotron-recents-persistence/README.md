# Nemotron Recents Persistence

This KernelSU module mounts the verified One UI Home APK candidate into the Zygote mount namespace. It leaves the APK under `/system` unchanged. `service.sh` waits for a stable Zygote and Package Manager, validates the stock and candidate hashes, verifies the mounted hash, and restarts only One UI Home when a new mount is needed.

Version 1.1 keeps a small watchdog alive after boot. Every 30 seconds it checks the mount point; after a Zygote PID change or a missing mount it waits for the framework to settle, validates both hashes again, and restores the bind mount. Unknown hashes fail closed and are logged rather than overwritten.

Version 1.2 uses an advisory file lock that is released when the process ends, so a stale lock directory cannot prevent startup after a reboot. It checks Zygote's mountinfo for the APK bind mount: Android's `mountpoint` returned false for this file mount, causing unnecessary repeated hashing. The session-patches hot installer delegates this target to this module while it is enabled, and its update installer now includes the immersive-status watchdog. On 2026-12-22 the updated watchdogs ran on the A54, rejected duplicate starts, and the expected APK hash was present in both Zygote and One UI Home. A full device reboot was not performed for this check.

On 2026-12-26 the A54 was checked again after the user reported the patch missing. The module had no `disable` marker, its service process was running, and the candidate hash `3021a6e55ced80be2e7e5c2e06af945aca811a4094df5f4e0d9550a5d56e76c1` was mounted in both Zygote and the live launcher. One UI Home was force-stopped and relaunched; the new launcher process inherited the same candidate mount. This confirms the live session was patched and reloaded; it does not claim a cold-boot test was run during this check.

On-device diagnostic:

```sh
cat /data/local/tmp/nemotron-recents-persistence.log
sh /data/adb/modules/nemotron-session-patches/oneui-control.sh status
```

The log records verified startup state and any recovery/failure. It does not record app or conversation data.
