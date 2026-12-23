/* SPDX-License-Identifier: Apache-2.0 */
/* Runtime bridge for Samsung Health -> Fit3 routine transfer.
 * Run inside the Samsung Health process with Frida. It enumerates the private
 * custom-exercise DAO and can write /user/health-routines.tsv over Fit3 RFCOMM.
 * The firmware has a native picker/tracker extension for these definitions;
 * its on-device behavior and grouped-result synchronization remain unverified.
 */
'use strict';

const WATCH_UUID = 'db764ac8-4b08-7f25-aafe-59d03c27bae3';
const WATCH_ADDRESS = globalThis.FIT3_WATCH_ADDRESS || ''; // Supply locally; do not commit a personal Bluetooth address.
const ALLOW_ROUTINE_FILE_WRITE = globalThis.FIT3_ALLOW_ROUTINE_FILE_WRITE === true;
// Keep sending the old range until a Fit3 firmware with 32-bit IDs is active.
const LARGE_EXERCISE_IDS = globalThis.FIT3_LARGE_EXERCISE_IDS === true;
const TRACE_EXERCISE_WRITES = globalThis.FIT3_TRACE_EXERCISE_WRITES === true;
const CAPTURE_LIVE_SETS = globalThis.FIT3_CAPTURE_LIVE_SETS === true;
const CAPTURE_LIVE_ROUTINE = globalThis.FIT3_CAPTURE_LIVE_ROUTINE === true;
const EDIT_PLANNED_WEIGHTS = globalThis.FIT3_EDIT_PLANNED_WEIGHTS !== false;
// Do not mirror the live F3W1 snapshot: it also contains unfinished edits.
// Completed sets are handled separately by syncCompletedWatchWeights.
const MIRROR_WATCH_PLANNED_WEIGHTS = globalThis.FIT3_MIRROR_WATCH_PLANNED_WEIGHTS === true;
// Experimental: an Android 16 process crashed while this observer was active.
// Keep it disabled until the JNI failure and conflict handling are resolved.
const SYNC_COMPLETED_WEIGHTS = globalThis.FIT3_SYNC_COMPLETED_WEIGHTS === true;
const IMPORT_GROUPED_RESULTS = globalThis.FIT3_IMPORT_GROUPED_RESULTS === true;
const completedPhoneRoutineImports = new Set();
const activePhoneRoutineImports = new Set();
const WATCH_PATH = '/user/health-routines.tsv';
const WATCH_ICON_PATH = '/user/health-routine-icons.f3ia';
const WATCH_ICON_PATH_V2 = '/user/health-routine-icons-v2.f3ia';
const WATCH_ICON_PATH_V3 = '/user/health-routine-icons-v3.f3ia';
const WATCH_RESULT_PATH = '/user/health-routine-result.tsv';
const WATCH_PROGRESS_PATH = '/user/health-routine-progress.tsv';
const WATCH_REFRESH_PATH = '/user/health-routine-refresh.bin';
const WATCH_WEIGHT_PATH = '/user/health-routine-weights.tsv';
const MAX_BLOCK = 39600;
const TAG = 'FIT3_ROUTINE_SYNC';
let lastPayloadText = '';
let lastPhoneWeights = null;
let syncBusy = false;
let iconArchiveUploaded = false;
let socketDeadlineClass = null;
let lastMissingLog = 0;
let lastResultPollLog = 0;
let lastWeightSyncLog = 0;
let lastProgressPollLog = 0;
let lastWatchWeightSnapshot = '';
let resultImportHandler = null;
let resultImportJobCounter = 0;
// Frida's CLI provides Java; frida-inject scripts can prepend bridges/java.js.
const JV = typeof Java !== 'undefined' ? Java : bridge;

function log(message) {
  try { JV.use('android.util.Log').i(TAG, String(message)); } catch (_) {}
  try { send({ type: 'fit3-routine-sync', message: String(message) }); } catch (_) {}
}

function backupDigest(text) {
  const bytes = JV.use('java.lang.String').$new(String(text)).getBytes('UTF-8');
  const digest = JV.use('java.security.MessageDigest').getInstance('SHA-256').digest(bytes);
  let hex = '';
  for (let i = 0; i < digest.length; i++) hex += ('0' + (digest[i] & 255).toString(16)).slice(-2);
  return hex;
}

function sendFirebaseBackup(context, type, payload, digest) {
  try {
    const Bundle = JV.use('android.os.Bundle');
    const Uri = JV.use('android.net.Uri');
    const extras = Bundle.$new();
    extras.putString('backup_type', String(type));
    extras.putString('backup_digest', String(digest || backupDigest(payload)));
    extras.putString('backup_payload', String(payload));
    const result = context.getContentResolver().call(
      Uri.parse('content://com.nemotron.core.fit3-backup'),
      'backup_fit3_routine', null, extras);
    if (!result || !result.getBoolean('accepted', false))
      throw new Error('Nemotron rechazó la cola durable del respaldo');
    log('Respaldo durable de Fit3 encolado para Firebase: ' + type + ' (' + payload.length + ' caracteres).');
    return true;
  } catch (error) {
    log('No pude enviar el respaldo Fit3 a Nemotron/Firebase (' + type + '): ' + error);
    return false;
  }
}

function sanitize(value) {
  return String(value || '').replace(/[\t\r\n]/g, ' ').replace(/\s+/g, ' ').trim();
}

/* Samsung Health 7.00.6 uses SetTargetSettingsActivity for a routine step.
 * Its input Intent has exercise_type but does not have a `reps` extra; Reps is
 * returned to the editor. Attach the load field to the visible Reps card. */
function hookSetTargetWeightEditor() {
  if (!EDIT_PLANNED_WEIGHTS) return;
  try {
    const TargetActivity = JV.use('com.samsung.android.app.shealth.tracker.sport.settings.activity.SetTargetSettingsActivity');
    const LinearLayout = JV.use('android.widget.LinearLayout');
    const LayoutParams = JV.use('android.widget.LinearLayout$LayoutParams');
    const TextView = JV.use('android.widget.TextView');
    const EditText = JV.use('android.widget.EditText');
    const TextWatcher = JV.use('android.text.TextWatcher');
    const Runnable = JV.use('java.lang.Runnable');
    const Handler = JV.use('android.os.Handler');
    const Looper = JV.use('android.os.Looper');
    const StringClass = JV.use('java.lang.String');
    const prefsName = 'fit3_planned_exercise_weights';
    const inputTag = StringClass.$new('fit3_planned_weight_set_target');
    const nativeWeightTag = StringClass.$new('fit3.planned.weight.target');

    function exerciseGoal(activity, position) {
      try {
        const recycler = activity.c.value;
        const Adapter = JV.use('com.samsung.android.app.shealth.tracker.sport.routine.adapter.TrackerSportCreateRoutineExerciseListAdapter');
        return JV.cast(recycler.getAdapter(), Adapter).J(position).getGoal();
      } catch (_) { return null; }
    }

    function storeWeight(activity, type, text) {
      const prefs = activity.getSharedPreferences(prefsName, 0);
      const key = 'exercise_type:' + String(type);
      const raw = String(text || '').trim().replace(',', '.');
      if (!raw) { prefs.edit().remove(key).apply(); return; }
      if (!/^\d+(?:\.\d)?$/.test(raw)) return;
      const kg = Number(raw);
      if (!Number.isFinite(kg) || kg < 0 || kg > 6553.5) return;
      prefs.edit().putInt(key, Math.round(kg * 10)).apply();
    }

    function addWeightField(activity) {
      try {
        const type = Number(String(activity.getIntent().getIntExtra('exercise_type', -1)));
        if (!Number.isInteger(type) || type < 0) return;
        const resources = activity.getResources();
        const containerId = resources.getIdentifier('set_container_ll', 'id', activity.getPackageName());
        const fallbackId = resources.getIdentifier('sets_picker', 'id', activity.getPackageName());
        const cardView = (containerId && activity.findViewById(containerId)) ||
          (fallbackId && activity.findViewById(fallbackId));
        if (!cardView || !LinearLayout.class.isInstance(cardView)) {
          log('Set target: no encontré el contenedor nativo de Reps.'); return;
        }
        const repsCard = JV.cast(cardView, LinearLayout);
        if (repsCard.findViewWithTag(inputTag) || repsCard.findViewWithTag(nativeWeightTag)) return;

        const row = LinearLayout.$new(activity);
        row.setOrientation(1);
        row.setPadding(27, 36, 27, 24);
        const label = TextView.$new(activity);
        label.setText(StringClass.$new('Weight (kg)'));
        label.setTextSize(16);
        row.addView(label, LayoutParams.$new(-1, -2));
        const input = EditText.$new(activity);
        input.setTag(inputTag);
        input.setSingleLine(true);
        input.setInputType(8194);
        input.setHint(StringClass.$new('e.g. 15'));
        input.setContentDescription(StringClass.$new('Planned exercise weight in kilograms'));
        const prefs = activity.getSharedPreferences(prefsName, 0);
        const savedTenths = prefs.getInt('exercise_type:' + String(type), -1);
        if (savedTenths >= 0) input.setText(StringClass.$new((savedTenths / 10).toFixed(savedTenths % 10 ? 1 : 0)));
        row.addView(input, LayoutParams.$new(-1, -2));
        const params = LayoutParams.$new(-1, -2);
        repsCard.addView(row, params);

        const watcherClass = JV.registerClass({
          name: 'com.codex.fit3.WeightTargetWatcher' + Math.abs(Date.now() + type),
          implements: [TextWatcher],
          methods: {
            beforeTextChanged: function (text, start, count, after) {},
            onTextChanged: function (text, start, before, count) {},
            afterTextChanged: function (editable) {
              try { storeWeight(activity, type, String(editable)); }
              catch (error) { log('No se pudo guardar el peso planeado: ' + error); }
            }
          }
        });
        input.addTextChangedListener(watcherClass.$new());
        log('Campo Weight (kg) agregado a Set target para exercise_type ' + type + '.');
      } catch (error) { log('No se pudo agregar Weight (kg) a Set target: ' + error); }
    }

    const onCreate = TargetActivity.onCreate.overload('android.os.Bundle');
    onCreate.implementation = function (state) {
      const result = onCreate.call(this, state);
      const activity = this;
      const task = JV.registerClass({
        name: 'com.codex.fit3.AttachSetTargetWeight' + Date.now(),
        implements: [Runnable],
        methods: { run: function () { addWeightField(activity); } }
      });
      Handler.$new(Looper.getMainLooper()).postDelayed(task.$new(), 350);
      return result;
    };

    // If the bridge was attached after Health had already opened Set target,
    // add the field to that live screen too.
    JV.choose('com.samsung.android.app.shealth.tracker.sport.settings.activity.SetTargetSettingsActivity', {
      onMatch: function (activity) { addWeightField(activity); },
      onComplete: function () {}
    });

    const Callback = JV.use('v140');
    const changed = Callback.a.overload(
      'com.samsung.android.app.shealth.sport.routine.data.TrackerSportRoutineExerciseGoalInfoInternal',
      'int',
      'com.samsung.android.app.shealth.sport.routine.model.TrackerSportRoutine$Transition');
    changed.implementation = function (goalInfo, position, transition) {
      const result = changed.call(this, goalInfo, position, transition);
      try {
        const activity = this.a.value;
        const type = Number(String(goalInfo.a.value));
        const prefs = activity.getSharedPreferences(prefsName, 0);
        const tenths = prefs.getInt('exercise_type:' + String(type), -1);
        const id = sanitize(activity.K1().c.value.getTitle()).toLowerCase() + ':' + type + ':' + Number(String(position));
        if (tenths >= 0) {
          prefs.edit().putInt(id, tenths).apply();
          const goal = exerciseGoal(activity, Number(String(position)));
          try {
            const routineId = sanitize(activity.getIntent().getStringExtra('custom_exercise_id'));
            const exercise = activity.c.value.getAdapter().J(Number(String(position)));
            const customId = sanitize(exercise.getCustomId());
            if (routineId && customId) {
              const routineKey = 'routine:' + routineId + ':' + customId + ':' + type;
              const sharedKey = 'exercise:' + customId + ':weight';
              const editedAt = Date.now();
              const routineWeights = prefs.edit().putInt(routineKey, tenths)
                .putInt(sharedKey, tenths).putLong(sharedKey + ':updated_at', editedAt);
              const exerciseType = Number(String(exercise.getExercise_type() || 0));
              if (exerciseType && exerciseType !== type)
                routineWeights.putInt('routine:' + routineId + ':' + customId + ':' + exerciseType, tenths);
              routineWeights.apply();
              activity.getSharedPreferences('fit3_completed_weight_sync', 0).edit()
                .putLong('edit:' + routineKey, editedAt).apply();
            }
          } catch (_) {}
          if (goal) {
            const current = goal.getUnknownIndividualSetting();
            const individual = current && current.isJsonObject() ? current.getAsJsonObject() : JV.use('com.google.gson.JsonObject').$new();
            individual.addProperty.overload('java.lang.String', 'java.lang.Number').call(individual, 'fit3_weight_tenths', JV.use('java.lang.Integer').valueOf(tenths));
            goal.setUnknownIndividualSetting(individual);
            goalInfo.j.value = StringClass.$new(String(goalInfo.j.value || '').replace(/ · \d+(?:\.\d+)? kg$/, '') + ' · ' + (tenths / 10).toFixed(tenths % 10 ? 1 : 0) + ' kg');
          }
          activity.c.value.getAdapter().notifyItemChanged(Number(String(position)));
        }
      } catch (error) { log('No se pudo asociar el peso a la fila de rutina: ' + error); }
      return result;
    };

    const RoutineAdapter = JV.use('com.samsung.android.app.shealth.tracker.sport.routine.adapter.TrackerSportCreateRoutineExerciseListAdapter');
    const bindRow = RoutineAdapter.w.overload('androidx.recyclerview.widget.w0', 'int');
    bindRow.implementation = function (holder, position) {
      const result = bindRow.call(this, holder, position);
      try {
        const exercise = this.J(position);
        const goal = exercise.getGoal();
        if (!goal || !goal.getReps || !goal.getReps()) return result;
        let activity = null;
        const ContextWrapper = JV.use('android.content.ContextWrapper');
        const RoutineActivity = JV.use('com.samsung.android.app.shealth.tracker.sport.routine.activities.TrackerSportCreateRoutineActivity');
        let context = this.d.value;
        for (let depth = 0; context && depth < 8; depth++) {
          if (RoutineActivity.class.isInstance(context)) { activity = JV.cast(context, RoutineActivity); break; }
          if (!ContextWrapper.class.isInstance(context)) break;
          context = JV.cast(context, ContextWrapper).getBaseContext();
        }
        if (!activity) return result;
        const type = Number(String(exercise.getExercise_type() || 0));
        const prefs = activity.getSharedPreferences(prefsName, 0);
        let tenths = -1;
        try {
          const routineId = sanitize(activity.getIntent().getStringExtra('custom_exercise_id'));
          const customId = sanitize(exercise.getCustomId());
          if (routineId && customId) tenths = prefs.getInt('routine:' + routineId + ':' + customId + ':' + type, -1);
        } catch (_) {}
        // Match the routine preview, Set target editor and phone->band
        // serializer. Legacy title/position values can be stale after edits.
        if (tenths < 0) tenths = prefs.getInt('exercise_type:' + String(type), -1);
        const detail = JV.cast(holder, JV.use('com.samsung.android.app.shealth.tracker.sport.routine.adapter.b')).u.value.y.value;
        let text = String(detail.getText()).replace(/\s*[,·•]\s*\d+(?:[.,]\d+)?\s*kg$/, '');
        if (tenths >= 0) text += ' · ' + (tenths / 10).toFixed(tenths % 10 ? 1 : 0) + ' kg';
        detail.setText(StringClass.$new(text));
      } catch (error) { log('No se pudo mostrar el peso en la fila de rutina: ' + error); }
      return result;
    };

    log('Hook de peso instalado en SetTargetSettingsActivity.');
  } catch (error) { log('Editor de peso nativo no disponible: ' + error); }
}

function intMatch(text, expression, fallback) {
  const match = expression.exec(String(text));
  return match ? parseInt(match[1], 10) : fallback;
}

function bytesFromString(text) {
  const javaBytes = JV.use('java.lang.String').$new(String(text)).getBytes('UTF-8');
  const bytes = [];
  for (let i = 0; i < javaBytes.length; i++) bytes.push(javaBytes[i] & 255);
  return bytes;
}

function sendBytes(output, values) {
  const signed = [];
  for (let i = 0; i < values.length; i++) signed.push((values[i] & 255) > 127 ? (values[i] & 255) - 256 : (values[i] & 255));
  const data = JV.array('byte', signed);
  output.write.overload('[B', 'int', 'int').call(output, data, 0, data.length);
  output.flush();
}

function readExact(input, count) {
  const data = JV.array('byte', new Array(count).fill(0));
  let offset = 0;
  while (offset < count) {
    const n = input.read.overload('[B', 'int', 'int').call(input, data, offset, count - offset);
    if (n < 0) throw new Error('Fit3 cerró la conexión durante la lectura');
    if (n > 0) offset += n;
  }
  const result = [];
  for (let i = 0; i < count; i++) result.push(data[i] & 255);
  return result;
}

function expect(input, expected) {
  const actual = readExact(input, expected.length);
  const text = String.fromCharCode.apply(null, actual);
  if (text !== expected) throw new Error('Respuesta Fit3 inesperada: ' + JSON.stringify(text) + ', esperada ' + expected);
}

function crc32(bytes) {
  const signed = bytes.map(function (b) { return (b & 255) > 127 ? (b & 255) - 256 : (b & 255); });
  const array = JV.array('byte', signed);
  const CRC = JV.use('java.util.zip.CRC32');
  const crc = CRC.$new();
  crc.update.overload('[B').call(crc, array);
  return Number(String(crc.getValue())) >>> 0;
}

/* This tiny Java helper closes a stalled socket from a native Java thread,
 * even when the Frida JavaScript thread is blocked in connect() or read(). */
function loadSocketDeadline() {
  if (socketDeadlineClass) return socketDeadlineClass;
  const encoded = globalThis.FIT3_SOCKET_DEADLINE_DEX_BASE64;
  if (!encoded) throw new Error('Falta el controlador de tiempo límite Bluetooth');
  const app = JV.use('android.app.ActivityThread').currentApplication();
  if (!app) throw new Error('Samsung Health todavía no está listo');
  const bytes = JV.use('android.util.Base64').decode.overload('java.lang.String', 'int').call(
    JV.use('android.util.Base64'), String(encoded), 0);
  const digest = JV.use('java.security.MessageDigest').getInstance('SHA-256').digest(bytes);
  let hash = '';
  for (let i = 0; i < digest.length; i++) hash += ('0' + (digest[i] & 255).toString(16)).slice(-2);
  const file = JV.use('java.io.File').$new(app.getCodeCacheDir(), 'fit3-deadline-' + hash + '.dex');
  if (!file.exists()) {
    const stream = JV.use('java.io.FileOutputStream').$new(file);
    try { stream.write.overload('[B').call(stream, bytes); } finally { stream.close(); }
    file.setReadOnly();
  }
  JV.openClassFile(String(file.getAbsolutePath())).load();
  socketDeadlineClass = JV.use('fit3.sync.Fit3SocketDeadline');
  return socketDeadlineClass;
}

function upload(payload, destination) {
  const path = destination || WATCH_PATH;
  const isIconArchive = path === WATCH_ICON_PATH || path === WATCH_ICON_PATH_V2 || path === WATCH_ICON_PATH_V3;
  if (path !== WATCH_PATH && !isIconArchive) throw new Error('Destino de Fit3 no permitido');
  log('Buscando la banda emparejada.');
  const adapter = JV.use('android.bluetooth.BluetoothAdapter').getDefaultAdapter();
  if (!adapter) throw new Error('Bluetooth no está disponible');
  if (!/^(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$/.test(WATCH_ADDRESS)) {
    throw new Error('Configura FIT3_WATCH_ADDRESS con la dirección Bluetooth guardada para tu Galaxy Fit3');
  }
  const device = adapter.getRemoteDevice(WATCH_ADDRESS);
  // Galaxy Wearable can retain the Fit3 as a companion/GATT device without
  // exposing it through BluetoothAdapter.getBondedDevices(). On Samsung builds
  // getName() can consequently be null even though the saved SPP service and
  // address are valid. The explicit local config is the trust anchor; the
  // RFCOMM protocol and read-back below verify that the peer is our Fit3.
  log('Usando la dirección Bluetooth configurada para la Fit3.');

  const UUID = JV.use('java.util.UUID');
  const uuid = UUID.fromString(WATCH_UUID);
  log('UUID del servicio SPP listo.');
  const socket = device.createInsecureRfcommSocketToServiceRecord(uuid);
  let deadline = null;
  let stage = 'conexión';
  log('Socket SPP creado.');
  try {
    if (isIconArchive) deadline = loadSocketDeadline().arm(socket, 30000);
    log('Conectando con la banda para enviar ' + payload.length + ' bytes…');
    socket.connect();
    log('Canal RFCOMM conectado.');
    const input = socket.getInputStream();
    const output = socket.getOutputStream();
    log('Flujos Bluetooth listos.');
    stage = 'apertura de archivo';
    sendBytes(output, bytesFromString('300')); expect(input, '300');
    sendBytes(output, bytesFromString('33bin,' + path + ',' + payload.length)); expect(input, '330');
    log('La Fit3 aceptó el archivo.');

    for (let offset = 0; offset < payload.length; offset += MAX_BLOCK) {
      stage = 'escritura desde byte ' + offset;
      const chunk = payload.slice(offset, Math.min(offset + MAX_BLOCK, payload.length));
      const crc = crc32(chunk);
      const packet = chunk.slice();
      packet.push(crc & 255, (crc >>> 8) & 255, (crc >>> 16) & 255, (crc >>> 24) & 255);
      sendBytes(output, packet); expect(input, '310');
    }
    stage = 'cierre de archivo';
    sendBytes(output, bytesFromString('32')); expect(input, '320');
    JV.use('java.lang.Thread').sleep(250);
    sendBytes(output, bytesFromString('34')); expect(input, '340');

    stage = 'lectura de verificación';
    // Read the complete file back. Do not report success on a size-only check.
    sendBytes(output, bytesFromString('061' + path + '\0'));
    const header = readExact(input, 5);
    const size = ((header[1] << 24) | (header[2] << 16) | (header[3] << 8) | header[4]) >>> 0;
    if (header[0] !== 0x40 || size !== payload.length) throw new Error('El tamaño guardado en la Fit3 no coincide');
    let offset = 0;
    while (offset < size) {
      sendBytes(output, bytesFromString('062'));
      const blockHeader = readExact(input, 5);
      const n = ((blockHeader[1] << 24) | (blockHeader[2] << 16) | (blockHeader[3] << 8) | blockHeader[4]) >>> 0;
      if (blockHeader[0] !== 0x40 || n === 0 || n > size - offset) throw new Error('Bloque de verificación inválido');
      const block = readExact(input, n);
      const checksum = readExact(input, 4);
      let sum = 0;
      for (let j = 0; j < block.length; j++) {
        if (block[j] !== (payload[offset + j] & 255)) throw new Error('El contenido guardado en la Fit3 difiere del original');
        sum = (sum + block[j]) >>> 0;
      }
      const watchSum = ((checksum[0] << 24) | (checksum[1] << 16) | (checksum[2] << 8) | checksum[3]) >>> 0;
      if (watchSum !== sum) throw new Error('Checksum de lectura Fit3 inválido');
      offset += n;
    }
    sendBytes(output, bytesFromString('062'));
    log('Sincronización confirmada: ' + size + ' bytes escritos y leídos de vuelta desde la banda.');
  } catch (error) {
    throw new Error(stage + ': ' + error);
  } finally {
    if (deadline) deadline.interrupt();
    socket.close();
  }
}

/* The optional archive is bundled into the private agent. Keep the routine
 * catalog and this asset in separate watch files, and verify every byte before
 * remembering a successful transfer. A failed connection is retried later. */
function syncIconArchive() {
  const encoded = globalThis.FIT3_ICON_ARCHIVE_BASE64;
  if (!encoded || iconArchiveUploaded || syncBusy || !ALLOW_ROUTINE_FILE_WRITE || !WATCH_ADDRESS) return;
  syncBusy = true;
  let status = null;
  try {
    const app = JV.use('android.app.ActivityThread').currentApplication();
    if (app) status = app.getSharedPreferences('fit3_icon_transfer_status', 0);
    if (status) status.edit().putString('state', 'sending').putLong('timestamp', Date.now()).apply();
    const raw = JV.use('android.util.Base64').decode.overload('java.lang.String', 'int').call(
      JV.use('android.util.Base64'), String(encoded), 0);
    const bytes = [];
    for (let i = 0; i < raw.length; i++) bytes.push(raw[i] & 255);
    const count = bytes[6] | (bytes[7] << 8);
    const v3 = bytes[4] === 3 && bytes[8] === 40 && bytes[10] === 3;
    const v2 = bytes[4] === 2 && bytes[8] === 28 && bytes[10] === 3;
    const v1 = bytes[4] === 1 && bytes[8] === 20 && bytes[10] === 2;
    if (bytes.length < 12 || bytes[0] !== 70 || bytes[1] !== 51 || bytes[2] !== 73 || bytes[3] !== 65 ||
        (!v1 && !v2 && !v3) || bytes[5] !== 0 || bytes[9] !== 0 || bytes[11] !== 0 ||
        count < 1 || count > 256 || bytes.length !== 12 + count * (v3 ? 632 : (v2 ? 368 : 144)))
      throw new Error('Archivo de iconos F3IA inválido');
    upload(bytes, v3 ? WATCH_ICON_PATH_V3 : (v2 ? WATCH_ICON_PATH_V2 : WATCH_ICON_PATH));
    iconArchiveUploaded = true;
    if (status) status.edit().putString('state', 'verified').putLong('timestamp', Date.now())
      .putInt('bytes', bytes.length).putInt('version', v3 ? 3 : (v2 ? 2 : 1)).remove('error').apply();
    log('Iconos de ejercicios transferidos y leídos de vuelta desde la Fit3.');
  } catch (error) {
    if (status) status.edit().putString('state', 'failed').putLong('timestamp', Date.now()).putString('error', String(error)).apply();
    log('No pude transferir los iconos a la Fit3; volveré a intentarlo: ' + error);
  } finally { syncBusy = false; }
}

function bytesToString(values) {
  const signed = values.map(function (b) { return (b & 255) > 127 ? (b & 255) - 256 : (b & 255); });
  return String(JV.use('java.lang.String').$new(JV.array('byte', signed), 'UTF-8'));
}

function normalizeWatchWallTime(wallEpochSeconds) {
  const Calendar = JV.use('java.util.Calendar');
  const TimeZone = JV.use('java.util.TimeZone');
  const zone = TimeZone.getDefault();
  const utc = Calendar.getInstance(TimeZone.getTimeZone('UTC'));
  utc.setTimeInMillis.overload('long').call(utc, wallEpochSeconds * 1000);
  const local = Calendar.getInstance(zone);
  local.clear();
  local.set.overload('int', 'int', 'int', 'int', 'int', 'int').call(local,
    utc.get(1), utc.get(2), utc.get(5), utc.get(11), utc.get(12), utc.get(13));
  local.set(14, 0);
  const epochMs = Number(String(local.getTimeInMillis()));
  const offsetMs = Number(String(zone.getOffset.overload('long').call(zone, epochMs)));
  return { epochMs: epochMs, offsetMs: offsetMs, zoneId: String(zone.getID()) };
}

function validateRoutineResult(payload) {
  const lines = String(payload).split(/\r?\n/);
  const version = lines.shift();
  if (version !== 'F3RS1' && version !== 'F3RS2' && version !== 'F3RS3' && version !== 'F3RS4') throw new Error('Versión de resultado no reconocida');
  const seen = Object.create(null), events = [];
  const hasCategory = version === 'F3RS2' || version === 'F3RS3' || version === 'F3RS4';
  const hasWeight = version === 'F3RS4';
  let title = '', routineId = '', sessionId = -1, duration = -1, complete = -1, startEpoch = -1, endEpoch = -1;
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (!line) continue;
    const f = line.split('\t');
    if (f[0] === 'R' && f.length === 2 && !title) title = f[1];
    else if (f[0] === 'I' && f.length === 2 && !routineId) routineId = f[1];
    else if (f[0] === 'S' && f.length === 2 && sessionId < 0 && /^\d+$/.test(f[1])) sessionId = Number(f[1]);
    else if (f[0] === 'D' && f.length === 2 && duration < 0 && /^\d+$/.test(f[1])) duration = Number(f[1]);
    else if (f[0] === 'C' && f.length === 2 && complete < 0 && /^[01]$/.test(f[1])) complete = Number(f[1]);
    else if ((version === 'F3RS3' || hasWeight) && f[0] === 'B' && f.length === 2 && startEpoch < 0 && /^\d+$/.test(f[1])) startEpoch = Number(f[1]);
    else if ((version === 'F3RS3' || hasWeight) && f[0] === 'F' && f.length === 2 && endEpoch < 0 && /^\d+$/.test(f[1])) endEpoch = Number(f[1]);
    else if (f[0] === 'E' && f.length === (hasWeight ? 14 : hasCategory ? 13 : 12) && events.length < 64) {
      const typeIndex = hasCategory ? 10 : 9;
      const customIndex = typeIndex + 1, nameIndex = typeIndex + 2;
      if (!/^\d+$/.test(f[1]) || !/^\d+$/.test(f[2]) || !/^\d+$/.test(f[3]) || !/^[RT]$/.test(f[4]) ||
          !/^\d+$/.test(f[5]) || !/^\d+$/.test(f[6]) || !/^\d+$/.test(f[7]) || !/^[01]$/.test(f[8]) ||
          (hasCategory && !/^\d+$/.test(f[9])) || !/^\d+$/.test(f[typeIndex]) || !f[nameIndex] ||
          (hasWeight && (!/^\d+$/.test(f[13]) || Number(f[13]) > 65535)) ||
          /[\r\n\t]/.test(f[customIndex] + f[nameIndex])) throw new Error('Fila de serie inválida en el resultado');
      const step = Number(f[1]), round = Number(f[2]), set = Number(f[3]);
      if (step < 1 || step > 48 || round < 1 || set < 1 || Number(f[typeIndex]) > 9999999 ||
          (hasCategory && Number(f[9]) > 255)) throw new Error('Índice fuera de rango en el resultado');
      const key = step + ':' + round + ':' + set;
      if (seen[key]) throw new Error('Serie repetida en el resultado');
      seen[key] = true;
      events.push({ step: step, round: round, set: set, kind: f[4], value: Number(f[5]), weightKg: hasWeight ? Number(f[13]) / 10 : 0, elapsed: Number(f[6]), startOffset: Number(f[7]), skipped: Number(f[8]), routineType: hasCategory ? Number(f[9]) : 0, exerciseType: Number(f[typeIndex]), customId: f[customIndex], name: f[nameIndex] });
    } else throw new Error('Campo inesperado en el resultado de rutina');
  }
  if (!title || !routineId || sessionId < 0 || duration < 0 || complete < 0) throw new Error('Faltan campos obligatorios del resultado');
  if ((version === 'F3RS3' || hasWeight) && (startEpoch < 946684800 || endEpoch < startEpoch || endEpoch > Math.floor(Date.now() / 1000) + 86400)) throw new Error('Marcas absolutas de inicio/fin ausentes o fuera de rango');
  let startTimeMs = null, endTimeMs = null, startOffsetMs = null, endOffsetMs = null, timeZoneId = null;
  if (version === 'F3RS3' || hasWeight) {
    // Rebuild local wall-clock fields in the phone's zone instead of querying
    // DST at a shifted pseudo-UTC instant (which is wrong near DST transitions).
    const start = normalizeWatchWallTime(startEpoch), end = normalizeWatchWallTime(endEpoch);
    startTimeMs = start.epochMs; startOffsetMs = start.offsetMs;
    endTimeMs = end.epochMs; endOffsetMs = end.offsetMs;
    timeZoneId = start.zoneId;
    for (let i = 0; i < events.length; i++) {
      const stepStart = normalizeWatchWallTime(startEpoch + events[i].startOffset);
      const stepEnd = normalizeWatchWallTime(startEpoch + events[i].startOffset + events[i].elapsed);
      events[i].startTimeMs = stepStart.epochMs;
      events[i].endTimeMs = stepEnd.epochMs;
      events[i].timeOffsetMs = stepStart.offsetMs;
    }
  }
  return { title: title, routineId: routineId, sessionId: sessionId, duration: duration, complete: complete,
    startEpoch: startEpoch, endEpoch: endEpoch, startTimeMs: startTimeMs, endTimeMs: endTimeMs,
      startOffsetMs: startOffsetMs, endOffsetMs: endOffsetMs, timeZoneId: timeZoneId, events: events };
}

function downloadWatchFile(path, limit) {
  if (!WATCH_ADDRESS) throw new Error('Configura FIT3_WATCH_ADDRESS para leer resultados de la Fit3');
  const adapter = JV.use('android.bluetooth.BluetoothAdapter').getDefaultAdapter();
  const device = adapter.getRemoteDevice(WATCH_ADDRESS);
  if (Number(String(device.getBondState())) !== 12 || !/^Galaxy Fit3(?:\s|$)/i.test(sanitize(device.getName()))) {
    throw new Error('La dirección guardada ya no corresponde a una Galaxy Fit3 emparejada');
  }
  const socket = device.createInsecureRfcommSocketToServiceRecord(JV.use('java.util.UUID').fromString(WATCH_UUID));
  try {
    socket.connect();
    const input = socket.getInputStream(), output = socket.getOutputStream();
    sendBytes(output, bytesFromString('300')); expect(input, '300');
    sendBytes(output, bytesFromString('061' + path + '\0'));
    const header = readExact(input, 5);
    const size = ((header[1] << 24) | (header[2] << 16) | (header[3] << 8) | header[4]) >>> 0;
    if (header[0] !== 0x40) return null;
    if (size > limit) throw new Error('El archivo de Fit3 supera el límite esperado');
    const bytes = [];
    while (bytes.length < size) {
      sendBytes(output, bytesFromString('062'));
      const blockHeader = readExact(input, 5);
      const count = ((blockHeader[1] << 24) | (blockHeader[2] << 16) | (blockHeader[3] << 8) | blockHeader[4]) >>> 0;
      if (blockHeader[0] !== 0x40 || count === 0 || count > size - bytes.length) throw new Error('Bloque de resultado inválido');
      const block = readExact(input, count), checksum = readExact(input, 4);
      let sum = 0;
      for (let i = 0; i < block.length; i++) { bytes.push(block[i]); sum = (sum + block[i]) >>> 0; }
      const received = ((checksum[0] << 24) | (checksum[1] << 16) | (checksum[2] << 8) | checksum[3]) >>> 0;
      if (received !== sum) throw new Error('Checksum del resultado inválido');
    }
    sendBytes(output, bytesFromString('062'));
    return bytes;
  } finally { socket.close(); }
}

function pollRoutineProgress() {
  if (syncBusy || !WATCH_ADDRESS) return;
  syncBusy = true;
  try {
    const app = JV.use('android.app.ActivityThread').currentApplication();
    if (!app) return;
    const bytes = downloadWatchFile(WATCH_PROGRESS_PATH, 4096);
    if (!bytes) return;
    const payload = bytesToString(bytes);
    const lines = payload.split('\n');
    if (lines.shift() !== 'F3RP1') return;
    let routineId = '', sessionId = -1, active = -1, rows = 0;
    const seen = Object.create(null);
    for (let i = 0; i < lines.length; i++) {
      if (!lines[i]) continue;
      const fields = lines[i].split('\t');
      if (fields[0] === 'R' && fields.length === 2 && !routineId) routineId = fields[1];
      else if (fields[0] === 'S' && fields.length === 2 && sessionId < 0 && /^\d+$/.test(fields[1])) sessionId = Number(fields[1]);
      else if (fields[0] === 'A' && fields.length === 2 && active < 0 && /^[01]$/.test(fields[1])) active = Number(fields[1]);
      else if (fields[0] === 'I' && fields.length === 4 && /^[0-9]+$/.test(fields[2]) && /^[01]$/.test(fields[3]) && !/[\r\n\t]/.test(fields[1])) {
        const key = fields[1] + ':' + fields[2];
        if (seen[key]) return;
        seen[key] = true; rows++;
      } else return;
    }
    if (!routineId || sessionId < 0 || active < 0 || rows < 1) return;
    const prefs = app.getSharedPreferences('fit3_routine_live_progress', 0);
    if (prefs.getString('snapshot', '') !== payload) prefs.edit().putString('snapshot', payload).apply();
  } catch (error) {
    const now = Date.now();
    if (now - lastProgressPollLog > 60000) { lastProgressPollLog = now; log('No pude sincronizar el avance de ejercicios: ' + error); }
  } finally { syncBusy = false; }
}

function downloadResultFile() {
    const bytes = downloadWatchFile(WATCH_RESULT_PATH, 8192);
    if (!bytes) throw new Error('El archivo de resultado no existe');
    const payload = bytesToString(bytes);
    const normalized = validateRoutineResult(payload);
    return { payload: payload, bytes: bytes, title: normalized.title, routineId: normalized.routineId,
      sessionId: normalized.sessionId, duration: normalized.duration, complete: normalized.complete,
      startEpoch: normalized.startEpoch, endEpoch: normalized.endEpoch,
      startTimeMs: normalized.startTimeMs, endTimeMs: normalized.endTimeMs,
      startOffsetMs: normalized.startOffsetMs, endOffsetMs: normalized.endOffsetMs,
      timeZoneId: normalized.timeZoneId, events: normalized.events };
}

function routineResultDigest(result) {
  const digest = JV.use('java.security.MessageDigest').getInstance('SHA-256').digest(JV.array('byte', result.bytes.map(function (b) { return b > 127 ? b - 256 : b; })));
  let hex = '';
  for (let i = 0; i < digest.length; i++) hex += ('0' + (digest[i] & 255).toString(16)).slice(-2);
  return hex;
}

function queueRoutineResult(result) {
  const hex = routineResultDigest(result);
  const context = JV.use('android.app.ActivityThread').currentApplication().getApplicationContext();
  const File = JV.use('java.io.File');
  const dir = File.$new(context.getFilesDir(), 'fit3-routine-results');
  if (!dir.exists() && !dir.mkdirs()) throw new Error('No se pudo crear la cola privada de resultados');
  const target = File.$new(dir, hex + '.tsv');
  const metadata = File.$new(dir, hex + '.json');
  const planFile = File.$new(dir, hex + '.plan.json');
  if (target.exists() && metadata.exists() && (planFile.exists() || !globalThis.FIT3_RESULT_PLAN)) {
    sendFirebaseBackup(context, 'FIT3_COMPLETED_WORKOUT', result.payload, hex);
    return false;
  }
  function atomicWrite(file, suffix, bytes) {
    const tmp = File.$new(dir, hex + suffix);
    const output = JV.use('java.io.FileOutputStream').$new(tmp);
    try {
      const signed = bytes.map(function (b) { return b > 127 ? b - 256 : b; });
      output.write.overload('[B').call(output, JV.array('byte', signed));
      output.getFD().sync();
    } finally { output.close(); }
    if (!tmp.renameTo(file)) { tmp.delete(); throw new Error('No se pudo confirmar el archivo auxiliar de la cola'); }
  }
  const metadataText = JSON.stringify({ schema: 'F3RS-normalized-v1', digest: hex,
    routineId: result.routineId, title: result.title, sessionId: result.sessionId,
    durationSeconds: result.duration, complete: result.complete,
    watchStartWallSeconds: result.startEpoch, watchEndWallSeconds: result.endEpoch,
    startTimeMs: result.startTimeMs, endTimeMs: result.endTimeMs,
    startOffsetMs: result.startOffsetMs, endOffsetMs: result.endOffsetMs,
    timeZoneId: result.timeZoneId, events: result.events });
  const metadataBytes = JV.use('java.lang.String').$new(metadataText).getBytes('UTF-8');
  const metadataLength = Number(String(metadataBytes.length));
  const metadataUnsigned = [];
  for (let i = 0; i < metadataLength; i++) metadataUnsigned.push(metadataBytes[i] & 255);
  if (!metadata.exists()) atomicWrite(metadata, '.json.tmp', metadataUnsigned);
  if (!target.exists()) atomicWrite(target, '.tsv.tmp', result.bytes);
  if (!planFile.exists() && globalThis.FIT3_RESULT_PLAN) {
    try {
      const planText = JSON.stringify(globalThis.FIT3_RESULT_PLAN.buildRoutineResultPlan(result));
      const planData = JV.use('java.lang.String').$new(planText).getBytes('UTF-8');
      const planBytes = [];
      for (let i = 0; i < Number(String(planData.length)); i++) planBytes.push(planData[i] & 255);
      atomicWrite(planFile, '.plan.tmp', planBytes);
      log('Plan de ejercicios guardado; aún no se ha escrito el historial de Health.');
    } catch (error) {
      log('El resultado está guardado, pero no se pudo preparar el plan: ' + error);
    }
  }
  log('Resultado de rutina recibido y guardado en la cola privada de Health (' + result.bytes.length + ' bytes; formato temporal ' + (result.startEpoch > 0 ? 'absoluto' : 'relativo') + (result.startTimeMs != null ? ', time_offset inicio/fin=' + result.startOffsetMs + '/' + result.endOffsetMs + ' ms' : '') + '). Todavía no se ha insertado en el historial.');
  sendFirebaseBackup(context, 'FIT3_COMPLETED_WORKOUT', result.payload, hex);
  try { send({ type: 'fit3-routine-result', payload: result.payload, digest: hex }); } catch (_) {}
  return true;
}

/* Read-only probe for the native Fit3 exercise row. Samsung Health inserts it
 * through HealthDataResolver before/around wearable sync; its timestamps and
 * device UUID are the only trustworthy phone-side anchor for a grouped routine
 * result. Do not mutate or replace that row in this diagnostic hook. */
function hookNativeExerciseWrites() {
  if (!TRACE_EXERCISE_WRITES) return;
  const Resolver = JV.use('com.samsung.android.sdk.healthdata.HealthDataResolver');
  const InsertRequest = 'com.samsung.android.sdk.healthdata.HealthDataResolver$InsertRequest';
  const UpdateRequest = 'com.samsung.android.sdk.healthdata.HealthDataResolver$UpdateRequest';
  const RequestImpl = JV.use('com.samsung.android.sdk.internal.healthdata.UpdateRequestImpl');
  const HealthData = JV.use('com.samsung.android.sdk.healthdata.HealthData');
  const routineType = 'com.samsung.shealth.exercise.routine';
  function safeString(row, key) {
    try { const value = row.getString(key); return value == null ? '' : sanitize(value); } catch (_) { return ''; }
  }
  function safeLong(row, key) {
    try { return Number(String(row.getLong(key))); } catch (_) { return null; }
  }
  function safeInt(row, key) {
    try { return Number(String(row.getInt(key))); } catch (_) { return null; }
  }
  function describeRow(dataType, row, phase) {
    if (dataType === routineType) {
      let activityBytes = null;
      try { const blob = row.getBlob('activities'); activityBytes = blob == null ? 0 : blob.length; } catch (_) {}
      return { phase: phase, dataType: dataType, uuid: safeString(row, 'datauuid'), source: safeString(row, 'deviceuuid'), routineId: safeString(row, 'custom_id'), title: safeString(row, 'title'), start: safeLong(row, 'start_time'), end: safeLong(row, 'end_time'), duration: safeLong(row, 'total_duration'), activitiesBytes: activityBytes };
    }
    /* ExerciseEx uses qualified SDK keys. Reading short aliases silently
     * yields zero/null and cannot identify a Fit3 workout reliably. */
    const p = 'com.samsung.health.exercise.';
    let uuid = safeString(row, p + 'datauuid') || safeString(row, 'datauuid');
    let source = safeString(row, p + 'deviceuuid');
    if (!uuid) try { uuid = sanitize(row.getUuid()); } catch (_) {}
    if (!source) try { source = sanitize(row.getSourceDevice()); } catch (_) {}
    return { phase: phase, dataType: dataType, uuid: uuid, source: source, start: safeLong(row, p + 'start_time'), end: safeLong(row, p + 'end_time'), offset: safeLong(row, p + 'time_offset'), duration: safeLong(row, p + 'duration'), exerciseType: safeInt(row, p + 'exercise_type'), count: safeInt(row, p + 'count'), countType: safeInt(row, p + 'count_type'), title: safeString(row, p + 'title'), customId: safeString(row, 'custom_id'), routineId: safeString(row, 'routine_datauuid'), activityType: safeInt(row, 'activity_type') };
  }
  const insert = Resolver.insert.overload(InsertRequest);
  insert.implementation = function (request) {
    let rows = [];
    try {
      const concrete = JV.cast(request, JV.use('com.samsung.android.sdk.internal.healthdata.InsertRequestImpl'));
      const dataType = String(concrete.getDataType());
      if (dataType === 'com.samsung.shealth.exercise' || dataType === routineType) {
        const items = concrete.getItems();
        for (let i = 0; items && i < items.size(); i++) {
          const row = JV.cast(items.get(i), HealthData);
          rows.push(describeRow(dataType, row, 'insert'));
        }
      }
    } catch (error) { log('No pude inspeccionar la fila nativa de ejercicio: ' + error); }
    const result = insert.call(this, request);
    for (let i = 0; i < rows.length; i++) log('Health insert observado (solo lectura): ' + JSON.stringify(rows[i]));
    return result;
  };
  const update = Resolver.update.overload(UpdateRequest);
  update.implementation = function (request) {
    let row = null;
    try {
      const concrete = JV.cast(request, RequestImpl);
      const dataType = String(concrete.getDataType());
      if (dataType === 'com.samsung.shealth.exercise' || dataType === routineType) {
        row = describeRow(dataType, JV.cast(concrete.getDataObject(), HealthData), 'update');
      }
    } catch (error) { log('No pude inspeccionar la actualización nativa del ejercicio: ' + error); }
    const result = update.call(this, request);
    if (row) log('Health update observado (solo lectura): ' + JSON.stringify(row));
    return result;
  };
  log('Sonda de solo lectura activa para inserts de ejercicio/rutina y actualizaciones de ejercicio.');
}

function pollRoutineResult() {
  if (syncBusy) return;
  syncBusy = true;
  try {
    const result = downloadResultFile();
    queueRoutineResult(result);
    if (IMPORT_GROUPED_RESULTS) importGroupedRoutineResult(result);
  } catch (error) {
    const now = Date.now();
    if (now - lastResultPollLog > 600000) { lastResultPollLog = now; log('Aún no hay resultado de rutina para importar: ' + error); }
  } finally { syncBusy = false; }
}

/* Only a completed set may replace the target for the next workout. The
 * F3W1 scratch file is written on every tap, including abandoned edits. */
function observePhoneWeightEdits() {
  const app = JV.use('android.app.ActivityThread').currentApplication();
  if (!app) return;
  const context = app.getApplicationContext();
  const state = context.getSharedPreferences('fit3_completed_weight_sync', 0);
  const prefs = context.getSharedPreferences('fit3_planned_exercise_weights', 0);
  const map = JV.cast(prefs.getAll(), JV.use('java.util.Map'));
  const it = JV.cast(map.entrySet().iterator(), JV.use('java.util.Iterator'));
  const Entry = JV.use('java.util.Map$Entry');
  const current = Object.create(null);
  const edit = state.edit();
  let changed = false;
  while (it.hasNext()) {
    const entry = JV.cast(it.next(), Entry), key = String(entry.getKey());
    if (key.indexOf('exercise_type:') !== 0 && key.indexOf('routine:') !== 0) continue;
    const value = String(entry.getValue());
    current[key] = value;
    if (lastPhoneWeights && lastPhoneWeights[key] !== value) {
      edit.putLong('edit:' + key, Date.now());
      changed = true;
    }
  }
  if (lastPhoneWeights) for (const key in lastPhoneWeights) {
    if (!(key in current)) { edit.putLong('edit:' + key, Date.now()); changed = true; }
  }
  if (changed) edit.apply();
  lastPhoneWeights = current;
}

function syncCompletedWatchWeights() {
  if (syncBusy) return;
  syncBusy = true;
  try {
    const app = JV.use('android.app.ActivityThread').currentApplication();
    if (!app) return;
    const context = app.getApplicationContext();
    const state = context.getSharedPreferences('fit3_completed_weight_sync', 0);
    if (!state.contains('cutoff_ms')) {
      // Existing sessions may be old tests rather than the user's last load.
      // Start with the current targets and only consume future completions.
      state.edit().putLong('cutoff_ms', Date.now()).commit();
      return;
    }
    const result = downloadResultFile();
    const digest = routineResultDigest(result);
    if (String(state.getString('last_digest', '')) === digest) return;
    const cutoff = Number(String(state.getLong('cutoff_ms', 0)));
    if (!result.endTimeMs || result.endTimeMs <= cutoff) {
      state.edit().putString('last_digest', digest).commit();
      return;
    }
    const latest = Object.create(null);
    const latestShared = Object.create(null);
    for (let i = 0; i < result.events.length; i++) {
      const event = result.events[i];
      if (event.kind !== 'R' || event.skipped) continue;
      const tenths = Math.round(event.weightKg * 10);
      if (!Number.isInteger(tenths) || tenths < 0 || tenths > 65535) continue;
      const key = event.customId
        ? 'routine:' + result.routineId + ':' + event.customId + ':' + event.exerciseType
        : 'exercise_type:' + event.exerciseType;
      latest[key] = tenths;
      if (event.customId) latestShared[event.customId] = { weight: tenths, sourceKey: key };
    }
    const prefs = context.getSharedPreferences('fit3_planned_exercise_weights', 0);
    const edit = prefs.edit();
    const keys = Object.keys(latest);
    let changed = 0, dirty = false;
    for (let i = 0; i < keys.length; i++) {
      if (Number(String(state.getLong('edit:' + keys[i], 0))) > result.endTimeMs) continue;
      edit.putInt(keys[i], latest[keys[i]]);
      changed++;
      dirty = true;
    }
    for (const customId in latestShared) {
      const mark = latestShared[customId];
      const sharedKey = 'exercise:' + customId + ':weight';
      const updatedAtKey = sharedKey + ':updated_at';
      if (Number(String(state.getLong('edit:' + mark.sourceKey, 0))) > result.endTimeMs ||
          Number(String(prefs.getLong(updatedAtKey, 0))) > result.endTimeMs) continue;
      if (Number(String(prefs.getInt(sharedKey, -1))) !== mark.weight) {
        edit.putInt(sharedKey, mark.weight);
        changed++;
        dirty = true;
      }
      if (Number(String(prefs.getLong(updatedAtKey, 0))) !== result.endTimeMs) {
        edit.putLong(updatedAtKey, result.endTimeMs);
        dirty = true;
      }
    }
    if (dirty && !edit.commit()) throw new Error('No se pudieron guardar los últimos pesos');
    if (lastPhoneWeights) for (let i = 0; i < keys.length; i++) {
      if (Number(String(state.getLong('edit:' + keys[i], 0))) <= result.endTimeMs)
        lastPhoneWeights[keys[i]] = String(latest[keys[i]]);
    }
    if (!state.edit().putString('last_digest', digest).putLong('cutoff_ms', result.endTimeMs).commit())
      throw new Error('No se pudo registrar el resultado procesado');
    if (changed) {
      lastPayloadText = '';
      scheduleRoutineSync('últimos pesos completados en la Fit3');
      log('Pesos de ' + changed + ' ejercicio(s) guardados para la próxima rutina.');
    }
  } catch (error) {
    const now = Date.now();
    if (now - lastResultPollLog > 600000) { lastResultPollLog = now; log('Aún no hay pesos completados para sincronizar: ' + error); }
  } finally { syncBusy = false; }
}

function importGroupedRoutineResult(result) {
  let digest = '';
  try {
    digest = routineResultDigest(result);
    if (completedPhoneRoutineImports.has(digest) || activePhoneRoutineImports.has(digest)) return;
    activePhoneRoutineImports.add(digest);
    if (!resultImportHandler) {
      const Thread = JV.use('android.os.HandlerThread');
      const Handler = JV.use('android.os.Handler');
      const thread = Thread.$new('Fit3RoutineResultImport');
      thread.start();
      resultImportHandler = Handler.$new(thread.getLooper());
    }
    const Runnable = JV.use('java.lang.Runnable');
    const Job = JV.registerClass({
      name: 'com.codex.fit3.RoutineResultImportJob' + (++resultImportJobCounter),
      implements: [Runnable],
      methods: { run: function () {
        JV.perform(function () {
          try {
            let resolver = null;
            JV.choose('com.samsung.android.sdk.healthdata.HealthDataResolver', {
              onMatch: function (candidate) { if (!resolver) resolver = JV.retain(candidate); },
              onComplete: function () {}
            });
            if (!resolver) throw new Error('Samsung Health resolver is not available');
            const app = JV.use('android.app.ActivityThread').currentApplication();
            const context = app.getApplicationContext();
            globalThis.FIT3_IMPORT_ENTRY.importFit3Result(JV, context, resolver, result, digest, '')
              .then(function (outcome) {
                completedPhoneRoutineImports.add(digest);
                log('Rutina agrupada guardada en Samsung Health; ' + (outcome && outcome.alreadyImported ? 'ya estaba importada.' : 'se reutilizó la fila nativa de la Fit3.'));
              }, function (error) { log('El resultado quedó en cola; no se alteró otra sesión: ' + (error && error.stack || error)); })
              .then(function () { activePhoneRoutineImports.delete(digest); }, function () { activePhoneRoutineImports.delete(digest); });
          } catch (error) {
            activePhoneRoutineImports.delete(digest);
            log('El resultado quedó en cola; no se alteró otra sesión: ' + (error && error.stack || error));
          }
        });
      } }
    });
    if (!resultImportHandler.post(Job.$new())) throw new Error('Samsung Health rechazó la tarea de importación');
  } catch (error) {
    if (digest) activePhoneRoutineImports.delete(digest);
    log('El resultado quedó en cola; la conversión no se pudo iniciar: ' + (error && error.stack || error));
  }
}

function serializeRoutine(info, routineId, Exercise, context, customExerciseNames) {
  const title = sanitize(info.getTitle());
  if (!title || title === 'null') return null;
  if (!routineId || routineId === 'null') throw new Error('Rutina sin identificador persistente');
  const routine = info.getRoutine();
  const rawRounds = routine.getRound();
  // The current Health model uses null to mean no repeated round count (one
  // pass through the activity list). Older routine models store an explicit 1.
  const rounds = rawRounds == null ? 1 : Number(String(rawRounds));
  if (!Number.isInteger(rounds) || rounds < 1 || rounds > 255) {
    throw new Error('Número de rondas inválido; se evita transferir una rutina incompleta');
  }
  let transition;
  if (typeof routine.getTransition === 'function') transition = String(routine.getTransition()).toLowerCase();
  else if (typeof routine.getRoundType === 'function') {
    // TrackerSportRoutine stores transition mode as a transient enum ordinal:
    // 0 = AUTOMATIC, 1 = MANUAL (its constructor's default).
    const roundType = Number(String(routine.getRoundType()));
    transition = roundType === 0 ? 'automatic' : roundType === 1 ? 'manual' : '';
  } else transition = '';
  if (transition !== 'automatic' && transition !== 'manual') {
    throw new Error('Transición de rutina desconocida; se evita transferir una rutina incompleta');
  }
  let breakEnabled;
  if (typeof routine.getBreakOn === 'function') breakEnabled = String(routine.getBreakOn()) === 'true';
  else if (typeof routine.getBreakEnable === 'function') breakEnabled = String(routine.getBreakEnable()) === 'true';
  else throw new Error('Samsung Health no devolvió el estado de descansos de la rutina');
  const breakOn = breakEnabled ? 1 : 0;
  const activities = routine.getActivities();
  // F3R4 keeps Samsung Health's routine activity category separate from its
  // exercise catalogue ID, so the result can rebuild the native grouped list.
  const lines = ['R\t' + title, 'M\t' + rounds + '\t' + transition + '\t' + breakOn + '\t' + sanitize(routineId)];
  for (let i = 0; i < activities.size(); i++) {
    const exercise = JV.cast(activities.get(i), Exercise);
    const type = Number(String(exercise.getType()));
    const rawExerciseType = exercise.getExercise_type();
    const exerciseType = rawExerciseType == null ? 0 : Number(String(rawExerciseType));
    if (!Number.isInteger(exerciseType) || exerciseType < 0 || exerciseType > (LARGE_EXERCISE_IDS ? 9999999 : 65535)) {
      throw new Error('ID de ejercicio inválido; no se transfiere una rutina incompleta');
    }
    const customId = sanitize(exercise.getCustomId());
    let label = '';
    // Custom movements are stored as their own CustomExerciseData rows. The
    // routine goal model can return an empty/transient workout name without
    // throwing, so use the DAO's persisted name whenever custom_id resolves.
    if (customId && customExerciseNames && customExerciseNames[customId]) {
      label = customExerciseNames[customId];
    } else {
      try { label = sanitize(exercise.getWorkoutName(context)); }
      catch (_) { label = sanitize(exercise.getExerciseName()); }
    }
    const goal = exercise.getGoal();
    if (!goal) throw new Error('Ejercicio sin meta; se evita transferir una rutina incompleta');
    if (type === 40 || /^break$/i.test(label)) {
      let seconds = Math.floor(Number(String(goal.getDurationMillis() || 0)) / 1000);
      // Health expects a final disabled placeholder when the routine ends
      // with an exercise. Do not turn it into an actual rest on the band.
      if (i === activities.size() - 1 && String(goal.getEnable()) === 'false' && seconds <= 0) continue;
      try {
        const detail = String(exercise.getBreakDetail(context));
        const clock = /^(\d+):(\d{2})$/.exec(detail);
        if (clock) seconds = parseInt(clock[1], 10) * 60 + parseInt(clock[2], 10);
      } catch (_) {}
      lines.push('S\tB\t' + Math.max(1, Math.floor(seconds)) + '\t1\t0\t' + type + '\t0\t\t' + (label || 'Rest'));
      continue;
    }
    if (String(goal.getEnable()) === 'false') {
      throw new Error('La rutina contiene un ejercicio desactivado que el formato no representa');
    }
    const repsGoal = goal.getReps();
    const sets = Math.max(1, repsGoal && repsGoal.getSet() != null ? Number(String(repsGoal.getSet())) : 1);
    // ExerciseTargetSetting.Reps stores rest in seconds. The distinct
    // getRepsInMillis() conversion is only used at the Health API boundary.
    const setRest = Math.max(0, repsGoal && repsGoal.getRest() != null ? Math.floor(Number(String(repsGoal.getRest()))) : 0);
    const targetType = String(goal.getType());
    if (targetType === 'TYPE_REPS') {
      const hasReps = repsGoal && repsGoal.getCount() != null;
      if (!hasReps) throw new Error('Samsung Health no devolvió la meta original de repeticiones; no se inventa una nueva');
      const reps = Number(String(repsGoal.getCount()));
      if (!Number.isInteger(reps) || reps < 1 || reps > 255) throw new Error('Meta de repeticiones inválida para el campo nativo de la Fit3 (1–255)');
      let plannedWeight = -1;
      try {
        const preferences = context.getSharedPreferences('fit3_planned_exercise_weights', 0);
        let weightExerciseType = exerciseType;
        try {
          const internal = exercise.getRoutineExerciseGoalInfo();
          if (internal && internal.a.value != null) weightExerciseType = Number(String(internal.a.value));
        } catch (_) {}
        const weightKey = String(title).toLowerCase() + ':' + String(weightExerciseType) + ':' + String(i);
        const routineWeightKey = 'routine:' + routineId + ':' + customId + ':' + weightExerciseType;
        const routineExerciseWeightKey = 'routine:' + routineId + ':' + customId + ':' + exerciseType;
        // Health's current target input writes the built-in movement key.
        // Use the same precedence as the visible Health routine rows so a
        // previously imported band value cannot override a newer phone edit.
        const sharedExerciseWeightKey = customId ? 'exercise:' + customId + ':weight' : '';
        if (sharedExerciseWeightKey && preferences.contains(sharedExerciseWeightKey))
          plannedWeight = preferences.getInt(sharedExerciseWeightKey, -1);
        else if (!customId && preferences.contains('exercise_type:' + String(exerciseType)))
          plannedWeight = preferences.getInt('exercise_type:' + String(exerciseType), -1);
        else if (preferences.contains(routineWeightKey)) plannedWeight = preferences.getInt(routineWeightKey, -1);
        else if (preferences.contains(routineExerciseWeightKey)) plannedWeight = preferences.getInt(routineExerciseWeightKey, -1);
        else if (preferences.contains(weightKey)) plannedWeight = preferences.getInt(weightKey, -1);
        else if (preferences.contains('exercise_type:' + String(exerciseType)))
          plannedWeight = preferences.getInt('exercise_type:' + String(exerciseType), -1);
        else plannedWeight = preferences.getInt('exercise_type:' + String(weightExerciseType), -1);
        if (plannedWeight < 0 && goal.getUnknownIndividualSetting) {
          const individual = goal.getUnknownIndividualSetting();
          if (individual && individual.isJsonObject()) {
            const value = individual.getAsJsonObject().get('fit3_weight_tenths');
            if (value && !value.isJsonNull()) plannedWeight = Number(String(value.getAsInt()));
          }
        }
      } catch (_) {}
      lines.push('S\tR\t' + reps + '\t' + sets + '\t' + setRest + '\t' + type + '\t' + exerciseType + '\t' + customId + '\t' + label + (plannedWeight >= 0 ? '\t' + plannedWeight : ''));
      continue;
    }
    if (targetType === 'TYPE_TIME') {
      const millis = goal.getDurationMillis() == null ? 0 : Number(String(goal.getDurationMillis()));
      if (!Number.isFinite(millis) || millis <= 0) throw new Error('Meta de tiempo inválida');
      lines.push('S\tT\t' + Math.max(1, Math.floor(millis / 1000)) + '\t' + sets + '\t' + setRest + '\t' + type + '\t' + exerciseType + '\t' + customId + '\t' + label);
      continue;
    }
    throw new Error('Tipo de meta no reconocido (' + targetType + '); se evita transferir una rutina incompleta');
  }
  return lines.length > 1 ? lines : null;
}

function syncLoadedRoutines() {
  const Exercise = JV.use('com.samsung.android.app.shealth.sport.routine.data.TrackerSportRoutineBaseExerciseInfo');
  const CustomExerciseData = JV.use('com.samsung.android.app.shealth.sport.customexercise.data.CustomExerciseData');
  // In the installed Samsung Health 7.00.6 process this obfuscated DAO is
  // loaded under its raw DEX name `jn5`, not `defpackage.jn5`.
  const CustomExerciseDao = JV.use('jn5');
  const app = JV.use('android.app.ActivityThread').currentApplication();
  const context = app.getApplicationContext();
  const routines = [];
  const customExerciseNames = Object.create(null);
  const seen = Object.create(null);
  let readFailed = false;
  if (syncBusy) return;
  syncBusy = true;

  try {
    // Use Samsung Health's own DAO. Its `o()` method enumerates the complete
    // custom-exercise data type through HealthDataResolver (not just objects
    // that happen to be resident in the Java heap). That is the list the
    // Health UI itself uses and includes routine definitions loaded from DB.
    const dao = CustomExerciseDao.Companion.value.a();
    const allData = dao.o();
    if (!allData) throw new Error('El DAO de Samsung Health devolvió una lista nula');
    // Resolve user-defined movement IDs before serializing routines. The
    // routine activity stores custom_id separately from its display label.
    for (let i = 0; i < allData.size(); i++) {
      try {
        const raw = JV.cast(allData.get(i), CustomExerciseData);
        const id = sanitize(raw.getCustomExerciseId());
        const name = sanitize(raw.getCustomExerciseName());
        if (id && id !== 'null' && name && name !== 'null') customExerciseNames[id] = name;
      } catch (_) {}
    }
    for (let i = 0; i < allData.size(); i++) {
      try {
        const raw = JV.cast(allData.get(i), CustomExerciseData);
        if (!raw.isRoutine() || !raw.getVisibility() || !raw.getRoutine()) continue;
        const id = sanitize(raw.getCustomExerciseId());
        if (!id || id === 'null') throw new Error('Rutina sin identificador');
        const lines = serializeRoutine(raw.getPreference(), id, Exercise, context, customExerciseNames);
        if (!lines) throw new Error('La rutina no contiene pasos representables');
        const signature = lines.join('\n');
        if (seen[id] === signature) continue;
        if (seen[id]) throw new Error('Hay versiones distintas de una rutina en el resultado del DAO');
        seen[id] = signature;
        routines.push(lines);
      } catch (error) { readFailed = true; log('No pude leer una rutina del DAO: ' + error); }
    }
    if (readFailed) {
      syncBusy = false;
      log('Se cancela la transferencia porque falta o no se puede representar alguna rutina.');
      return;
    }
    // A complete empty DAO result is meaningful: the user may have deleted or
    // hidden every routine. Send an empty snapshot so the watch does not keep
    // displaying a stale copy of the previous list.
    const text = 'F3R4\n' + routines.map(function (lines) { return lines.join('\n'); }).join('\n') + '\n';
    if (text === lastPayloadText) { syncBusy = false; return; }
    const payload = bytesFromString(text);
    log('Leí una lista completa de Health con ' + routines.length + ' rutina(s); ' + payload.length + ' bytes.');
    if (routines.length > 8 || routines.some(function (lines) { return lines.length - 1 > 48; }) || payload.length > 8192) {
      log('Se cancela la transferencia: los datos exceden los límites del lector experimental de la banda.');
      syncBusy = false;
      return;
    }
    sendFirebaseBackup(context, 'FIT3_ROUTINE_SNAPSHOT', text, backupDigest(text));
    if (!ALLOW_ROUTINE_FILE_WRITE) {
      log('Lectura completa lista; escritura del archivo experimental en Fit3 deshabilitada.');
      syncBusy = false;
      return;
    }
    try { upload(payload); lastPayloadText = text; }
    catch (error) { log('Falló la transferencia: ' + error + (error && error.stack ? '\n' + error.stack : '')); }
    finally { syncBusy = false; }
  } catch (error) { syncBusy = false; log('No pude consultar la lista completa de rutinas de Health: ' + error); }
}

function scheduleRoutineSync(reason) {
  log('Releyendo la lista completa de rutinas (' + reason + ').');
  setTimeout(function () { JV.perform(syncLoadedRoutines); }, 1500);
}

function watchFit3Connection() {
  if (!ALLOW_ROUTINE_FILE_WRITE || !WATCH_ADDRESS) return;
  const adapter = JV.use('android.bluetooth.BluetoothAdapter').getDefaultAdapter();
  if (!adapter) return;
  const device = adapter.getRemoteDevice(WATCH_ADDRESS);
  let wasConnected = device.isConnected();
  let lastTileRequest = '';
  setInterval(function () {
    JV.perform(function () {
      try {
        const connected = device.isConnected();
        if (connected && !wasConnected) {
          lastPayloadText = '';
          iconArchiveUploaded = false;
          scheduleRoutineSync('Fit3 reconectada');
        }
        wasConnected = connected;
      } catch (error) {
        log('No pude consultar la conexión de la Fit3: ' + error);
      }
    });
  }, 2000);
  setInterval(function () {
    JV.perform(function () {
      if (syncBusy || !wasConnected) return;
      try {
        const request = downloadWatchFile(WATCH_REFRESH_PATH, 8);
        if (!request || request.length !== 8) return;
        const key = request.join(',');
        if (key === lastTileRequest) return;
        lastPayloadText = '';
        log('La Fit3 solicitó el catálogo desde la pantalla de ejercicios.');
        syncLoadedRoutines();
        if (lastPayloadText) {
          lastTileRequest = key;
          log('Solicitud completada y catálogo verificado en la Fit3.');
        }
      } catch (error) {
        log('No pude leer la solicitud de rutinas del tile: ' + error);
      }
    });
  }, 5000);
  setInterval(function () {
    JV.perform(function () {
      if (!MIRROR_WATCH_PLANNED_WEIGHTS || syncBusy || !wasConnected) return;
      try {
        const bytes = downloadWatchFile(WATCH_WEIGHT_PATH, 8192);
        if (!bytes) return;
        const snapshot = bytesToString(bytes);
        if (snapshot === lastWatchWeightSnapshot) return;
        const lines = snapshot.split(/\r?\n/);
        if (lines[0] !== 'F3W1' && lines[0] !== 'F3W2' && lines[0] !== 'F3W3') throw new Error('Versión F3W de pesos Fit3 no válida');
        const hasBaseline = lines[0] !== 'F3W1';
        const hasReps = lines[0] === 'F3W3';
        const weights = [];
        for (let i = 1; i < lines.length; i++) {
          if (!lines[i]) continue;
          const fields = lines[i].split('\t');
          const expectedFields = 4 + (hasBaseline ? 1 : 0) + (hasReps ? 1 : 0);
          if (fields.length !== expectedFields || !fields[0] || !/^\d+$/.test(fields[2]) || !/^\d+$/.test(fields[3]) ||
              (hasBaseline && (!/^\d+$/.test(fields[4]) || Number(fields[4]) > 65536)) ||
              (hasReps && !/^\d+$/.test(fields[5])))
            throw new Error('Fila de peso Fit3 inválida');
          const exerciseType = Number(fields[2]), tenths = Number(fields[3]);
          const reps = hasReps ? Number(fields[5]) : 0;
          if (!Number.isInteger(exerciseType) || exerciseType < 0 || exerciseType > 9999999 ||
              !Number.isInteger(tenths) || tenths < 0 || tenths > 65535 || !Number.isInteger(reps) || reps < 0 || reps > 255 ||
              /[\r\n\t]/.test(fields[0] + fields[1]))
            throw new Error('Valor de peso Fit3 fuera de rango');
          weights.push({ routineId: fields[0], customId: fields[1], exerciseType: exerciseType, tenths: tenths, reps: reps });
        }
        const app = JV.use('android.app.ActivityThread').currentApplication();
        const prefs = app.getApplicationContext().getSharedPreferences('fit3_planned_exercise_weights', 0);
        const editor = prefs.edit();
        for (let i = 0; i < weights.length; i++) {
          const weight = weights[i];
          editor.putInt('routine:' + weight.routineId + ':' + weight.customId + ':' + weight.exerciseType, weight.tenths);
          editor.putInt('exercise_type:' + weight.exerciseType, weight.tenths);
        }
        editor.apply();
        lastWatchWeightSnapshot = snapshot;
        if (weights.length) {
          lastPayloadText = '';
          log('Fit3 devolvió ' + weights.length + ' peso(s) planeado(s); guardados en Samsung Health y reenviando la rutina.');
          scheduleRoutineSync('pesos actualizados desde Fit3');
        }
      } catch (error) {
        const now = Date.now();
        if (now - lastWeightSyncLog > 600000) {
          lastWeightSyncLog = now;
          log('Aún no se pudo sincronizar el archivo de pesos de Fit3: ' + error);
        }
      }
    });
  }, 7000);
}

function hookHealthRoutineSave() {
  // Samsung Health 7.00.6's runtime `jn5` DAO exposes reads (`o`/`p`) and
  // converters, not the old h/k mutation methods. Poll the complete DAO list
  // every 15 seconds; do not install hooks against methods absent from this APK.
  log('DAO de Health identificado como jn5; las definiciones se refrescan desde la lista completa cada 15 s.');
}

/* Health 7.00.6 binds its real, visible set list through jz9.w. Capture the
 * row being displayed instead of scanning the Java heap, which contains many
 * obsolete copies. This is a diagnostic event, not the watch transport: the
 * phone can bind historic rows or redraw while scrolling, so the receiver must
 * not treat an event as the current routine without an activity/session anchor. */
function hookLiveSetRows() {
  if (!CAPTURE_LIVE_SETS) return;
  try {
    const Adapter = JV.use('jz9');
    const Row = JV.use('com.samsung.android.app.shealth.tracker.sport.reps.SetsDuringData');
    const bind = Adapter.w.overload('androidx.recyclerview.widget.w0', 'int');
    bind.implementation = function (holder, index) {
      const result = bind.call(this, holder, index);
      try {
        const list = this.e.value;
        if (list && index >= 0 && index < list.size()) {
          const row = JV.cast(list.get(index), Row);
          send({type: 'fit3-visible-set', index: Number(index), rowCount: Number(list.size()),
            setNumber: String(row.getSetNumber()), totalSets: Number(row.getTotalSet()),
            repetitions: Number(row.getRepetitions()), durationMillis: String(row.getDuration()),
            restMillis: String(row.getRestDuration())});
        }
      } catch (error) { log('No pude leer una serie visible: ' + error); }
      return result;
    };
    log('Observador de series visibles activado (solo diagnóstico).');
  } catch (error) { log('No está disponible el adaptador de series de esta versión: ' + error); }
}

/* Samsung Health's own tracker reads this service-backed current-workout
 * object for its active title and state. Unlike Java.choose, it does not
 * select stale heap objects. Do not log a user's routine names or identifiers. */
function captureCurrentRoutine() {
  if (!CAPTURE_LIVE_ROUTINE) return;
  try {
    const helper = JV.use('com.samsung.android.app.shealth.tracker.sport.livetracker.LtsHelper').INSTANCE.value;
    if (!helper.isRoutine() || !helper.isRoutineWorkoutStarted()) {
      send({type: 'fit3-current-routine', active: false});
      return;
    }
    const state = helper.getCurrentWorkout();
    if (!state) return;
    const goal = state.getSportGoalInfo();
    const reps = goal ? goal.getReps() : null;
    const sets = helper.getCurrentSetDuringData();
    const info = state.getExerciseInfo();
    const app = JV.use('android.app.ActivityThread').currentApplication();
    const name = info && app ? sanitize(info.getWorkoutName(app.getApplicationContext())) : '';
    send({type: 'fit3-current-routine', active: true, name: name,
      status: String(state.getActivityStatus()), kind: Number(helper.getCurrentRoutineWorkoutType()),
      round: String(state.getRound()), goalType: Number(state.getGoalType()),
      targetReps: reps ? String(reps.getCount()) : null,
      targetSets: reps ? String(reps.getSet()) : null,
      restSeconds: reps ? String(reps.getRest()) : null,
      position: Number(helper.getCurrentWorkoutPositionOfRoutine()),
      setNumber: sets ? String(sets.getSetNumber()) : null,
      performedReps: sets ? Number(sets.getRepetitions()) : null,
      setElapsedMillis: sets ? String(sets.getDuration()) : null,
      elapsedMillis: String(state.getElapsedDuration())});
  } catch (error) { log('No pude consultar el ejercicio activo: ' + error); }
}

JV.perform(function () {
  log('Puente listo dentro de Samsung Health.');
  hookSetTargetWeightEditor();
  hookNativeExerciseWrites();
  hookHealthRoutineSave();
  try { watchFit3Connection(); }
  catch (error) { log('No pude escuchar la reconexión de la Fit3: ' + error); }
  hookLiveSetRows();
  if (SYNC_COMPLETED_WEIGHTS) {
    try { observePhoneWeightEdits(); }
    catch (error) { log('No pude observar cambios de peso en Health: ' + error); }
    setInterval(function () { JV.perform(function () {
      try { observePhoneWeightEdits(); } catch (error) { log('No pude observar cambios de peso en Health: ' + error); }
    }); }, 2000);
  }
  captureCurrentRoutine();
  if (CAPTURE_LIVE_ROUTINE) setInterval(function () { JV.perform(captureCurrentRoutine); }, 2000);
  syncLoadedRoutines();
  if (globalThis.FIT3_ICON_ARCHIVE_BASE64) {
    setTimeout(function () { JV.perform(syncIconArchive); }, 10000);
    setInterval(function () { JV.perform(syncIconArchive); }, 60000);
  }
  if (SYNC_COMPLETED_WEIGHTS) setInterval(function () { JV.perform(syncCompletedWatchWeights); }, 10000);
  pollRoutineResult();
  pollRoutineProgress();
  setInterval(function () { JV.perform(pollRoutineProgress); }, 3000);
  setInterval(function () { JV.perform(syncLoadedRoutines); }, 15000);
  // Pull completed workout sidecars much less often than editable definitions;
  // results are queued privately once and deduplicated by their content hash.
  // The Fit3 writes the completed sidecar immediately after its result page.
  // Poll frequently for the requested near-immediate phone history update;
  // digest guards prevent reconnects from repeating an already completed import.
  setInterval(function () { JV.perform(pollRoutineResult); }, 2500);
});
