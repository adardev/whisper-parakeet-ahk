package com.nemotron.voiceime.dhizuku

import android.content.Context
import android.util.Log
import com.nemotron.voiceime.data.SecureStore

/**
 * Prepara Android Auto al detectar el coche únicamente cuando el usuario ya
 * encendió el tile. Bluetooth y USB no deben cambiar el estado del tile.
 */
object AutoAndroidAuto {

    private const val TAG = "AutoAndroidAuto"
    const val AA_PACKAGE = "com.google.android.projection.gearhead"

    fun onCarConnected(ctx: Context) {
        if (!SecureStore.isAndroidAutoTileOn(ctx)) return
        Thread {
            if (!RootShellManager.hasPermission()) {
                Log.w(TAG, "coche conectado pero KernelSU no disponible; se reintentará al volver")
                return@Thread
            }
            RootShellManager.setDoubleTapToWake(true)
            RootShellManager.setDoubleTapToSleep(true)
            if (prepareForMedia(ctx)) {
                Log.i(TAG, "coche conectado → Android Auto visible, habilitado, sin force-stop y listener multimedia listo")
            } else {
                Log.w(TAG, "coche conectado pero Android Auto no quedó listo para iniciar media")
            }
        }.start()
    }

    fun onCarDisconnected(ctx: Context) {
        // El tile es la única acción que congela la app. Una desconexión de
        // audio o USB no debe apagarla ni modificar los ajustes del teléfono.
        Log.d(TAG, "Coche desconectado; se conserva el estado elegido en el tile")
    }

    /** Reconciliar al arrancar/volver KernelSU: si el coche está conectado y
     *  Android Auto quedó congelado (p.ej. KernelSU murió en el momento exacto
     *  de conectar), descongelarlo. */
    fun reconcile(ctx: Context) {
        if (!SecureStore.isAndroidAutoTileOn(ctx)) {
            // Clear a listener left behind if the tile was switched off while
            // Nemotron or SystemUI was being restarted.
            setCarMediaBridgeEnabled(ctx, false)
            return
        }
        if (!CarDetector.isCarConnected()) return
        Thread {
            if (!RootShellManager.hasPermission()) return@Thread
            RootShellManager.setDoubleTapToWake(true)
            RootShellManager.setDoubleTapToSleep(true)
            if (prepareForMedia(ctx)) {
                Log.i(TAG, "reconcile: coche conectado → Android Auto listo para media")
            }
        }.start()
    }

    /** Clear pm hide and force-stop left by the tile before the car UI/media host starts. */
    fun prepareForMedia(ctx: Context): Boolean {
        if (!RootShellManager.hasPermission()) return false
        if (!RootShellManager.unhideApp(AA_PACKAGE)) return false
        if (!RootShellManager.unstopApp(AA_PACKAGE)) return false
        return prepareTileMedia(ctx)
    }

    /** Called by the tile after its root batch has already unhidden and unstopped AA. */
    fun prepareTileMedia(ctx: Context): Boolean {
        if (!SecureStore.isAndroidAutoTileOn(ctx)) {
            Log.w(TAG, "Skipping media listener setup because the Android Auto tile is off")
            return false
        }
        if (!RootShellManager.hasPermission()) return false
        val aaComponent = "$AA_PACKAGE/com.google.android.gearhead.notifications.SharedNotificationListenerManager\$ListenerService"
        val bridgeComponent = "${ctx.packageName}/com.nemotron.voiceime.car.CarMediaSessionListener"
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val aaEnabled = RootShellManager.setNotificationListener(aaComponent, true)
        val bridgeEnabled = RootShellManager.setNotificationListener(bridgeComponent, true, userId = 0)
        val success = aaEnabled && bridgeEnabled
        Log.i(TAG, "Android Auto tile media setup success=$success aaListener=$aaEnabled bridge=$bridgeEnabled elapsed=${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
        // Listener denial is logged, but must not undo the successful package
        // unhide/unstop or make the tile report itself as off.
        return success
    }

    /** Enables the Salt session proxy only while the Android Auto tile is enabled. */
    fun setCarMediaBridgeEnabled(ctx: Context, enabled: Boolean) {
        if (!RootShellManager.hasPermission()) return
        val component = "${ctx.packageName}/com.nemotron.voiceime.car.CarMediaSessionListener"
        // The persisted, root-confirmed tile state is the authority. A delayed
        // disable task from a fast off→on toggle must not shut the bridge back
        // down after the newer enable request.
        val shouldListen = SecureStore.isAndroidAutoTileOn(ctx)
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val applied = RootShellManager.setNotificationListener(component, shouldListen, userId = 0)
        Log.i(TAG, "Salt media bridge enabled=${shouldListen && applied} requested=$enabled tile=${SecureStore.isAndroidAutoTileOn(ctx)} elapsed=${android.os.SystemClock.elapsedRealtime() - startedAt}ms")
    }
}
