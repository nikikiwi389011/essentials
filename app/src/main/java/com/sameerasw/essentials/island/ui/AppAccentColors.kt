package com.sameerasw.essentials.island.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.palette.graphics.Palette
import java.util.concurrent.ConcurrentHashMap

/** An app's brand colour, taken from the most vibrant colour in its launcher icon. Cached per package. */
object AppAccentColors {
    private const val ICON_SIZE = 96
    private val cache = ConcurrentHashMap<String, Int>()
    private const val NONE = 0

    fun of(context: Context, packageName: String?): Color? {
        packageName ?: return null
        val argb = cache.getOrPut(packageName) { runCatching { compute(context, packageName) }.getOrNull() ?: NONE }
        return argb.takeIf { it != NONE }?.let { Color(it) }
    }

    private fun compute(context: Context, packageName: String): Int? {
        val icon = context.packageManager.getApplicationIcon(packageName)
        val bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, ICON_SIZE, ICON_SIZE)
        icon.draw(Canvas(bitmap))
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        bitmap.recycle()
        // Prefer a colourful swatch; fall back to the dominant one unless it is near-white or near-black.
        val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.darkVibrantSwatch
            ?: palette.mutedSwatch ?: palette.dominantSwatch ?: return null
        val luminance = Color(swatch.rgb).luminance()
        if (swatch == palette.dominantSwatch && (luminance > 0.9f || luminance < 0.03f)) return null
        return swatch.rgb
    }
}

/** Lightens [color] until it reads well on the island's black surface. */
fun readableOnDark(color: Color): Color {
    var result = color
    var steps = 0
    while (result.luminance() < 0.4f && steps < 10) {
        result = androidx.compose.ui.graphics.lerp(result, Color.White, 0.12f)
        steps++
    }
    return result
}
