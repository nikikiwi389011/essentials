package com.sameerasw.essentials.island.mac

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Base64
import android.util.Log
import com.sameerasw.essentials.island.model.IslandItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.WeakHashMap

/**
 * Gives the Island's items to AirSync, which shows them on the Mac, and runs the buttons pressed there.
 * AirSync connects through [IslandItemsService]. Messages are JSON:
 * - to AirSync: `icon` (a PNG, again only after items without it) and `items` (everything shown now)
 * - from AirSync: an action, with the item's id and the index and title of its button
 *
 * Nothing is prepared while AirSync isn't connected. Main thread only.
 */
object IslandMacBridge {
    private const val TAG = "IslandMacBridge"
    private const val VERSION = 1
    private const val ICON_PX = 96

    private class Client(val messenger: Messenger) {
        val sentIcons = HashSet<String>()
        var lastItems: String? = null
    }

    private class Icon(val id: String, val png: String)

    private val byPlugin = LinkedHashMap<String, List<MacItem>>()
    private val icons = WeakHashMap<Bitmap, Icon>()
    private var client: Client? = null

    internal fun connect(messenger: Messenger) {
        client = Client(messenger)
        push()
    }

    internal fun disconnect() {
        client = null
    }

    internal fun onAction(json: JSONObject) {
        val id = json.optString("id")
        val title = json.optString("title")
        val index = json.optInt("action", -1)
        // The title must still match: a button can change (Pause, Resume) while the press is on its way.
        val action = byPlugin.values.flatten().firstOrNull { it.id == id }?.actions?.getOrNull(index)
        if (action?.title == title) runCatching { action.run() }.onFailure { Log.w(TAG, "Action failed", it) }
    }

    /** Called with every set of items an Island plugin publishes. */
    fun onItems(pluginId: String, items: List<IslandItem>) = set(pluginId, items.flatMap { it.macItems })

    /** Ringing alarms and timers, which the Mac also shows if the phone leaves them to the clock app. */
    fun onRinging(items: List<MacItem>) = set("ringing", items)

    private fun set(pluginId: String, next: List<MacItem>) {
        if (next.isEmpty() && pluginId !in byPlugin) return
        if (next.isEmpty()) byPlugin.remove(pluginId) else byPlugin[pluginId] = next
        push()
    }

    /** The Island stopped, so nothing is shown any more. */
    fun clear() {
        if (byPlugin.isEmpty()) return
        byPlugin.clear()
        push()
    }

    private fun push() {
        val client = client ?: return
        val used = LinkedHashMap<String, Icon>()
        val list = JSONArray()
        byPlugin.values.flatten().sortedBy { it.kind.ordinal }.forEach { list.put(json(it, used)) }
        val items = list.toString()
        if (client.lastItems == items) return
        try {
            used.values.filter { client.sentIcons.add(it.id) }.forEach {
                client.send(JSONObject().put("type", "icon").put("id", it.id).put("png", it.png))
            }
            // `now` lets the Mac correct for a clock that differs from the phone's.
            client.send(
                JSONObject().put("type", "items").put("v", VERSION).put("now", System.currentTimeMillis()).put("items", list),
            )
            client.lastItems = items
            // The Mac drops the ones it no longer needs too.
            client.sentIcons.retainAll(used.keys)
        } catch (e: RemoteException) {
            Log.w(TAG, "AirSync is gone", e)
            this.client = null
        }
    }

    private fun Client.send(json: JSONObject) {
        val message = Message.obtain()
        message.data = Bundle().apply { putString(IslandItemsService.KEY_JSON, json.toString()) }
        messenger.send(message)
    }

    private fun json(item: MacItem, used: MutableMap<String, Icon>): JSONObject {
        fun iconId(bitmap: Bitmap?): String? = bitmap?.let(::icon)?.also { used[it.id] = it }?.id
        return JSONObject().apply {
            put("id", item.id)
            put("kind", item.kind.id)
            put("title", item.title)
            putOpt("text", item.text?.takeIf { it.isNotBlank() })
            putOpt("value", item.value?.takeIf { it.isNotBlank() })
            putOpt("app", item.app)
            putOpt("package", item.packageName)
            putOpt("icon", iconId(item.icon))
            put("glyph", item.iconIsGlyph)
            putOpt("titleIcon", iconId(item.titleIcon))
            putOpt("badge", iconId(item.textBadge))
            putOpt("appIcon", iconId(item.appIcon))
            putOpt("overline", item.overline)
            putOpt("bar", iconId(item.bar))
            putOpt("footStart", item.footStart)
            putOpt("footEnd", item.footEnd)
            item.progress?.let { put("progress", it.coerceIn(0f, 1f).toDouble()) }
            put("indeterminate", item.indeterminate)
            if (item.segments.isNotEmpty()) {
                put("segments", JSONArray().apply {
                    item.segments.forEach { s ->
                        put(JSONObject().put("start", s.start.toDouble()).put("end", s.end.toDouble()).apply {
                            s.color?.let { put("color", it and 0xFFFFFF) }
                        })
                    }
                })
            }
            item.timer?.let {
                put("timer", JSONObject().apply {
                    put("countDown", it.countDown)
                    put("running", it.running)
                    // Apps recompute this on every update; without rounding, jitter would look like a change.
                    if (it.running) put("base", (it.base + 50L) / 100L * 100L) else put("frozen", it.frozenMillis)
                })
            }
            putOpt("at", item.at)
            putOpt("until", item.until)
            put("ringing", item.ringing)
            if (item.alerts > 0) put("alerts", item.alerts)
            put("actions", JSONArray(item.actions.map { it.title }))
        }
    }

    private fun icon(bitmap: Bitmap): Icon? {
        icons[bitmap]?.let { return it }
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        return try {
            val soft = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
            // Limit the height only, so wide badges stay readable.
            val scaled = if (soft.height <= ICON_PX) soft else {
                Bitmap.createScaledBitmap(soft, (soft.width * ICON_PX / soft.height).coerceAtLeast(1), ICON_PX, true)
            }
            val png = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val id = MessageDigest.getInstance("SHA-256").digest(png).take(8).joinToString("") { "%02x".format(it) }
            Icon(id, Base64.encodeToString(png, Base64.NO_WRAP)).also { icons[bitmap] = it }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't encode an icon", e)
            null
        }
    }
}
