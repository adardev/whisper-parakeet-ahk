# Noogle recovery after KernelSU late load

Current recovery: see [the November 14 recurrence and verified reboot test](youtube-music-recurrence-2026-11-14.md).
Version 1.1 adds a verified backup and automatic recovery of the known v4/v3
GServices cache mismatch after microG is registered, including after the
one permitted soft restart. The older pending findings below are historical.

## Problem

On the Galaxy A54, DFRoot loads KernelSU as an LKM after Android has already
scanned system packages. Noogle's OverlayFS can then expose microG at
`/product/priv-app/GmsCoreMG/GmsCoreMG.apk` while Package Manager still reports
the previous Google Play Services path. This mismatch can leave microG clients
crashing after startup.

## Recovery module

`tools/kernelsu/noogle-bootfix` is a small KernelSU module. Its
`boot-completed.sh` waits eight seconds, checks that the microG APK exists, and
compares `pm path com.google.android.gms` with the expected path. It only runs
`ksud soft-reboot` if Package Manager reports a different path. A marker keyed
to `/proc/sys/kernel/random/boot_id` prevents repeated restarts during the same
Linux boot. It does not open UI or change the Noogle module.

The module logs checks to `/data/local/tmp/nemotron-noogle-bootfix.log`.

## Verification and limits

Installed and enabled on the A54 under KernelSU. A KernelSU soft restart ran
the hook and logged the expected microG path, so no additional restart was
triggered. A full power-off/cold boot was not tested because this device uses
temporary LKM root and a cold boot could remove the active root session. Check
the log after the next planned reboot before treating cold-boot recovery as
verified.

### Incident on 2026-12-19

After a KernelSU module update, the live Noogle overlay exposed
`GmsCoreMG.apk`, but Package Manager still reported Google's old
`/product/priv-app/GmsCore/GmsCore.apk` path. It also reported the stock
Services Framework path and no installed Play Store companion. The Nemotron
module's `boot-completed.sh` wrapper was calling
`components/nemotron-noogle-bootfix/boot-completed.sh`, while the actual
component directory was `components/noogle-bootfix`; therefore the recovery
hook was skipped. The wrapper path is corrected. The hook now checks all three
Noogle package paths before considering recovery complete, and logs GMS, GSF,
and Companion paths together.

The corrected wrapper and main boot script were installed, then one controlled
KernelSU Soft restart was requested. After ADB returned, Package Manager
reported GMS at `GmsCoreMG` version `0.3.17.252432`, GSF at
`GoogleServicesFrameworkMG`, and Companion at `PhoneskyMG` version
`0.3.17.40226`. Companion is intentionally hidden for user 0, so `pm path`
does not list it; its package `codePath` confirms the mounted APK. The bootfix
log recorded all three paths and the v4 GServices cache was archived with a
verified backup before microG recreated schema v3.

Samsung Device Care had also suspended GMS again because **microG Services**
was off in **Maximum power saving → Essential apps**. It was enabled there;
Package Manager changed to `suspended=false`. `RUN_IN_BACKGROUND` was set to
`allow`, and `com.google.android.gms` was already present in the device-idle
whitelist. The microG process was running after these changes. A log review
showed no GMS fatal exception in the sampled recent entries.

## YouTube Music database issue

YouTube Music 9.43.51 currently crashes when it queries microG's GServices
provider: `SQLiteException: Can't downgrade database from version 4 to 3`.
The affected file is microG's private `gservices.db`; a copy was saved to
`/sdcard/Download/gservices.db.backup`. No app data or accounts were cleared.

The active KernelSU shell profile returned UID 0 but had an empty effective
capability set, so it could not read or rename that app-private database. The
database repair remains pending until a root session with filesystem access is
available. Do not clear all microG data as a workaround: that can remove
microG's stored account state.

### Estado tras la reparación del 5 de noviembre de 2026

Consulta el apartado **Incidente del 5 de noviembre de 2026: YouTube Music y
ubicación** en `microg-noogle-kernelsu-setup.md`. La base GServices incompatible
fue apartada tras confirmar un respaldo idéntico; YouTube Music abrió sin el crash
de SQLite. Maps mostró la ubicación GPS. El proveedor Positon respondió HTTP 404,
por lo que ubicación de red sigue pendiente. No se hizo reinicio adicional para
probar arranque en frío.

### Reaparición y reparación del 6 de noviembre de 2026

El error volvió en YouTube Music 9.43.51. Se repitió el mismo procedimiento documentado en `microg-noogle-kernelsu-setup.md`: respaldo SHA-256 verificado de la base activa, detención de microG, renombre de solo `gservices.db` a `gservices.db.incompatible-20261106-1623` y recreación automática al iniciar el proveedor. YouTube Music llegó a `MusicActivity` sin otro crash de downgrade. Se preservaron los datos de ambas aplicaciones.
