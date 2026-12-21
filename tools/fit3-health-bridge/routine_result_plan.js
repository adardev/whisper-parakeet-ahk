/* SPDX-License-Identifier: Apache-2.0 */
/* Build an offline representation of a Fit3 result for the future Health
 * grouped-history writer. This module does not access or modify Health. */
'use strict';

function buildRoutineResultPlan(result) {
  if (!result || !result.routineId || !result.title || !Array.isArray(result.events))
    throw new Error('Incomplete routine result');
  if (!Number.isFinite(result.startTimeMs) || !Number.isFinite(result.endTimeMs) ||
      result.endTimeMs < result.startTimeMs || !Number.isFinite(result.startOffsetMs) ||
      !Number.isInteger(result.duration) || result.duration < 0 || result.duration * 1000 > result.endTimeMs - result.startTimeMs + 2000)
    throw new Error('Absolute session time is required');
  const groups = [], byKey = Object.create(null);
  for (const event of result.events) {
    const weightKg = event.weightKg == null ? 0 : event.weightKg;
    if (!Number.isInteger(event.step) || event.step < 1 || !Number.isInteger(event.round) || event.round < 1 ||
        !Number.isInteger(event.set) || event.set < 1 || !Number.isInteger(event.routineType) || !event.routineType ||
        !Number.isInteger(event.exerciseType) || !event.name || !['R', 'T'].includes(event.kind) ||
        !Number.isFinite(event.startTimeMs) || !Number.isFinite(event.endTimeMs) ||
        event.startTimeMs < result.startTimeMs || event.endTimeMs < event.startTimeMs || event.endTimeMs > result.endTimeMs ||
        !Number.isInteger(event.value) || event.value < 0 || !Number.isFinite(weightKg) || weightKg < 0 || weightKg > 6553.5 || !Number.isInteger(event.elapsed) || event.elapsed < 0)
      throw new Error('Invalid or incomplete exercise event');
    const key = event.round + ':' + event.step;
    let group = byKey[key];
    if (!group) {
      group = { step: event.step, round: event.round, routineType: event.routineType,
        exerciseType: event.exerciseType, customId: event.customId || '', name: event.name,
        kind: event.kind, startTimeMs: event.startTimeMs, endTimeMs: event.endTimeMs, sets: [], skipped: !!event.skipped };
      byKey[key] = group; groups.push(group);
    } else if (group.routineType !== event.routineType || group.exerciseType !== event.exerciseType ||
               group.customId !== (event.customId || '') || group.kind !== event.kind || group.skipped !== !!event.skipped) {
      throw new Error('Conflicting exercise identity or skip state');
    }
    if (group.sets.some(s => s.set === event.set)) throw new Error('Duplicate set');
    group.startTimeMs = Math.min(group.startTimeMs, event.startTimeMs);
    group.endTimeMs = Math.max(group.endTimeMs, event.endTimeMs);
    /* A real Samsung Health 7.00.6 routine result on this A54 stores
     * subset_data.duration in seconds while the child row's duration is in
     * milliseconds. Keep both units explicit until the writer is verified. */
    group.sets.push({ set: event.set, value: event.value, weightKg: weightKg, durationSeconds: event.elapsed });
  }
  if (!groups.length) throw new Error('No exercise events');
  return { schema: 'fit3-health-plan-v1', routineId: result.routineId, title: result.title,
    startTimeMs: result.startTimeMs, endTimeMs: result.endTimeMs, timeOffsetMs: result.startOffsetMs,
    durationMs: result.duration * 1000, complete: !!result.complete, exercises: groups };
}

/* Produce typed data for HealthData objects without performing any writes.
 * The caller allocates the same UUIDs that its HealthData objects own. A
 * source device is mandatory: inventing one would misattribute the session. */
function buildHealthRows(plan, ids, sourceDevices) {
  if (typeof sourceDevices === 'string') sourceDevices = { parent: sourceDevices, children: sourceDevices };
  if (!plan || !ids || !ids.parent || !Array.isArray(ids.children) || !sourceDevices ||
      !sourceDevices.parent || !sourceDevices.children ||
      ids.children.length !== plan.exercises.length || !plan.exercises.length)
    throw new Error('Missing Health row identifiers or source device');
  const seen = new Set([ids.parent]);
  const workouts = [], children = [];
  for (let i = 0; i < plan.exercises.length; i++) {
    const ex = plan.exercises[i], uuid = ids.children[i];
    if (!uuid || seen.has(uuid)) throw new Error('Duplicate or empty Health UUID');
    seen.add(uuid);
    if (ex.skipped) throw new Error('Skipped workout serialization is not yet verified');
    if (ex.kind !== 'R') throw new Error('Timed exercise serialization is not yet verified');
    const subset = ex.sets.map(s => ({ duration: s.durationSeconds, reps: s.value, weight: s.weightKg, weight_unit: 'kg' }));
    const prefix = 'com.samsung.health.exercise.';
    // Keep only user-supplied exercise fields. Samsung Health owns source,
    // completion, tracking and reward state for newly inserted exercise rows.
    const ints = { activity_type: ex.routineType };
    ints[prefix + 'exercise_type'] = ex.exerciseType;
    ints[prefix + 'count'] = ex.sets.reduce((n, s) => n + s.value, 0);
    // Health's rep-based routine children identify the count semantics
    // separately from the total count; 30004 is Samsung's repetition mode.
    ints[prefix + 'count_type'] = 30004;
    const longs = {};
    longs[prefix + 'start_time'] = ex.startTimeMs;
    longs[prefix + 'end_time'] = ex.endTimeMs;
    longs[prefix + 'time_offset'] = plan.timeOffsetMs;
    longs[prefix + 'duration'] = ex.sets.reduce((n, s) => n + s.durationSeconds * 1000, 0);
    const strings = { routine_datauuid: ids.parent, subset_data: JSON.stringify(subset) };
    if (ex.customId) strings.custom_id = ex.customId;
    children.push({ uuid, sourceDevice: sourceDevices.children, ints, longs, strings });
    workouts.push({ type: ex.routineType, datauuid: uuid });
  }
  return { parent: { uuid: ids.parent, sourceDevice: sourceDevices.parent,
      longs: { start_time: plan.startTimeMs, end_time: plan.endTimeMs, time_offset: plan.timeOffsetMs, total_duration: plan.durationMs },
      strings: { custom_id: plan.routineId, title: '', comment: '' },
      activities: { activities: { warm_up: { type: 10, datauuid: '' }, workouts,
        cool_down: { type: 50, datauuid: '' }, skipped_workouts: [], multi_sport: {} } } },
    children };
}

if (typeof module !== 'undefined') module.exports = { buildRoutineResultPlan, buildHealthRows };
if (typeof globalThis !== 'undefined') globalThis.FIT3_RESULT_PLAN = { buildRoutineResultPlan, buildHealthRows };
