package dev.soundboard.app

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** A few short sounds synthesised on the device, so the board can be tried without files. */
object Demo {
    class Spec(val name: String, val seconds: Double, val loop: Boolean = false, val make: () -> (Double) -> Double)

    private const val TAU = 2 * PI

    val list = listOf(
        Spec("Ding", 1.6) {
            { t -> min(1.0, t * 400) * exp(-t * 3) * (.55 * sin(TAU * 880 * t) + .25 * sin(TAU * 1760 * t) + .1 * sin(TAU * 2640 * t)) }
        },
        Spec("Kick", 0.6) {
            { t -> .95 * exp(-t * 7) * sin(TAU * (45 * t + 110 * (1 - exp(-t * 25)) / 25)) }
        },
        Spec("Buzzer", 0.9) {
            { t -> (if (sin(TAU * 110 * t) > 0) .3 else -.3) * minOf(1.0, t * 200, (.9 - t) * 20) }
        },
        Spec("Whoosh", 1.4) {
            val r = Random(7)
            var y = 0.0
            val f: (Double) -> Double = { t ->
                val e = sin(PI * t / 1.4)
                y += (r.nextDouble() * 2 - 1 - y) * (.03 + .35 * e)
                y * e * 1.4
            }
            f
        },
        Spec("Riser", 3.0) {
            { t -> .45 * (t / 3) * min(1.0, (3 - t) * 20) * sin(TAU * (200 * t + 250 * t * t)) }
        },
        Spec("Chord loop", 4.0, loop = true) {
            { t -> (.5 - .5 * cos(TAU * t / 4)) * .18 * listOf(110.0, 220.0, 261.63, 329.63, 392.0).sumOf { sin(TAU * it * t) } }
        },
    )

    fun render(s: Spec, rate: Int = 22050): ByteArray {
        val fn = s.make()
        val n = (s.seconds * rate).toInt()
        val buf = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) {
            buf.putShort((fn(i.toDouble() / rate).coerceIn(-1.0, 1.0) * 32767).toInt().toShort())
        }
        return buf.array()
    }
}
