package com.sameerasw.essentials.island.mac

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.os.Handler
import com.sameerasw.essentials.island.plugins.media.MediaSessionSource
import com.sameerasw.essentials.utils.PriorityModeUtil
import org.json.JSONArray
import org.json.JSONObject

/**
 * Phone state AirSync can't read by itself: Do Not Disturb, and whether each song playing is liked.
 * Only runs while a Mac is connected. Main thread only.
 */
internal class MacStatus(
    private val context: Context,
    handler: Handler,
    private val onChanged: () -> Unit,
) {
    private val sessions = MediaSessionSource(context, handler, onChanged)
    private var running = false

    private val dndReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onChanged()
    }

    fun start() {
        if (running) return
        running = true
        context.registerReceiver(dndReceiver, IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED))
        sessions.start()
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { context.unregisterReceiver(dndReceiver) }
        sessions.stop()
    }

    fun json(): JSONObject = JSONObject().apply {
        put("dnd", PriorityModeUtil.isDndActive(context))
        put("media", JSONArray().apply {
            sessions.all.forEach { controller ->
                val title = title(controller) ?: return@forEach
                val liked = likeState(controller) ?: return@forEach
                put(JSONObject().put("package", controller.packageName).put("title", title).put("liked", liked))
            }
        })
    }

    /** Likes or unlikes the song, unless it changed while the press was on its way or is already that way. */
    fun setLiked(packageName: String, title: String, liked: Boolean) {
        val controller = sessions.all.firstOrNull { it.packageName == packageName && title(it) == title } ?: return
        if (likeState(controller) != !liked) return
        val action = likeActions(controller).firstOrNull { it.second == !liked }?.first
        if (action != null) {
            controller.transportControls.sendCustomAction(action, action.extras)
            return
        }
        when (controller.ratingType) {
            Rating.RATING_HEART -> controller.transportControls.setRating(Rating.newHeartRating(liked))
            Rating.RATING_THUMB_UP_DOWN -> controller.transportControls.setRating(
                if (liked) Rating.newThumbRating(true) else Rating.newUnratedRating(Rating.RATING_THUMB_UP_DOWN),
            )
        }
    }

    private fun title(controller: MediaController): String? =
        controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }

    /** Null when the app doesn't say. Its button says it best: a song that can be unliked is liked. */
    private fun likeState(controller: MediaController): Boolean? {
        if (controller.packageName.startsWith(AIRSYNC_PACKAGE)) return null
        likeActions(controller).firstOrNull()?.let { return it.second }
        val rating = controller.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING) ?: return null
        return when (rating.ratingStyle) {
            Rating.RATING_HEART -> rating.isRated && rating.hasHeart()
            Rating.RATING_THUMB_UP_DOWN -> rating.isRated && rating.isThumbUp
            else -> null
        }
    }

    /** The app's like buttons, each with whether it means the song is liked now. */
    private fun likeActions(controller: MediaController) =
        controller.playbackState?.customActions.orEmpty().mapNotNull { action ->
            val name = "${action.action} ${action.name}".lowercase().replace('_', ' ')
            when {
                NOT_LIKE.any(name::contains) -> null
                UNLIKE.any(name::contains) -> action to true
                LIKE.any(name::contains) -> action to false
                else -> null
            }
        }

    private companion object {
        const val AIRSYNC_PACKAGE = "com.sameerasw.airsync"
        val NOT_LIKE = listOf("dislike", "playlist", "queue", "thumbs down", "thumb down")
        val UNLIKE = listOf("unlike", "unheart", "unfavorite", "unfavourite", "remove from", "remove like")
        val LIKE = listOf("like", "heart", "favorite", "favourite", "add to collection", "add to library", "thumbs up", "thumb up")
    }
}
