package com.nemotron.voiceime.health

import android.content.Context
import android.util.Log
import android.os.SystemClock
import com.nemotron.voiceime.data.SecureStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Uploads Samsung Health Data SDK snapshots to Firebase Firestore. */
class FirebaseHealthUploader(private val context: Context) {

    /** Returns a fresh Firebase ID token for another authenticated backend call.
     * Call from an IO worker; Android tile callbacks already run on one.
     */
    fun freshIdToken(): String = authenticate(SecureStore.getFirebaseApiKey(context)).idToken

    companion object {
        private const val TAG = "FirebaseHealthUploader"
        private const val AUTH_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signUp"
        private const val TOKEN_URL = "https://securetoken.googleapis.com/v1/token"
        private const val FIRESTORE = "https://firestore.googleapis.com/v1/projects"
        private val authCache = ExpiringValueCache<Auth> { SystemClock.elapsedRealtime() }
        internal fun invalidateCachedAuth() = authCache.invalidate()
        // OkHttp is thread-safe. Reuse connections across job/tile uploader
        // instances instead of creating an idle pool and TLS sessions for each.
        private val client = OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(5))
            .readTimeout(Duration.ofSeconds(10))
            .writeTimeout(Duration.ofSeconds(10))
            .callTimeout(Duration.ofSeconds(12))
            .build()
    }

    suspend fun upload(date: String, snapshot: JSONObject) = withContext(Dispatchers.IO) {
        val apiKey = SecureStore.getFirebaseApiKey(context)
        val auth = authenticate(apiKey)
        val project = SecureStore.DEFAULT_FIREBASE_PROJECT_ID
        val base = "$FIRESTORE/$project/databases/(default)/documents/"
        val data = snapshot.optJSONObject("data") ?: JSONObject()
        var archived = 0
        val keys = data.keys()
        while (keys.hasNext()) {
            val type = keys.next()
            if (type != "EXERCISE" && type != "BODY_COMPOSITION") continue
            val records = data.optJSONArray(type) ?: continue
            for (index in 0 until records.length()) {
                val record = records.optJSONObject(index) ?: continue
                archiveRecord(base, auth, type, record)
                archived++
            }
        }
        Log.i(TAG, "Archived $archived Samsung Health records into durable per-record documents")

        // Keep the legacy daily snapshot compact and compatible with the NAS:
        // per-record documents above are the complete backup; the daily view
        // contains today's exercise sessions and counts for existing readers.
        val compact = JSONObject(snapshot.toString())
        val compactData = compact.optJSONObject("data") ?: JSONObject()
        val recordCounts = JSONObject()
        val dataKeys = compactData.keys().asSequence().toList()
        for (type in dataKeys) {
            val records = compactData.optJSONArray(type) ?: continue
            recordCounts.put(type, records.length())
            when (type) {
                "EXERCISE" -> {
                    val today = org.json.JSONArray()
                    for (i in 0 until records.length()) {
                        val record = records.optJSONObject(i) ?: continue
                        if (record.optString("startTime").startsWith(date)) today.put(record)
                    }
                    compactData.put(type, today)
                }
                "BODY_COMPOSITION" -> compactData.put(type, org.json.JSONArray()
                    .put(records.opt(records.length() - 1)))
                else -> Unit
            }
        }
        compact.put("archive", JSONObject().put("complete", true).put("recordCount", archived))
        compact.put("archiveCounts", recordCounts)
        val url = base +
            "health/${auth.localId}/snapshots/$date"
        Log.d(TAG, "Firestore upload project=$project uid=${auth.localId}")
        val payload = toFirestoreDocument(compact).toString()
        var backoffMs = 1_000L
        // Firebase is a best-effort daily snapshot. A long retry storm should
        // not pin a foreground service or block the Fit3 toggle.
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            val response = request(
                Request.Builder()
                    .url(url)
                    .patch(payload.toRequestBody("application/json".toMediaType()))
                    .header("Authorization", "Bearer ${auth.idToken}")
                    .build())
            if (response.first) {
                Log.d(TAG, "Health snapshot uploaded to Firestore: $date")
                return@withContext
            }

            val retryable = response.second == 429 || response.second in 500..599
            if (!retryable || attempt == maxAttempts) throw IllegalStateException(
                "Firebase Firestore HTTP ${response.second}: ${response.third.take(300)}"
            )
            Log.w(TAG, "Firestore HTTP ${response.second}; reintento $attempt/$maxAttempts en ${backoffMs}ms")
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
        }
    }

    /** Uploads private Fit3 routine definitions/results and verifies a full Firestore readback. */
    suspend fun uploadFit3RoutineBackup(type: String, digest: String, payload: String) = withContext(Dispatchers.IO) {
        require(type in HealthRoutineBackupProvider.BACKUP_TYPES) { "Unsupported Fit3 backup type" }
        require(digest.matches(Regex("^[0-9a-f]{64}$"))) { "Invalid Fit3 backup digest" }
        require(payload.toByteArray(StandardCharsets.UTF_8).size <= HealthRoutineBackupProvider.MAX_PAYLOAD_BYTES) {
            "Fit3 backup payload is too large"
        }
        require(sha256(payload) == digest) { "Fit3 backup digest does not match its payload" }
        val auth = authenticate(SecureStore.getFirebaseApiKey(context))
        val project = SecureStore.DEFAULT_FIREBASE_PROJECT_ID
        val base = "$FIRESTORE/$project/databases/(default)/documents/"
        val backup = JSONObject().put("uid", digest).put("dataType", type)
            .put("sha256", digest).put("payload", payload)
        val safeId = archiveRecord(base, auth, type, backup)
        verifyArchiveReadback(base, auth, type, digest, safeId, backup.toString())
        Log.i(TAG, "Verified complete Firestore backup type=$type digest=$digest")
    }

    private suspend fun archiveRecord(base: String, auth: Auth, type: String, record: JSONObject): String {
        val uid = record.optString("uid").ifBlank {
            record.optString("startTime") + "_" + record.optString("endTime")
        }
        val safeId = URLEncoder.encode("${type}_$uid", StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        val recordJson = record.toString()
        val chunkSize = 150_000
        val count = (recordJson.length + chunkSize - 1) / chunkSize
        // Keep archive documents inside the already-authorized snapshots
        // collection. Existing owner-only Firestore rules stay effective, and
        // the NAS's exact `/snapshots/{date}` reads ignore these prefixed IDs.
        val recordUrl = "${base}health/${auth.localId}/snapshots/_archive_record_$safeId"
        val manifest = JSONObject().put("dataType", type).put("uid", uid)
            .put("startTime", record.optString("startTime"))
            .put("endTime", record.optString("endTime"))
            .put("chunkCount", count).put("encoding", "json-utf8-text")
        for (index in 0 until count) {
            val start = index * chunkSize
            val chunk = recordJson.substring(start, minOf(start + chunkSize, recordJson.length))
            val chunkUrl = "${base}health/${auth.localId}/snapshots/_archive_chunk_${safeId}_$index"
            val fields = JSONObject().put("recordId", safeId).put("index", index)
                .put("data", chunk).put("dataType", type)
            writeDocument(chunkUrl, toFirestoreDocument(fields), auth)
        }
        // Publish the manifest last; readers never see a complete record before
        // every chunk has been written.
        manifest.put("complete", true)
        writeDocument(recordUrl, toFirestoreDocument(manifest), auth)
        return safeId
    }

    private suspend fun verifyArchiveReadback(
        base: String,
        auth: Auth,
        type: String,
        digest: String,
        safeId: String,
        expectedRecord: String
    ) {
        val recordUrl = "${base}health/${auth.localId}/snapshots/_archive_record_$safeId"
        val manifestResponse = request(Request.Builder().url(recordUrl)
            .header("Authorization", "Bearer ${auth.idToken}").build())
        check(manifestResponse.first) { "Firestore manifest readback HTTP ${manifestResponse.second}" }
        val manifest = JSONObject(manifestResponse.third).optJSONObject("fields")
            ?: error("Firestore manifest has no fields")
        check(firestoreBoolean(manifest, "complete")) { "Firestore manifest is incomplete" }
        check(firestoreString(manifest, "dataType") == type && firestoreString(manifest, "uid") == digest) {
            "Firestore manifest identity mismatch"
        }
        val count = firestoreInteger(manifest, "chunkCount")
        check(count in 1..8) { "Invalid Firestore chunk count $count" }
        val restored = StringBuilder()
        for (index in 0 until count) {
            val chunkUrl = "${base}health/${auth.localId}/snapshots/_archive_chunk_${safeId}_$index"
            val response = request(Request.Builder().url(chunkUrl)
                .header("Authorization", "Bearer ${auth.idToken}").build())
            check(response.first) { "Firestore chunk $index readback HTTP ${response.second}" }
            val fields = JSONObject(response.third).optJSONObject("fields")
                ?: error("Firestore chunk $index has no fields")
            check(firestoreInteger(fields, "index") == index &&
                firestoreString(fields, "recordId") == safeId &&
                firestoreString(fields, "dataType") == type) { "Firestore chunk $index identity mismatch" }
            restored.append(firestoreString(fields, "data"))
        }
        check(restored.toString() == expectedRecord) {
            "Firestore Fit3 backup readback does not match the uploaded record"
        }
        val restoredRecord = JSONObject(restored.toString())
        check(restoredRecord.optString("uid") == digest && restoredRecord.optString("sha256") == digest &&
            sha256(restoredRecord.optString("payload")) == digest) {
            "Firestore Fit3 payload digest verification failed"
        }
    }

    private fun firestoreString(fields: JSONObject, key: String): String =
        fields.optJSONObject(key)?.optString("stringValue").orEmpty()

    private fun firestoreInteger(fields: JSONObject, key: String): Int =
        fields.optJSONObject(key)?.optString("integerValue")?.toIntOrNull()
            ?: error("Firestore field $key is not an integer")

    private fun firestoreBoolean(fields: JSONObject, key: String): Boolean =
        fields.optJSONObject(key)?.optBoolean("booleanValue") == true

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private suspend fun writeDocument(url: String, payload: JSONObject, auth: Auth) {
        val response = request(Request.Builder().url(url)
            .patch(payload.toString().toRequestBody("application/json".toMediaType()))
            .header("Authorization", "Bearer ${auth.idToken}").build())
        if (!response.first) throw IllegalStateException(
            "Firebase archive HTTP ${response.second}: ${response.third.take(300)}"
        )
    }

    private fun authenticate(apiKey: String): Auth {
        val refresh = SecureStore.getFirebaseRefreshToken(context)
        return authCache.getOrLoad(apiKey + '\u0000' + refresh) {
            val auth = authenticateUncached(apiKey, refresh)
            // The server supplies the lifetime. Refresh at least a minute
            // early; missing/invalid expiry never enables caching.
            val lifetime = (auth.expiresInSeconds.coerceIn(0, 3600) - 60).coerceAtLeast(0) * 1000
            auth to lifetime
        }
    }

    private fun authenticateUncached(apiKey: String, refresh: String): Auth {
        if (refresh.isNotBlank()) {
            val body = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh)
                .build()
            val r = request(Request.Builder().url("$TOKEN_URL?key=$apiKey").post(body).build())
            if (r.first) {
                val json = JSONObject(r.third)
                return Auth(
                    json.getString("id_token"),
                    json.optString("user_id", SecureStore.getFirebaseLocalId(context)),
                    json.optLong("expires_in", 0)
                )
            }
            Log.w(TAG, "Firebase refresh token rechazado; se crea sesión anónima nueva")
        }
        val body = JSONObject().put("returnSecureToken", true)
            .toString().toRequestBody("application/json".toMediaType())
        val r = request(Request.Builder().url("$AUTH_URL?key=$apiKey").post(body).build())
        if (!r.first) throw IllegalStateException("Firebase Auth HTTP ${r.second}: ${r.third}")
        val json = JSONObject(r.third)
        SecureStore.setFirebaseRefreshToken(context, json.getString("refreshToken"))
        SecureStore.setFirebaseLocalId(context, json.getString("localId"))
        return Auth(json.getString("idToken"), json.getString("localId"), json.optLong("expiresIn", 0))
    }

    private fun toFirestoreDocument(json: JSONObject): JSONObject =
        JSONObject().put("fields", firestoreFields(json))

    private fun firestoreFields(json: JSONObject): JSONObject {
        val fields = JSONObject()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            fields.put(key, firestoreValue(json.opt(key)))
        }
        return fields
    }

    private fun firestoreValue(value: Any?): JSONObject = when (value) {
        null, JSONObject.NULL -> JSONObject().put("nullValue", JSONObject.NULL)
        is JSONObject -> JSONObject().put("mapValue", JSONObject().put("fields", firestoreFields(value)))
        is JSONArray -> {
            val values = JSONArray()
            for (i in 0 until value.length()) values.put(firestoreValue(value.opt(i)))
            JSONObject().put("arrayValue", JSONObject().put("values", values))
        }
        is Boolean -> JSONObject().put("booleanValue", value)
        is Int, is Long -> JSONObject().put("integerValue", value.toString())
        is Number -> JSONObject().put("doubleValue", value.toDouble())
        else -> JSONObject().put("stringValue", value.toString())
    }

    private fun request(request: Request): Triple<Boolean, Int, String> {
        client.newCall(request).execute().use { response ->
            if (response.code == 401) invalidateCachedAuth()
            if (!response.isSuccessful) {
                Log.e(TAG, "HTTP ${response.code} url=${request.url}")
            }
            return Triple(response.isSuccessful, response.code, response.body?.string().orEmpty())
        }
    }

    private data class Auth(val idToken: String, val localId: String, val expiresInSeconds: Long)
}
