package dev.soundboard.app

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder
import kotlin.math.abs

/** What the trim editor shows: the waveform, and how much near-silence the sound starts and ends with. */
class Analysis(val peaks: FloatArray, val leadMs: Long, val tailMs: Long)

/** Decodes an audio file just far enough to draw its waveform and find silence at either end. */
object Waveform {
    private const val SLICE_MS = 5

    fun analyze(path: String, bins: Int = 160): Analysis? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else return null
            if (durUs <= 0) return null
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            // Loudest sample in each 5 ms slice.
            val env = FloatArray((durUs / 1000 / SLICE_MS + 1).toInt().coerceIn(1, 4_000_000))
            val info = MediaCodec.BufferInfo()
            var inDone = false
            while (true) {
                if (!inDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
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
                        val usPerFrame = 1_000_000.0 / rate
                        var frame = 0
                        if (isFloat) {
                            val fb = buf.asFloatBuffer()
                            while (fb.remaining() >= channels) {
                                var m = 0f
                                repeat(channels) { m = maxOf(m, abs(fb.get())) }
                                add(env, info.presentationTimeUs + frame++ * usPerFrame, m)
                            }
                        } else {
                            val sb = buf.asShortBuffer()
                            while (sb.remaining() >= channels) {
                                var m = 0
                                repeat(channels) { m = maxOf(m, abs(sb.get().toInt())) }
                                add(env, info.presentationTimeUs + frame++ * usPerFrame, m / 32768f)
                            }
                        }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            val max = env.maxOrNull()?.takeIf { it > 0f } ?: 1f
            val peaks = FloatArray(bins)
            env.forEachIndexed { i, v ->
                val b = (i.toLong() * bins / env.size).toInt()
                if (v > peaks[b]) peaks[b] = v
            }
            // "Silent" = quieter than 2% of the loudest point (about -34 dB).
            val quiet = maxOf(max * 0.02f, 0.001f)
            val first = env.indexOfFirst { it > quiet }
            val last = env.indexOfLast { it > quiet }
            val durMs = durUs / 1000
            val lead = if (first < 0) 0L else first.toLong() * SLICE_MS
            val tail = if (last < 0) 0L else (durMs - (last + 1).toLong() * SLICE_MS).coerceAtLeast(0)
            return Analysis(FloatArray(bins) { peaks[it] / max }, lead, tail)
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    private fun add(env: FloatArray, tUs: Double, v: Float) {
        val i = (tUs / 1000 / SLICE_MS).toInt().coerceIn(0, env.size - 1)
        if (v > env[i]) env[i] = v
    }
}
