package com.nemotron.voiceime.dhizuku

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.util.Log

/**
 * Siempre UNA conexión activa entre WiFi y Datos móviles.
 * - Enciendes WiFi → apaga datos móviles
 * - Apagas WiFi → enciende datos móviles
 * - Enciendes datos → apaga WiFi
 * - Apagas datos → enciende WiFi
 *
 * Event-driven sin polling:
 * - WiFi: broadcast WIFI_STATE_CHANGED
 * - Datos móviles: ContentObserver sobre el setting mobile_data (detecta
 *   el toggle directamente, aunque la red no llegue a conectar).
 */
object ConnectionExclusionManager {

    private const val TAG = "ConnExclusion"

    @Volatile private var lastWifiOn = false
    @Volatile private var lastMobileOn = false
    @Volatile private var started = false

    private var wifiReceiver: BroadcastReceiver? = null
    private var mobileObserver: ContentObserver? = null
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private var pendingCheck: Runnable? = null

    fun start(ctx: Context) {
        if (started) return
        started = true
        val appCtx = ctx.applicationContext
        workerThread = HandlerThread("Nemotron-radio-policy").also { it.start() }
        worker = Handler(workerThread!!.looper)
        pendingCheck = Runnable { if (started) checkState(appCtx) }

        // WiFi: broadcast (llega de forma fiable)
        wifiReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == WifiManager.WIFI_STATE_CHANGED_ACTION) {
                    val state = i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN)
                    if (state != WifiManager.WIFI_STATE_ENABLED && state != WifiManager.WIFI_STATE_DISABLED) return
                }
                check(c)
            }
        }.also { r ->
            val filter = IntentFilter().apply {
                addAction(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION)
                // Network connectivity broadcasts can fire repeatedly while a
                // network is validating. Radio state and the mobile_data
                // observer below are the signals this policy actually needs.
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(r, filter, android.content.Context.RECEIVER_EXPORTED)
            } else {
                appCtx.registerReceiver(r, filter)
            }
        }

        // Datos móviles: ContentObserver sobre mobile_data (detecta el toggle)
        mobileObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                check(appCtx)
            }
        }.also { obs ->
            appCtx.contentResolver.registerContentObserver(
                Settings.Global.getUriFor("mobile_data"), false, obs
            )
        }

        check(appCtx)
        Log.d(TAG, "ConnectionExclusion iniciado (broadcast + ContentObserver)")
    }

    fun stop(ctx: Context) {
        if (!started) return
        started = false
        worker?.removeCallbacksAndMessages(null)
        workerThread?.quitSafely()
        worker = null
        workerThread = null
        pendingCheck = null
        wifiReceiver?.let { r ->
            try { ctx.applicationContext.unregisterReceiver(r) } catch (_: Throwable) {}
        }
        wifiReceiver = null
        mobileObserver?.let { obs ->
            try { ctx.contentResolver.unregisterContentObserver(obs) } catch (_: Throwable) {}
        }
        mobileObserver = null
        Log.d(TAG, "ConnectionExclusion detenido")
    }

    fun check(ctx: Context) {
        // A radio transition can emit several broadcasts and settings changes.
        // Coalesce that burst and keep su/process waits off the main thread.
        val task = pendingCheck ?: return
        worker?.let { handler ->
            handler.removeCallbacks(task)
            handler.postDelayed(task, 150L)
        }
    }

    private fun checkState(ctx: Context) {
        // A mobile-data callback can arrive while Wi-Fi is still transitioning.
        // Its final Wi-Fi broadcast will reconcile the policy without fighting
        // an enable/disable command that Android is already processing.
        val wifiState = runCatching {
            (ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.wifiState
        }.getOrNull()
        if (wifiState == WifiManager.WIFI_STATE_ENABLING || wifiState == WifiManager.WIFI_STATE_DISABLING) return
        // Si el modo avión está activo, forzar WiFi y datos OFF
        if (isAirplaneModeOn(ctx)) {
            if (isWifiOn(ctx)) exec("svc", "wifi", "disable")
            if (isMobileDataOn(ctx)) exec("svc", "data", "disable")
            lastWifiOn = false
            lastMobileOn = false
            return
        }

        val wifiOn = isWifiOn(ctx)
        val mobileOn = isMobileDataOn(ctx)

        if (wifiOn != lastWifiOn || mobileOn != lastMobileOn) {
            Log.d(TAG, "estado → wifi=$wifiOn mobile=$mobileOn (prev wifi=$lastWifiOn mobile=$lastMobileOn)")
        }

        when {
            // Ambos encendidos → apagar el que se acaba de encender
            wifiOn && mobileOn -> when {
                !lastWifiOn && lastMobileOn -> exec("svc", "data", "disable")
                lastWifiOn && !lastMobileOn -> exec("svc", "wifi", "disable")
                else -> exec("svc", "data", "disable")
            }
            // Ambos apagados → encender el que se acaba de apagar
            !wifiOn && !mobileOn -> when {
                lastWifiOn && !lastMobileOn -> exec("svc", "data", "enable")
                !lastWifiOn && lastMobileOn -> exec("svc", "wifi", "enable")
                else -> exec("svc", "wifi", "enable")
            }
        }

        lastWifiOn = wifiOn
        lastMobileOn = mobileOn
    }

    private fun exec(vararg args: String) {
        Log.d(TAG, "ejecutando: ${args.joinToString(" ")}")
        if (args.size != 3 || args[0] != "svc") return
        val enabled = when (args[2]) {
            "enable" -> true
            "disable" -> false
            else -> return
        }
        when (args[1]) {
            "data" -> RootShellManager.setMobileDataEnabled(enabled)
            "wifi" -> RootShellManager.setWifiEnabled(enabled)
        }
    }

    private fun isWifiOn(ctx: Context): Boolean = try {
        val wm = ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wm.isWifiEnabled
    } catch (t: Throwable) {
        false
    }

    private fun isMobileDataOn(ctx: Context): Boolean = try {
        Settings.Global.getInt(ctx.contentResolver, "mobile_data", 0) == 1
    } catch (t: Throwable) {
        false
    }

    private fun isAirplaneModeOn(ctx: Context): Boolean = try {
        Settings.Global.getInt(ctx.contentResolver, "airplane_mode_on", 0) == 1
    } catch (t: Throwable) {
        false
    }
}
