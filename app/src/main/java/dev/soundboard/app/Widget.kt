package dev.soundboard.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

class SoundboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SoundboardWidget()
}

/**
 * Home-screen widget: a grid of the board's first pads. Tapping one plays it
 * through [PlaybackService] (same re-press rules as the app). Resize the widget
 * to show more pads; the last tile links to the app when they don't all fit.
 */
class SoundboardWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = context.store
        provideContent {
            val sounds by store.sounds.collectAsState()
            val playing by store.playing.collectAsState()
            Content(sounds, playing.keys)
        }
    }

    @Composable
    private fun Content(sounds: List<Sound>, playing: Set<String>) {
        val ctx = LocalContext.current
        val size = LocalSize.current
        val bg = ColorProvider(day = Color(0xFFF6F5F2), night = Color(0xFF111214))
        val ink = ColorProvider(day = Ink, night = Color(0xFFF2F2F0))
        val gap = 6.dp
        val outer = 8.dp
        val header = 30.dp

        // Fit as many roughly-square tiles as the widget's current size allows.
        val innerW = size.width - outer * 2
        val innerH = size.height - outer * 2 - header
        val cols = ((innerW + gap) / (MIN_TILE + gap)).toInt().coerceIn(1, 8)
        val tileW = (innerW - gap * (cols - 1)) / cols
        val rows = ((innerH + gap) / (minOf(tileW, MAX_TILE_H) + gap)).toInt().coerceIn(1, 8)
        val tileH = minOf((innerH - gap * (rows - 1)) / rows, tileW)
        val capacity = rows * cols
        val overflow = sounds.size > capacity
        val shown = if (overflow) sounds.take(capacity - 1) else sounds

        Column(
            GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(20.dp).background(bg).padding(outer),
        ) {
            Row(
                GlanceModifier.fillMaxWidth().height(header).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Soundboard",
                    style = TextStyle(color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()),
                )
                if (playing.isNotEmpty()) {
                    Row(
                        GlanceModifier
                            .cornerRadius(10.dp)
                            .background(ink)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .clickable(actionStartService(PlaybackService.stopIntent(ctx), isForegroundService = true)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(ImageProvider(R.drawable.ic_stop), "Stop all", GlanceModifier.size(12.dp), colorFilter = ColorFilter.tint(bg))
                        Spacer(GlanceModifier.width(4.dp))
                        Text("Stop", style = TextStyle(color = bg, fontSize = 12.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
            if (sounds.isEmpty()) {
                Box(
                    GlanceModifier.fillMaxSize().cornerRadius(14.dp).clickable(actionStartActivity<MainActivity>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("No sounds yet. Tap to add some.", style = TextStyle(color = ink, fontSize = 13.sp))
                }
                return@Column
            }
            val cells: List<Sound?> = shown + if (overflow) listOf(null) else emptyList()
            cells.chunked(cols).forEachIndexed { r, rowItems ->
                if (r > 0) Spacer(GlanceModifier.height(gap))
                Row(GlanceModifier.fillMaxWidth()) {
                    rowItems.forEachIndexed { c, s ->
                        if (c > 0) Spacer(GlanceModifier.width(gap))
                        if (s == null) MoreTile(sounds.size - shown.size, tileW, tileH, ink)
                        else Tile(s, s.id in playing, tileW, tileH)
                    }
                }
            }
        }
    }

    @Composable
    private fun Tile(s: Sound, isPlaying: Boolean, w: Dp, h: Dp) {
        val ctx = LocalContext.current
        val color = Color(s.color)
        val fg = if (color.luminance() > 0.4f) Ink else Color.White
        Box(
            GlanceModifier
                .size(w, h)
                .cornerRadius(14.dp)
                .background(color)
                .clickable(actionStartService(PlaybackService.playIntent(ctx, s.id), isForegroundService = true))
                .padding(8.dp),
        ) {
            Text(
                s.name,
                maxLines = if (h < 56.dp) 1 else 3,
                style = TextStyle(color = ColorProvider(fg), fontSize = if (w < 70.dp) 12.sp else 14.sp, fontWeight = FontWeight.Bold),
            )
            if (isPlaying) {
                Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                    Image(ImageProvider(R.drawable.ic_eq), "Playing", GlanceModifier.size(16.dp), colorFilter = ColorFilter.tint(ColorProvider(fg)))
                }
            }
        }
    }

    @Composable
    private fun MoreTile(count: Int, w: Dp, h: Dp, ink: androidx.glance.unit.ColorProvider) {
        Box(
            GlanceModifier
                .size(w, h)
                .cornerRadius(14.dp)
                .background(ColorProvider(day = Color(0xFFE6E3DD), night = Color(0xFF26272C)))
                .clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center,
        ) {
            Text("+$count", style = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold))
        }
    }

    private companion object {
        val MIN_TILE = 64.dp
        val MAX_TILE_H = 96.dp
    }
}
