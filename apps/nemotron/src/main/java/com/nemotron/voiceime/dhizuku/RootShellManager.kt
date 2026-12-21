package com.nemotron.voiceime.dhizuku

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.nemotron.voiceime.data.AutoFreezeBatteryPolicy
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter

/** Privileged shell operations supplied exclusively by KernelSU root. */
object RootShellManager {
    private val accessoryBindingLock = Any()
    @Volatile private var accessoryServiceConnection: ServiceConnection? = null

    data class RunningService(val component: String, val packageName: String, val bound: Boolean)
    data class PackageState(
        val installed: Boolean = true,
        val hidden: Boolean,
        val disabled: Boolean,
        val suspended: Boolean = false,
        val stopped: Boolean? = null
    )
    data class PackageToggleResult(val frozen: Boolean, val states: Map<String, PackageState>)

    private const val TAG = "RootShellManager"
    private const val ROOT_ACTIONS_PATH = "/data/adb/modules/nemotron-session-patches/nemotron-root-actions.sh"
    private val APP_OP_MODES = setOf("allow", "ignore", "default", "foreground", "errored", "ask")
    // Capture waits run only for explicit root operations. Backing off here
    // avoids waking the Core worker 100 times a second while dumpsys/Package
    // Manager is still producing output.
    private const val SHELL_CAPTURE_POLL_MS = 50L
    private var shellProc: Process? = null
    private var shellIn: PrintWriter? = null
    private var shellOut: BufferedReader? = null
    private var shellErr: BufferedReader? = null
    private var shellUsesRoot = false
    private val shellLock = Any()
    private const val GEMINI_PACKAGE = "com.google.android.googlequicksearchbox"
    private const val TOOTSIE_PACKAGE = "com.adarbot.app"

    private fun runRootAction(args: Array<String>, timeoutMs: Long = 10_000L): RootAccessManager.Result =
        RootAccessManager.runRoot(arrayOf("sh", ROOT_ACTIONS_PATH) + args, timeoutMs)

    fun isAvailable(): Boolean = RootAccessManager.hasRootAccess()

    fun hasPermission(): Boolean = RootAccessManager.hasRootAccess()

    /** Package freeze tiles can use KernelSU root when KernelSU is not authorized. */
    fun hasTilePermission(): Boolean = hasPermission()

    private fun execTileCommand(cmd: Array<String>, timeoutMs: Long = 6_000L): String? {
        return execShellFresh(cmd, timeoutMs)
    }

    fun requestPermission(): Boolean {
        return RootAccessManager.hasRootAccess() ||
            RootAccessManager.requestAccess(timeoutMs = 5_000L).success
    }

    /** Runs a fresh argv-safe command as root. */
    fun execShellFresh(cmd: Array<String>, timeoutMs: Long = 6000L): String? {
        if (!RootAccessManager.hasRootAccess()) return null
        val result = RootAccessManager.runRoot(cmd, timeoutMs)
        if (!result.success) {
            Log.w(TAG, "KernelSU command ${cmd.firstOrNull()} failed: ${result.detail.take(240)}")
            return null
        }
        return result.detail
    }

    private fun ensureShell() {
        if (shellProc != null && shellIn != null && shellUsesRoot) return
        closeShell()
        if (RootAccessManager.hasRootAccess()) {
            try {
                val proc = RootAccessManager.openRootShell()
                shellProc = proc
                shellUsesRoot = true
                shellIn = PrintWriter(proc.outputStream, true)
                shellOut = BufferedReader(InputStreamReader(proc.inputStream))
                shellErr = BufferedReader(InputStreamReader(proc.errorStream))
                Log.d(TAG, "persistent KernelSU root shell started")
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to start KernelSU root shell", t)
                closeShell()
            }
            return
        }
    }

    fun execShell(cmd: String): Boolean {
        synchronized(shellLock) {
            ensureShell()
            val input = shellIn ?: return false
            try {
                input.println(cmd)
                input.flush()
                if (input.checkError()) {
                    Log.w(TAG, "shell pipe broken: $cmd")
                    closeShell()
                    return false
                }
                drainOutput()
                return true
            } catch (t: Throwable) {
                Log.w(TAG, "exec failed: $cmd", t)
                closeShell()
                return false
            }
        }
    }

    fun execShellCapture(cmd: String): String? {
        synchronized(shellLock) {
            ensureShell()
            val input = shellIn ?: return null
            val out = shellOut ?: return null
            try {
                val marker = "__NEMO_${System.nanoTime()}__"
                input.println("$cmd; echo $marker")
                input.flush()
                if (input.checkError()) {
                    Log.w(TAG, "capture pipe broken: $cmd")
                    closeShell()
                    return null
                }
                val sb = StringBuilder()
                val deadline = System.currentTimeMillis() + 5000L
                var completed = false
                while (System.currentTimeMillis() < deadline) {
                    if (!out.ready()) {
                        Thread.sleep(SHELL_CAPTURE_POLL_MS)
                        continue
                    }
                    val line = out.readLine() ?: break
                    if (line.contains(marker)) {
                        completed = true
                        break
                    }
                    sb.appendLine(line)
                }
                if (!completed) {
                    Log.w(TAG, "capture timed out before completion: $cmd")
                    return null
                }
                return sb.toString().trim()
            } catch (t: Throwable) {
                Log.w(TAG, "execCapture failed: $cmd", t)
                closeShell()
                return null
            }
        }
    }

    /** El binder de KernelSU ha muerto: descarta el shell persistente para
     *  no reutilizar un proceso sin vida y que se vuelva a crear limpio. */
    fun onBinderDead() {
        synchronized(shellLock) {
            closeShell()
        }
    }

    private fun drainOutput() {
        try {
            val o = shellOut ?: return
            while (o.ready()) o.readLine()
        } catch (_: Throwable) {}
    }

    private fun exec(cmd: String): Boolean = execShell(cmd)

    private fun closeShell() {
        try { shellProc?.destroy() } catch (_: Throwable) {}
        shellProc = null
        shellIn = null
        shellOut = null
        shellErr = null
        shellUsesRoot = false
    }

    fun pasteText(context: Context, @Suppress("UNUSED_PARAMETER") text: String): Boolean {
        if (!hasPermission()) return false
        return try {
            exec("input keyevent 279")
        } catch (t: Throwable) {
            Log.w(TAG, "KernelSU pasteText failed", t)
            false
        }
    }

    /** Escribe texto a un archivo vía KernelSU. Resetea el shell persistente
     *  (descarta colas viejas atascadas), encola la escritura del base64 en
     *  chunks, y confirma por polling con procesos FRESCOS independientes. */
    fun writeTextFile(path: String, content: String): Boolean {
        if (!hasPermission()) return false
        val expected = content.toByteArray(Charsets.UTF_8).size.toLong()
        synchronized(shellLock) {
            // Resetear: mata cualquier cola pendiente de shells anteriores.
            closeShell()
            ensureShell()
            val input = shellIn ?: return false
            val tmp = "$path.nemo.b64"
            val out = "$path.nemo.tmp"
            try {
                val b64 = android.util.Base64.encodeToString(
                    content.toByteArray(Charsets.UTF_8),
                    android.util.Base64.NO_WRAP
                )
                input.println("mkdir -p '${path.substringBeforeLast("/", "")}'")
                input.println("rm -f '$tmp' '$out' '$path'")
                input.flush()
                b64.chunked(65536).forEach { chunk ->
                    input.println("printf '%s' '$chunk' >> '$tmp'")
                }
                input.println("base64 -d '$tmp' > '$out'")
                input.println("mv -f '$out' '$path'")
                input.println("rm -f '$tmp' '$out'")
                input.flush()
                if (input.checkError()) {
                    Log.w(TAG, "writeTextFile pipe broken: $path")
                    closeShell()
                    return false
                }
            } catch (t: Throwable) {
                Log.w(TAG, "writeTextFile failed: $path", t)
                closeShell()
                return false
            }
        }
        // Polling en proceso fresco independiente (no usa el shell persistente).
        repeat(240) {
            Thread.sleep(500)
            val size = execShellFresh(arrayOf("stat", "-c", "%s", "--", path))?.trim()?.toLongOrNull()
            if (size != null && size == expected) {
                Log.d(TAG, "writeTextFile $path OK (${content.length}B)")
                return true
            }
        }
        Log.w(TAG, "writeTextFile $path: no se confirman los $expected bytes")
        return false
    }

    fun hideApp(packageName: String): Boolean {
        if (!hasTilePermission()) return false
        if (!PACKAGE_NAME.matches(packageName)) return false
        val imeState = rememberEnabledInputMethods(packageName)
        val result = runRootAction(arrayOf("package-hide", packageName), timeoutMs = 8_000L)
        if (!result.success) return false
        val hidden = result.detail.contains("__NEMO_ROOT_PACKAGE_HIDDEN__$packageName|1") && isAppHidden(packageName)
        if (hidden && imeState != null) {
            Thread.sleep(250L)
            val fallback = execShellFresh(arrayOf("settings", "get", "secure", "default_input_method"))
                ?.trim().orEmpty()
            RootAccessManager.saveHiddenImeState(packageName, imeState.copy(defaultAfterHide = fallback))
        }
        Log.d(TAG, "KernelSU module hide $packageName → ${result.detail} (confirmed=$hidden)")
        return hidden
    }

    fun unhideApp(packageName: String): Boolean {
        if (!hasTilePermission()) return false
        if (!PACKAGE_NAME.matches(packageName)) return false
        val initialState = getPackageStates(listOf(packageName))?.get(packageName) ?: return false
        val wasHidden = initialState.hidden
        val result = runRootAction(
            arrayOf("package-unhide", packageName, if (wasHidden) "1" else "0", if (initialState.disabled) "1" else "0"),
            timeoutMs = 8_000L
        )
        val commandConfirmed = result.success &&
            result.detail.contains("__NEMO_ROOT_PACKAGE_UNHIDDEN__$packageName|1")
        val unhidden = commandConfirmed && !isAppHidden(packageName)
        val enabled = unhidden
        val enabledConfirmed = enabled && getPackageStates(listOf(packageName))
            ?.get(packageName)?.disabled == false
        val inputMethodRestored = enabled && restoreInputMethodState(packageName)
        Log.d(TAG, "KernelSU module unhide $packageName → ${result.detail} (visible=$unhidden enabled=$enabledConfirmed ime=$inputMethodRestored)")
        return unhidden && enabledConfirmed && inputMethodRestored
    }

    /** Ensure a Fit3 dependency left disabled by an older build is usable on the tile's on path. */
    fun ensurePackageEnabled(packageName: String): Boolean {
        if (!hasPermission() || !PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("package-enable", packageName), timeoutMs = 8_000L)
        val enabled = result.success && result.detail.contains("__NEMO_ROOT_PACKAGE_ENABLED__$packageName|1")
        Log.i(TAG, "KernelSU module enable $packageName → ${result.detail} (confirmed=$enabled)")
        return enabled
    }

    /** Save enabled keyboard components before package hide can remove them from IME Manager. */
    private fun rememberEnabledInputMethods(packageName: String): RootAccessManager.HiddenImeState? {
        val available = execShellFresh(arrayOf(
            "cmd", "package", "query-services", "--brief", "--components", "-a", "android.view.InputMethod"
        )) ?: return null
        val enabled = execShellFresh(arrayOf("ime", "list", "-s")) ?: return null
        val components = available.lineSequence().map { it.trim().removeSuffix(":") }
            .filter { it.substringBefore('/') == packageName && COMPONENT_NAME.matches(it) }
            .filter { component -> enabled.lineSequence().any { it.trim().removeSuffix(":") == component } }
            .toSet()
        if (components.isEmpty()) return null
        val currentDefault = execShellFresh(arrayOf("settings", "get", "secure", "default_input_method"))
            ?.trim().orEmpty()
        val state = RootAccessManager.HiddenImeState(components, currentDefault, "")
        RootAccessManager.saveHiddenImeState(packageName, state)
        return state
    }

    /** Re-enable a keyboard hidden with its app, preserving the user's prior default choice. */
    private fun restoreInputMethodState(packageName: String): Boolean {
        val state = RootAccessManager.getHiddenImeState(packageName) ?: return true
        for (component in state.enabledComponents) {
            if (execShellFresh(arrayOf("ime", "enable", "--user", "0", component)) == null) {
                Log.e(TAG, "Could not re-enable keyboard input method $component")
                return false
            }
        }
        val enabled = execShellFresh(arrayOf("ime", "list", "-s")) ?: return false
        if (state.enabledComponents.any { component ->
                enabled.lineSequence().none { it.trim().removeSuffix(":") == component }
            }) return false

        val currentDefault = execShellFresh(arrayOf("settings", "get", "secure", "default_input_method"))
            ?.trim().orEmpty()
        if (state.defaultBeforeHide in state.enabledComponents &&
            currentDefault == state.defaultAfterHide) {
            if (execShellFresh(arrayOf("ime", "set", "--user", "0", state.defaultBeforeHide)) == null) {
                Log.e(TAG, "Could not restore default keyboard ${state.defaultBeforeHide}")
                return false
            }
            val restoredDefault = execShellFresh(arrayOf("settings", "get", "secure", "default_input_method"))
                ?.trim()
            if (restoredDefault != state.defaultBeforeHide) return false
        }
        RootAccessManager.clearHiddenImeState(packageName)
        return true
    }

    /** Clears ActivityManager's force-stop bit so system broadcasts can wake a package again. */
    fun unstopApp(packageName: String): Boolean {
        if (!hasTilePermission()) return false
        if (!PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("package-unstop", packageName), timeoutMs = 5_000L)
        val confirmed = result.success && result.detail.contains("__NEMO_ROOT_PACKAGE_UNSTOPPED__$packageName|1")
        Log.d(TAG, "KernelSU module unstop $packageName → ${result.detail}; confirmed=$confirmed")
        return confirmed
    }

    /**
     * Re-applies Health Connect permissions declared by an app through the
     * KernelSU shell. This is used for Samsung Health after its historical
     * disable/enable cycle revoked Health Connect access. The package remains
     * enabled now; the grants are only repaired if Android reports them absent.
     */
    fun ensureHealthConnectPermissions(packageName: String): Boolean {
        if (!hasPermission() || !PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("health-connect-grants", packageName), timeoutMs = 20_000L)
        val marker = result.detail.lineSequence()
            .firstOrNull { it.startsWith("__NEMO_ROOT_HEALTH_GRANTS__") }
        val fields = marker?.removePrefix("__NEMO_ROOT_HEALTH_GRANTS__")?.split('|', limit = 3)
        val requested = fields?.getOrNull(0)?.toIntOrNull() ?: 0
        val granted = fields?.getOrNull(1)?.toIntOrNull() ?: 0
        if (!result.success || requested == 0 || requested != granted) {
            Log.w(TAG, "Health Connect $packageName: $granted/$requested permisos concedidos; ${result.detail.take(240)}")
            return false
        }
        Log.i(TAG, "Health Connect $packageName: $granted/$requested permisos concedidos por KernelSU")

        // pm grant itself is silent. If Health Connect's permission page was
        // already left in front by an earlier/manual flow, dismiss it only
        // after the grants above have been verified, never before.
        return closeHealthConnectPermissionActivityIfForeground()
    }

    /** Samsung Fit3 receivers/services require privileged starts; Bluetooth state stays in Android. */
    fun requestFit3Capability(): String? = runFit3Action(arrayOf("fit3-capability"), "__NEMO_ROOT_FIT3_CAPABILITY__")

    fun requestFit3Link(connect: Boolean, address: String, callerPackage: String): String? {
        if (!Regex("(?i)^[0-9a-f]{2}(:[0-9a-f]{2}){5}$").matches(address) ||
            !PACKAGE_NAME.matches(callerPackage)) return null
        return runFit3Action(
            arrayOf("fit3-link", if (connect) "connect" else "disconnect", address, callerPackage),
            "__NEMO_ROOT_FIT3_LINK__"
        )
    }

    fun stopSamsungAccessory(context: Context): Boolean {
        synchronized(accessoryBindingLock) {
            accessoryServiceConnection?.let { connection ->
                runCatching { context.applicationContext.unbindService(connection) }
                    .onFailure { Log.w(TAG, "No se pudo soltar el enlace local a Samsung Accessory", it) }
                accessoryServiceConnection = null
            }
        }
        return runRootAction(arrayOf("fit3-accessory-stop"), timeoutMs = 8_000L).success
    }

    fun startSamsungAccessory(context: Context): String? {
        synchronized(accessoryBindingLock) {
            if (accessoryServiceConnection != null) return "Samsung Accessory already bound"
            val connected = java.util.concurrent.CountDownLatch(1)
            val binderReady = java.util.concurrent.atomic.AtomicBoolean(false)
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    binderReady.set(true)
                    Log.i(TAG, "Samsung Accessory bound: ${name.flattenToShortString()}")
                    connected.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    synchronized(accessoryBindingLock) {
                        if (accessoryServiceConnection === this) accessoryServiceConnection = null
                    }
                    Log.w(TAG, "Samsung Accessory binding disconnected: ${name.flattenToShortString()}")
                }

                override fun onBindingDied(name: ComponentName) {
                    onServiceDisconnected(name)
                }

                override fun onNullBinding(name: ComponentName) {
                    onServiceDisconnected(name)
                    connected.countDown()
                }
            }
            val intent = Intent("com.samsung.accessory.api.ISAGenFrameworkManager")
                .setClassName("com.samsung.accessory", "com.samsung.accessory.services.SAFrameworkService")
            val bound = try {
                context.applicationContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            } catch (t: Throwable) {
                Log.e(TAG, "Samsung Accessory bindService failed", t)
                false
            }
            if (!bound) {
                Log.e(TAG, "Samsung Accessory rejected the framework bind")
                return null
            }
            accessoryServiceConnection = connection
            val ready = try {
                connected.await(6, java.util.concurrent.TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
            if (!ready || !binderReady.get()) {
                runCatching { context.applicationContext.unbindService(connection) }
                if (accessoryServiceConnection === connection) accessoryServiceConnection = null
                Log.e(TAG, "Samsung Accessory did not confirm its framework binder")
                return null
            }
            return "Samsung Accessory framework bound"
        }
    }

    private fun runFit3Action(args: Array<String>, marker: String): String? {
        if (!hasPermission()) return null
        val result = runRootAction(args, timeoutMs = 10_000L)
        val markerOffset = result.detail.indexOf(marker)
        if (!result.success || markerOffset < 0) return null
        // am broadcast emits its completion on a second line. Preserve the
        // whole response so callers can distinguish dispatch from completion.
        return result.detail.substring(markerOffset + marker.length)
    }

    private fun closeHealthConnectPermissionActivityIfForeground(): Boolean {
        val activityDump = execShellFresh(
            arrayOf("dumpsys", "activity", "activities"), timeoutMs = 10_000L
        ) ?: return false
        val topComponent = Regex("(?m)^\\s*topResumedActivity=ActivityRecord\\{[^\\n]*?\\bu\\d+\\s+([^\\s}]+)")
            .find(activityDump)?.groupValues?.getOrNull(1).orEmpty()
        val topPackage = topComponent.substringBefore('/')
        if (topPackage != HEALTH_CONNECT_CONTROLLER_PACKAGE) return true

        execShellFresh(arrayOf("am", "force-stop", "--user", "0", HEALTH_CONNECT_CONTROLLER_PACKAGE), timeoutMs = 5_000L)
        val afterDump = execShellFresh(
            arrayOf("dumpsys", "activity", "activities"), timeoutMs = 10_000L
        ) ?: return false
        val stillForeground = Regex("(?m)^\\s*topResumedActivity=ActivityRecord\\{[^\\n]*?\\bu\\d+\\s+([^\\s}]+)")
            .find(afterDump)?.groupValues?.getOrNull(1)
            ?.substringBefore('/') == HEALTH_CONNECT_CONTROLLER_PACKAGE
        Log.i(TAG, "Health Connect permiso completo antes de cerrar actividad; pantalla al frente=${!stillForeground}")
        return !stillForeground
    }

    private const val HEALTH_CONNECT_CONTROLLER_PACKAGE = "com.google.android.healthconnect.controller"

    fun isAppHidden(packageName: String): Boolean {
        return getHiddenPackages(listOf(packageName))?.contains(packageName) ?: false
    }

    /** Returns hidden packages from a bounded set in one root process. */
    fun getHiddenPackages(packages: Collection<String>): Set<String>? {
        if (!hasTilePermission()) return null
        if (packages.any { !PACKAGE_NAME.matches(it) }) return null
        if (packages.isEmpty()) return emptySet()
        return getPackageStates(packages)?.filterValues { it.hidden }?.keys
    }

    /** Reads hidden and enabled state together so tiles need only one package query per app. */
    fun getPackageStates(packages: Collection<String>): Map<String, PackageState>? {
        if (!hasTilePermission()) return null
        if (packages.any { !PACKAGE_NAME.matches(it) }) return null
        if (packages.isEmpty()) return emptyMap()
        val result = runRootAction(arrayOf("package-state") + packages.distinct().toTypedArray(), timeoutMs = 12_000L)
        if (!result.success) return null
        return result.detail.lineSequence().mapNotNull { line ->
            if (!line.startsWith("__NEMO_ROOT_PACKAGE_STATE__")) return@mapNotNull null
            val fields = line.removePrefix("__NEMO_ROOT_PACKAGE_STATE__").split('|')
            if (fields.size != 6 || !PACKAGE_NAME.matches(fields[0])) return@mapNotNull null
            if (fields.drop(1).take(4).any { it !in setOf("0", "1") }) return@mapNotNull null
            val stopped = fields[5].toBooleanStrictOrNull()
            fields[0] to PackageState(
                installed = fields[1] == "1",
                hidden = fields[2] == "1",
                disabled = fields[3] == "1",
                suspended = fields[4] == "1",
                stopped = stopped
            )
        }.toMap()
    }

    /**
     * Toggle a tile's package group in one KernelSU process. This avoids starting
     * a separate su process for every pm hide/unhide/enable/unstop/force-stop
     * command. Return null for input-method packages so their special keyboard
     * preservation path continues to use hideApp/unhideApp.
     */
    fun togglePackagesFast(packages: Collection<String>): PackageToggleResult? =
        updatePackagesFast(packages, requestedFrozen = null)

    /** Restore Auto Freeze packages on wake in one short KernelSU invocation. */
    fun unfreezeAutoFreezeApps(packages: Collection<String>): Set<String>? {
        val startedAt = SystemClock.elapsedRealtime()
        val targets = packages.distinct()
        if (!hasTilePermission() || targets.isEmpty() || targets.any { !PACKAGE_NAME.matches(it) }) return null
        val result = updatePackagesFast(targets, requestedFrozen = false) ?: return null
        if (!result.states.keys.containsAll(targets)) {
            Log.w(TAG, "Root module wake restore omitted package states: expected=${targets.size} actual=${result.states.size}")
            return null
        }
        val failed = targets.filterTo(mutableSetOf()) { pkg ->
            val state = result.states[pkg]
            state == null || state.hidden || state.disabled || state.stopped != false
        }
        Log.i(TAG, "Root module restored ${targets.size - failed.size}/${targets.size} Auto Freeze apps in ${SystemClock.elapsedRealtime() - startedAt}ms; failed=$failed")
        return failed
    }

    /** Read the existing per-app background policy before Auto Freeze hides packages. */
    fun snapshotAutoFreezeBatteryPolicies(
        packages: Collection<String>
    ): Map<String, AutoFreezeBatteryPolicy>? {
        val targets = packages.distinct()
        if (!hasPermission() || targets.isEmpty() || targets.any { !PACKAGE_NAME.matches(it) }) return null
        val result = runRootAction(arrayOf("battery-snapshot") + targets.toTypedArray(), timeoutMs = 12_000L)
        if (!result.success) {
            Log.w(TAG, "Auto Freeze battery policy snapshot failed: ${result.detail.take(240)}")
            return null
        }
        val policies = result.detail.lineSequence().mapNotNull { line ->
            if (!line.startsWith("__NEMO_ROOT_BATTERY_SNAPSHOT__")) return@mapNotNull null
            val fields = line.removePrefix("__NEMO_ROOT_BATTERY_SNAPSHOT__").split('|')
            if (fields.size != 4 || !PACKAGE_NAME.matches(fields[0])) return@mapNotNull null
            val bucket = fields[3].toIntOrNull() ?: return@mapNotNull null
            if (fields[1] !in APP_OP_MODES || fields[2] !in APP_OP_MODES) return@mapNotNull null
            fields[0] to AutoFreezeBatteryPolicy(fields[1], fields[2], bucket)
        }.toMap()
        if (policies.size != targets.size) {
            Log.w(TAG, "Auto Freeze battery policy snapshot incomplete: ${policies.size}/${targets.size}")
            return null
        }
        Log.i(TAG, "Auto Freeze saved background policy for ${policies.size} apps")
        return policies
    }

    /** Restore the captured app-ops and standby bucket after the packages are visible again. */
    fun restoreAutoFreezeBatteryPolicies(
        policies: Map<String, AutoFreezeBatteryPolicy>
    ): Set<String> {
        if (policies.isEmpty()) return emptySet()
        if (!hasPermission() || policies.keys.any { !PACKAGE_NAME.matches(it) }) return policies.keys
        val entries = policies.map { (pkg, policy) ->
            "$pkg:${policy.runAnyInBackground}:${policy.runInBackground}:${policy.standbyBucket}"
        }
        val result = runRootAction(arrayOf("battery-restore") + entries.toTypedArray(), timeoutMs = 15_000L)
        if (!result.success) {
            Log.w(TAG, "Auto Freeze battery policy restore failed: ${result.detail.take(240)}")
            return policies.keys
        }
        val confirmed = result.detail.lineSequence().mapNotNull { line ->
            if (!line.startsWith("__NEMO_ROOT_BATTERY_RESTORE__")) return@mapNotNull null
            val fields = line.removePrefix("__NEMO_ROOT_BATTERY_RESTORE__").split('|', limit = 2)
            if (fields.size != 2 || !PACKAGE_NAME.matches(fields[0])) return@mapNotNull null
            fields[0] to (fields[1] == "1")
        }.toMap()
        val failed = policies.keys.filterTo(mutableSetOf()) { confirmed[it] != true }
        Log.i(TAG, "Auto Freeze restored background policy for ${policies.size - failed.size}/${policies.size} apps; failed=$failed")
        return failed
    }

    /** Apply one confirmed package-group state using one root shell process. */
    fun setPackagesFrozenFast(
        packages: Collection<String>,
        frozen: Boolean
    ): PackageToggleResult? = updatePackagesFast(packages, requestedFrozen = frozen)

    private fun updatePackagesFast(
        packages: Collection<String>,
        requestedFrozen: Boolean?
    ): PackageToggleResult? {
        val startedAt = SystemClock.elapsedRealtime()
        val targets = packages.distinct()
        if (!hasTilePermission() || targets.isEmpty() || targets.any { !PACKAGE_NAME.matches(it) }) {
            return null
        }

        if (requestedFrozen != true && targets.any { RootAccessManager.getHiddenImeState(it) != null }) {
            return null
        }

        // Keep this action in the KernelSU module so tile, freeze and unfreeze
        // operations share one root-owned implementation across app updates.
        val mode = when (requestedFrozen) {
            null -> "toggle"
            true -> "freeze"
            false -> "unfreeze"
        }
        val result = runRootAction(arrayOf("packages", mode) + targets.toTypedArray(), timeoutMs = 20_000L)
        if (!result.success) {
            Log.w(TAG, "Root module package update failed after ${SystemClock.elapsedRealtime() - startedAt} ms: ${result.detail.take(240)}")
            return null
        }
        val output = result.detail
        output.lineSequence().firstOrNull { it.startsWith("__NEMO_IME_SKIP__") }?.let { line ->
            Log.i(TAG, "Skipping fast freeze for active input method ${line.removePrefix("__NEMO_IME_SKIP__")}; using IME-preserving path")
            return null
        }
        val actionLine = output.lineSequence().firstOrNull { it.startsWith("__NEMO_ACTION__") }
            ?: run {
                Log.w(TAG, "Fast package batch returned no action marker: ${output.take(240)}")
                return null
            }
        val action = actionLine.removePrefix("__NEMO_ACTION__").split('|')
        val frozen = when (action.getOrNull(0)) {
            "1", "true" -> true
            "0", "false" -> false
            else -> return null
        }
        val operationOk = action.getOrNull(1) == "1"
        val states = output.lineSequence().mapNotNull { line ->
            if (!line.startsWith("__NEMO_STATE__")) return@mapNotNull null
            val fields = line.removePrefix("__NEMO_STATE__").split('|')
            if (fields.size != 4 || !PACKAGE_NAME.matches(fields[0])) return@mapNotNull null
            fields[0] to PackageState(
                hidden = fields[1] == "1",
                disabled = fields[2] == "1",
                stopped = fields[3].toBooleanStrictOrNull()
            )
        }.toMap()
        if (states.isEmpty()) {
            Log.w(TAG, "Fast package batch returned no per-package state markers: ${output.take(240)}")
            return null
        }
        val stateConfirmed = if (frozen) {
            states.values.all { it.hidden }
        } else {
            states.values.all { !it.hidden && !it.disabled && it.stopped == false }
        }
        if (!operationOk || !stateConfirmed) {
            Log.w(TAG, "Fast tile package update not fully confirmed after ${SystemClock.elapsedRealtime() - startedAt} ms: frozen=$frozen ok=$operationOk states=$states")
            return null
        }
        Log.i(TAG, "Fast tile package update confirmed: frozen=$frozen packages=${states.size} elapsed=${SystemClock.elapsedRealtime() - startedAt}ms")
        return PackageToggleResult(frozen, states)
    }

    /** Returns which of [packages] are still hidden after a hide/unhide action. */
    fun stillHidden(packages: Collection<String>): Set<String> {
        if (packages.isEmpty()) return emptySet()
        if (!hasPermission()) return emptySet()
        return getHiddenPackages(packages)?.intersect(packages.toSet()).orEmpty()
    }

    private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
    private val COMPONENT_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/[A-Za-z0-9_.$]+")

    fun stopApp(packageName: String): Boolean {
        if (!hasPermission() || !PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("package-stop", packageName), timeoutMs = 6_000L)
        return result.success && result.detail.contains("__NEMO_ROOT_PACKAGE_STOP__$packageName|")
    }

    /** Queries ActivityManager's live service records through KernelSU shell. */
    fun getRunningServices(): List<RunningService> {
        if (!hasPermission()) return emptyList()
        val output = execShellFresh(arrayOf("dumpsys", "activity", "services"), timeoutMs = 12_000L)
            ?: return emptyList()
        val result = linkedMapOf<String, RunningService>()
        val record = Regex("(?m)^\\s*\\*?\\s*ServiceRecord\\{[^\\n]*?\\bu\\d+\\s+([A-Za-z0-9_.]+/[^\\s}]+)")
        val matches = record.findAll(output).toList()
        matches.forEachIndexed { index, match ->
            val raw = match.groupValues[1]
            val pkg = raw.substringBefore('/')
            val cls = raw.substringAfter('/')
            val component = "$pkg/$cls"
            val blockEnd = matches.getOrNull(index + 1)?.range?.first ?: output.length
            val block = output.substring(match.range.first, blockEnd)
            val bound = Regex("\\bhasBound=true\\b").containsMatchIn(block)
            if (pkg != "android" && pkg != "com.nemotron.core" && pkg != "com.nemotron.voiceime2") {
                result.putIfAbsent(component, RunningService(component, pkg, bound))
            }
        }
        return result.values.sortedBy { it.component }
    }

    /** Stops only the selected service component; it does not force-stop its package. */
    fun stopService(component: String): Boolean {
        if (!hasPermission() || !component.matches(Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+"))) return false
        val result = runRootAction(arrayOf("service-stop", component), timeoutMs = 8_000L)
        if (!result.success) return false
        val out = result.detail
        val accepted = out.contains("Stopping service:") && !out.contains("Error", ignoreCase = true)
        Log.i(TAG, "stopservice $component → $out (accepted=$accepted)")
        return accepted
    }

    /** Stops a batch of selected components and verifies the result in one system snapshot. */
    fun stopServices(components: Collection<String>): Map<String, Boolean> {
        if (components.isEmpty()) return emptyMap()
        val before = getRunningServices().associateBy { it.component }
        val accepted = components.associateWith { component ->
            if (before[component]?.bound == true) {
                Log.w(TAG, "Not stopping bound service $component; Android still has active clients")
                false
            } else stopService(component)
        }
        val active = getRunningServices().mapTo(mutableSetOf()) { it.component }
        return accepted.mapValues { (component, commandAccepted) ->
            val stopped = commandAccepted && component !in active
            Log.i(TAG, "screen-off service $component stopped=$stopped stillRunning=${component in active}")
            stopped
        }
    }

    /** Returns the package currently holding Android's default assistant role. */
    fun getDefaultAssistantPackage(): String? {
        if (!hasPermission()) return null
        val result = runRootAction(arrayOf("assistant-get"), timeoutMs = 8_000L)
        if (!result.success) return null
        return result.detail.lineSequence()
            .firstOrNull { it.startsWith("__NEMO_ROOT_ASSISTANT__") }
            ?.removePrefix("__NEMO_ROOT_ASSISTANT__")
            ?.takeIf { PACKAGE_NAME.matches(it) }
    }

    /** Ask the system role manager (through KernelSU's shell identity) to switch assistant. */
    fun setDefaultAssistantPackage(packageName: String): Boolean {
        if (!hasPermission() || packageName !in setOf(GEMINI_PACKAGE, TOOTSIE_PACKAGE)) return false
        val result = runRootAction(arrayOf("assistant-set", packageName), timeoutMs = 8_000L)
        if (!result.success || !result.detail.contains("__NEMO_ROOT_ASSISTANT_SET__$packageName")) {
            Log.w(TAG, "Could not set assistant role to $packageName: ${result.detail}")
            return false
        }
        // The role command waits for its callback, but allow vendor settings a
        // moment to reflect the new holder before the tile refreshes its label.
        Thread.sleep(250)
        return getDefaultAssistantPackage() == packageName
    }

    /** Apaga y bloquea la pantalla (equivale a pulsar el botón de encendido). */
    fun lockScreen(): Boolean {
        if (!hasPermission()) return false
        return runRootAction(arrayOf("lock-screen"), timeoutMs = 5_000L).success
    }

    /** Desactiva el modo No Molestar (vuelve al filtro "todos"). */
    fun disableDnd(): Boolean {
        if (!hasPermission()) return false
        return runRootAction(arrayOf("dnd-off"), timeoutMs = 5_000L).success
    }

    /** Module snapshots the pre-workout setting once and suppresses power saver while needed. */
    fun beginWorkoutPowerSaver(): Boolean? {
        if (!hasPermission()) return null
        val result = runRootAction(arrayOf("workout-power-start"), timeoutMs = 5_000L)
        if (!result.success) return null
        return when (result.detail.lineSequence()
            .firstOrNull { it.startsWith("__NEMO_ROOT_WORKOUT_POWER_START__") }
            ?.removePrefix("__NEMO_ROOT_WORKOUT_POWER_START__")) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    /** Restores only an originally-on saver; a legacy app preference covers an in-flight upgrade. */
    fun finishWorkoutPowerSaver(legacyRestoreWasOn: Boolean): Boolean {
        if (!hasPermission()) return false
        val result = runRootAction(
            arrayOf("workout-power-end", if (legacyRestoreWasOn) "1" else "0"), timeoutMs = 5_000L
        )
        return result.success && result.detail.lineSequence().any {
            it == "__NEMO_ROOT_WORKOUT_POWER_END__0" || it == "__NEMO_ROOT_WORKOUT_POWER_END__1"
        }
    }

    fun setNotificationListener(component: String, enabled: Boolean, userId: Int? = null): Boolean {
        if (!hasPermission() || !component.matches(COMPONENT_NAME) || userId?.let { it < 0 } == true) return false
        val args = buildList {
            add("notification-listener")
            add(component)
            add(if (enabled) "enable" else "disable")
            userId?.let { add(it.toString()) }
        }.toTypedArray()
        val result = runRootAction(args, timeoutMs = 8_000L)
        val fields = result.detail.lineSequence()
            .firstOrNull { it.startsWith("__NEMO_ROOT_NOTIFICATION_LISTENER__") }
            ?.removePrefix("__NEMO_ROOT_NOTIFICATION_LISTENER__")?.split('|')
        return result.success && fields?.size == 2 && fields[0] == "0" &&
            fields[1] == if (enabled) "1" else "0"
    }

    /** Verifica si el NFC está encendido. */
    fun isNfcEnabled(): Boolean {
        if (!hasPermission()) return false
        val result = runRootAction(arrayOf("nfc-get"), timeoutMs = 5_000L)
        return result.success && result.detail.contains("__NEMO_ROOT_NFC__on")
    }

    /** Enciende/apaga el NFC. */
    fun setNfcEnabled(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        // Samsung's cmd nfc supports a persistent disable mode. Without it,
        // NFC can come back enabled at the next boot even though the user
        // explicitly switched the Wallet tile off.
        val result = runRootAction(arrayOf("nfc-set", if (enabled) "1" else "0"), timeoutMs = 6_000L)
        return result.success && result.detail.contains("__NEMO_ROOT_NFC__${if (enabled) "on" else "off"}")
    }

    /** Verifica si la app tiene un proceso corriendo. */
    fun isProcessRunning(packageName: String): Boolean {
        if (!hasPermission() || !PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("process-running", packageName), timeoutMs = 5_000L)
        if (!result.success) return false
        return result.detail.lineSequence()
            .firstOrNull { it.startsWith("__NEMO_ROOT_PROCESS__$packageName|") }
            ?.substringAfter('|')?.isNotBlank() == true
    }

    /** True si Android Auto está activo (proyección al coche). Los procesos de
     *  Android Auto llevan sufijo (:car, :shared, ...) y el proceso base no
     *  siempre existe, por eso se listan las variantes más comunes. */
    fun isAndroidAutoActive(): Boolean {
        if (!hasPermission()) return false
        val result = runRootAction(arrayOf("android-auto-active"), timeoutMs = 5_000L)
        if (!result.success) return false
        return result.detail.lineSequence()
            .firstOrNull { it.startsWith("__NEMO_ROOT_ANDROID_AUTO__") }
            ?.removePrefix("__NEMO_ROOT_ANDROID_AUTO__")?.isNotBlank() == true
    }

    /** Activa/desactiva el gesto Samsung «Doble toque para encender pantalla». */
    fun setDoubleTapToWake(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        val ok = runRootAction(arrayOf("double-tap", "wake", if (enabled) "1" else "0")).success
        Log.i(TAG, "double tap to wake → $enabled")
        return ok
    }

    /** Activa/desactiva el gesto Samsung «Doble toque para apagar pantalla». */
    fun setDoubleTapToSleep(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        val ok = runRootAction(arrayOf("double-tap", "sleep", if (enabled) "1" else "0")).success
        Log.i(TAG, "double tap to sleep → $enabled")
        return ok
    }

    /** Apply the five system switches coupled to Android Auto in one su process. */
    fun setAndroidAutoTileOptions(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        val startedAt = SystemClock.elapsedRealtime()
        val result = runRootAction(arrayOf("android-auto-options", if (enabled) "on" else "off"), timeoutMs = 8_000L)
        val marker = result.detail.lineSequence().firstOrNull { it.startsWith("__NEMO_ROOT_AA_OPTIONS__") }
        val statuses = marker?.removePrefix("__NEMO_ROOT_AA_OPTIONS__")?.split('|')
        val applied = result.success && statuses?.let { values ->
            values.size == 5 && values.all { it == "0" }
        } == true
        Log.i(TAG, "Android Auto options enabled=$enabled applied=$applied statuses=${statuses ?: "missing"} elapsed=${SystemClock.elapsedRealtime() - startedAt}ms")
        return applied
    }

    fun setBluetoothEnabled(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        val expected = if (enabled) "1" else "0"
        val result = runRootAction(arrayOf("bluetooth-set", expected), timeoutMs = 8_000L)
        return result.success && result.detail.lineSequence()
            .any { it == "__NEMO_ROOT_BLUETOOTH_SET__$expected" }
    }

    fun setLocationEnabled(enabled: Boolean): Boolean = setDeviceSetting("location", enabled)

    fun setMobileDataEnabled(enabled: Boolean): Boolean = setDeviceSetting("mobile-data", enabled)

    fun setWifiEnabled(enabled: Boolean): Boolean = setDeviceSetting("wifi", enabled)

    private fun setDeviceSetting(name: String, enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        return runRootAction(arrayOf("device-setting", name, if (enabled) "1" else "0"), timeoutMs = 8_000L).success
    }

    fun grantExactAlarmPermission(packageName: String): Boolean {
        if (!hasPermission() || !PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("exact-alarm", packageName), timeoutMs = 6_000L)
        return result.success && result.detail.lineSequence()
            .any { it == "__NEMO_ROOT_EXACT_ALARM__$packageName" }
    }

    /** Enable Bluetooth for Galaxy Wearable in one root process, only if off. */
    fun ensureBluetoothEnabled(): Boolean {
        if (!hasPermission()) return false
        val startedAt = SystemClock.elapsedRealtime()
        val result = runRootAction(arrayOf("bluetooth-ensure"), timeoutMs = 5_000L)
        val applied = result.success && result.detail.lineSequence().any { it == "__NEMO_ROOT_WEAR_BT_OK__" }
        Log.i(TAG, "Galaxy Wearable Bluetooth ensure applied=$applied elapsed=${SystemClock.elapsedRealtime() - startedAt}ms")
        return applied
    }

    /** Lee el estado del modo avión. */
    fun isAirplaneModeOn(): Boolean? {
        if (!hasPermission()) return null
        val result = runRootAction(arrayOf("airplane-get"), timeoutMs = 5_000L)
        if (!result.success) return null
        return when (result.detail.trim()) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    /** Cambia el modo avión usando el comando soportado por ConnectivityService. */
    fun setAirplaneMode(enabled: Boolean): Boolean {
        if (!hasPermission()) return false
        return runRootAction(arrayOf("airplane-set", if (enabled) "on" else "off"), timeoutMs = 8_000L).success
    }

    /** Lanza la app como si fuera del home screen. */
    fun launchApp(packageName: String): Boolean {
        if (!hasPermission()) return false
        return execShell("monkey -p $packageName -c android.intent.category.LAUNCHER 1")
    }

    /** Lanza una actividad concreta de la app. */
    fun launchApp(packageName: String, activity: String): Boolean {
        if (!hasPermission()) return false
        return execShell("am start -n $packageName/$activity")
    }

    /** Exime a [packageName] de doze para que Samsung no congele su proceso. */
    fun exemptFromDoze(packageName: String): Boolean {
        if (!hasPermission() || !PACKAGE_NAME.matches(packageName)) return false
        val result = runRootAction(arrayOf("doze-exempt", packageName), timeoutMs = 8_000L)
        val out = result.detail
        Log.d(TAG, "doze whitelist $packageName → $out")
        return result.success && out.contains("__NEMO_ROOT_DOZE_EXEMPT__$packageName|")
    }

    /** Fuerza doze profundo de inmediato (con pantalla apagada). */
    fun forceIdle(): Boolean {
        if (!hasPermission()) return false
        val result = runRootAction(arrayOf("doze-force"), timeoutMs = 8_000L)
        if (!result.success) return false
        val out = result.detail
        Log.d(TAG, "force-idle → $out")
        return out.contains("__NEMO_ROOT_DOZE_FORCE__") && out.contains("forced", ignoreCase = true)
    }

    /** Revierte el doze forzado. */
    fun unforceIdle(): Boolean {
        if (!hasPermission()) return false
        val result = runRootAction(arrayOf("doze-unforce"), timeoutMs = 8_000L)
        if (!result.success) return false
        Log.d(TAG, "unforce-idle completed by KernelSU module")
        return true
    }

}
