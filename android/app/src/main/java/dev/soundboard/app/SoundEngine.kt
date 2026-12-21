package dev.soundboard.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** What the UI needs to draw a playing pad: when the newest copy started and how long it is. */
data class PlayInfo(val start: Long, val duration: Long, val loop: Boolean)

/**
 * Plays sounds. Each playing copy of a sound is a "voice".
 *
 * Sounds up to [MAX_CLIP_MS] long are decoded into memory ahead of time and played through the
 * low-latency [Mixer], which starts them within a few milliseconds of a press. Longer sounds, sounds
 * not decoded yet, and everything when low-latency mode is off use one MediaPlayer per voice;
 * finished players are rewound and kept ready ("primed") for their sound, up to [MAX_PRIMED] of them.
 *
 * All calls happen on the main thread.
 */
class SoundEngine(context: Context, private val scope: CoroutineScope) {
    private abstract inner class Voice(val id: String, var gain: Float, val full: Long) {
        var start = now()
        var fromMs = 0L
        var toMs = full
        var loop = false
        var fade: Job? = null
        var done = false
        val length get() = (toMs - fromMs).coerceAtLeast(1)

        /** Apply [fromMs], [toMs] and [loop]. */
        abstract fun applyRange()
        abstract fun restart()
        abstract fun vol(v: Float)
        /** Stop for good, keeping anything reusable for the next press. */
        abstract fun dispose()
    }

    private inner class MixVoice(id: String, gain: Float, full: Long) : Voice(id, gain, full) {
        lateinit var out: Mixer.Voice
        override fun applyRange() = out.setRange(fromMs, toMs, loop, rewind = false)
        override fun restart() {
            out.restart()
            start = now()
            publish()
        }
        override fun vol(v: Float) = out.setVolume(v)
        override fun dispose() {
            out.stop()
        }
    }

    private inner class MpVoice(id: String, val mp: MediaPlayer, gain: Float, full: Long) : Voice(id, gain, full) {
        var watch: Job? = null

        override fun applyRange() {
            // MediaPlayer can only loop the whole file; a trimmed loop is done by hand.
            runCatching { mp.isLooping = loop && fromMs == 0L && toMs >= full }
            watch?.cancel()
            watch = null
            if (toMs < full) {
                watch = scope.launch {
                    while (true) {
                        val pos = runCatching { mp.currentPosition.toLong() }.getOrNull() ?: return@launch
                        val remain = toMs - pos
                        if (remain <= 4) {
                            if (loop) {
                                runCatching { restart() }
                                delay(30)
                            } else {
                                finished(this@MpVoice)
                                return@launch
                            }
                        } else {
                            delay(remain.coerceIn(4, 40))
                        }
                    }
                }
            }
        }

        override fun restart() {
            mp.seekTo(fromMs, MediaPlayer.SEEK_CLOSEST)
            if (!mp.isPlaying) mp.start()
            start = now()
            publish()
        }

        override fun vol(v: Float) {
            runCatching { mp.setVolume(v.coerceIn(0f, 1f), v.coerceIn(0f, 1f)) }
        }

        override fun dispose() {
            watch?.cancel()
            mp.setOnCompletionListener(null)
            if (released || id in primed) {
                mp.release()
                return
            }
            try {
                if (mp.isPlaying) mp.pause()
                mp.seekTo(fromMs, MediaPlayer.SEEK_CLOSEST)
                evictIfFull()
                primed[id] = mp
            } catch (e: Exception) {
                mp.release()
            }
        }
    }

    private val mixer = Mixer(context.applicationContext)
    private val voices = HashMap<String, MutableList<Voice>>()
    private val primed = LinkedHashMap<String, MediaPlayer>(16, .75f, true)
    private val priming = HashSet<String>()
    private val clips = LinkedHashMap<String, Clip>(16, .75f, true)
    private val decoding = HashSet<String>()
    private var released = false

    /** Use the low-latency mixer where possible. */
    var lowLatency = true

    private val _playing = MutableStateFlow<Map<String, PlayInfo>>(emptyMap())
    val playing: StateFlow<Map<String, PlayInfo>> = _playing

    var master: Float = 1f
        set(v) {
            field = v
            voices.values.flatten().filter { it.fade == null }.forEach { it.vol(it.gain * v) }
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
                    live.filter { it !== keep }.forEach { retire(it) }
                    live.retainAll { it === keep }
                    keep.fade?.cancel()
                    keep.fade = null
                    keep.gain = s.volume
                    keep.vol(s.volume * master)
                    configure(keep, s)
                    if (runCatching { keep.restart() }.isSuccess) return true
                    stop(s.id, 0)
                }
                RepressMode.LAYER -> Unit
            }
        }
        if (st.exclusive) voices.keys.filter { it != s.id }.forEach { stop(it, st.fade.ms) }

        val v = (if (lowLatency) startMixed(s) else null) ?: startPlayer(s, file) ?: return false
        voices.getOrPut(s.id) { mutableListOf() } += v
        publish()
        prime(s, file)
        return true
    }

    private fun startMixed(s: Sound): Voice? {
        val clip = clips[s.id] ?: return null
        val full = clip.frames * 1000L / clip.rate
        val v = MixVoice(s.id, s.volume, full)
        setRange(v, s)
        v.out = mixer.play(clip, v.fromMs, v.toMs, v.loop, s.volume * master) { finished(v) } ?: return null
        return v
    }

    private fun startPlayer(s: Sound, file: File): Voice? {
        val mp = primed.remove(s.id) ?: create(file) ?: return null
        val full = runCatching { mp.duration.toLong() }.getOrDefault(0L).takeIf { it > 0 } ?: s.durationMs
        val v = MpVoice(s.id, mp, s.volume, full)
        try {
            configure(v, s)
            if (abs(mp.currentPosition - v.fromMs) > 20) mp.seekTo(v.fromMs, MediaPlayer.SEEK_CLOSEST)
            v.vol(s.volume * master)
            mp.setOnCompletionListener { if (v.loop) runCatching { v.restart() } else finished(v) }
            mp.start()
        } catch (e: Exception) {
            v.watch?.cancel()
            mp.release()
            return null
        }
        v.start = now()
        return v
    }

    private fun setRange(v: Voice, s: Sound) {
        v.fromMs = if (s.isTrimmed) s.playStartMs.coerceAtMost(v.full - MIN_CLIP_MS).coerceAtLeast(0) else 0
        v.toMs = if (s.isTrimmed) s.playEndMs.coerceAtMost(v.full) else v.full
        v.loop = s.loop
    }

    /** Apply a sound's loop and trim settings to a voice. */
    private fun configure(v: Voice, s: Sound) {
        setRange(v, s)
        v.applyRange()
    }

    fun stop(id: String, fadeMs: Int) {
        val list = voices.remove(id) ?: return
        publish()
        for (v in list) {
            if (fadeMs <= 0) {
                retire(v)
                continue
            }
            val from = v.gain * master
            v.fade?.cancel()
            v.fade = scope.launch {
                val steps = maxOf(1, fadeMs / 16)
                for (i in 1..steps) {
                    delay(16)
                    val x = 1f - i.toFloat() / steps
                    v.vol(from * x * x)
                }
                retire(v)
            }
        }
    }

    fun stopAll(fadeMs: Int) = voices.keys.toList().forEach { stop(it, fadeMs) }

    /** Apply a sound's new volume, loop and trim settings to copies that are playing now. */
    fun update(s: Sound) {
        voices[s.id]?.forEach {
            it.gain = s.volume
            if (it.fade == null) it.vol(s.volume * master)
            configure(it, s)
        }
        publish()
    }

    fun remove(id: String) {
        stop(id, 0)
        priming.remove(id)
        primed.remove(id)?.release()
        decoding.remove(id)
        clips.remove(id)
    }

    /** Get a sound ready so the next press starts instantly: decode it for the mixer, or prepare a player. */
    fun prime(s: Sound, file: File) {
        if (released) return
        if (lowLatency && (s.durationMs in 1..MAX_CLIP_MS)) {
            decode(s, file)
            if (s.id in clips || s.id in decoding) return
        }
        primePlayer(s, file)
    }

    private fun decode(s: Sound, file: File) {
        val id = s.id
        if (id in clips || id in decoding) return
        decoding += id
        scope.launch {
            val clip = withContext(Dispatchers.Default) { ClipDecoder.decode(file.path, mixer.rate, MAX_CLIP_MS) }
            if (!decoding.remove(id) || released) return@launch
            if (clip == null) {
                primePlayer(s, file)
                return@launch
            }
            clips[id] = clip
            var bytes = clips.values.sumOf { it.data.size * 2L }
            while (bytes > MAX_CLIP_BYTES && clips.size > 1) {
                val eldest = clips.entries.first()
                if (eldest.key == id) break
                clips.remove(eldest.key)
                bytes -= eldest.value.data.size * 2L
            }
            // A ready player isn't needed any more.
            primed.remove(id)?.release()
        }
    }

    private fun primePlayer(s: Sound, file: File) {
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
        voices.values.flatten().forEach { it.fade?.cancel(); it.done = true; it.dispose() }
        voices.clear()
        primed.values.forEach { it.release() }
        primed.clear()
        priming.clear()
        decoding.clear()
        clips.clear()
        mixer.release()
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

    private fun finished(v: Voice) {
        if (v.done) return
        voices[v.id]?.let { list ->
            list.remove(v)
            if (list.isEmpty()) voices.remove(v.id)
        }
        retire(v)
        publish()
    }

    private fun retire(v: Voice) {
        if (v.done) return
        v.done = true
        v.fade?.cancel()
        v.dispose()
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

    private fun now() = SystemClock.uptimeMillis()

    companion object {
        const val MAX_PRIMED = 12
        /** Sounds up to this long are decoded into memory for low-latency playback. */
        const val MAX_CLIP_MS = 60_000L
        /** Memory for decoded sounds (about 8 minutes of audio at 48 kHz). */
        const val MAX_CLIP_BYTES = 96L * 1024 * 1024
    }
}
