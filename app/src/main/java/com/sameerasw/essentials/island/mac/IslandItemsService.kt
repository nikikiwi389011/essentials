package com.sameerasw.essentials.island.mac

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import org.json.JSONObject

/**
 * Lets AirSync read the Island's items, after "Show Island on Mac" is turned on there. The manifest limits
 * it to apps with the Essentials and AirSync signature permission.
 */
class IslandItemsService : Service() {
    private val messenger = Messenger(
        Handler(Looper.getMainLooper()) { message ->
            when (message.what) {
                MSG_REGISTER -> message.replyTo?.let(IslandMacBridge::connect)
                MSG_ACTION -> message.data?.getString(KEY_JSON)
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
                    ?.let(IslandMacBridge::onAction)
            }
            true
        },
    )

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onUnbind(intent: Intent): Boolean {
        IslandMacBridge.disconnect()
        return false
    }

    // Shared with EssentialsIslandLink in AirSync.
    internal companion object {
        const val MSG_REGISTER = 1
        const val MSG_ACTION = 2
        const val KEY_JSON = "json"
    }
}
