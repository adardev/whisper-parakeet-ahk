package com.nemotron.voiceime.dhizuku

import android.content.Context
import android.util.Log
import com.nemotron.voiceime.R
import java.io.File
import java.security.MessageDigest

/** Applies the candidate built for the installed Android Auto APK in a private mount namespace. */
object AndroidAutoRailPatch {
    private const val TAG = "AndroidAutoRailPatch"
    private const val CANDIDATE_NAME = "nemotron-aa-rail-candidate.apk"
    private const val MANIFEST_NAME = "$CANDIDATE_NAME.manifest"
    private val lock = Any()

    fun enable(context: Context): Boolean = run(context, "enable")
    fun disable(context: Context): Boolean = run(context, "disable")

    private fun run(context: Context, action: String): Boolean = synchronized(lock) {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        if (!RootShellManager.hasPermission()) return@synchronized false
        try {
            if (action == "enable" && !stageCandidate(context)) return@synchronized false
            val file = File(context.filesDir, "android_auto_rail_control.sh")
            context.resources.openRawResource(R.raw.android_auto_rail_control).use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            val output = RootShellManager.execShellFresh(
                arrayOf("sh", file.absolutePath, action), timeoutMs = 20_000L
            )
            Log.i(TAG, "$action: ${output ?: "failed"}")
            Log.i(TAG, "$action completed in ${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
            output != null
        } catch (error: Exception) {
            Log.e(TAG, "$action failed", error)
            false
        }
    }

    /** Extracts a candidate and manifest generated from the installed base APK. */
    private fun stageCandidate(context: Context): Boolean {
        val cached = File(context.filesDir, CANDIDATE_NAME)
        val manifestFile = File(context.filesDir, MANIFEST_NAME)
        val temporary = File(context.filesDir, "$CANDIDATE_NAME.tmp")
        try {
            val manifestText = context.resources.openRawResource(R.raw.android_auto_rail_manifest)
                .bufferedReader().use { it.readText() }
            val manifest = manifestText.lineSequence()
                .mapNotNull { line ->
                    val split = line.trim().split('=', limit = 2)
                    if (split.size == 2) split[0] to split[1] else null
                }.toMap()
            val expected = manifest["candidate_sha256"]?.lowercase()
            val stock = manifest["stock_sha256"]?.lowercase()
            if (!isSha256(expected) || !isSha256(stock)) {
                Log.e(TAG, "Android Auto candidate manifest is invalid")
                return false
            }
            if (!cached.isFile || sha256(cached) != expected) {
                context.resources.openRawResource(R.raw.android_auto_rail_candidate).use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                if (sha256(temporary) != expected) {
                    temporary.delete()
                    Log.e(TAG, "Bundled Android Auto candidate does not match its manifest")
                    return false
                }
                if (cached.exists() && !cached.delete()) {
                    temporary.delete()
                    Log.e(TAG, "Could not replace the cached Android Auto candidate")
                    return false
                }
                if (!temporary.renameTo(cached)) {
                    temporary.delete()
                    Log.e(TAG, "Could not cache the Android Auto candidate")
                    return false
                }
            }
            manifestFile.writeText(manifestText)
            return true
        } catch (error: Exception) {
            temporary.delete()
            Log.e(TAG, "Could not stage the Android Auto candidate", error)
            return false
        }
    }

    private fun isSha256(value: String?): Boolean =
        value != null && value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

    private fun sha256(file: File): String? {
        if (!file.isFile) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        } catch (error: Exception) {
            Log.e(TAG, "Could not hash Android Auto candidate", error)
            null
        }
    }
}
