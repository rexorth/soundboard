package dev.soundboard.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.nio.ByteOrder

/** A sound decoded into memory: 16-bit stereo samples at the mixer's sample rate. */
class Clip(val data: ShortArray, val rate: Int) {
    val frames: Int get() = data.size / 2
    fun msToFrame(ms: Long): Int = (ms * rate / 1000).toInt().coerceIn(0, frames)
}

object ClipDecoder {
    /** Decodes [path] to a [Clip] at [outRate], or returns null if it fails or is longer than [maxMs]. */
    fun decode(path: String, outRate: Int, maxMs: Long): Clip? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            if (fmt.containsKey(MediaFormat.KEY_DURATION) && fmt.getLong(MediaFormat.KEY_DURATION) / 1000 > maxMs) return null
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            var out = ShortArray(1 shl 16)
            var n = 0 // samples written (stereo interleaved)
            val info = MediaCodec.BufferInfo()
            var inDone = false
            while (true) {
                if (!inDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val read = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (read < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(i, 0, read, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val buf = c.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val frames = info.size / channels / (if (isFloat) 4 else 2)
                        if (n + frames * 2 > out.size) {
                            if ((n / 2 + frames).toLong() * 1000 / rate > maxMs) return null
                            out = out.copyOf(maxOf(out.size * 2, n + frames * 2))
                        }
                        if (isFloat) {
                            val fb = buf.asFloatBuffer()
                            repeat(frames) {
                                val l = fb.get()
                                val r = if (channels > 1) fb.get() else l
                                repeat(channels - minOf(channels, 2)) { fb.get() }
                                out[n++] = (l.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                                out[n++] = (r.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                            }
                        } else {
                            val sb = buf.asShortBuffer()
                            repeat(frames) {
                                val l = sb.get()
                                val r = if (channels > 1) sb.get() else l
                                repeat(channels - minOf(channels, 2)) { sb.get() }
                                out[n++] = l
                                out[n++] = r
                            }
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (n == 0) return null
            return Clip(resample(out, n / 2, rate, outRate), outRate)
        } catch (e: Exception) {
            return null
        } catch (e: OutOfMemoryError) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    /** Linear-interpolation resampling of stereo samples. */
    private fun resample(src: ShortArray, frames: Int, from: Int, to: Int): ShortArray {
        if (from == to) return src.copyOf(frames * 2)
        val outFrames = (frames.toLong() * to / from).toInt().coerceAtLeast(1)
        val dst = ShortArray(outFrames * 2)
        val step = from.toDouble() / to
        for (i in 0 until outFrames) {
            val pos = i * step
            val a = pos.toInt().coerceAtMost(frames - 1)
            val b = (a + 1).coerceAtMost(frames - 1)
            val t = (pos - a).toFloat()
            dst[2 * i] = (src[2 * a] + (src[2 * b] - src[2 * a]) * t).toInt().toShort()
            dst[2 * i + 1] = (src[2 * a + 1] + (src[2 * b + 1] - src[2 * a + 1]) * t).toInt().toShort()
        }
        return dst
    }
}

/**
 * Low-latency playback: one always-ready AudioTrack fed by a mixing thread, so starting a sound
 * only means adding it to the mix (no player to start up). The track stops after a few seconds
 * of silence to save battery, and restarts on the next press.
 *
 * Voices are created and changed on the main thread; the mixing thread reads them under [lock].
 * End-of-sound callbacks are posted back to the main thread.
 */
class Mixer(context: Context) {
    inner class Voice internal constructor(val clip: Clip, private val onEnd: (Voice) -> Unit) {
        internal var pos = 0
        internal var from = 0
        internal var to = clip.frames
        internal var loop = false
        internal var gain = 1f
        internal var target = 1f
        internal var ended = false

        /** Play [fromMs]..[toMs] of the clip, optionally looping, and jump back to the start. */
        fun setRange(fromMs: Long, toMs: Long, loop: Boolean, rewind: Boolean) = synchronized(lock) {
            from = clip.msToFrame(fromMs)
            to = clip.msToFrame(toMs).coerceAtLeast(from + 1).coerceAtMost(clip.frames)
            this.loop = loop
            if (rewind || pos < from || pos >= to) pos = from
        }

        fun restart() = synchronized(lock) { pos = from }

        fun setVolume(v: Float) = synchronized(lock) { target = v.coerceIn(0f, 1f) }

        /** Start at [v] straight away, with no ramp up (for the first buffer). */
        internal fun setVolumeNow(v: Float) {
            target = v.coerceIn(0f, 1f)
            gain = target
        }

        fun stop() = remove(this)

        internal fun end() = main.post { onEnd(this) }
    }

    private val lock = Object()
    private val main = Handler(Looper.getMainLooper())
    private val voices = ArrayList<Voice>()
    val rate: Int
    private val burst: Int
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile private var released = false

    init {
        val am = context.getSystemService(AudioManager::class.java)
        rate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 8000..192000 } ?: 48000
        burst = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()?.takeIf { it in 32..4096 } ?: 256
    }

    /** Start playing [clip]. Returns null if the audio output can't be opened. */
    fun play(clip: Clip, fromMs: Long, toMs: Long, loop: Boolean, volume: Float, onEnd: (Voice) -> Unit): Voice? {
        val v = Voice(clip, onEnd)
        v.setRange(fromMs, toMs, loop, rewind = true)
        v.setVolumeNow(volume)
        synchronized(lock) {
            if (!ensureRunning()) return null
            voices += v
            lock.notifyAll()
        }
        return v
    }

    private fun remove(v: Voice) = synchronized(lock) {
        v.ended = true
        voices.remove(v)
    }

    /** Open the output and start the mixing thread if they aren't running. Called under [lock]. */
    private fun ensureRunning(): Boolean {
        if (released) return false
        if (track == null) {
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val t = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setBufferSizeInBytes(maxOf(min, burst * 4 * 2))
                    .build()
            } catch (e: Exception) {
                return false
            }
            if (t.state != AudioTrack.STATE_INITIALIZED) {
                t.release()
                return false
            }
            // Keep only a couple of bursts queued: that is what sets the delay before a sound is heard.
            runCatching { t.setBufferSizeInFrames(burst * 2) }
            track = t
        }
        if (thread == null) {
            thread = Thread(::run, "soundboard-mixer").also { it.start() }
        }
        return true
    }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val mix = FloatArray(burst * 2)
        val out = ShortArray(burst * 2)
        var idleSince = 0L
        var playing = false
        while (true) {
            val t: AudioTrack
            synchronized(lock) {
                if (released) return
                if (voices.isEmpty()) {
                    val now = System.nanoTime()
                    if (idleSince == 0L) idleSince = now
                    if (now - idleSince > IDLE_STOP_NS) {
                        // Quiet for a while: stop the output and sleep until the next sound.
                        if (playing) {
                            runCatching { track?.pause(); track?.flush() }
                            playing = false
                        }
                        lock.wait()
                        idleSince = 0L
                        if (released) return
                    }
                } else {
                    idleSince = 0L
                }
                t = track ?: return
                fill(mix)
            }
            for (i in mix.indices) out[i] = (mix[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            if (!playing) {
                runCatching { t.play() }
                playing = true
            }
            if (t.write(out, 0, out.size) < 0) {
                synchronized(lock) {
                    voices.forEach { it.ended = true; it.end() }
                    voices.clear()
                }
            }
        }
    }

    /** Mix one burst of every voice into [mix]. Called under [lock]. */
    private fun fill(mix: FloatArray) {
        mix.fill(0f)
        if (voices.isEmpty()) return
        val frames = mix.size / 2
        val it = voices.iterator()
        while (it.hasNext()) {
            val v = it.next()
            val d = v.clip.data
            var f = 0
            while (f < frames) {
                if (v.pos >= v.to) {
                    if (v.loop) v.pos = v.from else break
                }
                // Move gain toward its target over about 5 ms, so volume changes don't click.
                if (v.gain != v.target) {
                    val step = 1f / (rate * 0.005f)
                    v.gain = if (v.gain < v.target) minOf(v.target, v.gain + step) else maxOf(v.target, v.gain - step)
                }
                val g = v.gain / 32768f
                mix[2 * f] += d[2 * v.pos] * g
                mix[2 * f + 1] += d[2 * v.pos + 1] * g
                v.pos++
                f++
            }
            if (v.pos >= v.to && !v.loop) {
                it.remove()
                v.ended = true
                v.end()
            }
        }
    }

    fun release() {
        synchronized(lock) {
            released = true
            voices.clear()
            lock.notifyAll()
        }
        thread?.join(500)
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
    }

    companion object {
        private const val IDLE_STOP_NS = 8_000_000_000L
    }
}
