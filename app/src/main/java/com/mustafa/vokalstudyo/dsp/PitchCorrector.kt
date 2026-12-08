package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * @param retuneMs  Düzeltme hızı. 0 = anında (robotik), 50-100 = doğal.
 * @param strength  Düzeltme miktarı (0..1).
 * @param humanize  Vibrato ve doğal dalgalanmaların korunma oranı (0 = dümdüz, 1 = tamamen korunur).
 */
data class TuneSettings(val retuneMs: Float, val strength: Float, val humanize: Float)

class CorrectionResult(
    /** Kare başına perde kaydırma oranı (1 = değişiklik yok). */
    val ratio: FloatArray,
    /** Kare başına giriş perdesi (MIDI, perdesizse NaN). */
    val inMidi: FloatArray,
    /** Kare başına çıkış perdesi (MIDI, perdesizse NaN). */
    val outMidi: FloatArray,
    /** Ses perdesinin hedef notalardan ortalama sapması (cent). */
    val avgDeviationCents: Float,
    /** Tespit edilen nota sayısı. */
    val noteCount: Int,
)

object PitchCorrector {

    fun compute(track: PitchTrack, key: MusicalKey, s: TuneSettings): CorrectionResult {
        val n = track.frames
        val hopMs = track.hop * 1000f / track.sampleRate
        val ratio = FloatArray(n) { 1f }
        val inMidi = FloatArray(n) { Float.NaN }
        val outMidi = FloatArray(n) { Float.NaN }
        val alpha = if (s.retuneMs <= 0.5f) 1f else (1f - exp(-hopMs / s.retuneMs))
        val halfWin = max(2, (55f / hopMs).roundToInt()) // ~110 ms ortalama penceresi

        var devSum = 0.0
        var devCount = 0
        var notes = 0

        var i = 0
        while (i < n) {
            if (track.f0[i] <= 0f) { i++; continue }
            var j = i
            while (j < n && track.f0[j] > 0f) j++
            // Sesli bölüm: [i, j)
            val len = j - i
            val midi = FloatArray(len) { hzToMidi(track.f0[i + it]) }
            val smooth = FloatArray(len)
            for (k in 0 until len) {
                var sum = 0f
                var c = 0
                for (m in max(0, k - halfWin)..min(len - 1, k + halfWin)) { sum += midi[m]; c++ }
                smooth[k] = sum / c
            }
            var held = key.nearestNote(smooth[0])
            notes++
            var cs = 0f
            for (k in 0 until len) {
                val cand = key.nearestNote(smooth[k])
                if (cand != held && abs(smooth[k] - held) - abs(smooth[k] - cand) > 0.3f) {
                    held = cand
                    notes++
                }
                val c = held - smooth[k]
                cs = if (k == 0) c else cs + (c - cs) * alpha
                val dev = midi[k] - smooth[k]
                val shift = s.strength * (cs - (1f - s.humanize) * dev)
                val out = midi[k] + shift
                val fi = i + k
                inMidi[fi] = midi[k]
                outMidi[fi] = out
                ratio[fi] = 2f.pow(shift / 12f).coerceIn(0.6f, 1.6f)
                devSum += abs(smooth[k] - held) * 100.0
                devCount++
            }
            i = j
        }
        return CorrectionResult(
            ratio, inMidi, outMidi,
            if (devCount > 0) (devSum / devCount).toFloat() else 0f,
            notes,
        )
    }
}
