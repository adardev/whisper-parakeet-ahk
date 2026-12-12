package com.nemotron.voiceime.dhizuku

import android.content.Context
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.SystemClock
import android.util.Log
import com.nemotron.voiceime.data.SecureStore
import kotlin.concurrent.thread

/**
 * Estado de conexión con el coche.
 *
 * Se marca como conectado cuando llega un accesorio USB Android Open Accessory
 * (Android Auto por cable), un perfil A2DP de Bluetooth se conecta, o cuando
 * los procesos de Android Auto están corriendo. Combinar las tres señales
 * permite detectar el coche incluso si Android Auto está congelado (no corre).
 */
object CarDetector {

    private const val TAG = "CarDetector"

    @Volatile
    private var carConnected = false
    @Volatile
    private var bluetoothConnected = false
    @Volatile
    private var refreshInFlight = false
    @Volatile
    private var lastRefreshAt = 0L
    @Volatile
    private var lastRefreshHadPermission = false
    private val refreshLock = Any()

    /** True si el coche está conectado según cualquier señal disponible. */
    fun isCarConnected(): Boolean =
        carConnected || bluetoothConnected || RootShellManager.isAndroidAutoActive()

    fun setCarConnected(connected: Boolean) {
        carConnected = connected
        Log.d(TAG, "car state = $connected")
    }

    /** Wireless Android Auto starts with the paired car's A2DP connection. */
    fun setBluetoothConnected(ctx: Context, connected: Boolean) {
        val changed = bluetoothConnected != connected
        bluetoothConnected = connected
        Log.i(TAG, "car Bluetooth A2DP state = $connected")
        if (!changed || !connected) {
            if (changed && !carConnected && !RootShellManager.isAndroidAutoActive()) {
                AutoAndroidAuto.onCarDisconnected(ctx)
            }
            return
        }
        wakeAndroidAutoForConnectedCar(ctx)
    }

    /** Re-deriva el estado al arrancar el proceso o al volver KernelSU. */
    fun refresh(ctx: Context, wakeAndroidAutoIfConnected: Boolean = false) {
        val hasPermission = RootShellManager.hasPermission()
        val now = SystemClock.elapsedRealtime()
        synchronized(refreshLock) {
            if (refreshInFlight) return
            // onCreate, binderReceived and the delayed recovery callback can
            // all request this refresh during one startup. Re-query at most
            // every 30 s, but allow a fresh query when KernelSU becomes ready.
            if (!wakeAndroidAutoIfConnected && now - lastRefreshAt < REFRESH_COOLDOWN_MS &&
                (lastRefreshHadPermission || !hasPermission)) return
            refreshInFlight = true
            lastRefreshAt = now
            lastRefreshHadPermission = hasPermission
        }
        thread(name = "Nemotron-car-state", priority = Thread.MIN_PRIORITY) {
            var connected = false
            try {
                val um = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
                connected = um?.accessoryList?.isNotEmpty() == true
            } catch (_: Throwable) {}
            try {
                if (!connected && hasPermission) connected = RootShellManager.isAndroidAutoActive()
                carConnected = connected
                Log.d(TAG, "refreshed car state = $carConnected")
                if (connected && wakeAndroidAutoIfConnected) wakeAndroidAutoForConnectedCar(ctx)
                refreshBluetooth(ctx, wakeAndroidAutoIfConnected)
            } finally {
                synchronized(refreshLock) { refreshInFlight = false }
            }
        }
    }

    /** Re-read an already connected wireless head unit; its broadcast may have
     * happened before the user enabled the Android Auto tile. */
    private fun refreshBluetooth(ctx: Context, wakeAndroidAutoIfConnected: Boolean) {
        if (ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            Log.d(TAG, "Bluetooth permission unavailable; waiting for the next connection broadcast")
            return
        }
        try {
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return
            adapter.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile != BluetoothProfile.A2DP) return
                    try {
                        val connected = proxy.connectedDevices.isNotEmpty()
                        bluetoothConnected = connected
                        Log.i(TAG, "refreshed car Bluetooth A2DP state = $connected")
                        if (connected && wakeAndroidAutoIfConnected) wakeAndroidAutoForConnectedCar(ctx)
                    } catch (error: SecurityException) {
                        Log.w(TAG, "Cannot inspect connected A2DP devices", error)
                    } finally {
                        runCatching { adapter.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
                    }
                }

                override fun onServiceDisconnected(profile: Int) = Unit
            }, BluetoothProfile.A2DP)
        } catch (error: SecurityException) {
            Log.w(TAG, "Bluetooth permission unavailable while checking A2DP", error)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Could not query connected A2DP profile", error)
        }
    }

    private fun wakeAndroidAutoForConnectedCar(ctx: Context) {
        when {
            SecureStore.isAutoAndroidAutoEnabled(ctx) -> AutoAndroidAuto.onCarConnected(ctx)
            SecureStore.isAndroidAutoTileOn(ctx) -> AutoAndroidAuto.prepareForMedia(ctx)
        }
    }

    private const val REFRESH_COOLDOWN_MS = 30_000L
}
