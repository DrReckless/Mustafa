package com.mustafa.vokalstudyo.dsp

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** Vokal efektleri: armoni, katlama (doubler), eko ve lo-fi. */
object VocalFx {

    /**
     * Dizi içinde [steps] derece yukarıda/aşağıda ikinci bir ses üretir (ör. 2 = üçlü, 4 = beşli, -3 = aşağı dörtlü).
     * Autotune sonrası perde eğrisi kullanıldığından yeniden analiz gerekmez.
     */
    fun harmony(tuned: FloatArray, track: PitchTrack, corr: CorrectionResult, key: MusicalKey, steps: Int): FloatArray {
        val n = track.frames
        val ratio = FloatArray(n) { 1f }
        val f0 = FloatArray(n)
        for (i in 0 until n) {
            val out = corr.outMidi[i]
            if (out.isNaN() || track.f0[i] <= 0f) continue
            f0[i] = track.f0[i] * corr.ratio[i]
            val note = key.nearestNote(out)
            val target = key.stepInScale(note, steps)
            ratio[i] = 2f.pow((target - note) / 12f)
        }
        // Nota değişimlerinde ani sıçramayı yumuşat
        for (i in 1 until n) if (f0[i] > 0 && f0[i - 1] > 0) ratio[i] = ratio[i - 1] + (ratio[i] - ratio[i - 1]) * 0.5f
        return Psola.process(tuned, PitchTrack(track.sampleRate, track.hop, f0), ratio)
    }

    /** Hafif perde ve zaman kaymalı kopya (stüdyoda ikinci kez okunmuş gibi). */
    fun doubleTrack(x: FloatArray, track: PitchTrack, corr: CorrectionResult, cents: Float, delayMs: Float, seed: Int): FloatArray {
        val n = track.frames
        val f0 = FloatArray(n) { if (track.f0[it] > 0) track.f0[it] * corr.ratio[it] else 0f }
        val hopSec = track.hop.toFloat() / track.sampleRate
        val ratio = FloatArray(n) { i ->
            // yavaşça dalgalanan küçük perde farkı
            val c = cents * (0.7f + 0.3f * sin(2 * PI * (0.23 + seed * 0.07) * i * hopSec + seed).toFloat())
            2f.pow(c / 1200f)
        }
        val shifted = Psola.process(x, PitchTrack(track.sampleRate, track.hop, f0), ratio)
        val d = (delayMs * 0.001f * track.sampleRate).toInt()
        val out = FloatArray(x.size)
        for (i in d until x.size) out[i] = shifted[i - d]
        return out
    }

    /** Stereo "ping-pong" eko. [delaySec] tempoya göre ayarlanır. */
    fun echo(l: FloatArray, r: FloatArray, sr: Int, delaySec: Float, feedback: Float, wet: Float) {
        if (wet <= 0f) return
        val d = max(1, (delaySec * sr).toInt())
        val n = l.size
        val bufL = FloatArray(n); val bufR = FloatArray(n)
        val hp = Biquad.highPass(sr, 300.0); val lp = Biquad.lowPass(sr, 5000.0)
        val send = FloatArray(n) { lp.process(hp.process((l[it] + r[it]) * 0.5f)) }
        for (i in 0 until n) {
            val fromR = if (i >= d) bufR[i - d] else 0f
            val fromL = if (i >= d) bufL[i - d] else 0f
            bufL[i] = fromR * feedback + (if (i >= d) send[i - d] else 0f)
            bufR[i] = fromL * feedback
        }
        for (i in 0 until n) { l[i] += bufL[i] * wet; r[i] += bufR[i] * wet }
    }

    /** Telefon / eski radyo sesi. */
    fun lofi(x: FloatArray, sr: Int, amount: Float) {
        if (amount <= 0f) return
        val hp = Biquad.highPass(sr, 450.0, 0.9); val hp2 = Biquad.highPass(sr, 450.0, 0.9)
        val lp = Biquad.lowPass(sr, 3200.0, 0.9); val lp2 = Biquad.lowPass(sr, 3200.0, 0.9)
        for (i in x.indices) {
            val dry = x[i]
            var v = lp2.process(lp.process(hp2.process(hp.process(dry))))
            v = tanh(v * 3f) / 2f
            x[i] = dry * (1 - amount) + v * amount
        }
    }

    fun mixInto(l: FloatArray, r: FloatArray, src: FloatArray, gain: Float, pan: Float) {
        val gl = gain * min(1f, 1f - pan); val gr = gain * min(1f, 1f + pan)
        for (i in 0 until min(l.size, src.size)) { l[i] += src[i] * gl; r[i] += src[i] * gr }
    }
}
