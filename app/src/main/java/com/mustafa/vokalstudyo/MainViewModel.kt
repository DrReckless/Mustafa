package com.mustafa.vokalstudyo

import android.app.Application
import android.content.Context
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
import com.mustafa.vokalstudyo.dsp.Beat
import com.mustafa.vokalstudyo.dsp.BeatAnalyzer
import com.mustafa.vokalstudyo.dsp.BeatGenerator
import com.mustafa.vokalstudyo.dsp.BeatStyle
import com.mustafa.vokalstudyo.dsp.KeySource
import com.mustafa.vokalstudyo.dsp.Loudness
import com.mustafa.vokalstudyo.dsp.MasterStyle
import com.mustafa.vokalstudyo.dsp.MixSettings
import com.mustafa.vokalstudyo.dsp.Mixer
import com.mustafa.vokalstudyo.dsp.MusicalKey
import com.mustafa.vokalstudyo.dsp.Preset
import com.mustafa.vokalstudyo.dsp.ProcessSettings
import com.mustafa.vokalstudyo.dsp.ScaleType
import com.mustafa.vokalstudyo.dsp.VocalProcessor
import com.mustafa.vokalstudyo.dsp.VocalResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

enum class Phase { IDLE, RECORDING, LOADING, READY, PROCESSING, DONE }
enum class BeatMode { NONE, GENERATE, FILE }

data class PitchCurve(val input: FloatArray, val output: FloatArray, val key: MusicalKey)

data class Analysis(
    val keyName: String,
    val keySource: KeySource,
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
    // Beat
    val beatMode: BeatMode = BeatMode.NONE,
    val beatStyle: BeatStyle = BeatStyle.TRAP,
    val beatRoot: Int = 9,
    val beatScale: ScaleType = ScaleType.MINOR,
    val beatBpm: Int = BeatStyle.TRAP.defaultBpm,
    val beatSeconds: Int = 120,
    val beatName: String? = null,
    val beatWave: FloatArray? = null,
    val beatBusy: Boolean = false,
    /** Kayıt beat üzerine mi yapıldı; gecikme ölçüldü mü (null = beat'siz kayıt) */
    val latencyMeasured: Boolean? = null,
    // Söz defteri
    val lyrics: String = "",
    // Efektler
    val preset: Preset = Preset.NATURAL,
    /** 0 = yumuşak, 1 = anında */
    val speed: Float = speedFromMs(Preset.NATURAL.p.retuneMs),
    val strength: Float = Preset.NATURAL.p.strength,
    val humanize: Float = Preset.NATURAL.p.humanize,
    val reverb: Float = Preset.NATURAL.p.reverb,
    val harmony: Float = 0f,
    val doubler: Float = 0f,
    val echo: Float = 0f,
    val noiseReduction: Boolean = true,
    val autoKey: Boolean = true,
    val keyRoot: Int = 9,
    val keyScale: ScaleType = ScaleType.MINOR,
    // Miks
    val vocalDb: Float = 0f,
    val beatDb: Float = 0f,
    val offsetMs: Float = 0f,
    val masterStyle: MasterStyle = MasterStyle.BALANCED,
    val intensity: Float = 0.6f,
    val remixing: Boolean = false,
    // Durum
    val progress: Float = 0f,
    val progressText: String = "",
    val analysis: Analysis? = null,
    val settingsChanged: Boolean = false,
    val message: String? = null,
)

fun speedFromMs(ms: Float) = 1f - sqrt((ms / 200f).coerceIn(0f, 1f))
fun msFromSpeed(s: Float) = 200f * (1f - s.coerceIn(0f, 1f)).pow(2)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var state by mutableStateOf(UiState(lyrics = prefs().getString("lyrics", "") ?: ""))
        private set

    val recorder = Recorder(app)
    /** Ham / işlenmiş karşılaştırma oynatıcısı. */
    val player = Player()
    /** Beat önizleme oynatıcısı. */
    val beatPlayer = Player()

    private val sr get() = recorder.sampleRate
    private var input: FloatArray? = null
    private var rawVocal: FloatArray? = null
    private var beatOffset = 0
    private var beat: Beat? = null
    private var vocal: VocalResult? = null
    private var finalL: FloatArray? = null
    private var finalR: FloatArray? = null
    private var remixJob: Job? = null

    private fun prefs() = getApplication<Application>().getSharedPreferences("vokal", Context.MODE_PRIVATE)

    private val busy get() = state.phase == Phase.RECORDING || state.phase == Phase.PROCESSING || state.phase == Phase.LOADING

    // ---------------- Beat ----------------

    fun setBeatMode(m: BeatMode) {
        state = state.copy(beatMode = m)
        if (m == BeatMode.NONE) removeBeat()
    }

    fun setBeatStyle(s: BeatStyle) {
        state = state.copy(beatStyle = s, beatBpm = s.defaultBpm, beatScale = if (s == BeatStyle.POP) ScaleType.MAJOR else ScaleType.MINOR)
    }

    fun setBeatKey(root: Int, scale: ScaleType) { state = state.copy(beatRoot = root, beatScale = scale) }
    fun setBeatBpm(bpm: Int) { state = state.copy(beatBpm = bpm) }
    fun setBeatSeconds(s: Int) { state = state.copy(beatSeconds = s) }

    fun generateBeat() {
        if (busy || state.beatBusy) return
        val s = state
        beatPlayer.stop()
        state = state.copy(beatBusy = true)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    BeatGenerator.generate(s.beatStyle, MusicalKey(s.beatRoot, s.beatScale), s.beatBpm, s.beatSeconds, Random.nextInt(1, 1_000_000))
                }
            }.onSuccess { setBeat(it) }
                .onFailure { state = state.copy(beatBusy = false, message = "Beat oluşturulamadı: ${it.message}") }
        }
    }

    fun importBeat(uri: Uri) {
        if (busy || state.beatBusy) return
        beatPlayer.stop()
        state = state.copy(beatBusy = true, beatMode = BeatMode.FILE)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    val (l, r) = Decoder.decodeStereo(getApplication(), uri)
                    BeatAnalyzer.analyze(l, r, sr, "Dosyadan beat")
                }
            }.onSuccess { b ->
                val info = buildString {
                    append("Dosyadan beat")
                    b.key?.let { append(" • ${it.displayName}") }
                    if (b.bpm > 0) append(" • ~${b.bpm.toInt()} BPM")
                }
                setBeat(Beat(b.left, b.right, b.sampleRate, b.bpm, b.key, info))
            }.onFailure { state = state.copy(beatBusy = false, message = "Beat açılamadı: ${it.message}") }
        }
    }

    private fun setBeat(b: Beat) {
        beat = b
        beatPlayer.setSources(b.left, b.right)
        beatPlayer.useB = false
        state = state.copy(beatBusy = false, beatName = b.name, beatWave = wave(b.left))
        if (state.phase == Phase.DONE) scheduleRemix(0)
    }

    private fun removeBeat() {
        beatPlayer.stop()
        beat = null
        state = state.copy(beatName = null, beatWave = null)
        if (state.phase == Phase.DONE) scheduleRemix(0)
    }

    // ---------------- Kayıt ----------------

    fun startRecording() {
        if (busy) return
        player.stop(); beatPlayer.stop()
        state = state.copy(phase = Phase.RECORDING, message = null)
        val b = beat
        viewModelScope.launch {
            runCatching { recorder.record(b) }
                .onSuccess { setInput(it.data, it.beatOffset, if (b != null) it.measured else null) }
                .onFailure { state = state.copy(phase = if (input != null) Phase.READY else Phase.IDLE, message = "Kayıt başarısız: ${it.message}") }
        }
    }

    fun stopRecording() = recorder.stop()

    fun importVocal(uri: Uri) {
        if (busy) return
        player.stop(); beatPlayer.stop()
        state = state.copy(phase = Phase.LOADING, progressText = "Dosya açılıyor…", message = null)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { Decoder.decode(getApplication(), uri) } }
                .onSuccess { setInput(it, 0, null) }
                .onFailure { state = state.copy(phase = if (input != null) Phase.READY else Phase.IDLE, message = "Dosya açılamadı: ${it.message}") }
        }
    }

    private fun setInput(data: FloatArray, offset: Int, measured: Boolean?) {
        if (data.size < sr / 2) {
            state = state.copy(phase = if (input != null) Phase.READY else Phase.IDLE, message = "Kayıt çok kısa")
            return
        }
        input = data
        beatOffset = offset
        rawVocal = null
        vocal = null
        finalL = null; finalR = null
        player.setSources(data, data)
        player.useB = false
        state = state.copy(
            phase = Phase.READY,
            inputWave = wave(data),
            outputWave = null,
            inputSeconds = data.size.toFloat() / sr,
            analysis = null,
            settingsChanged = false,
            latencyMeasured = measured,
            offsetMs = 0f,
        )
    }

    // ---------------- İşleme ----------------

    fun process() {
        val x = input ?: return
        if (state.phase == Phase.PROCESSING) return
        player.stop(); beatPlayer.stop()
        val s = state
        val settings = ProcessSettings(
            preset = s.preset,
            manualKey = if (s.autoKey) null else MusicalKey(s.keyRoot, s.keyScale),
            retuneMs = msFromSpeed(s.speed),
            strength = s.strength,
            humanize = s.humanize,
            reverb = s.reverb,
            harmony = s.harmony,
            doubler = s.doubler,
            echo = s.echo,
            noiseReduction = s.noiseReduction,
        )
        val b = beat
        state = state.copy(phase = Phase.PROCESSING, progress = 0f, progressText = "Başlıyor…", message = null)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    val v = VocalProcessor.process(x, sr, settings, b) { p, t ->
                        viewModelScope.launch(Dispatchers.Main) { state = state.copy(progress = p * 0.92f, progressText = t) }
                    }
                    if (rawVocal == null) rawVocal = normalizedRaw(x)
                    v
                }
            }.onSuccess { v ->
                vocal = v
                state = state.copy(
                    progress = 0.94f, progressText = "Miks ve mastering…",
                    analysis = Analysis(
                        keyName = v.key.displayName,
                        keySource = v.keySource,
                        deviationCents = v.avgDeviationCents,
                        notes = v.noteCount,
                        lufs = 0f,
                        noiseReduced = v.noiseReduced,
                        curve = PitchCurve(v.inMidi, v.outMidi, v.key),
                    ),
                )
                if (s.autoKey && v.keySource != KeySource.NONE) state = state.copy(keyRoot = v.key.root, keyScale = v.key.scale)
                remix(firstTime = true)
            }.onFailure {
                state = state.copy(phase = Phase.READY, message = "İşleme hatası: ${it.message}")
            }
        }
    }

    private fun normalizedRaw(x: FloatArray): FloatArray {
        val lufs = Loudness.integrated(listOf(x), sr)
        val g = 10f.pow((VocalProcessor.VOCAL_LUFS - lufs).coerceAtMost(30f) / 20f)
        return FloatArray(x.size) { x[it] * g }
    }

    private suspend fun remix(firstTime: Boolean = false) {
        val v = vocal ?: return
        val raw = rawVocal ?: return
        val s = state
        val mix = MixSettings(s.vocalDb, s.beatDb, s.offsetMs, s.masterStyle, s.intensity)
        val b = beat
        state = state.copy(remixing = true)
        val (fin, rawMix) = withContext(Dispatchers.Default) {
            Mixer.render(v.left, v.right, b, beatOffset, sr, mix) to Mixer.render(raw, raw, b, beatOffset, sr, mix.copy(style = MasterStyle.BALANCED, intensity = 0f))
        }
        finalL = fin.left; finalR = fin.right
        player.setSources(rawMix.left, rawMix.right, fin.left, fin.right, keepPosition = !firstTime)
        if (firstTime) player.useB = true
        state = state.copy(
            phase = Phase.DONE,
            remixing = false,
            outputWave = wave(fin.left),
            settingsChanged = if (firstTime) false else state.settingsChanged,
            analysis = state.analysis?.copy(lufs = fin.lufs),
        )
    }

    private fun scheduleRemix(delayMs: Long = 300) {
        if (vocal == null) return
        remixJob?.cancel()
        remixJob = viewModelScope.launch {
            delay(delayMs)
            remix()
        }
    }

    // ---------------- Ayarlar ----------------

    fun selectPreset(p: Preset) = updateFx {
        copy(
            preset = p, speed = speedFromMs(p.p.retuneMs), strength = p.p.strength, humanize = p.p.humanize, reverb = p.p.reverb,
            harmony = max(p.p.harmony, p.p.harmonyLow), doubler = p.p.doubler, echo = p.p.echo,
        )
    }

    fun setSpeed(v: Float) = updateFx { copy(speed = v) }
    fun setStrength(v: Float) = updateFx { copy(strength = v) }
    fun setHumanize(v: Float) = updateFx { copy(humanize = v) }
    fun setReverb(v: Float) = updateFx { copy(reverb = v) }
    fun setHarmony(v: Float) = updateFx { copy(harmony = v) }
    fun setDoubler(v: Float) = updateFx { copy(doubler = v) }
    fun setEcho(v: Float) = updateFx { copy(echo = v) }
    fun setNoiseReduction(v: Boolean) = updateFx { copy(noiseReduction = v) }
    fun setAutoKey(v: Boolean) = updateFx { copy(autoKey = v) }
    fun setKey(root: Int, scale: ScaleType) = updateFx { copy(keyRoot = root, keyScale = scale, autoKey = false) }

    private inline fun updateFx(f: UiState.() -> UiState) {
        state = state.f().let { if (it.phase == Phase.DONE) it.copy(settingsChanged = true) else it }
    }

    fun setVocalDb(v: Float) { state = state.copy(vocalDb = v); scheduleRemix() }
    fun setBeatDb(v: Float) { state = state.copy(beatDb = v); scheduleRemix() }
    fun setOffsetMs(v: Float) { state = state.copy(offsetMs = v); scheduleRemix() }
    fun setMasterStyle(m: MasterStyle) { state = state.copy(masterStyle = m); scheduleRemix(0) }
    fun setIntensity(v: Float) { state = state.copy(intensity = v); scheduleRemix() }

    fun setLyrics(t: String) {
        state = state.copy(lyrics = t)
        prefs().edit().putString("lyrics", t).apply()
    }

    fun setAB(processed: Boolean) {
        player.useB = processed
    }

    // ---------------- Dışa aktarma ----------------

    private suspend fun exportData(vocalOnly: Boolean): Pair<FloatArray, FloatArray>? {
        if (!vocalOnly) return finalL?.let { it to finalR!! }
        val v = vocal ?: return null
        val s = state
        return withContext(Dispatchers.Default) {
            val m = Mixer.render(v.left, v.right, null, 0, sr, MixSettings(style = s.masterStyle, intensity = s.intensity))
            m.left to m.right
        }
    }

    fun export(fmt: ExportFormat, vocalOnly: Boolean = false) {
        viewModelScope.launch {
            val data = exportData(vocalOnly) ?: return@launch
            val msg = runCatching {
                withContext(Dispatchers.IO) { Exporter.saveToMusic(getApplication(), data.first, data.second, sr, fmt) }
            }.fold({ "Kaydedildi: $it" }, { "Kaydedilemedi: ${it.message}" })
            state = state.copy(message = msg)
        }
    }

    fun share(fmt: ExportFormat) {
        viewModelScope.launch {
            val data = exportData(false) ?: return@launch
            runCatching {
                withContext(Dispatchers.IO) { Exporter.share(getApplication(), data.first, data.second, sr, fmt) }
            }.onFailure { state = state.copy(message = "Paylaşılamadı: ${it.message}") }
        }
    }

    fun clearMessage() {
        state = state.copy(message = null)
    }

    override fun onCleared() {
        recorder.stop()
        player.release()
        beatPlayer.release()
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
}
