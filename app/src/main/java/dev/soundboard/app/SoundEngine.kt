package dev.soundboard.app

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

/** What the UI needs to draw a playing pad: when the newest copy started and how long it is. */
data class PlayInfo(val start: Long, val duration: Long, val loop: Boolean)

/**
 * Plays sounds with one MediaPlayer per playing copy ("voice").
 * To keep latency low, finished players are rewound and kept ready ("primed")
 * for their sound, up to [MAX_PRIMED] of them. All calls happen on the main thread.
 */
class SoundEngine(private val scope: CoroutineScope) {
    private class Voice(val mp: MediaPlayer, var start: Long, var gain: Float, val full: Long) {
        var fromMs = 0L
        var toMs = full
        var loop = false
        var fade: Job? = null
        var watch: Job? = null
        var done = false
        val length get() = (toMs - fromMs).coerceAtLeast(1)
    }

    private val voices = HashMap<String, MutableList<Voice>>()
    private val primed = LinkedHashMap<String, MediaPlayer>(16, .75f, true)
    private val priming = HashSet<String>()
    private var released = false

    private val _playing = MutableStateFlow<Map<String, PlayInfo>>(emptyMap())
    val playing: StateFlow<Map<String, PlayInfo>> = _playing

    var master: Float = 1f
        set(v) {
            field = v
            voices.values.flatten().filter { it.fade == null }.forEach { it.mp.vol(it.gain * v) }
        }

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Returns false if the file could not be played. */
    fun press(s: Sound, file: File, st: AppSettings): Boolean {
        val live = voices[s.id]
        if (!live.isNullOrEmpty()) {
            when (s.mode ?: st.mode) {
                RepressMode.TOGGLE -> { stop(s.id, st.fade.ms); return true }
                RepressMode.THROUGH -> return true
                RepressMode.RESTART -> {
                    val keep = live.last()
                    live.filter { it !== keep }.forEach { retire(s.id, it) }
                    live.retainAll { it === keep }
                    configure(s.id, keep, s)
                    if (runCatching { rewind(keep) }.isSuccess) return true
                    stop(s.id, 0)
                }
                RepressMode.LAYER -> Unit
            }
        }
        if (st.exclusive) voices.keys.filter { it != s.id }.forEach { stop(it, st.fade.ms) }

        val mp = primed.remove(s.id) ?: create(file) ?: return false
        val full = runCatching { mp.duration.toLong() }.getOrDefault(0L).takeIf { it > 0 } ?: s.durationMs
        val v = Voice(mp, now(), s.volume, full)
        try {
            configure(s.id, v, s)
            if (abs(mp.currentPosition - v.fromMs) > 20) mp.seekTo(v.fromMs, MediaPlayer.SEEK_CLOSEST)
            mp.vol(s.volume * master)
            mp.setOnCompletionListener { if (v.loop) runCatching { rewind(v) } else finished(s.id, v) }
            mp.start()
        } catch (e: Exception) {
            v.watch?.cancel()
            mp.release()
            return false
        }
        v.start = now()
        voices.getOrPut(s.id) { mutableListOf() } += v
        publish()
        prime(s, file)
        return true
    }

    /** Apply a sound's loop and trim settings to a voice, and watch for its end point if it's trimmed. */
    private fun configure(id: String, v: Voice, s: Sound) {
        v.fromMs = if (s.isTrimmed) s.playStartMs.coerceAtMost(v.full - MIN_CLIP_MS).coerceAtLeast(0) else 0
        v.toMs = if (s.isTrimmed) s.playEndMs.coerceAtMost(v.full) else v.full
        v.loop = s.loop
        // MediaPlayer can only loop the whole file; a trimmed loop is done by hand.
        runCatching { v.mp.isLooping = v.loop && v.fromMs == 0L && v.toMs >= v.full }
        v.watch?.cancel()
        v.watch = null
        if (v.toMs < v.full) {
            v.watch = scope.launch {
                while (true) {
                    val pos = runCatching { v.mp.currentPosition.toLong() }.getOrNull() ?: return@launch
                    val remain = v.toMs - pos
                    if (remain <= 4) {
                        if (v.loop) {
                            runCatching { rewind(v) }
                            delay(30)
                        } else {
                            finished(id, v)
                            return@launch
                        }
                    } else {
                        delay(remain.coerceIn(4, 40))
                    }
                }
            }
        }
    }

    private fun rewind(v: Voice) {
        v.mp.seekTo(v.fromMs, MediaPlayer.SEEK_CLOSEST)
        if (!v.mp.isPlaying) v.mp.start()
        v.start = now()
        publish()
    }

    fun stop(id: String, fadeMs: Int) {
        val list = voices.remove(id) ?: return
        publish()
        for (v in list) {
            if (fadeMs <= 0) {
                retire(id, v)
                continue
            }
            val from = v.gain * master
            v.fade = scope.launch {
                val steps = maxOf(1, fadeMs / 16)
                for (i in 1..steps) {
                    delay(16)
                    val x = 1f - i.toFloat() / steps
                    v.mp.vol(from * x * x)
                }
                retire(id, v)
            }
        }
    }

    fun stopAll(fadeMs: Int) = voices.keys.toList().forEach { stop(it, fadeMs) }

    /** Apply a sound's new volume, loop and trim settings to copies that are playing now. */
    fun update(s: Sound) {
        voices[s.id]?.forEach {
            it.gain = s.volume
            if (it.fade == null) it.mp.vol(s.volume * master)
            configure(s.id, it, s)
        }
        publish()
    }

    fun remove(id: String) {
        stop(id, 0)
        priming.remove(id)
        primed.remove(id)?.release()
    }

    /** Prepare a player in the background so the next press starts instantly. */
    fun prime(s: Sound, file: File) {
        if (released || s.id in primed || s.id in priming || primed.size >= MAX_PRIMED) return
        val id = s.id
        val from = if (s.isTrimmed) s.playStartMs else 0
        priming += id
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(file.path)
            mp.setOnPreparedListener {
                it.setOnErrorListener(null)
                if (!priming.remove(id) || released || id in primed) it.release()
                else {
                    if (from > 0) runCatching { it.seekTo(from, MediaPlayer.SEEK_CLOSEST) }
                    evictIfFull()
                    primed[id] = it
                }
            }
            mp.setOnErrorListener { p, _, _ ->
                priming.remove(id)
                p.release()
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            priming.remove(id)
            mp.release()
        }
    }

    fun release() {
        released = true
        voices.values.flatten().forEach { it.fade?.cancel(); it.watch?.cancel(); it.mp.release() }
        voices.clear()
        primed.values.forEach { it.release() }
        primed.clear()
        priming.clear()
        publish()
    }

    private fun create(file: File): MediaPlayer? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(file.path)
            mp.prepare()
            mp
        } catch (e: Exception) {
            mp.release()
            null
        }
    }

    private fun finished(id: String, v: Voice) {
        voices[id]?.let { list ->
            list.remove(v)
            if (list.isEmpty()) voices.remove(id)
        }
        retire(id, v)
        publish()
    }

    /** A voice is done: rewind it to its start point and keep its player for next time, or release it. */
    private fun retire(id: String, v: Voice) {
        if (v.done) return
        v.done = true
        v.fade?.cancel()
        v.watch?.cancel()
        val mp = v.mp
        mp.setOnCompletionListener(null)
        if (released || id in primed) {
            mp.release()
            return
        }
        try {
            if (mp.isPlaying) mp.pause()
            mp.seekTo(v.fromMs, MediaPlayer.SEEK_CLOSEST)
            evictIfFull()
            primed[id] = mp
        } catch (e: Exception) {
            mp.release()
        }
    }

    private fun evictIfFull() {
        while (primed.size >= MAX_PRIMED) {
            val eldest = primed.entries.first()
            primed.remove(eldest.key)
            eldest.value.release()
        }
    }

    private fun publish() {
        _playing.value = voices.filterValues { it.isNotEmpty() }.mapValues { (_, l) ->
            val v = l.last()
            PlayInfo(v.start, v.length, v.loop)
        }
    }

    private fun MediaPlayer.vol(v: Float) {
        runCatching { setVolume(v.coerceIn(0f, 1f), v.coerceIn(0f, 1f)) }
    }

    private fun now() = SystemClock.uptimeMillis()

    companion object {
        const val MAX_PRIMED = 12
    }
}
