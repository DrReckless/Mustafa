package com.mustafa.vokalstudyo.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

class VocalProcessorTest {
    private val sr = 44100

    /** La minör dizisinde, her notası +[detuneCents] kadar kayık, vibratolu sentetik bir "şarkıcı". */
    private fun synthVoice(detuneCents: Float, seconds: Float = 8f): FloatArray {
        val melody = intArrayOf(57, 60, 64, 62, 60, 59, 57, 64, 65, 64, 62, 60, 57, 69, 67, 64) // A3..A4
        val noteLen = seconds / melody.size
        val n = (seconds * sr).toInt()
        val src = FloatArray(n)
        var phase = 0.0
        val rnd = Random(7)
        var jitter = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / sr
            val ni = minOf(melody.size - 1, (t / noteLen).toInt())
            val inNote = t - ni * noteLen
            val gap = inNote > noteLen - 0.07f
            val vib = 0.25f * sin(2 * PI * 5.5 * t).toFloat() * minOf(1f, inNote / 0.3f)
            val scoop = -0.6f * maxOf(0f, 1f - inNote / 0.08f)
            jitter += (rnd.nextFloat() - 0.5f) * 0.02f - jitter * 0.01f
            val midi = melody[ni] + detuneCents / 100f + vib + scoop + jitter
            val f = 440.0 * 2.0.pow((midi - 69) / 12.0)
            phase += 2 * PI * f / sr
            if (phase > 2 * PI * 1000) phase -= 2 * PI * 1000
            var s = 0.0
            var k = 1
            while (k * f < 7000 && k <= 40) { s += sin(phase * k) / k; k++ }
            val env = if (gap) 0f else minOf(1f, inNote / 0.02f) * minOf(1f, (noteLen - 0.07f - inNote) / 0.02f)
            src[i] = (s * 0.3 * env).toFloat() + (rnd.nextFloat() - 0.5f) * 0.004f
        }
        Biquad.peaking(sr, 700.0, 2.0, 12.0).processInPlace(src)
        Biquad.peaking(sr, 1200.0, 2.0, 9.0).processInPlace(src)
        Biquad.peaking(sr, 2600.0, 2.5, 8.0).processInPlace(src)
        val pk = peak(src)
        for (i in src.indices) src[i] *= 0.5f / pk
        return src
    }

    private fun meanCentsFromNearestSemitone(x: FloatArray): Float {
        val track = PitchDetector.detect(x, sr)
        var sum = 0.0; var c = 0
        for (f in track.f0) if (f > 0) {
            val m = hzToMidi(f)
            sum += abs(m - m.roundToInt()) * 100; c++
        }
        assertTrue("çok az sesli kare: $c", c > 200)
        return (sum / c).toFloat()
    }

    @Test
    fun pitchDetectorIsAccurate() {
        val f = 220f
        val x = FloatArray(sr) { (0.5 * sin(2 * PI * f * it / sr) + 0.2 * sin(4 * PI * f * it / sr)).toFloat() }
        val track = PitchDetector.detect(x, sr)
        val voiced = track.f0.filter { it > 0 }
        assertTrue(voiced.size > 60)
        val med = voiced.sorted()[voiced.size / 2]
        val cents = abs(1200 * kotlin.math.ln(med / f) / kotlin.math.ln(2f))
        assertTrue("sapma $cents cent", cents < 5f)
    }

    @Test
    fun detectsKey() {
        val track = PitchDetector.detect(synthVoice(0f), sr)
        val key = KeyDetector.detect(track)
        assertNotNull(key)
        // La minör veya göreli majörü Do majör (aynı notalar)
        val ok = (key!!.root == 9 && key.scale == ScaleType.MINOR) || (key.root == 0 && key.scale == ScaleType.MAJOR)
        assertTrue("bulunan ton: ${key.displayName}", ok)
    }

    @Test
    fun robotPresetSnapsToNotes() {
        val input = synthVoice(38f)
        val before = meanCentsFromNearestSemitone(input)
        val res = VocalProcessor.process(input, sr, ProcessSettings(preset = Preset.ROBOT, reverb = 0f, noiseReduction = false))
        val after = meanCentsFromNearestSemitone(res.left)
        println("Robot: önce=$before cent, sonra=$after cent, ton=${res.key.displayName}, sapma=${res.avgDeviationCents}")
        assertTrue("önce $before", before > 25f)
        assertTrue("sonra $after", after < 10f)
    }

    @Test
    fun softerPresetsStillCorrect() {
        val input = synthVoice(40f)
        for (preset in listOf(Preset.NATURAL, Preset.POP, Preset.RAP)) {
            val res = VocalProcessor.process(input, sr, ProcessSettings(preset = preset, reverb = 0f, noiseReduction = false))
            // vibrato korunduğu için kare bazlı sapma yerine nota ortalamasına bakılır
            val track = PitchDetector.detect(res.left, sr)
            val midi = track.f0.filter { it > 0 }.map { hzToMidi(it) }
            val offset = midi.map { it - it.roundToInt() }.average() * 100
            println("${preset.label}: ortalama kayma = $offset cent")
            assertTrue("${preset.label} $offset", abs(offset) < 12)
        }
    }

    /** Notaların orta kısmındaki perde dalgalanması (vibrato) - standart sapma, yarım ton cinsinden. */
    private fun vibratoDepth(x: FloatArray, seconds: Float = 8f, notes: Int = 16): Float {
        val track = PitchDetector.detect(x, sr)
        val noteFrames = seconds / notes * sr / track.hop
        var sum = 0.0; var cnt = 0
        for (k in 0 until notes) {
            val a = (k * noteFrames + noteFrames * 0.35f).toInt()
            val b = (k * noteFrames + noteFrames * 0.8f).toInt()
            val v = (a until b).map { track.f0[it] }.filter { it > 0 }.map { hzToMidi(it) }
            if (v.size < 5) continue
            val m = v.average()
            sum += kotlin.math.sqrt(v.sumOf { (it - m) * (it - m) } / v.size); cnt++
        }
        return (sum / cnt).toFloat()
    }

    @Test
    fun naturalPresetsKeepVibrato() {
        val input = synthVoice(35f)
        val vIn = vibratoDepth(input)
        val res = mutableMapOf<Preset, Float>()
        for (preset in Preset.entries) {
            val out = VocalProcessor.process(input, sr, ProcessSettings(preset = preset, reverb = 0f, noiseReduction = false)).left
            res[preset] = vibratoDepth(out) / vIn
        }
        println("Vibrato korunma oranı: " + res.entries.joinToString { "${it.key.label}=${"%.2f".format(it.value)}" })
        assertTrue(res[Preset.NATURAL]!! > 0.85f)
        assertTrue(res[Preset.POP]!! > 0.75f)
        assertTrue(res[Preset.ROBOT]!! < 0.35f)
    }

    @Test
    fun fullPipelineMasteringLevels() {
        val input = synthVoice(30f)
        val noisy = FloatArray(input.size + sr) // başta 1 sn sessizlik + gürültü
        val rnd = Random(3)
        for (i in noisy.indices) noisy[i] = (rnd.nextFloat() - 0.5f) * 0.01f + (if (i >= sr) input[i - sr] else 0f)
        val t0 = System.currentTimeMillis()
        val res = VocalProcessor.process(noisy, sr, ProcessSettings(preset = Preset.POP))
        val ms = System.currentTimeMillis() - t0
        println("Pop zinciri: ${ms} ms, LUFS=${res.loudnessLufs}, peak=${gainToDb(maxOf(peak(res.left), peak(res.right)))} dB, NR=${res.noiseReduced}")
        assertTrue(res.left.none { it.isNaN() } && res.right.none { it.isNaN() })
        assertTrue(peak(res.left) <= dbToGain(-1f) + 1e-4f && peak(res.right) <= dbToGain(-1f) + 1e-4f)
        assertEquals(-14f, res.loudnessLufs, 1.5f)
        assertTrue(res.noiseReduced)
        // Dinleme için örnek dosyalar
        System.getProperty("vokal.outDir")?.let { dir ->
            File(dir).mkdirs()
            WavIO.write(File(dir, "girdi.wav"), listOf(noisy), sr)
            WavIO.write(File(dir, "cikti_pop.wav"), listOf(res.left, res.right), sr)
        }
    }

    @Test
    fun identityWhenNoCorrection() {
        // Oran 1 iken PSOLA sinyali neredeyse değiştirmemeli
        val input = synthVoice(0f, 4f)
        val track = PitchDetector.detect(input, sr)
        val out = Psola.process(input, track, FloatArray(track.frames) { 1f })
        var err = 0.0; var sig = 0.0
        for (i in input.indices) { val d = out[i] - input[i]; err += d * d; sig += input[i] * input[i] }
        val snr = 10 * kotlin.math.log10(sig / err)
        println("PSOLA kimlik SNR = $snr dB")
        assertTrue("SNR $snr", snr > 20)
    }
}
