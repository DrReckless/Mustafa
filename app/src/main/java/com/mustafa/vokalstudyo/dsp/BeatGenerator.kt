package com.mustafa.vokalstudyo.dsp

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

enum class BeatStyle(val label: String, val defaultBpm: Int, val minBpm: Int, val maxBpm: Int) {
    TRAP("Trap", 140, 120, 160),
    POP("Pop", 112, 95, 128),
    RNB("R&B", 88, 70, 105),
    LOFI("Lo-fi", 80, 65, 95),
    AFRO("Afro / Reggaeton", 98, 88, 110),
}

/** Stereo beat (altyapı). [key] ve [bpm] biliniyorsa autotune ve eko bunlara göre ayarlanır. */
class Beat(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int,
    val bpm: Float,
    val key: MusicalKey?,
    val name: String,
) {
    val seconds: Float get() = left.size.toFloat() / sampleRate
}

/**
 * Uygulama içi beat üretici. Tüm sesler (davul, 808, akorlar, melodi) sentezlenir;
 * hazır örnek (sample) kullanılmaz, bu yüzden telif sorunu yoktur.
 */
object BeatGenerator {
    private const val STEPS = 16
    private const val BARS = 8

    fun generate(
        style: BeatStyle,
        key: MusicalKey,
        bpm: Int = style.defaultBpm,
        seconds: Int = 120,
        seed: Int = 1,
        sr: Int = 44100,
    ): Beat {
        val g = Gen(style, key, bpm, sr, Random(seed))
        g.render()
        // 8 ölçülük döngüyü istenen süreye kadar tekrarla
        val loopL = g.l; val loopR = g.r
        val loopLen = loopL.size
        val loops = max(1, (seconds * sr + loopLen - 1) / loopLen)
        val total = loops * loopLen
        val l = FloatArray(total); val r = FloatArray(total)
        for (k in 0 until loops) {
            System.arraycopy(loopL, 0, l, k * loopLen, loopLen)
            System.arraycopy(loopR, 0, r, k * loopLen, loopLen)
        }
        // Döngü kuyruklarını (reverb/808) bir sonrakine ekle
        for (k in 1 until loops) for (i in 0 until g.tail.size / 2) {
            val idx = k * loopLen + i
            l[idx] += g.tail[2 * i]; r[idx] += g.tail[2 * i + 1]
        }
        // Son 2 saniyede yavaşça kıs
        val fade = min(total, 2 * sr)
        for (i in 0 until fade) {
            val gn = i.toFloat() / fade
            l[total - 1 - i] *= gn; r[total - 1 - i] *= gn
        }
        normalize(l, r, sr)
        val name = "${style.label} • ${key.displayName} • $bpm BPM"
        return Beat(l, r, sr, bpm.toFloat(), key, name)
    }

    private fun normalize(l: FloatArray, r: FloatArray, sr: Int) {
        val lufs = Loudness.integrated(listOf(l, r), sr)
        val g = dbToGain(-14f - lufs)
        for (i in l.indices) { l[i] *= g; r[i] *= g }
        Limiter.process(l, r, sr, -1f)
    }

    private class Gen(val style: BeatStyle, val key: MusicalKey, bpm: Int, val sr: Int, val rnd: Random) {
        val stepSec = 60.0 / bpm / 4
        val loopLen = (stepSec * STEPS * BARS * sr).toInt()
        // Döngüden taşan sesler için ek alan
        val extra = 3 * sr
        val bufL = FloatArray(loopLen + extra)
        val bufR = FloatArray(loopLen + extra)
        lateinit var l: FloatArray
        lateinit var r: FloatArray
        lateinit var tail: FloatArray

        val swing = when (style) { BeatStyle.RNB -> 0.18; BeatStyle.LOFI -> 0.28; else -> 0.0 }
        val minor = key.scale == ScaleType.MINOR

        fun stepPos(bar: Int, step: Double): Int {
            val sw = if (step.toInt() % 2 == 1) swing * stepSec else 0.0
            return ((bar * STEPS + step) * stepSec * sr + sw * sr).toInt()
        }

        /** Dizideki derece -> MIDI notası. */
        fun degree(d: Int, baseOctaveMidi: Int): Int {
            val iv = key.scale.intervals
            val oct = Math.floorDiv(d, iv.size)
            val idx = Math.floorMod(d, iv.size)
            return baseOctaveMidi + key.root + oct * 12 + iv[idx]
        }

        fun hz(m: Int) = 440.0 * 2.0.pow((m - 69) / 12.0)

        val progression: IntArray = when {
            style == BeatStyle.TRAP && minor -> intArrayOf(0, 5, 3, 4)
            minor -> intArrayOf(0, 5, 2, 6)
            style == BeatStyle.RNB || style == BeatStyle.LOFI -> intArrayOf(1, 4, 0, 5)
            else -> intArrayOf(0, 4, 5, 3)
        }

        fun chordDegree(bar: Int) = progression[(bar / 2) % progression.size]

        fun render() {
            for (bar in 0 until BARS) {
                drums(bar)
                bass(bar)
                harmony(bar)
            }
            if (style == BeatStyle.LOFI) lofi()
            // Müzik bus'ına hafif reverb
            l = bufL.copyOf(loopLen); r = bufR.copyOf(loopLen)
            tail = FloatArray(extra * 2) { i -> if (i % 2 == 0) bufL[loopLen + i / 2] else bufR[loopLen + i / 2] }
        }

        // ---------------- Davullar ----------------
        fun drums(bar: Int) {
            val last = bar == BARS - 1
            val alt = bar % 2 == 1
            when (style) {
                BeatStyle.TRAP -> {
                    val kicks = if (alt) listOf(0.0, 3.0, 10.0) else listOf(0.0, 10.0, 11.0)
                    kicks.forEach { kick(stepPos(bar, it), 0.9f) }
                    clap(stepPos(bar, 8.0), 0.7f)
                    var s = 0.0
                    while (s < 16) {
                        val roll = (bar % 4 == 3) && s >= 12
                        if (roll) {
                            for (k in 0 until 3) hat(stepPos(bar, s + k * 2.0 / 3), 0.22f + 0.05f * k, false)
                            s += 2
                        } else {
                            hat(stepPos(bar, s), if (s.toInt() % 4 == 0) 0.32f else 0.22f, false)
                            s += if (bar % 4 == 1 && s >= 8) 1.0 else 2.0
                        }
                    }
                    if (bar % 4 == 2) hat(stepPos(bar, 14.0), 0.18f, true)
                }
                BeatStyle.POP -> {
                    val kicks = if (last) listOf(0.0, 4.0, 8.0) else listOf(0.0, 4.0, 8.0, 12.0)
                    kicks.forEach { kick(stepPos(bar, it), 0.85f) }
                    listOf(4.0, 12.0).forEach { clap(stepPos(bar, it), 0.6f); snare(stepPos(bar, it), 0.35f) }
                    for (s in 0 until 16 step 2) hat(stepPos(bar, s.toDouble()), if (s % 4 == 2) 0.3f else 0.16f, s % 4 == 2)
                    if (last) for (s in 12 until 16) snare(stepPos(bar, s.toDouble()), 0.25f + 0.08f * (s - 12))
                }
                BeatStyle.RNB -> {
                    listOf(0.0, 7.0, 10.0).forEach { kick(stepPos(bar, it), 0.8f) }
                    listOf(4.0, 12.0).forEach { snare(stepPos(bar, it), 0.55f); clap(stepPos(bar, it), 0.3f) }
                    for (s in 0 until 16) hat(stepPos(bar, s.toDouble()), if (s % 2 == 0) 0.2f else 0.1f, false)
                }
                BeatStyle.LOFI -> {
                    listOf(0.0, 7.0, if (alt) 10.0 else 9.0).forEach { kick(stepPos(bar, it), 0.75f) }
                    listOf(4.0, 12.0).forEach { snare(stepPos(bar, it), 0.5f) }
                    for (s in 0 until 16 step 2) hat(stepPos(bar, s.toDouble()), if (s % 4 == 0) 0.18f else 0.12f, false)
                }
                BeatStyle.AFRO -> {
                    listOf(0.0, 4.0, 8.0, 12.0).forEach { kick(stepPos(bar, it), 0.85f) }
                    listOf(3.0, 6.0, 11.0, 14.0).forEach { rim(stepPos(bar, it), 0.45f) }
                    for (s in 0 until 16 step 2) hat(stepPos(bar, s.toDouble()), 0.18f, false)
                    if (alt) shaker(bar)
                }
            }
        }

        fun add(pos: Int, i: Int, v: Float, pan: Float = 0f) {
            val idx = pos + i
            if (idx < 0 || idx >= bufL.size) return
            bufL[idx] += v * (1f - max(0f, pan))
            bufR[idx] += v * (1f + min(0f, pan))
        }

        fun kick(pos: Int, gain: Float) {
            val len = (0.5 * sr).toInt()
            var ph = 0.0
            for (i in 0 until len) {
                val t = i.toDouble() / sr
                val f = 48 + 110 * exp(-t * 28)
                ph += 2 * PI * f / sr
                val click = if (i < sr / 300) (rnd.nextFloat() - 0.5f) * 0.4f * (1f - i * 300f / sr) else 0f
                add(pos, i, (gain * (tanh(1.6 * sin(ph)) * exp(-t * 7)).toFloat() + click))
            }
        }

        fun noiseHit(pos: Int, gain: Float, hp: Double, lp: Double, decay: Double, len: Double, pan: Float) {
            val n = (len * sr).toInt()
            val h = Biquad.highPass(sr, hp); val lo = Biquad.lowPass(sr, lp)
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val v = lo.process(h.process(rnd.nextFloat() * 2f - 1f))
                add(pos, i, gain * v * exp(-t * decay).toFloat(), pan)
            }
        }

        fun snare(pos: Int, gain: Float) {
            noiseHit(pos, gain, 1500.0, 9000.0, 20.0, 0.25, 0f)
            for (i in 0 until (0.12 * sr).toInt()) {
                val t = i.toDouble() / sr
                add(pos, i, (gain * 0.6 * sin(2 * PI * 190 * t) * exp(-t * 30)).toFloat())
            }
        }

        fun clap(pos: Int, gain: Float) {
            for (k in 0 until 3) noiseHit(pos + k * sr / 100, gain * 0.6f, 900.0, 4500.0, 90.0, 0.03, 0f)
            noiseHit(pos + 3 * sr / 100, gain, 900.0, 5000.0, 14.0, 0.3, 0f)
        }

        fun rim(pos: Int, gain: Float) {
            noiseHit(pos, gain * 0.5f, 2000.0, 8000.0, 60.0, 0.05, 0.1f)
            for (i in 0 until (0.06 * sr).toInt()) {
                val t = i.toDouble() / sr
                add(pos, i, (gain * (sin(2 * PI * 520 * t) + 0.5 * sin(2 * PI * 1250 * t)) * exp(-t * 70)).toFloat(), 0.1f)
            }
        }

        fun hat(pos: Int, gain: Float, open: Boolean) =
            noiseHit(pos, gain, 7000.0, 16000.0, if (open) 9.0 else 55.0, if (open) 0.3 else 0.07, 0.25f)

        fun shaker(bar: Int) {
            for (s in 0 until 16) noiseHit(stepPos(bar, s.toDouble()), if (s % 2 == 1) 0.12f else 0.06f, 5000.0, 12000.0, 35.0, 0.08, -0.3f)
        }

        // ---------------- Bas ----------------
        fun bass(bar: Int) {
            val root = degree(chordDegree(bar), 24)
            when (style) {
                BeatStyle.TRAP -> {
                    val hits = if (bar % 2 == 1) listOf(0.0, 3.0, 10.0) else listOf(0.0, 10.0, 11.0)
                    for ((k, h) in hits.withIndex()) {
                        val end = if (k + 1 < hits.size) hits[k + 1] else 16.0
                        val note = if (k == hits.size - 1 && bar % 4 == 3) root + 12 else root
                        b808(stepPos(bar, h), (end - h) * stepSec, note, 0.8f, if (k > 0 && note != root) root else null)
                    }
                }
                BeatStyle.RNB, BeatStyle.LOFI ->
                    listOf(0.0 to 7.0, 7.0 to 10.0, 10.0 to 16.0).forEach { (a, b) -> b808(stepPos(bar, a), (b - a) * stepSec, root, 0.6f, null) }
                BeatStyle.POP ->
                    for (s in 0 until 16 step 2) synthBass(stepPos(bar, s.toDouble()), stepSec * 1.6, root + 12, 0.35f)
                BeatStyle.AFRO ->
                    listOf(0.0, 3.0, 6.0, 8.0, 11.0, 14.0).forEach { synthBass(stepPos(bar, it), stepSec * 1.5, root + 12, 0.4f) }
            }
        }

        fun b808(pos: Int, dur: Double, midi: Int, gain: Float, glideFrom: Int?) {
            val n = ((dur + 0.05) * sr).toInt()
            val f1 = hz(midi)
            val f0 = glideFrom?.let { hz(it) } ?: f1
            var ph = 0.0
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val f = f1 + (f0 - f1) * exp(-t * 25)
                ph += 2 * PI * f / sr
                val env = min(1.0, t / 0.004) * exp(-t * 0.9) * min(1.0, (n - i).toDouble() / (0.03 * sr))
                add(pos, i, (gain * tanh(1.4 * sin(ph)) * env * 0.85).toFloat())
            }
        }

        fun synthBass(pos: Int, dur: Double, midi: Int, gain: Float) {
            val n = (dur * sr).toInt()
            val f = hz(midi)
            val lp = Biquad.lowPass(sr, 700.0, 1.2)
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val ph = 2 * PI * f * t
                val v = sin(ph) + 0.4 * sin(2 * ph) + 0.2 * sin(3 * ph)
                val env = min(1.0, t / 0.003) * exp(-t * 6) * min(1.0, (n - i).toDouble() / (0.01 * sr))
                add(pos, i, lp.process((gain * v * env).toFloat()))
            }
        }

        // ---------------- Akorlar ve melodi ----------------
        fun chordNotes(bar: Int, sevenths: Boolean): List<Int> {
            val d = chordDegree(bar)
            val notes = mutableListOf(degree(d, 48), degree(d + 2, 48), degree(d + 4, 48))
            if (sevenths) notes.add(degree(d + 6, 48))
            // Ses aralığını 52..72 arasında tut
            return notes.map { var m = it; while (m < 52) m += 12; while (m > 72) m -= 12; m }
        }

        fun harmony(bar: Int) {
            val barStart = stepPos(bar, 0.0)
            val barDur = STEPS * stepSec
            when (style) {
                BeatStyle.TRAP -> {
                    if (bar % 2 == 0) pad(barStart, barDur * 2, chordNotes(bar, false), 0.09f)
                    // Çan (bell) melodisi: 8'lik notalar, akor tonlarından
                    val notes = chordNotes(bar, false).map { it + 12 }
                    for (s in 0 until 16 step 2) {
                        if (rnd.nextFloat() < 0.25f && s != 0) continue
                        val m = notes[(s / 2 + bar) % notes.size]
                        bell(stepPos(bar, s.toDouble()), m, 0.13f, if ((s / 2) % 2 == 0) -0.3f else 0.3f)
                    }
                }
                BeatStyle.POP -> {
                    if (bar % 2 == 0) pad(barStart, barDur * 2, chordNotes(bar, false), 0.1f)
                    val notes = chordNotes(bar, false).map { it + 12 }
                    for (s in 0 until 16 step 2) pluck(stepPos(bar, s.toDouble()), notes[(s / 2) % notes.size], 0.12f, if (s % 4 == 0) -0.25f else 0.25f)
                }
                BeatStyle.RNB, BeatStyle.LOFI -> {
                    if (bar % 2 == 0) {
                        ep(barStart, barDur * 1.5, chordNotes(bar, true), 0.13f)
                        ep(stepPos(bar + 1, 6.0), barDur * 0.9, chordNotes(bar, true), 0.09f)
                    }
                }
                BeatStyle.AFRO -> {
                    if (bar % 2 == 0) pad(barStart, barDur * 2, chordNotes(bar, false), 0.06f)
                    listOf(2.0, 6.0, 10.0, 14.0).forEach { s -> chordNotes(bar, false).forEach { pluck(stepPos(bar, s), it + 12, 0.07f, 0.2f) } }
                }
            }
        }

        private val sawTable: FloatArray by lazy {
            FloatArray(2048) { i ->
                var v = 0.0
                for (h in 1..24) v += sin(2 * PI * h * i / 2048) / h
                (v * 0.55).toFloat()
            }
        }

        fun saw(phase: Double): Float {
            val p = phase - kotlin.math.floor(phase)
            return sawTable[(p * 2048).toInt() and 2047]
        }

        fun pad(pos: Int, dur: Double, notes: List<Int>, gain: Float) {
            val n = (dur * sr).toInt()
            val lpL = Biquad.lowPass(sr, 1600.0); val lpR = Biquad.lowPass(sr, 1600.0)
            val detune = doubleArrayOf(-0.08, 0.0, 0.08)
            val phases = DoubleArray(notes.size * 3) { rnd.nextDouble() }
            val incs = DoubleArray(notes.size * 3) { k -> hz(notes[k / 3]) * 2.0.pow(detune[k % 3] / 12) / sr }
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                var vl = 0f; var vr = 0f
                for (k in phases.indices) {
                    phases[k] += incs[k]
                    val v = saw(phases[k])
                    when (k % 3) { 0 -> vl += v; 2 -> vr += v; else -> { vl += v * 0.5f; vr += v * 0.5f } }
                }
                val env = (min(1.0, t / 0.35) * min(1.0, (n - i).toDouble() / (0.4 * sr))).toFloat()
                val g = gain * env / notes.size
                bufAdd(pos + i, lpL.process(vl * g), lpR.process(vr * g))
            }
        }

        fun bufAdd(idx: Int, vl: Float, vr: Float) {
            if (idx < 0 || idx >= bufL.size) return
            bufL[idx] += vl; bufR[idx] += vr
        }

        fun pluck(pos: Int, midi: Int, gain: Float, pan: Float) {
            val n = (0.35 * sr).toInt()
            val inc = hz(midi) / sr
            var ph = 0.0
            val lp = Biquad.lowPass(sr, 3200.0)
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                ph += inc
                add(pos, i, lp.process(gain * saw(ph) * exp(-t * 9).toFloat()), pan)
            }
        }

        fun bell(pos: Int, midi: Int, gain: Float, pan: Float) {
            val n = (0.6 * sr).toInt()
            val f = hz(midi)
            for (i in 0 until n) {
                val t = i.toDouble() / sr
                val v = (sin(2 * PI * f * t) + 0.35 * sin(4 * PI * f * t) * exp(-t * 6) + 0.15 * sin(8 * PI * f * t) * exp(-t * 12)) * exp(-t * 5)
                add(pos, i, (gain * v).toFloat(), pan)
            }
        }

        /** Elektrikli piyano tınısı. */
        fun ep(pos: Int, dur: Double, notes: List<Int>, gain: Float) {
            val n = (dur * sr).toInt()
            for ((k, m) in notes.withIndex()) {
                val f = hz(m)
                val delay = k * sr / 90 // hafif arpej
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val trem = 1 + 0.15 * sin(2 * PI * 4.5 * t)
                    val v = (sin(2 * PI * f * t + 0.8 * sin(2 * PI * f * t) * exp(-t * 3)) + 0.2 * sin(4 * PI * f * t) * exp(-t * 6)) *
                        exp(-t * 1.3) * min(1.0, (n - i).toDouble() / (0.1 * sr))
                    add(pos + delay, i, (gain * v * trem / notes.size * 1.6).toFloat(), if (k % 2 == 0) -0.2f else 0.2f)
                }
            }
        }

        fun lofi() {
            // Plak cızırtısı + yumuşak ton + hafif doyum
            val lpL = Biquad.lowPass(sr, 5500.0); val lpR = Biquad.lowPass(sr, 5500.0)
            for (i in bufL.indices) {
                val crackle = if (rnd.nextFloat() < 0.0004f) (rnd.nextFloat() - 0.5f) * 0.3f else (rnd.nextFloat() - 0.5f) * 0.006f
                bufL[i] = tanh(lpL.process(bufL[i] + crackle) * 1.3f) / 1.3f
                bufR[i] = tanh(lpR.process(bufR[i] + crackle) * 1.3f) / 1.3f
            }
        }
    }
}
