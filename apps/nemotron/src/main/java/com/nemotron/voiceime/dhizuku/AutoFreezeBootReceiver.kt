package com.nemotron.voiceime.dhizuku

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.nemotron.voiceime.data.SecureStore
import com.nemotron.voiceime.ui.AutoFreezeScheduler

class AutoFreezeBootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!SecureStore.isAutoFreezeEnabled(ctx)) return

        when (intent.action) {
            Intent.ACTION_USER_PRESENT -> {
                // SCREEN_ON is only delivered to the runtime receiver. Deep
                // Doze can kill Nemotron's process and unregister that receiver,
                // so USER_PRESENT must cold-start an independent recovery path.
                Log.i("AutoFreezeBoot", "Unlock detected; restoring auto-freeze apps")
                val runtimeReceiverWasRunning = AutoFreezeScheduler.isRunning()
                if (!runtimeReceiverWasRunning) {
                    AutoFreezeScheduler.start(ctx)
                    val pending = goAsync()
                    AutoFreezeScreenReceiver().recover(ctx) {
                        pending.finish()
                    }
                } else {
                    // The live runtime receiver already handled SCREEN_ON.
                    // Avoid a second root batch racing its battery-policy restore.
                    Log.d("AutoFreezeBoot", "Runtime wake restore already owns this unlock")
                }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Log.d("AutoFreezeBoot", "Auto-freeze enabled, registering receiver")
                AutoFreezeScheduler.start(ctx)
            }
        }
    }
}
