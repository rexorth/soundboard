package dev.soundboard.app

enum class RepressMode(val label: String, val desc: String) {
    TOGGLE("Play / stop", "Press again to stop the sound."),
    RESTART("Play again", "Cut it off and play from the start."),
    LAYER("Layer", "Play another copy on top of the first."),
    THROUGH("Play through", "Ignore presses until the sound ends."),
}

enum class PadSize(val label: String, val minDp: Int, val textSp: Int, val padDp: Int) {
    S("Small", 80, 15, 10),
    M("Medium", 110, 18, 14),
    L("Large", 160, 22, 16),
}

enum class Fade(val label: String, val ms: Int) {
    OFF("Off", 0),
    SHORT("Short", 120),
    MEDIUM("Medium", 400),
    LONG("Long", 1200),
}

data class Sound(
    val id: String,
    val name: String,
    val fileName: String,
    val color: Long,
    /** null = use the board-wide default from settings */
    val mode: RepressMode? = null,
    val volume: Float = 1f,
    val loop: Boolean = false,
    val durationMs: Long = 0,
    val sizeBytes: Long = 0,
    /** Trim points; 0 = not trimmed at that end. Non-destructive: the file is never changed. */
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
)

const val MIN_CLIP_MS = 50L

val Sound.isTrimmed: Boolean
    get() = durationMs > MIN_CLIP_MS && (playStartMs > 0 || playEndMs < durationMs)

/** Where playback starts, kept inside the file. */
val Sound.playStartMs: Long
    get() = if (durationMs <= MIN_CLIP_MS) 0 else trimStartMs.coerceIn(0, durationMs - MIN_CLIP_MS)

/** Where playback ends. */
val Sound.playEndMs: Long
    get() = if (trimEndMs >= playStartMs + MIN_CLIP_MS && trimEndMs < durationMs) trimEndMs else durationMs

data class AppSettings(
    val mode: RepressMode = RepressMode.TOGGLE,
    val exclusive: Boolean = false,
    val fade: Fade = Fade.SHORT,
    val masterVolume: Float = 0.9f,
    val padSize: PadSize = PadSize.M,
    val playOnTouchDown: Boolean = false,
    val haptics: Boolean = true,
    val keepScreenOn: Boolean = false,
    val lowLatency: Boolean = true,
)

val PALETTE: List<Long> = listOf(
    0xFFFF5A4E, 0xFFFFB21E, 0xFF1FC8B8, 0xFF3D7BFF, 0xFF8B5CF6, 0xFFFF4FA3,
    0xFFA3E635, 0xFFFF8A3D, 0xFF38BDF8, 0xFFE11D48, 0xFF26282E, 0xFFE4E1DA,
)

fun formatDuration(ms: Long): String =
    if (ms < 60_000) "%.1f s".format(ms / 1000.0)
    else "%d:%02d".format(ms / 60_000, (ms / 1000) % 60)

fun formatBytes(b: Long): String =
    if (b >= 1_000_000) "%.1f MB".format(b / 1e6) else "${(b + 999) / 1000} KB"
