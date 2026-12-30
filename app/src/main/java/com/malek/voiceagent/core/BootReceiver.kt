package com.malek.voiceagent.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.malek.voiceagent.voice.WakeWordService

/** Restarts the wake word listener after a reboot if the user enabled it. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val enabled = try {
            SettingsStore(context).settings.value.wakeWordEnabled
        } catch (e: Exception) {
            false
        }
        if (enabled) WakeWordService.start(context)
    }
}
