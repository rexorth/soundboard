package dev.soundboard.app

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The few icons not in material-icons-core, as 24dp Material paths. */
object AppIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(androidx.compose.ui.graphics.Color.Black))
        .build()

    val Stop = icon("Stop", "M6,6h12v12H6z")
    val Loop = icon("Loop", "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z")
    val Toggle = icon("Toggle", "M3,5v14l9,-7zM14,5h3v14h-3zM19,5h3v14h-3z")
    val Restart = icon("Restart", "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z")
    val Layer = icon("Layer", "M11.99,18.54l-7.37,-5.73L3,14.07l9,7 9,-7 -1.63,-1.27 -7.38,5.74zM12,16l7.36,-5.73L21,9l-9,-7 -9,7 1.63,1.27L12,16z")
    val Through = icon("Through", "M12,4l-1.41,1.41L16.17,11H4v2h12.17l-5.58,5.59L12,20l8,-8z")

    fun mode(m: RepressMode) = when (m) {
        RepressMode.TOGGLE -> Toggle
        RepressMode.RESTART -> Restart
        RepressMode.LAYER -> Layer
        RepressMode.THROUGH -> Through
    }
}
