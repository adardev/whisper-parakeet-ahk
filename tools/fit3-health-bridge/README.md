# Samsung Health routine sync bridge

This experimental runtime bridge reads saved routine definitions through Samsung Health's private custom-exercise DAO, writes them to the Fit3 over SPP, and polls for a completed-workout sidecar. Grouped Samsung Health history import is opt-in with `FIT3_IMPORT_GROUPED_RESULTS = true`; the default config leaves Health history writes disabled. The bridge is Frida-session-bound, not boot-persistent.

## Durable Firebase backup

Every complete `F3R4` routine snapshot is also sent to Nemotron's exported
ContentProvider at `content://com.nemotron.core.fit3-backup`. The snapshot
contains each saved routine, ordered movement, set and rep target, and planned
weight. A completed `F3RS4` sidecar is sent as `FIT3_COMPLETED_WORKOUT`,
including the weight recorded for each finished set. The ContentProvider
accepts calls only when the Binder caller UID belongs to Samsung Health, checks
the SHA-256 digest, and commits each record atomically into Nemotron's private
queue.

Nemotron schedules a persisted network job. It writes payload chunks first and
publishes the manifest last, reads the manifest and every chunk back from
Firestore, checks the reconstructed JSON and digest, and deletes the local
queue item only after that readback succeeds. Network/API failures leave the
queued record in place for JobScheduler retry. The Firestore rules in
`firebase-health/firestore.rules` allow the signed-in owner to `get` exact
documents while denying collection listing and reads/deletes for other users.
Deploy those rules with `firebase deploy --only firestore:rules --project samsung-health-adardev` before expecting the app's readback check to succeed.

On the A54, a one-time foreground attach read seven routines (49 weighted
routine steps) and one F3RS4 workout (32 weighted sets). Both records were
read back from Firestore with valid hashes; Nemotron then cleared both queue
files. The KernelSU `fit3_routine_catalog` monitor remains paused because its
older persistent injector had been associated with Samsung Health native
crashes. Do not remove its `disable` marker without updating and validating the
agent against the current Samsung Health version.

## Run the live bridge

1. Copy [`sync.config.example.js`](sync.config.example.js) to `local/shealth_fit3_sync.config.js` and put the paired Fit3 address in the local file. The whole `local/` directory is ignored by Git. For a backup-only run, keep `FIT3_ALLOW_ROUTINE_FILE_WRITE = false` and the import flags disabled.
2. Unlock the A54 and open the Samsung Health routine list. Make sure the Fit3 is paired and nearby.
3. If Frida cannot see Samsung Health, start the staged server once. This starts Frida only; it does not enable the paused KernelSU monitor:

   ```powershell
   adb shell su --mount-master -c 'pidof fit3-frida-server >/dev/null || { /data/local/tmp/fit3-frida-server >/data/local/tmp/fit3-frida-session.log 2>&1 </dev/null & }'
   ```

4. From the repository root, open Samsung Health, build the local combined script, and attach to its foreground process:

   ```powershell
   $bridge = 'tools/fit3-health-bridge'
   $local = Join-Path $bridge 'local'
   New-Item -ItemType Directory -Force $local | Out-Null
   if (-not (Test-Path "$local/shealth_fit3_sync.config.js")) { Copy-Item "$bridge/sync.config.example.js" "$local/shealth_fit3_sync.config.js" }
   adb shell monkey -p com.sec.android.app.shealth 1
   $pidHealth = (adb shell pidof com.sec.android.app.shealth).Trim()
   $bridgeParts = @("$local/shealth_fit3_sync.config.js", "$bridge/routine_import_transaction.js", "$bridge/routine_result_plan.js", "$bridge/shealth_import_journal.js", "$bridge/shealth_result_adapter.js", "$bridge/shealth_import_entry.js", "$bridge/shealth_fit3_sync.js")
   $bridgeCode = ($bridgeParts | ForEach-Object { Get-Content -Raw $_ }) -join "`n"
   [System.IO.File]::WriteAllText((Join-Path $local 'shealth_fit3_combined.js'), $bridgeCode)
   frida -U -p $pidHealth -l "$local/shealth_fit3_combined.js"
   ```

   If the app is frozen by Android's cgroup freezer, open Samsung Health first so Android unfreezes its process, then attach. A backup-only run leaves watch-file writes disabled. The bridge queries the full DAO list and polls the latest F3RS4 sidecar while attached. It sends each snapshot to Nemotron's durable queue; the app handles Firebase retries/readback. The test on 20 Dec did not enable or remove the KernelSU monitor's `disable` marker because that older persistent agent had been associated with native crashes.

   With `FIT3_EDIT_PLANNED_WEIGHTS = true`, the bridge adds **Weight (kg)** inside Samsung Health's native full-screen **Set target** page for rep-based routine exercises. The Health 7.00.6 page only passes the exercise type and rep target, so the entered value is saved per exercise type and copied to the routine step when Health returns to the routine editor. A stable custom exercise ID also keeps a shared latest load across weekday routines; repetition goals remain routine-specific. A completed F3RS result updates that shared load only when it is newer than the phone edit. The weight appears in the routine row and Fit3 definition. Keep the bridge attached while editing and syncing routines.

5. With a firmware build containing `--health-routines` installed, select **My routines** from the native Samsung Health exercise picker. The tracker consumes `/user/health-routine.pending` after a selection; the synced definition list remains at `/user/health-routines.tsv`.
   Rep-based steps use the repetition count and planned load saved for that Health routine on the phone. The bridge refuses to invent a count when the saved goal is missing; the Fit3's `−`/`+` controls adjust the copied repetition target for the active session.
6. After the native Health workout is finished, the firmware writes `/user/health-routine-result.tsv`. While attached, the bridge polls every 2.5 seconds and accepts `F3RS1`–`F3RS4`. F3RS3 carries start/end local wall-clock seconds; F3RS4 adds per-set weight in tenths of a kilogram. The bridge reconstructs epoch milliseconds and timezone offsets in the phone's timezone. The watch and phone clocks/timezones must agree; DST fall-back's repeated hour is ambiguous. F3RS2–F3RS4 preserve the Health routine category separately from the exercise catalogue ID. Results are queued in Health private storage by SHA-256. With grouped import enabled, the bridge matches by exact start/end/type to the native Fit3 row, converts that child into a linked routine movement, then inserts a grouped `exercise.routine` parent. An AtomicFile journal resumes the same UUIDs after interruption, and an in-process digest cache prevents repeated provider writes. One real A54/Health 7.00.6 rep-based session (`Corporal`, `Push-ups`) has been inserted and read back with its child linked; timed, skipped and multi-movement sessions still need validation. The importer requires this Frida bridge to remain attached while the result arrives; it is not a boot-persistent service.

For read-only investigation of Samsung Health's native workout writer, set `FIT3_TRACE_EXERCISE_WRITES = true` in the ignored local config before attaching. The bridge logs flat exercise inserts, `exercise.routine` parent inserts (including the size of the `activities` blob), and updates to native exercise rows such as `routine_datauuid` and `activity_type`. Keep grouped import disabled when you only want diagnostics.

Samsung Health's routine Java model is private and version-specific. Recheck the class names and field formats after a Health update. This grouped importer has only been exercised against Health 7.00.6 and one rep-based Fit3 result. The native routine tracker retains Health's countdown, configured metric pages, and main timer while adding routine progress.

## Fit3 app installation

Build `local/workout-guide.f3x` from the repository root as documented in [`docs/custom-workouts.md`](../../docs/custom-workouts.md). The Application Hub creates `/user/hub` the first time it opens. If that folder does not exist, opening it once on the band is required before an app can be installed. Installing the app writes only one `/user/hub/aNN.f3x` slot; it does not flash firmware.
