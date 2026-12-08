package com.mustafa.vokalstudyo

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mustafa.vokalstudyo.audio.Decoder
import com.mustafa.vokalstudyo.audio.ExportFormat
import com.mustafa.vokalstudyo.audio.Exporter
import com.mustafa.vokalstudyo.audio.Player
import com.mustafa.vokalstudyo.audio.Recorder
import com.mustafa.vokalstudyo.dsp.MusicalKey
import com.mustafa.vokalstudyo.dsp.Preset
import com.mustafa.vokalstudyo.dsp.ProcessResult
import com.mustafa.vokalstudyo.dsp.ProcessSettings
import com.mustafa.vokalstudyo.dsp.ScaleType
import com.mustafa.vokalstudyo.dsp.VocalProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

enum class Phase { IDLE, RECORDING, LOADING, READY, PROCESSING, DONE }

data class PitchCurve(val input: FloatArray, val output: FloatArray, val key: MusicalKey)

data class Analysis(
    val keyName: String,
    val keyDetected: Boolean,
    val deviationCents: Float,
    val notes: Int,
    val lufs: Float,
    val noiseReduced: Boolean,
    val curve: PitchCurve,
)

data class UiState(
    val phase: Phase = Phase.IDLE,
    val inputWave: FloatArray? = null,
    val outputWave: FloatArray? = null,
    val inputSeconds: Float = 0f,
    val preset: Preset = Preset.NATURAL,
    /** 0 = yumuşak, 1 = anında */
    val speed: Float = speedFromMs(Preset.NATURAL.retuneMs),
    val strength: Float = Preset.NATURAL.strength,
    val humanize: Float = Preset.NATURAL.humanize,
    val reverb: Float = Preset.NATURAL.reverb,
    val noiseReduction: Boolean = true,
    val autoKey: Boolean = true,
    val keyRoot: Int = 9,
    val keyScale: ScaleType = ScaleType.MINOR,
    val progress: Float = 0f,
    val progressText: String = "",
    val analysis: Analysis? = null,
    val settingsChanged: Boolean = false,
    val message: String? = null,
)

fun speedFromMs(ms: Float) = 1f - sqrt((ms / 200f).coerceIn(0f, 1f))
fun msFromSpeed(s: Float) = 200f * (1f - s.coerceIn(0f, 1f)).pow(2)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var state by mutableStateOf(UiState())
        private set

    val recorder = Recorder(app)
    val player = Player()

    private var input: FloatArray? = null
    private var result: ProcessResult? = null
    private var recordJob: Job? = null

    fun startRecording() {
        if (state.phase == Phase.RECORDING || state.phase == Phase.PROCESSING) return
        player.stop()
        state = state.copy(phase = Phase.RECORDING, message = null)
        recordJob = viewModelScope.launch {
            val data = runCatching { recorder.record() }
            data.onSuccess { setInput(it) }
                .onFailure { state = state.copy(phase = if (input != null) Phase.READY else Phase.IDLE, message = "Kayıt başarısız: ${it.message}") }
        }
    }

    fun stopRecording() = recorder.stop()

    fun importFile(uri: Uri) {
        if (state.phase == Phase.RECORDING || state.phase == Phase.PROCESSING) return
        player.stop()
        state = state.copy(phase = Phase.LOADING, progressText = "Dosya açılıyor…", message = null)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { Decoder.decode(getApplication(), uri) } }
                .onSuccess { setInput(it) }
                .onFailure { state = state.copy(phase = if (input != null) Phase.READY else Phase.IDLE, message = "Dosya açılamadı: ${it.message}") }
        }
    }

    private fun setInput(data: FloatArray) {
        val sr = recorder.sampleRate
        if (data.size < sr / 2) {
            state = state.copy(phase = if (input != null) Phase.READY else Phase.IDLE, message = "Kayıt çok kısa")
            return
        }
        input = data
        result = null
        player.setSources(data, null, null)
        player.useProcessed = false
        player.rawGain = 1f
        state = state.copy(
            phase = Phase.READY,
            inputWave = wave(data),
            outputWave = null,
            inputSeconds = data.size.toFloat() / sr,
            analysis = null,
            settingsChanged = false,
        )
    }

    fun process() {
        val x = input ?: return
        if (state.phase == Phase.PROCESSING) return
        player.stop()
        val s = state
        val settings = ProcessSettings(
            preset = s.preset,
            manualKey = if (s.autoKey) null else MusicalKey(s.keyRoot, s.keyScale),
            retuneMs = msFromSpeed(s.speed),
            strength = s.strength,
            humanize = s.humanize,
            reverb = s.reverb,
            noiseReduction = s.noiseReduction,
        )
        state = state.copy(phase = Phase.PROCESSING, progress = 0f, progressText = "Başlıyor…", message = null)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    VocalProcessor.process(x, recorder.sampleRate, settings) { p, t ->
                        viewModelScope.launch(Dispatchers.Main) { state = state.copy(progress = p, progressText = t) }
                    }
                }
            }.onSuccess { r ->
                result = r
                player.setSources(x, r.left, r.right)
                player.useProcessed = true
                // Ham kaydı karşılaştırma için işlenmiş kayda yakın seviyede çal
                player.rawGain = (rms(r.left) / max(rms(x), 1e-6f)).coerceIn(0.5f, 20f)
                state = state.copy(
                    phase = Phase.DONE,
                    outputWave = wave(r.left),
                    settingsChanged = false,
                    analysis = Analysis(
                        keyName = r.key.displayName,
                        keyDetected = r.keyWasDetected,
                        deviationCents = r.avgDeviationCents,
                        notes = r.noteCount,
                        lufs = r.loudnessLufs,
                        noiseReduced = r.noiseReduced,
                        curve = PitchCurve(r.inMidi, r.outMidi, r.key),
                    ),
                )
                if (s.autoKey && r.keyWasDetected) {
                    state = state.copy(keyRoot = r.key.root, keyScale = r.key.scale)
                }
            }.onFailure {
                state = state.copy(phase = Phase.READY, message = "İşleme hatası: ${it.message}")
            }
        }
    }

    fun selectPreset(p: Preset) = update {
        copy(preset = p, speed = speedFromMs(p.retuneMs), strength = p.strength, humanize = p.humanize, reverb = p.reverb)
    }

    fun setSpeed(v: Float) = update { copy(speed = v) }
    fun setStrength(v: Float) = update { copy(strength = v) }
    fun setHumanize(v: Float) = update { copy(humanize = v) }
    fun setReverb(v: Float) = update { copy(reverb = v) }
    fun setNoiseReduction(v: Boolean) = update { copy(noiseReduction = v) }
    fun setAutoKey(v: Boolean) = update { copy(autoKey = v) }
    fun setKey(root: Int, scale: ScaleType) = update { copy(keyRoot = root, keyScale = scale, autoKey = false) }

    private inline fun update(f: UiState.() -> UiState) {
        state = state.f().let { if (it.phase == Phase.DONE) it.copy(settingsChanged = true) else it }
    }

    fun setAB(processed: Boolean) {
        player.useProcessed = processed
    }

    fun export(fmt: ExportFormat) {
        val r = result ?: return
        viewModelScope.launch {
            val msg = runCatching {
                withContext(Dispatchers.IO) { Exporter.saveToMusic(getApplication(), r.left, r.right, r.sampleRate, fmt) }
            }.fold({ "Kaydedildi: $it" }, { "Kaydedilemedi: ${it.message}" })
            state = state.copy(message = msg)
        }
    }

    fun share(fmt: ExportFormat) {
        val r = result ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { Exporter.share(getApplication(), r.left, r.right, r.sampleRate, fmt) }
            }.onFailure { state = state.copy(message = "Paylaşılamadı: ${it.message}") }
        }
    }

    fun clearMessage() {
        state = state.copy(message = null)
    }

    override fun onCleared() {
        recorder.stop()
        player.release()
    }

    private fun wave(x: FloatArray, buckets: Int = 300): FloatArray {
        val out = FloatArray(buckets)
        val per = max(1, x.size / buckets)
        for (b in 0 until buckets) {
            var pk = 0f
            val st = b * per
            for (i in st until minOf(x.size, st + per)) { val a = abs(x[i]); if (a > pk) pk = a }
            out[b] = pk
        }
        val m = out.maxOrNull()?.takeIf { it > 0f } ?: 1f
        for (i in out.indices) out[i] /= m
        return out
    }

    private fun rms(x: FloatArray): Float {
        var s = 0.0
        for (v in x) s += v.toDouble() * v
        return sqrt(s / max(1, x.size)).toFloat()
    }
}
