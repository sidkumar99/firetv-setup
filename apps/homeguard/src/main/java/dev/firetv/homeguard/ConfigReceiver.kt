package dev.firetv.homeguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** adb-only configuration: target launcher component, debug logging and remote key remaps. */
class ConfigReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val target = intent.getStringExtra("target")
        val debug = if (intent.hasExtra("debug")) intent.getBooleanExtra("debug", false) else null
        val unmap = if (intent.hasExtra("unmap")) intent.getIntExtra("unmap", -1) else null
        Config.update(context, target, debug, intent.getStringExtra("map"), unmap)
        val mappings = context.getSharedPreferences("config", Context.MODE_PRIVATE).all.filterKeys { it.startsWith("key_") }
        Log.i(GuardService.TAG, "config: target=${Config.target(context).flattenToShortString()} debug=${Config.debug(context)} keys=$mappings")
    }
}
