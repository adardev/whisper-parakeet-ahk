# Samsung Health Data SDK → Firebase

Nemotron reads Samsung Health through the official Samsung Health Data SDK and writes one snapshot per day to
Firebase Firestore:

```text
/health/{anonymousFirebaseUid}/snapshots/{yyyy-mm-dd}
```

Firebase Authentication must have **Anonymous** sign-in enabled. The app uses
the dedicated Firebase project (`samsung-health-adardev`) and stores the anonymous refresh token in Android
encrypted preferences. The Web API key can be changed from Settings if needed.

Add this match to the Firestore rules (the NAS uses Admin SDK, so it bypasses
client rules):

```text
match /health/{uid}/snapshots/{date} {
  allow create, update: if request.auth != null && request.auth.uid == uid;
  allow get: if request.auth != null && request.auth.uid == uid;
  allow list, delete: if false;
}
```

The owner-only `get` permission is required for Nemotron to verify an uploaded
document by reading it back. It does not permit listing snapshots or reading
another user's health data.

Before connecting, Samsung Health must be installed and its developer mode for
Samsung Health Data SDK must be enabled. On the phone: Samsung Health → ⋮ →
Settings → About Samsung Health → tap the version repeatedly → Developer mode
(Samsung Health Data SDK) → enable data reading. Then use the app's Samsung
Health setup action to approve the requested read permissions.

The NAS/server should read the data with Firebase Admin credentials. The old
Health Connect, LAN webhook, and Syncthing health-file paths are no longer used.

Enabling the Fit3 tile may trigger at most one automatic transfer attempt per
local day. When disabling it, the tile now syncs and waits for Firebase's success
response before freezing Samsung Health or checking whether Bluetooth can be
disabled. If the SDK read, network upload, or timeout fails, the tile stays
enabled and Bluetooth stays on. A failed automatic attempt can be retried by
toggling off, which forces a fresh transfer, or through **Enviar ahora**.
The read only requests data types whose Samsung Health Data SDK permissions are
currently granted, and optional streams use short timeouts. Firebase requests
have bounded call timeouts and two upload attempts so a slow endpoint cannot
keep the foreground transfer alive in a long retry loop.
# Battery and connection lifecycle (19 Oct 2026)

`HealthDataService.getStore()` binds to Samsung Health. The previous code used
the SDK's default coroutine scope, which the app never cancelled; the A54 showed
Nemotron still bound to `PrivilegedHealthService` more than 30 minutes after a
health operation. Stores now receive the setup Activity's lifecycle scope or
the one-shot transfer service scope, so finishing either operation cancels the
SDK client. Automatic sync is limited to one attempt per day, and the off-toggle
performs a confirmed sync before freezing the Health provider.

Recovery check on the A54 (19 Oct 2026): Samsung Health and Fit3 Plugin had been
disabled, but Bluetooth was still on. Re-enabling them did not erase Health
records. The SDK returned 9 exercise records for the prior 30 days, and
Firestore confirmed the snapshot upload for 2026-10-19 (`last_successful_upload_date`).
The tile-off path was changed to await that same success before freezing Health
or checking Bluetooth. After recovery, the packages were left enabled
and Bluetooth on so the user can continue using the watch.

## Fit3 tile contract (20 Oct 2026)

The tile controls Samsung Health and Fit3 Plugin together, even when the watch
temporarily loses its Bluetooth connection. A disconnected watch must not change
an intended off tap into another reconnect attempt.

- On: unhide and unstop Samsung Accessory, `com.samsung.wearable.fit3plugin`,
  and `com.sec.android.app.shealth`;
  ensure they are enabled (including migration from older builds that disabled
  dependencies), repair missing Health Connect grants, and enable Bluetooth
  when needed. Send the SDK's `REQUEST_MANAGER_CAPABILITY` to the plugin's
  exported `MobileConnectionReceiver`, then send Samsung's
  `ACTION_HM_REQUEST_CONNECT` for the saved Fit3 address to its HostManager
  receiver. The capability request alone did not establish a Bluetooth link.
  Confirm the Fit3 GATT connection within 25 seconds; otherwise report that the
  watch is still disconnected.
- Off: wait for the Health SDK read and confirmed Firebase upload, request Fit3
  disconnection, then `pm hide` and force-stop Samsung Health and Fit3 Plugin.
  Galaxy Wearable's package state is not changed by this tile. If no other
  Bluetooth peripheral is connected, also hide and stop Samsung Accessory so
  its SAP service cannot restart. These are hide
  operations, not package disables; Health Connect grants are retained.
  If Fit3 was the only connected device, turn Bluetooth off and verify the link
  went down. Preserve Bluetooth when another device is connected.
- Galaxy Wearable remains under manual control; the Fit3 tile does not enable,
  hide, or force-stop it. Fit3 connection requests continue through the Fit3
  plugin's HostManager service and receiver.
  Sleep Mode uses a bounded direct BLE exchange and leaves plugin state as the
  Fit3 tile set it.
- The pre-disconnect sync wait is bounded at 60 seconds. An unsuccessful upload
  is reported and local Health data is preserved; it does not trap the tile on.
- While a Fit3 tile operation is in progress, its label stays `Sincronizando`
  and its state remains active. While Quick Settings is open, the service
  reapplies that state every 500 ms to prevent One UI from restoring the
  cached off appearance, and republishes it if tile listening restarts. It
  continues through brief tile-listener stops and ends with the operation;
  then the tile returns to the actual Fit3 state.
- The busy guard is shared between tile service instances to prevent overlapping
  taps from starting multiple transfers or opposing connection requests.

Package toggles use fresh KernelSU root commands with an explicit user (`0`).
`pm hide`/`pm unhide` state is verified through `dumpsys package`; grouped tiles
query only their target packages. No Shizuku fallback is used.

A54 verification with the installed Core APK on 20 Oct 2026:

- 19:45:43: Firebase upload succeeded; an off tap with Bluetooth already off
  disabled Samsung Health successfully.
- 19:46:23: an on tap re-enabled Health and confirmed Fit3 connected.
- 19:47:45: Firebase confirmed the next upload before disconnection.
- 19:47:54: the connected-watch off tap confirmed Bluetooth off, Fit3 link down,
  and Samsung Health disabled. Fit3 Plugin was still enabled in this historical
  build; the current Fit3 tile now pauses it after disconnection.

The branch retaining Bluetooth for a second connected device was not exercised
in this session. The other tiles were inspected in code; their individual
device behaviors have not all been verified.

## Cold Fit3 plugin reconnection — 21 October 2026

The first plugin-freezing build enabled both packages and sent
`ACTION_HM_REQUEST_CONNECT` to `SAPHolder$ExternalDisconnectListener`. The
receiver requires Samsung's `ACCESS_UNIFIED_HOST_MANAGER` permission, which
shell/Shizuku does not hold. `Broadcast completed: result=0` was therefore
not evidence of delivery or connection. At 11:44:57 it completed without
starting the plugin; the tile subsequently logged `conectado=false`.

`MainInfoActivity` is exported without that permission. Opening it at 11:48:00
started HostManager under the Samsung plugin UID, and Samsung confirmed
`onAccessoryConnected` at 11:48:06. Its dashboard displayed the paired Fit3 and
its 100% battery level. The first working reconnect build used this public entry
point, rather than the protected CONNECT broadcast. The
separate Galaxy Wearable package can remain disabled. Only Core was rebuilt
and updated; UI and Keyboard were not updated in this change.

Verification with the updated Core APK using the real Fit3 TileService through
`cmd statusbar click-tile`:

- 11:50:22: Firebase confirmed the Health snapshot upload before disconnection.
- 11:50:31: Fit3 was the only Bluetooth device; Bluetooth and its link were
  confirmed off, both Health and Fit3 Plugin were disabled, and the plugin had
  no running processes.
- 11:51:00: an on tap restored the packages and enabled Bluetooth.
- 11:51:03: the public plugin activity started successfully and Quick Settings
  collapsed.
- 11:51:06: the tile confirmed the live GATT link (`conectado=true`).
- 11:51:07: Samsung confirmed `onAccessoryConnected` and connection state `2`.
  The dashboard again displayed the Fit3 at 100% battery. Galaxy Wearable
  remained disabled throughout this cycle. The watch was left connected.

### Verified background startup

To remove the visible plugin dashboard, the current source sends the Health
Connectivity SDK capability request explicitly to `MobileConnectionReceiver`.
The installed Samsung APK declares that receiver exported without a sender
permission, in its default process. Its Application's `onCreate` invokes
`HostManagerApplication.init` (including `NSHostManager.init`) and
`HMApplication.init`. The receiver's capability request path does not launch an
Activity. This initializes Samsung's backend without invoking its protected
CONNECT receiver or opening a window.

After reconnecting ADB, the background request started HostManager at 12:34:22
and Samsung confirmed its SAP session at 12:34:30 without launching an Activity.
The plain tile worker was subsequently found in `do_freezer_trap`: Samsung had
frozen Core before it could publish the successful connection and clear the
tile's busy state.

The tile now starts itself as a temporary `connectedDevice` foreground service
only for the explicit connection/disconnection operation. It uses a deferred,
low-priority notification, returns `START_NOT_STICKY`, removes the notification,
and stops its started service in `finally` after refreshing the tile. No Activity,
overlay, permanent worker, periodic poll or additional wakelock was added.

The final Core build compiled and was installed in place. A real tile cycle
confirmed:

- 12:41:03: Health's snapshot was uploaded to Firebase.
- 12:41:12: Bluetooth/link off, Health and Fit3 Plugin disabled, plugin processes
  absent.
- 12:41:34: the on tap started the bounded operation.
- 12:41:37: the background SDK receiver was invoked.
- 12:41:40: Core confirmed `conectado=true`; Samsung confirmed SAP connection
  state `2` in the same second.
- The Quick Settings hierarchy showed `Bluetooth, adarlpz's Fit3` and the Fit3
  tile without its busy subtitle. The underlying resumed Activity remained
  Nemotron UI; no plugin/Watchmanager Activity was launched.
- The Fit3 TileService finished with `startRequested=false` and no foreground
  notification `9025`. A normal QS binding may remain while the panel is visible.
  The separate DND keep-alive feature retains its existing connected-watch rule.

The watch was left connected. Galaxy Wearable remained disabled and neither
the UI nor Keyboard APK was changed.

### Sincronización al apagar Fit3 (17 nov 2026)

El servidor ejecutaba el cron cada minuto, pero Firebase respondía 404 para el snapshot de Samsung Health del día. En el teléfono, el SDK agotaba 15 segundos consultando 30 días de ejercicio; por eso se cancelaba la transferencia y Fit3 informaba que no se confirmó la subida. Los 25 permisos del SDK estaban concedidos.

`SamsungHealthManager` consulta primero el ejercicio desde el inicio del día y pide `TOTAL_DURATION` con el intervalo de fechas `[hoy, mañana)`. El rango anterior con ambos extremos en hoy producía `InvalidRequestException: Time Range is invalid`. Se intenta también recuperar el histórico previo durante hasta cinco segundos: si no responde o falla, el snapshot conserva los registros de hoy, y no garantiza contener todos los registros históricos. Los demás tipos de datos conservan su ventana anterior.

Tras instalar Core, al apagar el tile el SDK leyó tres sesiones y el agregado de 9104.418 segundos; Firestore confirmó la subida y el servidor leyó 151.7403 minutos. A las 15:32 el cron actualizó la tarea por su conciliación normal; el registro siguiente confirmó que Ejercicio ya no figuraba pendiente. No se completó manualmente. La versión instalada incluye además manejo de errores del histórico opcional; ese manejo adicional compiló, pero la prueba real anterior observó el caso de espera agotada.

## Full history archive and cold package recovery — 20 December 2026

Samsung Health Data SDK queries now page the complete exercise-session and body
composition history from 1970. Every public `ExerciseSession` value is retained,
including type/count, title/comment, heart-rate and cadence summaries, route,
per-session logs, and swimming details. Weight measurements are no longer
reduced to the latest point. The daily `/snapshots/{date}` document stays small
for existing NAS readers; full records are idempotently stored as prefixed
documents in the existing `/health/{uid}/snapshots` collection.
Large JSON records split into `_archive_record_...` manifests and
`_archive_chunk_...` documents. The owner-only `get` rule permits exact
readback checks; collection listing stays denied. The NAS's exact
`/snapshots/{yyyy-mm-dd}` lookups keep returning the daily view. The NAS Admin
account can recover all prefixed
archive documents. A daily snapshot is written only after every record and
chunk upload succeeds. The Fit3 transfer requires both exercise and
body-composition read permissions and fails visibly if either complete history
cannot be read.

To rebuild a record on the NAS, read each `_archive_record_...` manifest,
fetch matching `_archive_chunk_{recordId}_{index}` documents for indices
`0..chunkCount-1`, concatenate their `data` strings in index order, then parse
the result as JSON. The full records archived this way are `EXERCISE` and
`BODY_COMPOSITION`; the daily document carries the other recent Health streams
unchanged.

On the A54, `com.samsung.wearable.fit3plugin` was uninstalled for user 0. The
matching Samsung-signed `2.2.14.26111751` base APK and KernelSU overlay were
available locally. Restoring the exact Samsung base restored the package and
let `fit3_native_routine_sync` reapply its checked overlay. The separate
`com.samsung.android.app.watchmanager` package remained hidden and suspended.
A background capability request, HostManager service start, and the Fit3
plugin's explicit connect broadcast completed with Bluetooth enabled. No
Galaxy Wearable tile action was used. The root package-enable action also now
restores an existing system package for user 0 if a prior
`pm uninstall --user 0` left it absent, and attempts to remove a package
suspension before enabling it. Package state reports suspension separately so
the tile can recognize a suspended group as off. On this phone, however,
`com.samsung.android.lool` owns Samsung Health's suspension and Android keeps
it suspended even after a root `pm unsuspend`. The tile now stops and reports
that state instead of attempting a Health transfer that Samsung's SDK rejects
as “Samsung Health is not installed”. Samsung Health was removed from Device
Care's **Sleeping apps** list (it was not in **Deep sleeping apps**) and added
to **Never auto sleeping apps**. After a phone reboot, Package Manager still
reported it suspended by Device Care, so this is not yet cleared. Galaxy
Wearable can remain suspended.

Do not start `MainInfoActivity` as a headless reconnect mechanism. During
diagnosis on this phone, launching that UI without Galaxy Wearable's
app-registry provider caused Samsung's `MainInfoActivity.onResume` to throw a
`NullPointerException` and show “Galaxy Fit3 Plugin keeps stopping”. The tile
uses background plugin startup and explicit link-state verification instead.

The tile's connection path now treats the optional Smart Fit app like the
Samsung Health sync path: either app can remain suspended without aborting the
Bluetooth request. Fit3 Plugin and Samsung Accessory remain required. On
20 December, the actual tile connected the Fit3 with Samsung Health still
suspended; the Bluetooth panel reported the watch connected. That run proves
the Bluetooth path, not a Health or Firebase upload.

For Maximum Power Saving on the A54, the app allow-list was enabled for every
user-facing app shown in Samsung's Maximum settings. Device Care's Sleeping
apps list was cleared, “Put unused apps to sleep” is off, and all apps offered
by the Never auto sleeping list were added there. WhatsApp and WhatsApp
Business were then both unsuspended while Maximum remained on. These settings
were in place immediately before a verification reboot, but USB ADB vanished
after reboot, so their post-boot state and the tile's post-boot reconnect are
still unverified. Samsung Health remained suspended by Device Care even after
it was removed from Sleeping apps and added to Never auto sleeping; its
Samsung Health package does not currently resolve a launcher activity in the
system app query. Do not claim Health/Firebase sync is fixed until that state
is cleared and a real upload is observed.

### Routine and per-set backup acceptance (20 Dec 2026)

The required backup includes more than the workout total or body weight. For
each completed routine it must preserve the ordered routine parent and child
movements, each machine/exercise, every completed set, its reps and weight with
unit, and the session date/time. Body-composition weight history must also be
kept. A Firebase exercise-session count or a latest-weight value does not prove
these details were saved.

`SamsungHealthManager` currently reads the full public `EXERCISE` and
`BODY_COMPOSITION` histories and recursively serializes the public SDK fields
and `ExerciseSession` properties before `FirebaseHealthUploader` archives each
record. That code is intended to retain nested session details, but it has not
yet been verified against an actual completed weighted routine to confirm the
ordered movement, every set, and each machine weight appear in the archived
Firestore JSON. The public Health Data SDK read list also does not explicitly
query Samsung Health's custom grouped-routine parent type. Keep this gap open
until a decoded archive record contains those exact routine fields.

On 20 Dec 2026, launching the exported health setup activity while Maximum
Power Saving remained active produced `ResolvablePlatformException: 3000:
Samsung Health is not installed`; Package Manager still showed
`com.sec.android.app.shealth` suspended by `com.samsung.android.lool`. The
Samsung Maximum app picker did not list Samsung Health even when searching
`Health`. No Firebase upload occurred in this attempt. Do not report the
routine/set/weight backup as verified until Samsung Health can be read and the
resulting Firestore archive is decoded and checked against a real routine.

### Samsung Accessory ANR fix (20 Dec 2026)

The 17:02 ANR trace identified the trigger: `SAFrameworkService` was started
with `am start-foreground-service`, but Samsung Accessory never called
`Service.startForeground()` (`startForegroundCount=0`), so Android reported
`Context.startForegroundService() did not then call Service.startForeground()`
after 30 seconds. Nemotron now starts this SAP service with `Context.startService`
from the foreground Fit3 tile operation. The new debug APK compiled and
installed on the A54. After stopping and allowing Fit3 Plugin to restore SAP,
`SAFrameworkService` was bound by `com.samsung.wearable.fit3plugin`; no new
Samsung Accessory ANR appeared in the captured log or exit history. This
removes the known ANR trigger from Nemotron's tile and handoff start paths.

### Fit3 tile and full routine backup (20 Dec 2026)

The Fit3 Quick Settings tile was exercised through its exact component. It
turned Bluetooth on, reconnected the band over ACL, restored Samsung Health and
Fit3 Plugin, and kept Galaxy Wearable hidden, suspended, and stopped. The
reverse click disconnected Fit3, then hid Samsung Health and stopped SAP. The
tile now reports successful connect/disconnect in a toast. Sleep Mode remains
off; the Fit3 test never clicked its tile.

The temporary Frida bridge read seven complete routine definitions from the
Samsung Health `jn5` DAO, including planned weights, and read one `F3RS4`
completed workout carrying 32 per-set weight values. Nemotron's exported
ContentProvider authenticated the caller as Samsung Health and durably queued
both records. Firestore accepted the document writes, but its old
`allow read: if false` rule returned HTTP 403 on the exact-document readback,
so the phone retained both queue files and correctly did not report success.
The rule source above now grants only owner `get` for verification. Deploy that
rule before treating the upload as complete; then the queue can retry and the
job must verify the manifest and every payload chunk before deleting its local
copy.

On API 34 and newer, use a direct ContentProvider call to validate the
originating Binder UID. A broadcast receiver observes `system_server` as its
calling UID, and `getSentFromUid()` returned `INVALID_UID` for this explicit
broadcast on the A54, so the initial broadcast design rejected genuine Health
data. The provider fixes that sender check. Keep the Frida routine-catalog
monitor paused; only the one-time foreground read was used for this test.
