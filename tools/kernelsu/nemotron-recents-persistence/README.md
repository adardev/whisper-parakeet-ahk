# Nemotron Recents Persistence

This KernelSU module mounts the verified One UI Home APK candidate into the Zygote mount namespace. It leaves the APK under `/system` unchanged. `service.sh` waits for a stable Zygote and Package Manager, validates the stock and candidate hashes, verifies the mounted hash, and restarts only One UI Home when a new mount is needed.

Version 1.1 keeps a small watchdog alive after boot. Every 30 seconds it checks the mount point; after a Zygote PID change or a missing mount it waits for the framework to settle, validates both hashes again, and restores the bind mount. Unknown hashes fail closed and are logged rather than overwritten.

On-device diagnostic:

```sh
cat /data/local/tmp/nemotron-recents-persistence.log
sh /data/adb/modules/nemotron-session-patches/oneui-control.sh status
```

The log records verified startup state and any recovery/failure. It does not record app or conversation data.
