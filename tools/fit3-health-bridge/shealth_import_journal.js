/* SPDX-License-Identifier: Apache-2.0 */
/* Journal storage in Health's private files directory. Android AtomicFile
 * retains the previous complete version when an update is interrupted. */
'use strict';

function createHealthImportJournal(J, context) {
  if (!J || !context) throw new Error('Missing Android context');
  const File = J.use('java.io.File');
  const AtomicFile = J.use('android.util.AtomicFile');
  const JString = J.use('java.lang.String');
  const dir = File.$new(context.getFilesDir(), 'fit3-routine-import-journal');
  if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) throw new Error('Cannot create import journal directory');
  function fileFor(digest) {
    if (!/^[0-9a-f]{64}$/.test(digest)) throw new Error('Invalid result digest');
    return AtomicFile.$new(File.$new(dir, digest + '.json'));
  }
  return {
    load: function (digest) {
      const file = fileFor(digest);
      const base = file.getBaseFile();
      if (!base.exists() && !File.$new(String(base.getPath()) + '.bak').exists()) return null;
      const bytes = file.readFully();
      if (Number(bytes.length) > 16384) throw new Error('Import journal exceeds size limit');
      const value = JSON.parse(String(JString.$new(bytes, 'UTF-8')));
      if (value.version !== 1 || value.digest !== digest || !value.parentId || !Array.isArray(value.childIds) ||
          !['prepared', 'children', 'parent', 'complete'].includes(value.state))
        throw new Error('Invalid import journal contents');
      return value;
    },
    save: function (value) {
      if (!value || value.version !== 1) throw new Error('Invalid import journal');
      const file = fileFor(value.digest), bytes = JString.$new(JSON.stringify(value)).getBytes('UTF-8');
      if (Number(bytes.length) > 16384) throw new Error('Import journal exceeds size limit');
      const stream = file.startWrite();
      try { stream.write.overload('[B').call(stream, bytes); file.finishWrite(stream); }
      catch (error) { file.failWrite(stream); throw error; }
    }
  };
}

if (typeof module !== 'undefined') module.exports = { createHealthImportJournal };
if (typeof globalThis !== 'undefined') globalThis.FIT3_IMPORT_JOURNAL = { createHealthImportJournal };
