package com.mustafa.vokalstudyo.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Radix-2 karmaşık FFT. [n] 2'nin kuvveti olmalıdır. */
class FFT(val n: Int) {
    private val cosT = DoubleArray(n / 2) { cos(2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { sin(2 * PI * it / n) }
    private val rev = IntArray(n)

    init {
        require(n >= 2 && (n and (n - 1)) == 0) { "FFT boyutu 2'nin kuvveti olmalı" }
        var bits = 0
        while ((1 shl bits) < n) bits++
        for (i in 0 until n) {
            var r = 0
            var v = i
            for (b in 0 until bits) { r = (r shl 1) or (v and 1); v = v shr 1 }
            rev[i] = r
        }
    }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var i = 0
            while (i < n) {
                var k = 0
                for (j in i until i + half) {
                    val c = cosT[k]
                    val s = if (inverse) sinT[k] else -sinT[k]
                    val xr = re[j + half]; val xi = im[j + half]
                    val tr = xr * c - xi * s
                    val ti = xr * s + xi * c
                    re[j + half] = re[j] - tr; im[j + half] = im[j] - ti
                    re[j] += tr; im[j] += ti
                    k += step
                }
                i += size
            }
            size *= 2
        }
        if (inverse) {
            val inv = 1.0 / n
            for (i in 0 until n) { re[i] *= inv; im[i] *= inv }
        }
    }
}
