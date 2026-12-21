/* SPDX-License-Identifier: Apache-2.0 */
/* Opt-in grouped-history entry point used by the Frida sync bridge. */
'use strict';

async function importFit3Result(J, context, resolver, result, digest, sourceDevice) {
  if (!globalThis.FIT3_RESULT_PLAN || !globalThis.FIT3_IMPORT_TRANSACTION ||
      !globalThis.FIT3_IMPORT_JOURNAL || !globalThis.FIT3_SHEALTH_ADAPTER)
    throw new Error('Missing grouped-import modules');
  if (!/^[0-9a-f]{64}$/.test(digest)) throw new Error('Missing result digest');
  const plan = globalThis.FIT3_RESULT_PLAN.buildRoutineResultPlan(result);
  const journal = globalThis.FIT3_IMPORT_JOURNAL.createHealthImportJournal(J, context);
  const adapter = globalThis.FIT3_SHEALTH_ADAPTER.createSamsungHealthAdapter(J, resolver, journal);
  const Data = J.use('com.samsung.android.sdk.healthdata.HealthData');
  /* Fit3 writes one native Weight Machines container row. Match it only by
   * its exact Health start_time and exact result end_time, then reuse that row
   * as the first real routine child. Never add a second generic workout. */
  const containerType = Number(globalThis.FIT3_NATIVE_CONTAINER_EXERCISE_TYPE || 15002);
  const saved = adapter.loadJournal(digest);
  let native, ids;
  if (saved) {
    /* A previous attempt can have converted the Fit3 row before Android killed
     * the importer. Continue with the same IDs; never allocate a second parent
     * or require the converted row to still look untouched. */
    if (saved.childIds.length !== plan.exercises.length)
      throw new Error('Saved routine journal does not match this result');
    ids = { parent: saved.parentId, children: saved.childIds.slice() };
    native = adapter.readExistingExercise(ids.children[0]);
  } else {
    native = adapter.findNativeFit3Session(result, containerType);
    ids = { parent: String(Data.$new().getUuid()), children: [native.uuid] };
    while (ids.children.length < plan.exercises.length) ids.children.push(String(Data.$new().getUuid()));
  }
  const phoneSource = adapter.getRoutineParentSourceDevice();
  /* New movement children are Health-authored rows, so they must use the
   * phone's registered source device. The existing first Fit3 row keeps its
   * original band source because reconciliation only updates its content. */
  const rows = globalThis.FIT3_RESULT_PLAN.buildHealthRows(plan, ids,
    { parent: phoneSource, children: phoneSource });
  /* Use the Fit3-created ExerciseEx row as a metadata template for movements
   * row for the original session, and a Health-created repetition row for new
   * movements. This retains the exact metadata shape Health itself accepts. */
  const movementTemplate = rows.children.length > 1 ? adapter.findRoutineMovementTemplate(phoneSource) : null;
  for (let i = 1; i < rows.children.length; i++) rows.children[i].template = movementTemplate;
  if (!saved) rows.children[0].nativeExpected = native;
  /* Preserve the native full-session interval/active duration on the reused
   * first child. Per-set seconds stay in subset_data as Samsung stores them. */
  rows.children[0].longs['com.samsung.health.exercise.start_time'] = native.startTimeMs;
  rows.children[0].longs['com.samsung.health.exercise.end_time'] = native.endTimeMs;
  rows.children[0].longs['com.samsung.health.exercise.duration'] = native.durationMs;
  return globalThis.FIT3_IMPORT_TRANSACTION.importRoutineTransaction(adapter, digest, rows);
}

if (typeof module !== 'undefined') module.exports = { importFit3Result };
if (typeof globalThis !== 'undefined') globalThis.FIT3_IMPORT_ENTRY = { importFit3Result };
