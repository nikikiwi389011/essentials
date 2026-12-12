package com.sameerasw.essentials.island.remote

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sameerasw.essentials.island.ui.components.islandAccent
import com.sameerasw.island.sdk.IslandTone

@Composable
fun RemoteLevel(level: Int, tone: String) {
    val color = when (tone) {
        IslandTone.ACCENT -> islandAccent()
        IslandTone.ALERT -> MaterialTheme.colorScheme.error
        else -> Color.White
    }
    val filled by animateFloatAsState(level / 100f, label = "level")
    Box(Modifier.size(44.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(filled).clip(CircleShape).background(color))
    }
}
