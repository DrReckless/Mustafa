package com.mustafa.vokalstudyo.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** RBJ "Audio EQ Cookbook" biquad filtresi (transposed direct form II). */
class Biquad private constructor(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Float): Float {
        val xd = x.toDouble()
        val y = b0 * xd + z1
        z1 = b1 * xd - a1 * y + z2
        z2 = b2 * xd - a2 * y
        return y.toFloat()
    }

    fun processInPlace(buf: FloatArray) {
        for (i in buf.indices) buf[i] = process(buf[i])
    }

    fun reset() {
        z1 = 0.0; z2 = 0.0
    }

    companion object {
        private fun make(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

        private fun w0(sr: Int, fc: Double) = 2.0 * PI * min(fc, sr * 0.45) / sr

        fun lowPass(sr: Int, fc: Double, q: Double = 0.7071): Biquad {
            val w = w0(sr, fc); val c = cos(w); val alpha = sin(w) / (2 * q)
            return make((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun highPass(sr: Int, fc: Double, q: Double = 0.7071): Biquad {
            val w = w0(sr, fc); val c = cos(w); val alpha = sin(w) / (2 * q)
            return make((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun peaking(sr: Int, fc: Double, q: Double, gainDb: Double): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = w0(sr, fc); val c = cos(w); val alpha = sin(w) / (2 * q)
            return make(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
        }

        fun lowShelf(sr: Int, fc: Double, gainDb: Double, q: Double = 0.7071): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = w0(sr, fc); val c = cos(w)
            val alpha = sin(w) / (2 * q); val sa = 2 * sqrt(a) * alpha
            return make(
                a * ((a + 1) - (a - 1) * c + sa),
                2 * a * ((a - 1) - (a + 1) * c),
                a * ((a + 1) - (a - 1) * c - sa),
                (a + 1) + (a - 1) * c + sa,
                -2 * ((a - 1) + (a + 1) * c),
                (a + 1) + (a - 1) * c - sa,
            )
        }

        fun highShelf(sr: Int, fc: Double, gainDb: Double, q: Double = 0.7071): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = w0(sr, fc); val c = cos(w)
            val alpha = sin(w) / (2 * q); val sa = 2 * sqrt(a) * alpha
            return make(
                a * ((a + 1) + (a - 1) * c + sa),
                -2 * a * ((a - 1) + (a + 1) * c),
                a * ((a + 1) + (a - 1) * c - sa),
                (a + 1) - (a - 1) * c + sa,
                2 * ((a - 1) - (a + 1) * c),
                (a + 1) - (a - 1) * c - sa,
            )
        }
    }
}
