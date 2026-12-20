package com.nemotron.voiceime.data

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

data class AutoFreezeBatteryPolicy(
    val runAnyInBackground: String,
    val runInBackground: String,
    val standbyBucket: Int
)

object SecureStore {
    @Volatile private var encryptedPreferences: SharedPreferences? = null

    private const val SECURE_FILE = "nemotron_secure_prefs"
    private const val PLAIN_FILE = "nemotron_prefs"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_MODEL = "model"
    private const val KEY_SYSTEM_PROMPT = "system_prompt"
    private const val KEY_LOCALE = "dict_locale"
    private const val KEY_FROZEN_APPS = "frozen_apps"
    private const val KEY_AUTO_FREEZE_APPS = "auto_freeze_apps"
    private const val KEY_AUTO_FREEZE_ENABLED = "auto_freeze_enabled"
    private const val KEY_AUTO_FREEZE_TEST = "auto_freeze_test"
    private const val KEY_AUTO_FREEZE_DOZE = "auto_freeze_doze"
    private const val KEY_AUTO_FREEZE_BATTERY_POLICIES = "auto_freeze_battery_policies"
    private val APP_OP_MODES = setOf("allow", "ignore", "default", "foreground", "errored", "ask")
    private const val KEY_DOZE_EXEMPT = "doze_exempt_apps"
    private const val KEY_STOP_ON_UNLOCK = "stop_on_unlock_apps"
    private const val KEY_STOP_ON_SCREEN_OFF_SERVICES = "stop_on_screen_off_services"
    private const val KEY_DNS_ENFORCER_ENABLED = "dns_enforcer_enabled"
    private const val KEY_DNS_HOSTNAME = "dns_hostname"
    private const val KEY_DND_LOCK_ENABLED = "dnd_lock_enabled"
    private const val KEY_AUTO_AA_ENABLED = "auto_android_auto_enabled"
    private const val KEY_AUTO_AA_WAS_UNFROZE = "auto_android_auto_was_unfroze"
    private const val KEY_AA_TILE_ON = "android_auto_tile_on"
    private const val KEY_FIREBASE_API_KEY = "firebase_api_key"
    private const val KEY_FIREBASE_DATABASE_URL = "firebase_database_url"
    private const val KEY_FIREBASE_REFRESH_TOKEN = "firebase_refresh_token"
    private const val KEY_FIREBASE_LOCAL_ID = "firebase_local_id"
    const val DEFAULT_FIREBASE_PROJECT_ID = "samsung-health-adardev"
    const val DEFAULT_FIREBASE_API_KEY = "AIzaSyC_c0Jydfst35-_h08DPBgb1JEiutNYSvM"
    private const val LEGACY_FIREBASE_API_KEY = "AIzaSyAPPIGECjz8M9WzS5qGPlX_BJ4wVjrcMxc"

    private const val DEFAULT_MODEL = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
    private const val DEFAULT_LOCALE = "es_ES"
    private val DEFAULT_SYSTEM_PROMPT = buildString {
        append("Eres un transcriptor de voz a texto. ")
        append("El usuario dicta en su idioma. ")
        append("Devuelve SOLO la transcripción limpia, sin comillas, sin markdown, sin explicaciones. ")
        append("Corrige puntuación y mayúsculas automáticamente. ")
        append("No añadas texto extra ni comentaries lo que haces.")
    }

    private fun securePrefs(ctx: Context): SharedPreferences {
        encryptedPreferences?.let { return it }
        return synchronized(this) {
            encryptedPreferences?.let { return@synchronized it }
            val appContext = ctx.applicationContext
            try {
                val mk = MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    appContext, SECURE_FILE, mk,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                ).also { encryptedPreferences = it }
            } catch (_: Throwable) {
                // Do not cache a transient keystore failure for the process lifetime.
                appContext.getSharedPreferences("${SECURE_FILE}_plain", Context.MODE_PRIVATE)
            }
        }
    }

    private fun plainPrefs(ctx: Context): SharedPreferences {
        val prefs = ctx.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("migrated", false)) {
            migrateFromOld(prefs, ctx)
        }
        return prefs
    }

    private fun migrateFromOld(newPrefs: SharedPreferences, ctx: Context) {
        try {
            val old = securePrefs(ctx)
            val editor = newPrefs.edit()
            old.all?.forEach { (k, v) ->
                when (v) {
                    is String -> editor.putString(k, v)
                    is Boolean -> editor.putBoolean(k, v)
                    is Int -> editor.putInt(k, v)
                    is Long -> editor.putLong(k, v)
                    is Float -> editor.putFloat(k, v)
                }
            }
            editor.putBoolean("migrated", true).apply()
        } catch (_: Throwable) {
            try {
                val old = ctx.getSharedPreferences("${SECURE_FILE}_plain", Context.MODE_PRIVATE)
                val editor = newPrefs.edit()
                old.all?.forEach { (k, v) ->
                    when (v) {
                        is String -> editor.putString(k, v)
                        is Boolean -> editor.putBoolean(k, v)
                        is Int -> editor.putInt(k, v)
                        is Long -> editor.putLong(k, v)
                        is Float -> editor.putFloat(k, v)
                    }
                }
                editor.putBoolean("migrated", true).apply()
            } catch (_: Throwable) {}
        }
    }

    fun getApiKey(ctx: Context): String =
        securePrefs(ctx).getString(KEY_API_KEY, "").orEmpty()

    fun setApiKey(ctx: Context, value: String) {
        securePrefs(ctx).edit().putString(KEY_API_KEY, value.trim()).apply()
    }

    fun getFirebaseApiKey(ctx: Context): String {
        val stored = securePrefs(ctx).getString(KEY_FIREBASE_API_KEY, "").orEmpty()
        // Migrate installs that still contain the old chat project key.
        if (stored.isBlank() || stored == LEGACY_FIREBASE_API_KEY) {
            securePrefs(ctx).edit().putString(KEY_FIREBASE_API_KEY, DEFAULT_FIREBASE_API_KEY).apply()
            return DEFAULT_FIREBASE_API_KEY
        }
        return stored
    }

    fun setFirebaseApiKey(ctx: Context, value: String) {
        securePrefs(ctx).edit().putString(KEY_FIREBASE_API_KEY, value.trim()).apply()
    }

    fun getFirebaseDatabaseUrl(ctx: Context): String =
        plainPrefs(ctx).getString(KEY_FIREBASE_DATABASE_URL, "").orEmpty()

    fun setFirebaseDatabaseUrl(ctx: Context, value: String) {
        plainPrefs(ctx).edit().putString(KEY_FIREBASE_DATABASE_URL, value.trim()).apply()
    }

    fun getFirebaseRefreshToken(ctx: Context): String =
        securePrefs(ctx).getString(KEY_FIREBASE_REFRESH_TOKEN, "").orEmpty()

    fun setFirebaseRefreshToken(ctx: Context, value: String) {
        securePrefs(ctx).edit().putString(KEY_FIREBASE_REFRESH_TOKEN, value).apply()
    }

    fun getFirebaseLocalId(ctx: Context): String =
        securePrefs(ctx).getString(KEY_FIREBASE_LOCAL_ID, "").orEmpty()

    fun setFirebaseLocalId(ctx: Context, value: String) {
        securePrefs(ctx).edit().putString(KEY_FIREBASE_LOCAL_ID, value).apply()
    }

    fun getModel(ctx: Context): String =
        plainPrefs(ctx).getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL

    fun getSystemPrompt(ctx: Context): String =
        plainPrefs(ctx).getString(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT)
            ?: DEFAULT_SYSTEM_PROMPT

    fun getLocale(ctx: Context): String =
        plainPrefs(ctx).getString(KEY_LOCALE, DEFAULT_LOCALE) ?: DEFAULT_LOCALE

    // ── Frozen apps (tile list) ─────────────────────────────────────────

    fun getFrozenApps(ctx: Context): Set<String> {
        val json = plainPrefs(ctx).getString(KEY_FROZEN_APPS, null) ?: return emptySet()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapTo(mutableSetOf()) { arr.getString(it) }
        } catch (_: Throwable) {
            emptySet()
        }
    }

    fun setFrozenApps(ctx: Context, apps: Set<String>) {
        val json = JSONArray(apps.toList()).toString()
        plainPrefs(ctx).edit().putString(KEY_FROZEN_APPS, json).apply()
    }

    fun addFrozenApp(ctx: Context, pkg: String) {
        val current = getFrozenApps(ctx).toMutableSet()
        current.add(pkg)
        setFrozenApps(ctx, current)
    }

    fun removeFrozenApp(ctx: Context, pkg: String) {
        val current = getFrozenApps(ctx).toMutableSet()
        current.remove(pkg)
        setFrozenApps(ctx, current)
    }

    fun isAppFrozen(ctx: Context, pkg: String): Boolean =
        getFrozenApps(ctx).contains(pkg)

    fun getFrozenAppLabels(ctx: Context): List<String> {
        val pm = ctx.packageManager
        return getFrozenApps(ctx).map { pkg ->
            try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                pkg
            }
        }
    }

    // ── Auto-freeze apps (screen off/on list) ──────────────────────────

    fun getAutoFreezeApps(ctx: Context): Set<String> {
        val json = plainPrefs(ctx).getString(KEY_AUTO_FREEZE_APPS, null) ?: return emptySet()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapTo(mutableSetOf()) { arr.getString(it) }
        } catch (_: Throwable) {
            emptySet()
        }
    }

    fun setAutoFreezeApps(ctx: Context, apps: Set<String>) {
        val json = JSONArray(apps.toList()).toString()
        plainPrefs(ctx).edit().putString(KEY_AUTO_FREEZE_APPS, json).apply()
    }

    /** Battery policy snapshot saved before Auto Freeze hides apps. */
    fun getAutoFreezeBatteryPolicies(ctx: Context): Map<String, AutoFreezeBatteryPolicy> {
        val raw = plainPrefs(ctx).getString(KEY_AUTO_FREEZE_BATTERY_POLICIES, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val pkg = keys.next()
                    val item = json.optJSONObject(pkg) ?: continue
                    val any = item.optString("run_any", "default")
                    val run = item.optString("run", "default")
                    val bucket = item.optInt("bucket", -1)
                    if (pkg.contains('.') && any in APP_OP_MODES && run in APP_OP_MODES && bucket >= 0) {
                        put(pkg, AutoFreezeBatteryPolicy(any, run, bucket))
                    }
                }
            }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /** Keep the first pre-freeze snapshot until wake restoration succeeds. */
    fun saveAutoFreezeBatteryPolicies(
        ctx: Context,
        policies: Map<String, AutoFreezeBatteryPolicy>
    ): Boolean {
        val merged = getAutoFreezeBatteryPolicies(ctx).toMutableMap()
        policies.forEach { (pkg, policy) -> merged.putIfAbsent(pkg, policy) }
        val json = JSONObject().apply {
            merged.forEach { (pkg, policy) ->
                put(pkg, JSONObject().apply {
                    put("run_any", policy.runAnyInBackground)
                    put("run", policy.runInBackground)
                    put("bucket", policy.standbyBucket)
                })
            }
        }
        return plainPrefs(ctx).edit()
            .putString(KEY_AUTO_FREEZE_BATTERY_POLICIES, json.toString())
            .commit()
    }

    fun removeAutoFreezeBatteryPolicies(ctx: Context, packages: Set<String>): Boolean {
        if (packages.isEmpty()) return true
        val remaining = getAutoFreezeBatteryPolicies(ctx).toMutableMap()
        packages.forEach(remaining::remove)
        if (remaining.isEmpty()) {
            return plainPrefs(ctx).edit().remove(KEY_AUTO_FREEZE_BATTERY_POLICIES).commit()
        }
        val json = JSONObject().apply {
            remaining.forEach { (pkg, policy) ->
                put(pkg, JSONObject().apply {
                    put("run_any", policy.runAnyInBackground)
                    put("run", policy.runInBackground)
                    put("bucket", policy.standbyBucket)
                })
            }
        }
        return plainPrefs(ctx).edit()
            .putString(KEY_AUTO_FREEZE_BATTERY_POLICIES, json.toString())
            .commit()
    }

    fun isAutoFreezeEnabled(ctx: Context): Boolean =
        plainPrefs(ctx).getBoolean(KEY_AUTO_FREEZE_ENABLED, false)

    fun setAutoFreezeEnabled(ctx: Context, enabled: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_AUTO_FREEZE_ENABLED, enabled).apply()
    }

    /** Modo prueba: congelar al instante en lugar de esperar FREEZE_DELAY. */
    fun isAutoFreezeTestMode(ctx: Context): Boolean =
        plainPrefs(ctx).getBoolean(KEY_AUTO_FREEZE_TEST, false)

    fun setAutoFreezeTestMode(ctx: Context, enabled: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_AUTO_FREEZE_TEST, enabled).apply()
    }

    /** Forzar doze profundo al instante de apagar la pantalla. */
    fun isAutoFreezeDozeEnabled(ctx: Context): Boolean =
        plainPrefs(ctx).getBoolean(KEY_AUTO_FREEZE_DOZE, false)

    fun setAutoFreezeDozeEnabled(ctx: Context, enabled: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_AUTO_FREEZE_DOZE, enabled).apply()
    }

    /** Apps excluidas de doze profundo (whitelist), p.ej. alarmas. */
    fun getDozeExemptApps(ctx: Context): Set<String> {
        val json = plainPrefs(ctx).getString(KEY_DOZE_EXEMPT, null) ?: return emptySet()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapTo(mutableSetOf()) { arr.getString(it) }
        } catch (_: Throwable) {
            emptySet()
        }
    }

    fun setDozeExemptApps(ctx: Context, apps: Set<String>) {
        val json = JSONArray(apps.toList()).toString()
        plainPrefs(ctx).edit().putString(KEY_DOZE_EXEMPT, json).apply()
    }

    fun getStopOnUnlockApps(ctx: Context): Set<String> {
        val json = plainPrefs(ctx).getString(KEY_STOP_ON_UNLOCK, null) ?: return emptySet()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapTo(mutableSetOf()) { arr.getString(it) }
        } catch (_: Throwable) {
            emptySet()
        }
    }

    fun setStopOnUnlockApps(ctx: Context, apps: Set<String>) {
        val json = JSONArray(apps.toList()).toString()
        plainPrefs(ctx).edit().putString(KEY_STOP_ON_UNLOCK, json).apply()
    }

    fun getStopOnScreenOffServices(ctx: Context): Set<String> {
        val json = plainPrefs(ctx).getString(KEY_STOP_ON_SCREEN_OFF_SERVICES, null) ?: return emptySet()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapTo(mutableSetOf()) { arr.getString(it) }
        } catch (_: Throwable) {
            emptySet()
        }
    }

    fun setStopOnScreenOffServices(ctx: Context, services: Set<String>) {
        plainPrefs(ctx).edit()
            .putString(KEY_STOP_ON_SCREEN_OFF_SERVICES, JSONArray(services.toList()).toString())
            .apply()
    }

    fun getAutoFreezeAppLabels(ctx: Context): List<String> {
        val pm = ctx.packageManager
        return getAutoFreezeApps(ctx).map { pkg ->
            try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                pkg
            }
        }
    }

    // ── Bloquear pantalla al activar No Molestar ─────────────────────────

    fun isDndLockEnabled(@Suppress("UNUSED_PARAMETER") ctx: Context): Boolean = true

    fun setDndLockEnabled(ctx: Context, @Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_DND_LOCK_ENABLED, true).apply()
    }

    // ── Auto Android Auto (descongelar al conectar al coche, recongelar al quitar) ──

    /** Si Android Auto está congelado y se conecta el coche, descongelarlo solo. */
    fun isAutoAndroidAutoEnabled(ctx: Context): Boolean =
        plainPrefs(ctx).getBoolean(KEY_AUTO_AA_ENABLED, true)

    fun setAutoAndroidAutoEnabled(ctx: Context, enabled: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_AUTO_AA_ENABLED, enabled).apply()
    }

    /** True si la app descongeló Android Auto por conexión al coche (para volver a congelarlo al desconectar). */
    fun wasAutoAndroidAutoUnfroze(ctx: Context): Boolean =
        plainPrefs(ctx).getBoolean(KEY_AUTO_AA_WAS_UNFROZE, false)

    fun setAutoAndroidAutoWasUnfroze(ctx: Context, was: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_AUTO_AA_WAS_UNFROZE, was).apply()
    }

    // ── Android Auto tile state ──────────────────────────────────────────

    /** True mientras el tile de Android Auto esté encendido (AA activo). */
    fun isAndroidAutoTileOn(ctx: Context): Boolean =
        plainPrefs(ctx).getBoolean(KEY_AA_TILE_ON, false)

    fun setAndroidAutoTileOn(ctx: Context, on: Boolean) {
        plainPrefs(ctx).edit().putBoolean(KEY_AA_TILE_ON, on).apply()
    }

    fun syncFromPrefs(ctx: Context, publicPrefs: SharedPreferences) {
        val ak = publicPrefs.getString(KEY_API_KEY, null)
        if (ak != null) setApiKey(ctx, ak)
    }
}
