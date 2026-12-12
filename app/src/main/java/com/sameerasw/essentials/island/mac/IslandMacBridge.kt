package com.sameerasw.essentials.island.mac

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Base64
import android.util.Log
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.island.model.IslandItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Sends Island items to AirSync on the Mac, and runs the buttons pressed there.
 *
 * The Mac connects to a local socket through the ADB connection AirSync already has. Only ADB (the shell
 * user) is let in, so other apps on the phone can't read the items. Messages are JSON, one per line:
 * - phone to Mac: `icon` (a PNG, once per connection), `items` (everything shown now) and `status`
 *   (Do Not Disturb, liked songs, whether the phone is ringing), and `volume` after the Mac changes it
 * - Mac to phone: `action` (an item id and the index of its button), `like`, `ring` and `volume`
 *
 * Nothing runs while no Mac is connected, apart from a thread waiting for one.
 */
object IslandMacBridge {
    const val SOCKET_NAME = "essentials_island"
    private const val TAG = "IslandMacBridge"
    private const val VERSION = 1
    private const val SHELL_UID = 2000
    private const val ICON_PX = 96

    private val main = Handler(Looper.getMainLooper())

    private class Client(val socket: LocalSocket) {
        val out: OutputStream = socket.outputStream
        val sentIcons = HashSet<String>()
        var lastItems: String? = null
        var lastStatus: String? = null
    }

    private class Icon(val id: String, val png: String)

    // Main thread only.
    private val byPlugin = LinkedHashMap<String, List<MacItem>>()
    private val icons = WeakHashMap<Bitmap, Icon>()
    private var status: MacStatus? = null
    private var finder: PhoneFinder? = null
    private var audio: AudioManager? = null

    private val clients = ArrayList<Client>()
    private var server: LocalServerSocket? = null
    private var writer: ExecutorService? = null

    /** Opens or closes the socket to match the setting. Main thread. */
    fun sync(context: Context, settings: SettingsRepository) {
        if (settings.isIslandMacEnabled()) start(context.applicationContext) else stop()
    }

    private fun start(context: Context) {
        if (server != null) return
        val socket = try {
            LocalServerSocket(SOCKET_NAME)
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't open the socket", e)
            return
        }
        server = socket
        status = MacStatus(context, main, ::pushStatus)
        finder = PhoneFinder(context, main, ::pushStatus)
        audio = context.getSystemService(AudioManager::class.java)
        writer = Executors.newSingleThreadExecutor()
        thread(name = "IslandMacBridge", isDaemon = true) {
            while (true) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                val uid = runCatching { client.peerCredentials.uid }.getOrDefault(-1)
                if (uid != SHELL_UID && uid != Process.ROOT_UID) {
                    Log.w(TAG, "Refused a connection from uid $uid")
                    runCatching { client.close() }
                    continue
                }
                serve(Client(client))
            }
        }
    }

    fun stop() {
        val socket = server ?: return
        server = null
        // close() alone doesn't wake a thread blocked in accept().
        runCatching { android.system.Os.shutdown(socket.fileDescriptor, android.system.OsConstants.SHUT_RDWR) }
        runCatching { socket.close() }
        synchronized(clients) { clients.toList() }.forEach(::drop)
        finder?.stop()
        finder = null
        audio = null
        status?.stop()
        status = null
        writer?.shutdown()
        writer = null
    }

    private fun serve(client: Client) {
        synchronized(clients) { clients += client }
        main.post {
            status?.start()
            push()
            pushStatus()
        }
        thread(name = "IslandMacBridge-read", isDaemon = true) {
            try {
                client.socket.inputStream.bufferedReader().forEachLine(::onMessage)
            } catch (_: IOException) {
            }
            drop(client)
        }
    }

    private fun drop(client: Client) {
        synchronized(clients) { clients -= client }
        runCatching { client.socket.shutdownInput() }
        runCatching { client.socket.close() }
        main.post { if (synchronized(clients) { clients.isEmpty() }) status?.stop() }
    }

    private fun onMessage(line: String) {
        val json = runCatching { JSONObject(line) }.getOrNull() ?: return
        when (json.optString("type")) {
            "action" -> onAction(json)
            "like" -> main.post { status?.setLiked(json.optString("package"), json.optString("title"), json.optBoolean("liked")) }
            "ring" -> main.post { if (json.optBoolean("on")) finder?.start() else finder?.stop() }
            "volume" -> main.post { changeVolume(json.optString("change")) }
        }
    }

    private fun changeVolume(change: String) {
        val direction = when (change) {
            "up" -> AudioManager.ADJUST_RAISE
            "down" -> AudioManager.ADJUST_LOWER
            "mute" -> AudioManager.ADJUST_TOGGLE_MUTE
            else -> return
        }
        runCatching { audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI) }
            .onFailure { Log.w(TAG, "Couldn't change the volume", it) }
        // Muting takes effect a moment later.
        main.postDelayed(::sendVolume, 50)
    }

    private fun sendVolume() {
        val audio = audio ?: return
        val writer = writer ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val json = JSONObject()
            .put("type", "volume")
            .put("level", audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
            .put("muted", audio.isStreamMute(AudioManager.STREAM_MUSIC))
        val connected = synchronized(clients) { clients.toList() }
        writer.execute {
            connected.forEach { client ->
                try {
                    client.write(json)
                } catch (_: IOException) {
                    drop(client)
                }
            }
        }
    }

    private fun onAction(json: JSONObject) {
        val id = json.optString("id")
        val title = json.optString("title")
        val index = json.optInt("action", -1)
        main.post {
            // The title must still match: a button can change (Pause, Resume) while the press is on its way.
            val action = byPlugin.values.flatten().firstOrNull { it.id == id }?.actions?.getOrNull(index)
            if (action?.title == title) runCatching { action.run() }.onFailure { Log.w(TAG, "Action failed", it) }
        }
    }

    /** Called with every set of items an Island plugin publishes. Main thread. */
    fun onItems(pluginId: String, items: List<IslandItem>) {
        val next = items.flatMap { it.macItems }
        if (next.isEmpty() && pluginId !in byPlugin) return
        if (next.isEmpty()) byPlugin.remove(pluginId) else byPlugin[pluginId] = next
        push()
    }

    /** The Island stopped, so nothing is shown any more. Main thread. */
    fun clear() {
        if (byPlugin.isEmpty()) return
        byPlugin.clear()
        push()
    }

    private fun push() {
        val connected = synchronized(clients) { clients.toList() }
        val writer = writer ?: return
        if (connected.isEmpty()) return
        val used = LinkedHashMap<String, Icon>()
        val list = JSONArray()
        byPlugin.values.flatten().sortedBy { it.kind.ordinal }.forEach { list.put(json(it, used)) }
        val items = list.toString()
        writer.execute {
            connected.forEach { client ->
                if (client.lastItems == items) return@forEach
                try {
                    used.values.filter { client.sentIcons.add(it.id) }.forEach {
                        client.write(JSONObject().put("type", "icon").put("id", it.id).put("png", it.png))
                    }
                    // `now` lets the Mac correct for a clock that differs from the phone's.
                    client.write(
                        JSONObject().put("type", "items").put("v", VERSION).put("now", System.currentTimeMillis()).put("items", JSONArray(items)),
                    )
                    client.lastItems = items
                } catch (_: IOException) {
                    drop(client)
                }
            }
        }
    }

    private fun pushStatus() {
        val connected = synchronized(clients) { clients.toList() }
        val writer = writer ?: return
        if (connected.isEmpty()) return
        val json = status?.json()?.put("type", "status")?.put("ringing", finder?.ringing == true) ?: return
        val text = json.toString()
        writer.execute {
            connected.forEach { client ->
                if (client.lastStatus == text) return@forEach
                try {
                    client.write(json)
                    client.lastStatus = text
                } catch (_: IOException) {
                    drop(client)
                }
            }
        }
    }

    private fun Client.write(json: JSONObject) {
        out.write((json.toString() + "\n").toByteArray())
        out.flush()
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
