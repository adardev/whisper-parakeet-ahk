package com.nemotron.voiceime.health

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Queues private routine exports from Samsung Health using its real Binder caller UID. */
class HealthRoutineBackupProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val rejected = Bundle().apply { putBoolean(EXTRA_ACCEPTED, false) }
        if (method != METHOD_BACKUP) return rejected
        val callerUid = Binder.getCallingUid()
        val callerPackages = context?.packageManager?.getPackagesForUid(callerUid).orEmpty()
        if (SAMSUNG_HEALTH_PACKAGE !in callerPackages) {
            Log.w(TAG, "Rejected routine backup provider call from uid=$callerUid packages=${callerPackages.joinToString()}")
            return rejected
        }
        val type = extras?.getString(EXTRA_TYPE).orEmpty()
        val digest = extras?.getString(EXTRA_DIGEST).orEmpty().lowercase()
        val payload = extras?.getString(EXTRA_PAYLOAD).orEmpty()
        if (type !in BACKUP_TYPES || payload.isBlank() || payload.toByteArray(Charsets.UTF_8).size > MAX_PAYLOAD_BYTES ||
            !digest.matches(Regex("^[0-9a-f]{64}$")) || sha256(payload) != digest) {
            Log.e(TAG, "Rejected invalid routine backup payload type=$type bytes=${payload.length}")
            return rejected
        }

        return runCatching {
            val appContext = checkNotNull(context)
            val directory = File(appContext.filesDir, QUEUE_DIRECTORY)
            check(directory.exists() || directory.mkdirs()) { "Cannot create routine backup queue" }
            val destination = File(directory, "$digest.json")
            if (!destination.exists()) {
                val temporary = File(directory, "$digest.json.tmp")
                FileOutputStream(temporary).use { output ->
                    output.write(JSONObject().put("type", type).put("digest", digest)
                        .put("payload", payload).toString().toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                }
                check(temporary.renameTo(destination)) { "Cannot commit routine backup queue item" }
            }
            HealthRoutineBackupScheduler.schedule(appContext)
            Log.i(TAG, "Queued private Fit3 backup type=$type digest=$digest bytes=${payload.length} callerUid=$callerUid")
            Bundle().apply { putBoolean(EXTRA_ACCEPTED, true) }
        }.getOrElse {
            Log.e(TAG, "Could not queue private Fit3 backup", it)
            rejected
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Use call()")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Use call()")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Use call()")

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    companion object {
        const val METHOD_BACKUP = "backup_fit3_routine"
        const val AUTHORITY = "com.nemotron.core.fit3-backup"
        const val EXTRA_ACCEPTED = "accepted"
        const val EXTRA_TYPE = "backup_type"
        const val EXTRA_DIGEST = "backup_digest"
        const val EXTRA_PAYLOAD = "backup_payload"
        const val QUEUE_DIRECTORY = "fit3-health-backup-queue"
        const val MAX_PAYLOAD_BYTES = 256 * 1024
        const val SAMSUNG_HEALTH_PACKAGE = "com.sec.android.app.shealth"
        val BACKUP_TYPES = setOf("FIT3_ROUTINE_SNAPSHOT", "FIT3_COMPLETED_WORKOUT")
        private const val TAG = "HealthRoutineBackup"
    }
}

object HealthRoutineBackupScheduler {
    private const val JOB_ID = 0xF317

    fun schedule(context: Context) {
        val job = android.app.job.JobInfo.Builder(
            JOB_ID,
            android.content.ComponentName(context, HealthRoutineBackupJobService::class.java)
        ).setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setBackoffCriteria(30_000L, android.app.job.JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .build()
        val scheduler = context.getSystemService(android.app.job.JobScheduler::class.java)
            ?: error("JobScheduler unavailable")
        check(scheduler.schedule(job) == android.app.job.JobScheduler.RESULT_SUCCESS) {
            "Could not schedule private Fit3 backup"
        }
    }
}

/** Uploads queued routine snapshots and completed set loads whenever a network is available. */
class HealthRoutineBackupJobService : android.app.job.JobService() {
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )
    private var transfer: kotlinx.coroutines.Job? = null

    override fun onStartJob(params: android.app.job.JobParameters): Boolean {
        transfer = scope.launch {
            var retry = false
            try {
                val directory = File(filesDir, HealthRoutineBackupProvider.QUEUE_DIRECTORY)
                val files = directory.listFiles { file -> file.isFile && file.extension == "json" }
                    .orEmpty().sortedBy { it.name }
                val uploader = FirebaseHealthUploader(this@HealthRoutineBackupJobService)
                for (file in files) {
                    val queued = JSONObject(file.readText(Charsets.UTF_8))
                    uploader.uploadFit3RoutineBackup(
                        queued.getString("type"), queued.getString("digest"), queued.getString("payload")
                    )
                    check(file.delete()) { "Uploaded Fit3 backup but could not clear queue item" }
                    Log.i(TAG, "Firestore verified Fit3 backup ${queued.getString("type")} ${file.nameWithoutExtension}")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                retry = true
                Log.e(TAG, "Private Fit3 Firebase backup failed; durable queue retained", e)
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    jobFinished(params, retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: android.app.job.JobParameters): Boolean {
        transfer?.cancel()
        transfer = null
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object { private const val TAG = "HealthRoutineBackupJob" }
}
