package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

internal fun dbToGain(db: Float): Float = 10f.pow(db / 20f)
internal fun gainToDb(g: Float): Float = 20f * log10(max(g, 1e-9f))

/** Bir zaman sabiti için tek kutuplu yumuşatma katsayısı. */
internal fun timeCoef(ms: Float, sr: Int): Float =
    if (ms <= 0f) 1f else (1.0 - exp(-1.0 / (ms * 0.001 * sr))).toFloat()

internal fun peak(x: FloatArray): Float {
    var p = 0f
    for (v in x) { val a = abs(v); if (a > p) p = a }
    return p
}

/** Sabit uzunluktaki çerçevelerin dB cinsinden RMS seviyeleri. */
internal fun frameRmsDb(x: FloatArray, frame: Int): FloatArray {
    val count = max(1, x.size / frame)
    return FloatArray(count) { f ->
        var s = 0.0
        val start = f * frame
        val end = minOf(x.size, start + frame)
        for (i in start until end) s += x[i] * x[i]
        val rms = sqrt(s / max(1, end - start))
        (20 * log10(max(rms, 1e-9))).toFloat()
    }
}

internal fun percentile(values: FloatArray, p: Float): Float {
    if (values.isEmpty()) return -120f
    val sorted = values.sortedArray()
    val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)
    return sorted[idx]
}

/** Basit büyüyebilen float dizisi (kayıt sırasında kullanılır). */
class FloatArrayBuilder(initial: Int = 44100 * 10) {
    private var data = FloatArray(initial)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
