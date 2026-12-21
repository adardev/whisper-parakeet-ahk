/* SPDX-License-Identifier: Apache-2.0 */
/* Experimental HealthDataResolver adapter. Grouped imports are opt-in until
 * more result types and restart/reconnect cases are verified on the target. */
'use strict';

function createSamsungHealthAdapter(J, resolver, journal) {
  if (!J || !resolver || !journal) throw new Error('Health adapter requires resolver and journal');
  const Data = J.use('com.samsung.android.sdk.healthdata.HealthData');
  const Filter = J.use('com.samsung.android.sdk.healthdata.HealthDataResolver$Filter');
  const ReadBuilder = J.use('com.samsung.android.sdk.healthdata.HealthDataResolver$ReadRequest$Builder');
  const InsertBuilder = J.use('com.samsung.android.sdk.healthdata.HealthDataResolver$InsertRequest$Builder');
  const UpdateBuilder = J.use('com.samsung.android.sdk.healthdata.HealthDataResolver$UpdateRequest$Builder');
  const SortOrder = J.use('com.samsung.android.sdk.healthdata.HealthDataResolver$SortOrder');
  const ReadResult = J.use('com.samsung.android.sdk.healthdata.HealthDataResolver$ReadResult');
  const BaseResult = J.use('com.samsung.android.sdk.healthdata.HealthResultHolder$BaseResult');
  const JString = J.use('java.lang.String');
  const childType = 'com.samsung.shealth.exercise', parentType = 'com.samsung.shealth.exercise.routine';

  function readRow(type, uuid) {
    /* Routine rows use the short key; ExerciseEx uses the SDK-qualified key.
     * A filter using the wrong namespace can incorrectly report no row and
     * turn a retry into another insert. */
    const uuidKey = type === childType ? 'com.samsung.health.exercise.datauuid' : 'datauuid';
    const filter = Filter.eq(uuidKey, JString.$new(uuid));
    const request = ReadBuilder.$new().setDataType(type).setFilter(filter).build();
    const result = J.cast(resolver.read(request).await(), ReadResult);
    try {
      if (Number(result.getStatus()) !== 1) throw new Error('Health read failed: ' + result.getStatus());
      if (Number(result.getCount()) > 1) throw new Error('Health returned duplicate UUIDs');
      const iterator = result.iterator();
      if (!iterator.hasNext()) return null;
      const row = J.cast(iterator.next(), Data);
      let activities = null;
      if (type === parentType) {
        const blob = row.getBlob('activities');
        if (blob) {
          const input = J.use('java.util.zip.GZIPInputStream').$new(J.use('java.io.ByteArrayInputStream').$new(blob));
          const output = J.use('java.io.ByteArrayOutputStream').$new();
          try {
            const buffer = J.array('byte', new Array(4096).fill(0));
            let count, total = 0;
            while ((count = input.read.overload('[B', 'int', 'int').call(input, buffer, 0, buffer.length)) !== -1) {
              total += count;
              if (total > 262144) throw new Error('Health activities blob exceeds limit');
              output.write.overload('[B', 'int', 'int').call(output, buffer, 0, count);
            }
            activities = JSON.parse(String(JString.$new(output.toByteArray(), 'UTF-8')));
          } finally { input.close(); output.close(); }
        }
      }
      return { row: J.retain(row), activities };
    } finally { result.close(); }
  }

  function valueMatches(row, spec) {
    const data = row.row;
    const values = data.getContentValues();
    for (const key of Object.keys(spec.ints || {})) if (!values.containsKey(key) || Number(data.getInt(key)) !== spec.ints[key]) return false;
    for (const key of Object.keys(spec.longs || {})) if (!values.containsKey(key) || Number(String(data.getLong(key))) !== spec.longs[key]) return false;
    for (const key of Object.keys(spec.strings || {})) {
      if (!values.containsKey(key)) return false;
      const actual = String(data.getString(key));
      if (key === 'subset_data') {
        try { if (JSON.stringify(JSON.parse(actual)) !== JSON.stringify(JSON.parse(spec.strings[key]))) return false; }
        catch (_) { return false; }
      } else if (actual !== spec.strings[key]) return false;
    }
    if (spec.activities) {
      const actual = row.activities && row.activities.activities && row.activities.activities.workouts;
      const expected = spec.activities.activities.workouts;
      if (!Array.isArray(actual) || actual.length !== expected.length) return false;
      for (let i = 0; i < expected.length; i++) {
        const actualRound = actual[i].round == null ? null : actual[i].round;
        const expectedRound = expected[i].round == null ? null : expected[i].round;
        if (actual[i].datauuid !== expected[i].datauuid || actual[i].type !== expected[i].type ||
            actualRound !== expectedRound) return false;
      }
    }
    return true;
  }

  function createRow(spec) {
    let row = Data.$new();
    if (spec.template) {
      /* Samsung Health's ExerciseEx rows carry provider metadata and binary
       * defaults that a blank SDK HealthData object does not synthesize. Clone
       * the exact Fit3 row through its Parcelable representation, then replace
       * the movement fields below. */
      const Parcel = J.use('android.os.Parcel'), parcel = Parcel.obtain();
      try {
        spec.template.writeToParcel.overload('android.os.Parcel', 'int').call(spec.template, parcel, 0);
        parcel.setDataPosition(0);
        const creator = J.cast(Data.class.getField('CREATOR').get(null), J.use('android.os.Parcelable$Creator'));
        row = J.cast(creator.createFromParcel(parcel), Data);
      } finally { parcel.recycle(); }
    }
    /* HealthData creates its UUID in its constructor. Restoring the exact
     * journaled UUID permits resuming after process death. */
    const uuidField = row.getClass().getDeclaredField('mUuid');
    uuidField.setAccessible(true); uuidField.set(row, JString.$new(spec.uuid));
    row.setSourceDevice(spec.sourceDevice);
    if (spec.template) {
      /* Parcelable clones also copy these ExerciseEx identity fields; changing
       * HealthData.mUuid alone leaves the original row's keys in ContentValues. */
      const p = 'com.samsung.health.exercise.';
      row.putString(p + 'datauuid', spec.uuid);
      row.putString(p + 'deviceuuid', spec.sourceDevice);
      /* Native routine children use Health's current schema version and are
       * created at the movement start. A cloned Fit3 container's create_time
       * is its session finish, which can fall after a short child interval. */
      const start = spec.longs[p + 'start_time'];
      if (Number.isFinite(start)) row.putLong(p + 'create_time', start);
      row.putLong(p + 'update_time', Date.now());
      row.putInt(p + 'create_sh_ver', 70060110);
      row.putInt(p + 'modify_sh_ver', 70060110);
      /* The template's live-data samples belong to a different workout. Keep
       * its valid empty-capable blobs but clear all sample-derived aggregates. */
      const emptyBlob = J.array('byte', []);
      row.putBlob(p + 'live_data', emptyBlob);
      row.putBlob('live_data_internal', emptyBlob);
      /* Parceling an ExerciseEx template can turn sensing_status into the
       * SDK's invalid -1-length sentinel. Health rejects a new exercise row
       * after discarding that blob, so explicitly restore the valid
       * Health-authored template bytes before submitting the child. */
      const sensingStatus = spec.template.getBlob('sensing_status');
      if (!sensingStatus || sensingStatus.length === 0)
        throw new Error('Health movement template has no valid sensing_status blob');
      row.putBlob('sensing_status', sensingStatus);
      row.putInt('heart_rate_sample_count', 0);
      row.putString('heart_rate_deviceuuid', '');
      for (const key of ['min_heart_rate', 'max_heart_rate', 'mean_heart_rate']) row.putFloat(p + key, 0);
      row.putFloat(p + 'calorie', 0);
      row.putFloat('total_calorie', 0);
      /* Do not inherit the template movement's parent UUID; this child is
       * inserted first and linked to its own parent only after that parent is
       * present in Health. */
      if (!Object.prototype.hasOwnProperty.call(spec.strings || {}, 'routine_datauuid'))
        row.putString('routine_datauuid', '');
    }
    for (const key of Object.keys(spec.ints || {})) row.putInt(key, spec.ints[key]);
    for (const key of Object.keys(spec.longs || {})) row.putLong(key, spec.longs[key]);
    for (const key of Object.keys(spec.strings || {})) row.putString(key, spec.strings[key]);
    if (spec.activities) {
      const bytes = JString.$new(JSON.stringify(spec.activities)).getBytes('UTF-8');
      const stream = J.use('java.io.ByteArrayOutputStream').$new();
      const gzip = J.use('java.util.zip.GZIPOutputStream').$new(stream);
      gzip.write.overload('[B', 'int', 'int').call(gzip, bytes, 0, bytes.length); gzip.close();
      row.putBlob('activities', stream.toByteArray()); stream.close();
    }
    return row;
  }

  function adoptNativeChild(spec) {
    const existing = readRow(childType, spec.uuid);
    if (!existing) throw new Error('The exact native Fit3 exercise row disappeared before reconciliation');
    if (valueMatches(existing, spec)) return;
    const expected = spec.nativeExpected, row = existing.row;
    if (!expected || row.getString('routine_datauuid') != null && String(row.getString('routine_datauuid')) !== '' ||
        String(row.getString('com.samsung.health.exercise.deviceuuid')) !== expected.deviceUuid ||
        Number(row.getInt('com.samsung.health.exercise.exercise_type')) !== expected.containerExerciseType ||
        Number(String(row.getLong('com.samsung.health.exercise.start_time'))) !== expected.startTimeMs ||
        Number(String(row.getLong('com.samsung.health.exercise.end_time'))) !== expected.endTimeMs ||
        Number(String(row.getLong('com.samsung.health.exercise.duration'))) !== expected.durationMs ||
        Number(row.getInt('source_type')) !== expected.sourceType)
      throw new Error('Native Weight Machines row no longer matches the captured Fit3 session; leaving it unchanged');

    /* Mutate only the single UUID- and timestamp-matched Fit3 row. The SDK
     * update merges these fields into the native record, preserving its
     * sensor/energy metadata and avoiding a second generic workout. */
    const delta = Data.$new();
    for (const key of Object.keys(spec.ints || {})) delta.putInt(key, spec.ints[key]);
    for (const key of Object.keys(spec.longs || {})) delta.putLong(key, spec.longs[key]);
    for (const key of Object.keys(spec.strings || {})) delta.putString(key, spec.strings[key]);
    const filter = Filter.eq('com.samsung.health.exercise.datauuid', JString.$new(spec.uuid));
    const request = UpdateBuilder.$new().setDataType(childType).setFilter(filter).setHealthData(delta).build();
    const result = J.cast(resolver.update(request).await(), BaseResult);
    if (Number(result.getStatus()) !== 1) throw new Error('Health native exercise update failed: ' + result.getStatus());
    const updated = readRow(childType, spec.uuid);
    if (!updated || !valueMatches(updated, spec)) throw new Error('Reconciled native Fit3 row failed readback');
  }

  function ensure(type, spec) {
    if (type === childType && spec.nativeExpected) return adoptNativeChild(spec);
    const existing = readRow(type, spec.uuid);
    if (existing) {
      if (!valueMatches(existing, spec)) {
        /* Resume a journaled child already linked by this exact import. The
         * UUID, parent link, activity and time window must all match before
         * filling in newly required Health fields such as count_type. */
        const row = existing.row, p = 'com.samsung.health.exercise.';
        if (type !== childType || String(row.getString('routine_datauuid')) !== spec.strings.routine_datauuid ||
            Number(row.getInt('activity_type')) !== spec.ints.activity_type ||
            Number(row.getInt(p + 'exercise_type')) !== spec.ints[p + 'exercise_type'] ||
            Number(String(row.getLong(p + 'start_time'))) !== spec.longs[p + 'start_time'] ||
            Number(String(row.getLong(p + 'end_time'))) !== spec.longs[p + 'end_time'])
          throw new Error('Existing Health UUID has conflicting content');
        const delta = Data.$new();
        for (const key of Object.keys(spec.ints || {})) delta.putInt(key, spec.ints[key]);
        for (const key of Object.keys(spec.longs || {})) delta.putLong(key, spec.longs[key]);
        for (const key of Object.keys(spec.strings || {})) delta.putString(key, spec.strings[key]);
        const filter = Filter.eq('com.samsung.health.exercise.datauuid', JString.$new(spec.uuid));
        const updateRequest = UpdateBuilder.$new().setDataType(childType).setFilter(filter).setHealthData(delta).build();
        const updated = J.cast(resolver.update(updateRequest).await(), BaseResult);
        if (Number(updated.getStatus()) !== 1) throw new Error('Journaled Health child update failed: ' + updated.getStatus());
        const verified = readRow(type, spec.uuid);
        if (!verified || !valueMatches(verified, spec)) throw new Error('Updated Health child failed readback');
        return;
      }
      return;
    }
    const request = InsertBuilder.$new().setDataType(type).build();
    const data = createRow(spec);
    request.addHealthData.overload('com.samsung.android.sdk.healthdata.HealthData').call(request, data);
    const result = J.cast(resolver.insert(request).await(), BaseResult);
    if (Number(result.getStatus()) !== 1) throw new Error('Health insert failed: status=' + result.getStatus() +
      ', type=' + type + ', uuid=' + spec.uuid + ', row=' + JSON.stringify(spec) +
      ', values=' + data.getContentValues() + ', result=' + result);
    const inserted = readRow(type, spec.uuid);
    if (!inserted || !valueMatches(inserted, spec)) throw new Error('Inserted Health row failed readback');
  }

  function findNativeFit3Session(result, containerExerciseType) {
    if (!result || !Number.isFinite(result.startTimeMs) || !Number.isFinite(result.endTimeMs) ||
        !Number.isInteger(containerExerciseType)) throw new Error('Missing Fit3 session identity');
    const key = 'com.samsung.health.exercise.start_time';
    const filter = Filter.eq(key, J.use('java.lang.Long').$new(result.startTimeMs));
    const request = ReadBuilder.$new().setDataType(childType).setFilter(filter).build();
    const rows = J.cast(resolver.read(request).await(), ReadResult);
    try {
      if (Number(rows.getStatus()) !== 1) throw new Error('Health native session lookup failed');
      if (Number(rows.getCount()) !== 1) throw new Error(rows.getCount() ? 'Ambiguous exact-time native Fit3 rows' : 'Exact native Fit3 row not found');
      const row = J.cast(rows.iterator().next(), Data), uuid = String(row.getString('com.samsung.health.exercise.datauuid'));
      const deviceUuid = String(row.getString('com.samsung.health.exercise.deviceuuid'));
      const startTimeMs = Number(String(row.getLong(key)));
      const endTimeMs = Number(String(row.getLong('com.samsung.health.exercise.end_time')));
      const durationMs = Number(String(row.getLong('com.samsung.health.exercise.duration')));
      if (!uuid || !deviceUuid || startTimeMs !== result.startTimeMs || endTimeMs !== result.endTimeMs ||
          Number(row.getInt('com.samsung.health.exercise.exercise_type')) !== containerExerciseType ||
          Number(row.getInt('source_type')) !== 1 || row.getString('routine_datauuid') != null && String(row.getString('routine_datauuid')) !== '')
        throw new Error('Exact-time row is not the untouched native Fit3 Weight Machines session');
      return { uuid, deviceUuid, containerExerciseType, sourceType: 1, startTimeMs, endTimeMs, durationMs, template: J.retain(row) };
    } finally { rows.close(); }
  }

  /* Resume after a process interruption using the durable UUID journal.
   * The native Fit3 row may already have been reconciled, so it no longer
   * qualifies as an untouched Weight Machines container. Read it by its exact
   * journaled UUID and preserve the provider's original session interval. */
  function readExistingExercise(uuid) {
    const found = readRow(childType, uuid);
    if (!found) throw new Error('Journaled Fit3 exercise row is missing');
    const row = found.row, p = 'com.samsung.health.exercise.';
    const deviceUuid = String(row.getString(p + 'deviceuuid'));
    const startTimeMs = Number(String(row.getLong(p + 'start_time')));
    const endTimeMs = Number(String(row.getLong(p + 'end_time')));
    const durationMs = Number(String(row.getLong(p + 'duration')));
    if (!deviceUuid || deviceUuid === 'null' || !Number.isFinite(startTimeMs) ||
        !Number.isFinite(endTimeMs) || !Number.isFinite(durationMs))
      throw new Error('Journaled Fit3 exercise row has incomplete original timing/source');
    return { uuid: String(row.getString(p + 'datauuid')), deviceUuid,
      startTimeMs, endTimeMs, durationMs, template: J.retain(row) };
  }

  function getRoutineParentSourceDevice() {
    const request = ReadBuilder.$new().setDataType(parentType).setSort('start_time', SortOrder.DESC.value).build();
    const rows = J.cast(resolver.read(request).await(), ReadResult);
    try {
      if (Number(rows.getStatus()) !== 1 || !rows.iterator().hasNext()) throw new Error('No native Health routine parent to identify the phone source device');
      const source = String(J.cast(rows.iterator().next(), Data).getString('deviceuuid'));
      if (!source || source === 'null') throw new Error('Health did not return its native routine source device');
      return source;
    } finally { rows.close(); }
  }

  function findRoutineMovementTemplate(sourceDevice) {
    if (!sourceDevice) throw new Error('No Health phone source is available for routine movements');
    const Long = J.use('java.lang.Long');
    const cutoff = Date.now() - 90 * 86400000;
    const filter = Filter.greaterThan('com.samsung.health.exercise.start_time', Long.$new(cutoff));
    const request = ReadBuilder.$new().setDataType(childType).setFilter(filter)
      .setSort('com.samsung.health.exercise.start_time', SortOrder.DESC.value).setResultCount(0, 500).build();
    const result = J.cast(resolver.read(request).await(), ReadResult);
    try {
      if (Number(result.getStatus()) !== 1) throw new Error('Health movement-template lookup failed: ' + result.getStatus());
      const iterator = result.iterator();
      while (iterator.hasNext()) {
        const row = J.cast(iterator.next(), Data);
        const link = row.getString('routine_datauuid');
        const subset = row.getString('subset_data');
        const source = row.getString('com.samsung.health.exercise.deviceuuid');
        let sensing = null;
        try { sensing = row.getBlob('sensing_status'); } catch (_) {}
        if (link != null && String(link) !== '' && source != null && String(source) === String(sourceDevice) &&
            Number(row.getInt('activity_type')) === 20 && subset != null &&
            String(subset).indexOf('"reps"') >= 0 && sensing != null && sensing.length > 0)
          return J.retain(row);
      }
      throw new Error('No Health-created repetition movement with valid sensor metadata is available as an ExerciseEx template');
    } finally { result.close(); }
  }

  function linkChild(spec) {
    const delta = Data.$new();
    delta.putString('routine_datauuid', spec.strings.routine_datauuid);
    const filter = Filter.eq('com.samsung.health.exercise.datauuid', JString.$new(spec.uuid));
    const request = UpdateBuilder.$new().setDataType(childType).setFilter(filter).setHealthData(delta).build();
    const result = J.cast(resolver.update(request).await(), BaseResult);
    if (Number(result.getStatus()) !== 1) throw new Error('Health routine child-link update failed: ' + result.getStatus());
    const linked = readRow(childType, spec.uuid);
    if (!linked || !valueMatches(linked, spec)) throw new Error('Linked Health child failed readback');
  }

  return {
    loadJournal: digest => journal.load(digest),
    saveJournal: value => journal.save(value),
    ensureChild: child => ensure(childType, child),
    ensureParent: parent => ensure(parentType, parent),
    linkChild,
    findNativeFit3Session,
    readExistingExercise,
    findRoutineMovementTemplate,
    getRoutineParentSourceDevice,
    verify: rows => {
      const parent = readRow(parentType, rows.parent.uuid);
      if (!parent || !valueMatches(parent, rows.parent)) return false;
      return rows.children.every(child => { const row = readRow(childType, child.uuid); return row && valueMatches(row, child); });
    }
  };
}

if (typeof module !== 'undefined') module.exports = { createSamsungHealthAdapter };
if (typeof globalThis !== 'undefined') globalThis.FIT3_SHEALTH_ADAPTER = { createSamsungHealthAdapter };
