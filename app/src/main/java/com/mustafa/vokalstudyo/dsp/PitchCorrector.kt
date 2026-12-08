package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * @param retuneMs  Düzeltme hızı. 0 = anında (robotik), 50+ = yumuşak.
 * @param strength  Düzeltme miktarı (0..1).
 * @param humanize  Doğallık: notanın içindeki vibrato, kayış ve doğal dalgalanmaların korunma oranı
 *                  (1 = tamamen korunur, sadece notanın ortalama perdesi düzeltilir; 0 = dümdüz robotik).
 */
data class TuneSettings(val retuneMs: Float, val strength: Float, val humanize: Float)

class CorrectionResult(
    /** Kare başına perde kaydırma oranı (1 = değişiklik yok). */
    val ratio: FloatArray,
    /** Kare başına giriş perdesi (MIDI, perdesizse NaN). */
    val inMidi: FloatArray,
    /** Kare başına çıkış perdesi (MIDI, perdesizse NaN). */
    val outMidi: FloatArray,
    /** Notaların hedef notalardan ortalama sapması (cent). */
    val avgDeviationCents: Float,
    /** Tespit edilen nota sayısı. */
    val noteCount: Int,
)

/**
 * Nota bazlı perde düzeltme.
 *
 * Her sesli bölüm notalara ayrılır. Her notanın "merkez" perdesi (ortasındaki kısmın medyanı) bulunur ve
 * nota bütünüyle hedef notaya kaydırılır: vibrato, girişteki kayış (scoop) ve doğal dalgalanmalar korunur.
 * Doğallık azaldıkça notanın içindeki sapmalar da [TuneSettings.retuneMs] hızında hedefe çekilir
 * (klasik "autotune" efekti).
 */
object PitchCorrector {

    fun compute(track: PitchTrack, key: MusicalKey, s: TuneSettings): CorrectionResult {
        val n = track.frames
        val hopMs = track.hop * 1000f / track.sampleRate
        val ratio = FloatArray(n) { 1f }
        val inMidi = FloatArray(n) { Float.NaN }
        val outMidi = FloatArray(n) { Float.NaN }
        val resAlpha = if (s.retuneMs <= 0.5f) 1f else (1f - exp(-hopMs / s.retuneMs))
        // Notalar arası geçişlerin yumuşaklığı (sıfır fazlı yumuşatma)
        val glideMs = max(18f, s.retuneMs * 0.6f)
        val offAlpha = 1f - exp(-hopMs / glideMs)
        val halfWin = max(2, (70f / hopMs).roundToInt()) // ~140 ms nota tespiti penceresi
        val flatten = 1f - s.humanize.coerceIn(0f, 1f)

        var devSum = 0.0
        var devCount = 0
        var notes = 0

        var i = 0
        while (i < n) {
            if (track.f0[i] <= 0f) { i++; continue }
            var j = i
            while (j < n && track.f0[j] > 0f) j++
            val len = j - i
            val midi = FloatArray(len) { hzToMidi(track.f0[i + it]) }

            // 1) Kayan ortalama ile notaları ayır (histerezisli)
            val smooth = FloatArray(len)
            for (k in 0 until len) {
                var sum = 0f; var c = 0
                for (m in max(0, k - halfWin)..min(len - 1, k + halfWin)) { sum += midi[m]; c++ }
                smooth[k] = sum / c
            }
            val noteOf = IntArray(len)
            var held = key.nearestNote(smooth[0])
            for (k in 0 until len) {
                val cand = key.nearestNote(smooth[k])
                if (cand != held && abs(smooth[k] - held) - abs(smooth[k] - cand) > 0.3f) held = cand
                noteOf[k] = held
            }

            // 2) Her notanın merkez perdesi -> sabit kaydırma miktarı
            val offset = FloatArray(len)   // hedef - merkez
            val center = FloatArray(len)
            var a = 0
            while (a < len) {
                var b = a
                while (b < len && noteOf[b] == noteOf[a]) b++
                val runLen = b - a
                val trim = runLen / 5
                val from = a + trim
                val to = max(from + 1, b - trim)
                val vals = FloatArray(to - from) { midi[from + it] }
                vals.sort()
                val med = vals[vals.size / 2]
                for (k in a until b) { offset[k] = noteOf[k] - med; center[k] = med }
                devSum += abs(noteOf[a] - med) * 100.0 * runLen
                devCount += runLen
                notes++
                a = b
            }

            // 3) Nota geçişlerinde kaydırmayı yumuşat (ileri + geri tek kutuplu = faz kaymasız)
            val offS = offset.copyOf()
            for (k in 1 until len) offS[k] = offS[k - 1] + (offS[k] - offS[k - 1]) * offAlpha
            for (k in len - 2 downTo 0) offS[k] = offS[k + 1] + (offS[k] - offS[k + 1]) * offAlpha

            // 4) Notanın içindeki sapmaları düzleştirme (doğallık < 1 ise)
            var res = 0f
            for (k in 0 until len) {
                val target = center[k] - midi[k] // vibrato/kayışı yok eden ek düzeltme
                res = if (k == 0) target else res + (target - res) * resAlpha
                val shift = s.strength * (offS[k] + flatten * res)
                val fi = i + k
                inMidi[fi] = midi[k]
                outMidi[fi] = midi[k] + shift
                ratio[fi] = 2f.pow(shift / 12f).coerceIn(0.6f, 1.6f)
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
