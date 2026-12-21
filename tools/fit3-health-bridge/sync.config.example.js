/* Copy to a local, ignored file and replace with the paired Fit3 address. */
globalThis.FIT3_WATCH_ADDRESS = 'AA:BB:CC:DD:EE:FF';
globalThis.FIT3_ALLOW_ROUTINE_FILE_WRITE = false; // Set true to upload verified, complete DAO results to the Fit3.
globalThis.FIT3_TRACE_EXERCISE_WRITES = false; // Read-only diagnostic for Health's native Fit3 exercise rows.
globalThis.FIT3_CAPTURE_LIVE_SETS = false; // Read-only events for the set rows Health visibly renders; no watch transfer.
globalThis.FIT3_CAPTURE_LIVE_ROUTINE = false; // Read-only events for Health's service-backed current routine exercise.
globalThis.FIT3_IMPORT_GROUPED_RESULTS = false; // Opt-in: reconcile an exact Fit3 container row and write grouped routine history.
globalThis.FIT3_EDIT_PLANNED_WEIGHTS = true; // Adds kg to Samsung Health's native Set target page and syncs it per exercise.
globalThis.FIT3_MIRROR_WATCH_PLANNED_WEIGHTS = false; // Diagnostic legacy import; this snapshot also contains unfinished adjustments.
globalThis.FIT3_SYNC_COMPLETED_WEIGHTS = false; // Opt in to using the last completed set as the next target; never import live adjustments.
globalThis.FIT3_NATIVE_CONTAINER_EXERCISE_TYPE = 15002; // Health ExerciseEx type observed for the Fit3 Weight Machines container.
