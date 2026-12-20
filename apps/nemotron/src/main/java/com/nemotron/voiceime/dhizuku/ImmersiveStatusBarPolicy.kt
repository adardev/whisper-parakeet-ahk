package com.nemotron.voiceime.dhizuku

import android.content.Context

/** Hide status bars system-wide; patched One UI Home shows it only on the normal home screen. */
object ImmersiveStatusBarPolicy {
    const val POLICY_CONTROL = "policy_control"
    const val ENABLED_VALUE = "immersive.status=apps"
    const val HOME_VISIBLE_VALUE = "immersive.status=apps,-com.sec.android.app.launcher"

    private const val ROOT_POLICY_SCRIPT = "/data/adb/modules/nemotron-session-patches/immersive-status-policy.sh"

    fun readCurrent(): String? {
        if (!RootShellManager.hasPermission()) return null
        return RootShellManager.execShellFresh(
            arrayOf("settings", "get", "global", POLICY_CONTROL)
        )?.trim()
    }

    fun isEnabled(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        val current = readCurrent()
        return current == ENABLED_VALUE || current == HOME_VISIBLE_VALUE
    }

    /** Delegates policy state and reboot persistence to the KernelSU module. */
    fun setEnabled(@Suppress("UNUSED_PARAMETER") context: Context, enabled: Boolean): Boolean {
        if (!RootShellManager.hasPermission()) return false
        val action = if (enabled) "enable" else "disable"
        val result = RootShellManager.execShellFresh(arrayOf("sh", ROOT_POLICY_SCRIPT, action)) ?: return false
        return if (enabled) result.lineSequence().any { it.trim() == "immersive_policy_enabled" }
        else result.lineSequence().any { it.trim().startsWith("immersive_policy_disabled") }
    }
}
