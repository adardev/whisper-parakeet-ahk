/* SPDX-License-Identifier: Apache-2.0 */
/* A crash-recoverable coordinator. The adapter owns provider operations and
 * durable journal storage. This file does not itself access Samsung Health. */
'use strict';
const activeRoutineImports = new Map();

async function importRoutineTransaction(adapter, digest, rows) {
  if (!adapter || !digest || !rows || !rows.parent || !Array.isArray(rows.children) || !rows.children.length)
    throw new Error('Missing import data');
  const all = [rows.parent].concat(rows.children);
  const ids = new Set();
  for (const row of all) {
    if (!row.uuid || ids.has(row.uuid)) throw new Error('Invalid import identifiers');
    ids.add(row.uuid);
  }
  const links = rows.parent.activities.activities.workouts;
  if (links.length !== rows.children.length || links.some((x, i) => x.datauuid !== rows.children[i].uuid) ||
      rows.children.some(x => x.strings.routine_datauuid !== rows.parent.uuid))
    throw new Error('Inconsistent parent/child links');

  let journal = await adapter.loadJournal(digest);
  if (journal && journal.digest !== digest) throw new Error('Invalid import journal');
  if (journal && journal.parentId !== rows.parent.uuid) throw new Error('Identifiers differ from the durable import journal');
  if (!journal) {
    journal = { version: 1, digest, parentId: rows.parent.uuid,
      childIds: rows.children.map(x => x.uuid), state: 'prepared' };
    await adapter.saveJournal(journal);
  }
  if (journal.childIds.length !== rows.children.length || journal.childIds.some((x, i) => x !== rows.children[i].uuid))
    throw new Error('Children differ from the durable import journal');
  if (journal.state === 'complete') {
    if (!await adapter.verify(rows)) throw new Error('Previously imported rows no longer match');
    return { alreadyImported: true };
  }
  /* The adapter must implement idempotent inserts by UUID and verify existing
   * records before accepting them. Journal first so a crash never loses the
   * identities needed to resume. Health validates routine_datauuid against an
   * existing parent, so insert child movements first without that link. */
  for (const child of rows.children) {
    const unlinked = Object.assign({}, child, { strings: Object.assign({}, child.strings) });
    delete unlinked.strings.routine_datauuid;
    await adapter.ensureChild(unlinked);
  }
  journal.state = 'children'; await adapter.saveJournal(journal);
  await adapter.ensureParent(rows.parent);
  journal.state = 'parent'; await adapter.saveJournal(journal);
  for (const child of rows.children) await adapter.linkChild(child);
  if (!await adapter.verify(rows)) throw new Error('Health readback did not match the grouped result');
  journal.state = 'complete'; await adapter.saveJournal(journal);
  return { alreadyImported: false };
}

/* Recover stable identities from a prior journal before rebuilding Health row
 * objects. makeUuid must allocate identifiers accepted by the provider. */
async function prepareRoutineImport(plan, digest, sourceDevice, journal, makeUuid, buildRows) {
  if (!plan || !journal || !makeUuid || !buildRows) throw new Error('Missing import preparation dependency');
  let saved = await journal.load(digest);
  let ids;
  if (saved) {
    if (saved.version !== 1 || saved.digest !== digest || !Array.isArray(saved.childIds) ||
        saved.childIds.length !== plan.exercises.length) throw new Error('Journal does not match result');
    ids = { parent: saved.parentId, children: saved.childIds };
  } else {
    ids = { parent: makeUuid(), children: plan.exercises.map(() => makeUuid()) };
  }
  return buildRows(plan, ids, sourceDevice);
}

/* Serialize the complete prepare/journal/import sequence per result. Locking
 * only inserts is too late: simultaneous polls would allocate different UUIDs
 * for the same result before either one creates its journal. */
function importRoutineOnce(adapter, plan, digest, sourceDevice, journal, makeUuid, buildRows) {
  const running = activeRoutineImports.get(digest);
  if (running) return running;
  const task = (async function () {
    const rows = await prepareRoutineImport(plan, digest, sourceDevice, journal, makeUuid, buildRows);
    return importRoutineTransaction(adapter, digest, rows);
  })();
  activeRoutineImports.set(digest, task);
  task.then(() => activeRoutineImports.delete(digest), () => activeRoutineImports.delete(digest));
  return task;
}

if (typeof module !== 'undefined') module.exports = { importRoutineTransaction, prepareRoutineImport, importRoutineOnce };
if (typeof globalThis !== 'undefined') globalThis.FIT3_IMPORT_TRANSACTION = { importRoutineTransaction, prepareRoutineImport, importRoutineOnce };
