package com.rokid.style.govee

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Prefs(context).serviceEnabled) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, GoveeService::class.java).apply { action = GoveeService.ACTION_START }
            )
        }
    }
}
