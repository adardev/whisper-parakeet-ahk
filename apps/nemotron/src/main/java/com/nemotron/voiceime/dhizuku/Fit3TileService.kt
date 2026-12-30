package com.nemotron.voiceime.dhizuku

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import com.nemotron.voiceime.R
import java.util.concurrent.atomic.AtomicBoolean

/** Sync Health, disconnect Fit3, then hide and stop its background packages without disabling grants. */
class Fit3TileService : AppFreezeTileService() {
    override val targetPackage: String = SAMSUNG_HEALTH_PACKAGE
    override val tileLabel: String = "Fit3"
    override val tileIconRes: Int = R.drawable.ic_fit3_tile

    override fun onTileState(granted: Boolean, hidden: Boolean) {
        if (!granted) return
        if (hidden) {
            com.nemotron.voiceime.health.HealthSyncScheduler.disable(applicationContext)
        } else {
            com.nemotron.voiceime.health.HealthSyncScheduler.enable(applicationContext)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val syncingTileRefresh = object : Runnable {
        override fun run() {
            if (!operationInProgress.get()) return
            applySyncingState()
            // One UI can restore the cached tile appearance after a tap.
            // Reassert only while this tile service is listening and work is active.
            mainHandler.postDelayed(this, SYNCING_TILE_REFRESH_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started only to protect the current explicit tile operation from
        // Samsung's process freezer; never restart an old connection action.
        if (intent == null || !operationInProgress.get()) stopSelf(startId)
        return START_NOT_STICKY
    }

    // Samsung package visibility is independent of this tile and Galaxy
    // Wearable's tile. Persist the user's Fit3 connection intent instead.
    override fun isTileFrozen(): Boolean {
        val preferences = getSharedPreferences(FIT3_PREFERENCES, MODE_PRIVATE)
        if (preferences.contains(KEY_CONNECTION_ENABLED)) {
            return !preferences.getBoolean(KEY_CONNECTION_ENABLED, false)
        }
        return !isFit3Connected()
    }

    override fun onStartListening() {
        // Keep the active/syncing presentation if Quick Settings recreates its
        // listener during a long Health transfer or Bluetooth handshake.
        if (operationInProgress.get()) publishSyncingState() else super.onStartListening()
    }

    override fun onClick() {
        Log.i(TAG, "Fit3 tile tapped")
        if (!RootShellManager.hasPermission()) {
            Log.w(TAG, "KernelSU no está autorizado; no se cambia la conexión Fit3")
            showMessage("Autoriza Nemotron en KernelSU para controlar Fit3")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Falta BLUETOOTH_CONNECT; no se cambia la conexión Fit3")
            showMessage("Concede a Nemotron el permiso de dispositivos cercanos")
            return
        }
        if (!operationInProgress.compareAndSet(false, true)) return
        publishSyncingState()
        try {
            // A bound QS service can still be frozen while its worker waits
            // for Bluetooth. Keep it foreground only for this one action.
            startForegroundService(Intent(this, Fit3TileService::class.java))
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(OPERATION_CHANNEL, "Cambios de conexión Fit3", NotificationManager.IMPORTANCE_LOW)
            )
            startForeground(OPERATION_NOTIFICATION, NotificationCompat.Builder(this, OPERATION_CHANNEL)
                .setSmallIcon(R.drawable.ic_fit3_tile)
                .setContentTitle("Fit3")
                .setContentText("Actualizando conexión de la pulsera…")
                .setOngoing(true).build())
        } catch (t: Throwable) {
            operationInProgress.set(false)
            mainHandler.removeCallbacks(syncingTileRefresh)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            Log.e(TAG, "No se pudo mantener la operación Fit3 activa", t)
            showMessage("No se pudo iniciar el cambio de conexión Fit3")
            return
        }
        Thread({
            try {
                val device = findFit3Device()
                if (device == null) {
                    Log.e(TAG, "No se encontró Galaxy Fit3 emparejada; no se modifica Bluetooth")
                    return@Thread
                }

                val controlledPackages = listOf(
                    targetPackage,
                    SAMSUNG_WEARABLE_PLUGIN,
                    SAMSUNG_ACCESSORY_PACKAGE,
                    SMART_FIT_PACKAGE,
                    EUFY_LIFE_PACKAGE
                )
                val packageStates = RootShellManager.getPackageStates(controlledPackages)
                    ?: throw IllegalStateException("No se pudo consultar el estado de Samsung Health")
                val hiddenPackages = packageStates.filterValues { it.hidden }.keys
                val disabledPackages = packageStates.filterValues { it.disabled }.keys
                val wasConnected = isFit3Connected(device.address)
                val onlyFit3Connected = wasConnected && isFit3TheOnlyConnectedDevice(device.address)
                val preferences = getSharedPreferences(FIT3_PREFERENCES, MODE_PRIVATE)
                val healthOrPluginFrozen = listOf(targetPackage, SAMSUNG_WEARABLE_PLUGIN).any { pkg ->
                    val state = packageStates[pkg]
                    pkg in hiddenPackages || pkg in disabledPackages || state?.suspended == true || state?.installed == false
                }
                val tileWasOff = if (wasConnected) {
                    false
                } else if (preferences.contains(KEY_CONNECTION_ENABLED)) {
                    !preferences.getBoolean(KEY_CONNECTION_ENABLED, false)
                } else {
                    healthOrPluginFrozen || !wasConnected
                }
                Log.i(TAG, "Fit3 click: connected=$wasConnected, tileWasOff=$tileWasOff, packageStates=$packageStates")
                if (!tileWasOff) {
                    // If the watch is still connected but the plugin was
                    // hidden by an earlier/partial toggle, restore it long
                    // enough to deliver Samsung's disconnect request.
                    if (wasConnected && (SAMSUNG_WEARABLE_PLUGIN in hiddenPackages ||
                            SAMSUNG_WEARABLE_PLUGIN in disabledPackages)) {
                        check(RootShellManager.unhideApp(SAMSUNG_WEARABLE_PLUGIN) &&
                            RootShellManager.unstopApp(SAMSUNG_WEARABLE_PLUGIN)) {
                            "No se pudo activar Fit3 Plugin para desconectar la pulsera"
                        }
                    }
                    if (wasConnected) {
                        check(RootShellManager.ensurePackageEnabled(SAMSUNG_WEARABLE_PLUGIN)) {
                            "No se pudo reactivar Fit3 Plugin para desconectar la pulsera"
                        }
                    }
                    if (targetPackage in hiddenPackages || targetPackage in disabledPackages) {
                        check(RootShellManager.unhideApp(targetPackage)) { "No se pudo habilitar Health para sincronizar" }
                    }
                    val healthReady = RootShellManager.ensurePackageEnabled(targetPackage)
                    if (!healthReady) {
                        Log.w(TAG, "Samsung Health sigue suspendido por Device Care; se desconectará Fit3 y la subida quedará pendiente")
                        showMessage("Samsung Health sigue pausado; Fit3 puede desconectarse, la subida queda pendiente")
                    }
                    if (healthReady) RootShellManager.unstopApp(targetPackage)
                    // Preserve exercise data before asking Samsung's own plugin
                    // to disconnect the watch; it is paused only after the link
                    // is down and the off operation has completed.
                    Log.i(TAG, "Fit3 conectada; subiendo Samsung Health antes de desconectar")
                    val uploaded = runCatching {
                        com.nemotron.voiceime.health.HealthTransferService.startAndWait(
                            applicationContext, timeoutSeconds = 60L
                        )
                    }.onFailure { Log.e(TAG, "Falló la sincronización previa al apagado", it) }.getOrDefault(false)
                    if (!uploaded) {
                        // Hiding a package preserves its local database.
                        // Network/SDK failures must not trap the user's watch
                        // in an on state or claim that an upload succeeded.
                        runCatching { com.nemotron.voiceime.health.HealthTransferService.stop(applicationContext) }
                        Log.w(TAG, "Subida pendiente; se conservan los datos locales y se continúa la desconexión")
                        showMessage("No se confirmó la subida a Firebase; los datos siguen en Samsung Health")
                    }

                    val sent = !wasConnected || sendWatchRequest(DISCONNECT_ACTION, device.address)
                    if (!sent && !onlyFit3Connected) {
                        Log.e(TAG, "Samsung Wearable no aceptó la solicitud de desconexión")
                        showMessage("Samsung Wearable rechazó la desconexión de Fit3")
                        return@Thread
                    }
                    if (!sent) Log.w(TAG, "Solicitud Samsung rechazada; Fit3 era el único dispositivo, se usará el apagado Bluetooth")
                    val disconnected = waitForConnection(device.address, connected = false, timeoutMs = 8_000L)
                    if (!disconnected) {
                        if (!onlyFit3Connected) {
                            Log.e(TAG, "Fit3 sigue conectada y hay otros dispositivos; Bluetooth se deja encendido")
                            showMessage("Fit3 no confirmó la desconexión; hay otros dispositivos Bluetooth conectados")
                            return@Thread
                        }
                        Log.w(TAG, "Samsung no soltó la Fit3; al ser el único dispositivo, se apagará Bluetooth")
                    } else {
                        Log.i(TAG, "Fit3 desconectada por Samsung sin deshabilitar paquetes")
                    }

                    if (onlyFit3Connected && isBluetoothEnabled()) {
                        val result = RootShellManager.setBluetoothEnabled(false)
                        val bluetoothOff = waitForBluetooth(enabled = false, timeoutMs = 8_000L)
                        val linkDown = waitForConnection(device.address, connected = false, timeoutMs = 8_000L)
                        Log.i(TAG, "Fit3 única: Bluetooth apagado=$bluetoothOff, enlace desconectado=$linkDown: $result")
                        if (!bluetoothOff || !linkDown) {
                            Log.e(TAG, "No se confirmó el apagado y la desconexión de la Fit3")
                            showMessage("No se pudo confirmar la desconexión de Fit3")
                            return@Thread
                        }
                    } else {
                        Log.i(TAG, "Había otro dispositivo Bluetooth conectado; Bluetooth permanece encendido")
                    }
                    // Hide Samsung Health without disabling it; pm hide keeps
                    // the enabled state and Health Connect grants intact.
                    // Force-stop also prevents its background process from
                    // consuming battery while Fit3 is paused.
                    val healthStopped = RootShellManager.stopApp(targetPackage)
                    Log.i(TAG, "Samsung Health force-stopped before hide=$healthStopped")
                    if (!RootShellManager.hideApp(SAMSUNG_WEARABLE_PLUGIN)) {
                        // Keep the tile usable if the plugin could not be
                        // hidden; restore Health's process and leave its package
                        // enabled, preserving Health Connect grants.
                        RootShellManager.unstopApp(targetPackage)
                        Log.e(TAG, "No se confirmó que Fit3 Plugin quedara oculto")
                        showMessage("No se pudo pausar Fit3 Plugin; Samsung Health quedó activo")
                        return@Thread
                    }
                    RootShellManager.stopApp(SAMSUNG_WEARABLE_PLUGIN)
                    // stopService cannot release Samsung's self-bound SAP
                    // bearer. With no connected Bluetooth peripherals, hide
                    // its package for the Fit3-off interval so SAP cannot be
                    // restarted in the background. The on path restores it
                    // before enabling Bluetooth or requesting reconnection.
                    if (!hasConnectedBluetoothPeripherals()) {
                        if (!RootShellManager.stopSamsungAccessory(applicationContext)) {
                            throw IllegalStateException("No se pudo soltar Samsung Accessory antes de ocultarlo")
                        }
                        check(RootShellManager.hideApp(SAMSUNG_ACCESSORY_PACKAGE)) {
                            "No se pudo desactivar Samsung Accessory después de desconectar Fit3"
                        }
                        val accessoryStopped = RootShellManager.stopApp(SAMSUNG_ACCESSORY_PACKAGE)
                        Log.i(TAG, "Fit3 apagada y sin periféricos: Samsung Accessory desactivado y force-stopped=$accessoryStopped")
                    } else {
                        val sapStopped = RootShellManager.stopService(SAMSUNG_ACCESSORY_SERVICE)
                        Log.i(TAG, "Fit3 apagada con otro periférico activo: stop SAP solicitado=$sapStopped; paquete conservado")
                    }
                    if (!RootShellManager.hideApp(targetPackage)) {
                        // Do not leave a partial off state. Restore the pieces
                        // already paused so the tile remains usable.
                        RootShellManager.unhideApp(SAMSUNG_WEARABLE_PLUGIN)
                        RootShellManager.unstopApp(SAMSUNG_WEARABLE_PLUGIN)
                        if (SMART_FIT_PACKAGE in packageStates) {
                            RootShellManager.unhideApp(SMART_FIT_PACKAGE)
                            RootShellManager.unstopApp(SMART_FIT_PACKAGE)
                        }
                        if (!hasConnectedBluetoothPeripherals()) {
                            RootShellManager.unhideApp(SAMSUNG_ACCESSORY_PACKAGE)
                            RootShellManager.unstopApp(SAMSUNG_ACCESSORY_PACKAGE)
                        }
                        RootShellManager.unstopApp(targetPackage)
                        Log.e(TAG, "No se pudo ocultar Samsung Health; se revirtieron los cambios parciales")
                        showMessage("No se pudo ocultar Samsung Health; Fit3 quedó sin pausar")
                        return@Thread
                    }
                    RootShellManager.stopApp(targetPackage)
                    if (SMART_FIT_PACKAGE in packageStates) {
                        val smartFitStopped = RootShellManager.stopApp(SMART_FIT_PACKAGE)
                        val smartFitHidden = RootShellManager.hideApp(SMART_FIT_PACKAGE)
                        Log.i(TAG, "Smart Fit force-stopped=$smartFitStopped hidden=$smartFitHidden")
                        if (!smartFitHidden) {
                            RootShellManager.unstopApp(SMART_FIT_PACKAGE)
                            RootShellManager.unhideApp(targetPackage)
                            RootShellManager.unstopApp(targetPackage)
                            RootShellManager.unhideApp(SAMSUNG_WEARABLE_PLUGIN)
                            RootShellManager.unstopApp(SAMSUNG_WEARABLE_PLUGIN)
                            if (!hasConnectedBluetoothPeripherals()) {
                                RootShellManager.unhideApp(SAMSUNG_ACCESSORY_PACKAGE)
                                RootShellManager.unstopApp(SAMSUNG_ACCESSORY_PACKAGE)
                            }
                            Log.e(TAG, "No se pudo ocultar Smart Fit; se revirtió el apagado de Fit3")
                            showMessage("No se pudo ocultar Smart Fit; Fit3 quedó activa")
                            return@Thread
                        }
                    }
                    if (EUFY_LIFE_PACKAGE in packageStates) {
                        val eufyStopped = RootShellManager.stopApp(EUFY_LIFE_PACKAGE)
                        val eufyHidden = RootShellManager.hideApp(EUFY_LIFE_PACKAGE)
                        Log.i(TAG, "eufy Life force-stopped=$eufyStopped hidden=$eufyHidden")
                        if (!eufyHidden) {
                            RootShellManager.unstopApp(EUFY_LIFE_PACKAGE)
                            RootShellManager.unhideApp(EUFY_LIFE_PACKAGE)
                            Log.e(TAG, "No se pudo ocultar eufy Life al apagar Fit3")
                            showMessage("Fit3 se apagó, pero eufy Life no se pudo pausar")
                        }
                    }
                    val frozen = RootShellManager.getHiddenPackages(
                        listOf(
                            targetPackage,
                            SAMSUNG_WEARABLE_PLUGIN,
                            SAMSUNG_ACCESSORY_PACKAGE,
                            SMART_FIT_PACKAGE,
                            EUFY_LIFE_PACKAGE
                        )
                    ).orEmpty()
                    check(targetPackage in frozen && SAMSUNG_WEARABLE_PLUGIN in frozen &&
                        (hasConnectedBluetoothPeripherals() || SAMSUNG_ACCESSORY_PACKAGE in frozen) &&
                        (SMART_FIT_PACKAGE !in packageStates || SMART_FIT_PACKAGE in frozen) &&
                        (EUFY_LIFE_PACKAGE !in packageStates || EUFY_LIFE_PACKAGE in frozen)) {
                        "No se confirmó que el grupo de Fit3 quedara oculto"
                    }
                    preferences.edit().putBoolean(KEY_CONNECTION_ENABLED, false).apply()
                    Log.i(TAG, "Apagado completado: subidaConfirmada=$uploaded, Fit3 desconectada; Samsung Health, Fit3 Plugin y Smart Fit ocultos sin deshabilitar sus permisos; Galaxy Wearable queda bajo control manual; SAP pausado cuando no hay otros periféricos")
                    showMessage("Fit3 desconectada. Samsung Health quedó pausado y Galaxy Wearable sigue bajo control manual.")
                } else {
                    // Restore packages before waking Samsung's background
                    // health receiver, which initializes its own HostManager.
                    val packagesToRestore = listOf(
                        SAMSUNG_ACCESSORY_PACKAGE,
                        SAMSUNG_WEARABLE_PLUGIN,
                        targetPackage
                    ) + (if (SMART_FIT_PACKAGE in packageStates) listOf(SMART_FIT_PACKAGE) else emptyList()) +
                        (if (EUFY_LIFE_PACKAGE in packageStates) listOf(EUFY_LIFE_PACKAGE) else emptyList())
                    for (pkg in packagesToRestore) {
                        val state = packageStates[pkg]
                        if (state == null) {
                            Log.e(TAG, "No se pudo leer el estado de $pkg para conectar Fit3")
                            return@Thread
                        }
                        val needsUnhide = pkg in hiddenPackages || pkg in disabledPackages
                        if (needsUnhide && !RootShellManager.unhideApp(pkg)) {
                            Log.e(TAG, "No se pudo habilitar $pkg para conectar Fit3")
                            return@Thread
                        }
                        // Device Care owns Samsung Health's active suspension
                        // in Maximum Power Saving; package-enable cannot clear
                        // another package's suspension and can block PM calls.
                        if (pkg == targetPackage && state.suspended) {
                            Log.w(TAG, "Samsung Health sigue suspendido por Device Care; se continúa la conexión Bluetooth")
                            showMessage("Fit3 se conectará; Samsung Health sigue pausado y la subida queda pendiente")
                            continue
                        }
                        if (pkg == SMART_FIT_PACKAGE && state.suspended) {
                            Log.w(TAG, "Smart Fit sigue suspendida por Device Care; se continúa la conexión Bluetooth")
                            continue
                        }
                        val needsEnable = !state.installed || (state.disabled && !needsUnhide) || state.suspended
                        if (needsEnable && !RootShellManager.ensurePackageEnabled(pkg)) {
                            Log.e(TAG, "No se pudo dejar habilitado $pkg para conectar Fit3")
                            return@Thread
                        }
                        val needsUnstop = state.stopped == true || needsUnhide
                        if (needsUnstop && !RootShellManager.unstopApp(pkg)) {
                            if (pkg == targetPackage) {
                                Log.w(TAG, "No se pudo quitar force-stop de Samsung Health; se continúa la conexión Bluetooth")
                                continue
                            }
                            if (pkg == SMART_FIT_PACKAGE) {
                                Log.w(TAG, "No se pudo quitar force-stop de Smart Fit; se continúa la conexión Bluetooth")
                                continue
                            }
                            Log.e(TAG, "No se pudo quitar force-stop de $pkg")
                            return@Thread
                        }
                    }
                    if (!isBluetoothEnabled()) {
                        val enabled = RootShellManager.setBluetoothEnabled(true)
                        Log.i(TAG, "Bluetooth encendido para reconectar Fit3: $enabled")
                        if (!waitForBluetooth(enabled = true, timeoutMs = 8_000L)) {
                            Log.e(TAG, "Bluetooth no quedó encendido; no se solicita conexión")
                            return@Thread
                        }
                    }
                    // Package unstop does not start Samsung Accessory's SAP
                    // service. Without that service HostManager can dispatch
                    // a connect request while no GATT client is ready, leaving
                    // Bluetooth to time out and the tile to report failure.
                    val accessory = RootShellManager.startSamsungAccessory(applicationContext)
                    Log.i(TAG, "Arranque explícito de Samsung Accessory antes de conectar: $accessory")
                    if (accessory == null) {
                        disableBluetoothWhenIdle("Samsung Accessory service could not start")
                        showMessage("No se pudo iniciar Samsung Accessory para conectar Fit3")
                        return@Thread
                    }
                    if (!startFit3Connection()) {
                        disableBluetoothWhenIdle("Samsung Fit3 capability request was rejected")
                        showMessage("No se pudo iniciar Fit3 Plugin para conectar la pulsera")
                        return@Thread
                    }
                    if (!sendWatchRequest(CONNECT_ACTION, device.address)) {
                        Log.e(TAG, "Samsung Wearable no aceptó la solicitud de conexión")
                        disableBluetoothWhenIdle("Samsung rejected the Fit3 connect request")
                        showMessage("Samsung Wearable rechazó la solicitud de conexión de Fit3")
                        return@Thread
                    }
                    val connected = waitForConnection(device.address, connected = true, timeoutMs = 25_000L)
                    Log.i(TAG, "Resultado de reconexión de Fit3: conectado=$connected")
                    if (!connected) {
                        disableBluetoothWhenIdle("Fit3 did not connect within 25 seconds")
                        showMessage("Fit3 sigue sin conexión. Comprueba que la pulsera esté cerca y encendida")
                    } else {
                        preferences.edit().putBoolean(KEY_CONNECTION_ENABLED, true).apply()
                        showMessage("Fit3 conectada. Samsung Health y Fit3 Plugin están disponibles para sincronizar.")
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Falló el control de conexión Bluetooth de Fit3", t)
                showMessage("No se pudo cambiar Fit3: ${t.message ?: "consulta los registros"}")
            } finally {
                operationInProgress.set(false)
                mainHandler.removeCallbacks(syncingTileRefresh)
                try {
                    HealthWorkoutPowerSaver.syncForFit3State(applicationContext)
                    refreshState()
                } finally {
                    mainHandler.post {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }, "Nemotron-Fit3-Bluetooth").start()
    }

    private fun findFit3Device() = runCatching {
        val adapter = bluetoothManager()?.adapter
            ?: throw IllegalStateException("BluetoothAdapter no disponible")
        val preferences = getSharedPreferences(FIT3_PREFERENCES, MODE_PRIVATE)
        val bondedFit3 = adapter.bondedDevices
            ?.firstOrNull { it.name?.contains("Galaxy Fit3", ignoreCase = true) == true }
        val address = bondedFit3?.address
            ?: preferences.getString(FIT3_ADDRESS_KEY, null)
            ?: KNOWN_FIT3_ADDRESS

        if (bondedFit3 != null) {
            preferences.edit().putString(FIT3_ADDRESS_KEY, address).apply()
        } else {
            Log.i(TAG, "Bluetooth apagado o Fit3 fuera de la lista emparejada; usando la dirección guardada")
        }
        adapter.getRemoteDevice(address)
    }.onFailure { Log.e(TAG, "No se pudo obtener la dirección de Galaxy Fit3", it) }.getOrNull()

    private fun bluetoothManager() = getSystemService(BluetoothManager::class.java)

    private fun isBluetoothEnabled(): Boolean = runCatching {
        bluetoothManager()?.adapter?.isEnabled == true
    }.getOrDefault(false)

    private fun isFit3Connected(address: String? = null): Boolean = runCatching {
        val connected = bluetoothManager()?.getConnectedDevices(BluetoothProfile.GATT).orEmpty()
        connected.any { device ->
            if (address != null) device.address.equals(address, ignoreCase = true)
            else device.name?.contains("Galaxy Fit3", ignoreCase = true) == true ||
                findFit3Device()?.address?.equals(device.address, ignoreCase = true) == true
        }
    }.onFailure { Log.e(TAG, "No se pudo consultar la conexión GATT de Fit3", it) }.getOrDefault(false)

    /** Only switch off the adapter when Fit3 is the sole live Bluetooth device. */
    private fun isFit3TheOnlyConnectedDevice(fit3Address: String): Boolean = runCatching {
        val manager = bluetoothManager() ?: return false
        val adapter = manager.adapter ?: return false
        val gattDevices = manager.getConnectedDevices(BluetoothProfile.GATT)
        if (gattDevices.none { it.address.equals(fit3Address, ignoreCase = true) }) return false
        if (gattDevices.any { !it.address.equals(fit3Address, ignoreCase = true) }) return false

        // Fit3 uses GATT. Any connected classic or audio profile means another
        // device is using Bluetooth, so leave the adapter on.
        val otherProfiles = listOf(
            BluetoothProfile.HEADSET,
            BluetoothProfile.A2DP,
            4, // HID_HOST
            5, // PAN
            BluetoothProfile.HEARING_AID,
            22 // LE_AUDIO on Android versions that expose it.
        )
        otherProfiles.all { profile ->
            runCatching { adapter.getProfileConnectionState(profile) }
                .getOrDefault(BluetoothProfile.STATE_DISCONNECTED) == BluetoothProfile.STATE_DISCONNECTED
        }
    }.onFailure { Log.e(TAG, "No se pudo verificar si Fit3 era el único dispositivo conectado", it) }
        .getOrDefault(false)

    /** True only when no connected GATT, audio, HID, or PAN peripheral needs SAP. */
    private fun hasConnectedBluetoothPeripherals(): Boolean = runCatching {
        val manager = bluetoothManager() ?: return true
        val adapter = manager.adapter ?: return true
        if (manager.getConnectedDevices(BluetoothProfile.GATT).isNotEmpty()) return true
        listOf(
            BluetoothProfile.HEADSET,
            BluetoothProfile.A2DP,
            4, // HID_HOST
            5, // PAN
            BluetoothProfile.HEARING_AID,
            22 // LE_AUDIO
        ).any { profile ->
            runCatching { adapter.getProfileConnectionState(profile) }
                .getOrDefault(BluetoothProfile.STATE_DISCONNECTED) != BluetoothProfile.STATE_DISCONNECTED
        }
    }.onFailure { Log.e(TAG, "No se pudo comprobar el uso de periféricos Bluetooth", it) }
        .getOrDefault(true)

    private fun sendWatchRequest(action: String, address: String): Boolean {
        // This receiver is protected by Samsung's signature permission.
        // Broadcast completion alone is not a disconnect confirmation: callers
        // must verify the link and apply the sole-device Bluetooth fallback.
        val connect = when (action) {
            CONNECT_ACTION -> true
            DISCONNECT_ACTION -> false
            else -> return false
        }
        val output = RootShellManager.requestFit3Link(connect, address, packageName)
        Log.i(TAG, "Solicitud Samsung Wearable action=$action address=$address: $output")
        return output?.contains("Broadcast completed") == true &&
            !output.contains("Permission Denial", ignoreCase = true)
    }

    private fun startFit3Connection(): Boolean {
        // Ask Samsung's SDK receiver to initialize its Health Connect capability.
        // This is not itself a Bluetooth connect request; it prepares the
        // plugin's own SAP/HostManager path before ACTION_HM_REQUEST_CONNECT.
        val output = RootShellManager.requestFit3Capability()
        Log.i(TAG, "Arranque en segundo plano Fit3: $output")
        return output?.contains("Broadcast completed") == true &&
            !output.contains("Error", ignoreCase = true) &&
            !output.contains("Permission Denial", ignoreCase = true) &&
            !output.contains("SecurityException")
    }

    /** Save battery after a failed reconnect only if no other peripheral needs Bluetooth. */
    private fun disableBluetoothWhenIdle(reason: String) {
        if (hasConnectedBluetoothPeripherals() || !isBluetoothEnabled()) return
        val output = RootShellManager.setBluetoothEnabled(false)
        val disabled = waitForBluetooth(enabled = false, timeoutMs = 8_000L)
        Log.i(TAG, "Bluetooth apagado tras fallo de conexión sin periféricos ($reason): confirmado=$disabled; $output")
    }

    private fun waitForConnection(address: String, connected: Boolean, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isFit3Connected(address) == connected) return true
            Thread.sleep(500L)
        }
        return isFit3Connected(address) == connected
    }

    private fun waitForBluetooth(enabled: Boolean, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isBluetoothEnabled() == enabled) return true
            Thread.sleep(500L)
        }
        return isBluetoothEnabled() == enabled
    }

    private fun refreshState() {
        val states = RootShellManager.getPackageStates(listOf(targetPackage, SAMSUNG_WEARABLE_PLUGIN))
        val connected = isFit3Connected()
        mainHandler.post {
            qsTile?.let { tile ->
                tile.label = tileLabel
                tile.subtitle = null
                tile.icon = createTileIcon()
                tile.state = when {
                    states == null -> Tile.STATE_UNAVAILABLE
                    states[targetPackage].isUnavailable() && states[SAMSUNG_WEARABLE_PLUGIN].isUnavailable() &&
                        (states[SMART_FIT_PACKAGE]?.isUnavailable() != false) && !connected -> Tile.STATE_INACTIVE
                    else -> Tile.STATE_ACTIVE
                }
                tile.updateTile()
            }
        }
    }

    private fun publishSyncingState() = mainHandler.post {
        if (!operationInProgress.get()) return@post
        mainHandler.removeCallbacks(syncingTileRefresh)
        syncingTileRefresh.run()
    }

    private fun applySyncingState() {
        qsTile?.let { tile ->
            tile.label = "Sincronizando"
            tile.subtitle = null
            // A sync operation is neither enabled nor disabled. Mark it unavailable so
            // System UI renders the tile in its neutral gray state and ignores repeat taps.
            tile.state = Tile.STATE_UNAVAILABLE
            tile.updateTile()
        }
    }

    private fun showMessage(message: String) = mainHandler.post {
        android.widget.Toast.makeText(applicationContext, message, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun RootShellManager.PackageState?.isUnavailable(): Boolean =
        this == null || !installed || hidden || disabled || suspended

    companion object {
        private val operationInProgress = AtomicBoolean(false)
        private const val TAG = "Fit3BluetoothTile"
        private const val OPERATION_CHANNEL = "fit3_connection_action"
        private const val OPERATION_NOTIFICATION = 9025
        private const val SYNCING_TILE_REFRESH_MS = 500L
        private const val FIT3_PREFERENCES = "fit3_tile_preferences"
        private const val KEY_CONNECTION_ENABLED = "fit3_connection_enabled"
        private const val FIT3_ADDRESS_KEY = "paired_fit3_address"
        private const val KNOWN_FIT3_ADDRESS = "74:19:0A:49:64:DD"
        private const val SAMSUNG_HEALTH_PACKAGE = "com.sec.android.app.shealth"
        private const val SAMSUNG_WEARABLE_PLUGIN = "com.samsung.wearable.fit3plugin"
        private const val SAMSUNG_ACCESSORY_PACKAGE = "com.samsung.accessory"
        private const val SMART_FIT_PACKAGE = "com.eokoe.smartfitcoach"
        private const val EUFY_LIFE_PACKAGE = "com.oceanwing.smarthome"
        private const val SAMSUNG_ACCESSORY_SERVICE = "com.samsung.accessory/.services.SAFrameworkService"
        private const val CONNECT_ACTION = "com.samsung.android.watchmanager.ACTION_HM_REQUEST_CONNECT"
        private const val DISCONNECT_ACTION = "com.samsung.android.watchmanager.ACTION_HM_REQUEST_DISCONNECT"
    }
}
