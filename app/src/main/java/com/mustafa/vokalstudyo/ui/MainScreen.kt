package com.mustafa.vokalstudyo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mustafa.vokalstudyo.Analysis
import com.mustafa.vokalstudyo.BeatMode
import com.mustafa.vokalstudyo.MainViewModel
import com.mustafa.vokalstudyo.Phase
import com.mustafa.vokalstudyo.UiState
import com.mustafa.vokalstudyo.audio.ExportFormat
import com.mustafa.vokalstudyo.dsp.BeatStyle
import com.mustafa.vokalstudyo.dsp.KeySource
import com.mustafa.vokalstudyo.dsp.MasterStyle
import com.mustafa.vokalstudyo.dsp.NOTE_NAMES
import com.mustafa.vokalstudyo.dsp.Preset
import com.mustafa.vokalstudyo.dsp.ScaleType
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MainScreen(vm: MainViewModel) {
    val s = vm.state
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startRecording()
    }
    val vocalPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.importVocal(it) } }
    val beatPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.importBeat(it) } }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    fun record() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.startRecording()
        } else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun save(fmt: ExportFormat, vocalOnly: Boolean) {
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        vm.export(fmt, vocalOnly)
    }

    Scaffold(containerColor = VColors.Bg, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Header()
            BeatCard(vm, s, onPickFile = { beatPicker.launch("audio/*") })
            LyricsCard(vm, s)
            RecordCard(vm, s, onRecord = ::record, onImport = { vocalPicker.launch("audio/*") })
            if (s.inputWave != null) {
                EffectsCard(vm, s)
                ProcessButton(vm, s)
            }
            AnimatedVisibility(s.phase == Phase.DONE && s.analysis != null) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    MixCard(vm, s)
                    s.analysis?.let { ResultCard(vm, s, it, ::save) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Header() {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text("Vokal Stüdyo", fontSize = 30.sp, fontWeight = FontWeight.Black, color = VColors.Text)
        Text("Beat seç • Kaydet • Autotune + efekt • Miks ve mastering", fontSize = 13.sp, color = VColors.Muted)
    }
}

@Composable
private fun SectionCard(title: String? = null, step: Int? = null, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(VColors.Card)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step != null) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(VColors.Accent),
                        contentAlignment = Alignment.Center,
                    ) { Text("$step", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(10.dp))
                }
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = VColors.Text)
            }
        }
        content()
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, enabled: Boolean = true, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) VColors.Accent else Brush.linearGradient(listOf(VColors.CardHi, VColors.CardHi)))
            .clickable(enabled) { onClick() }
            .padding(horizontal = if (small) 12.dp else 14.dp, vertical = if (small) 8.dp else 10.dp),
    ) {
        Text(
            label, fontWeight = FontWeight.Bold, fontSize = if (small) 13.sp else 14.sp,
            color = if (enabled) Color.White else VColors.Muted,
        )
    }
}

// ---------------- 1. Beat ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BeatCard(vm: MainViewModel, s: UiState, onPickFile: () -> Unit) {
    val enabled = s.phase != Phase.RECORDING && s.phase != Phase.PROCESSING && !s.beatBusy
    val playing by vm.beatPlayer.isPlaying.collectAsState()
    val pos by vm.beatPlayer.position.collectAsState()
    SectionCard("Beat (altyapı)", 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Beat yok", s.beatMode == BeatMode.NONE, enabled, small = true) { vm.setBeatMode(BeatMode.NONE) }
            Chip("Beat üret", s.beatMode == BeatMode.GENERATE, enabled, small = true) { vm.setBeatMode(BeatMode.GENERATE) }
            Chip("Dosyadan", s.beatMode == BeatMode.FILE, enabled, small = true) { vm.setBeatMode(BeatMode.FILE) }
        }
        when (s.beatMode) {
            BeatMode.NONE -> Text("Sadece sesini kaydedebilir ya da bir beat üzerine söyleyebilirsin.", color = VColors.Muted, fontSize = 12.sp)
            BeatMode.GENERATE -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BeatStyle.entries.forEach { st -> Chip(st.label, st == s.beatStyle, enabled, small = true) { vm.setBeatStyle(st) } }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ton", color = VColors.Text, modifier = Modifier.weight(1f))
                    KeyMenu(
                        label = "${NOTE_NAMES[s.beatRoot]} ${s.beatScale.label}", enabled = enabled, includeAuto = false,
                        onAuto = {}, onKey = { r, sc -> vm.setBeatKey(r, sc) },
                    )
                }
                Column {
                    Row {
                        Text("Tempo", color = VColors.Text, modifier = Modifier.weight(1f))
                        Text("${s.beatBpm} BPM", color = VColors.Lilac, fontSize = 13.sp)
                    }
                    Slider(
                        s.beatBpm.toFloat(), { vm.setBeatBpm(it.roundToInt()) }, enabled = enabled,
                        valueRange = s.beatStyle.minBpm.toFloat()..s.beatStyle.maxBpm.toFloat(),
                        colors = sliderColors(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Süre", color = VColors.Text, modifier = Modifier.weight(1f))
                    listOf(60 to "1 dk", 120 to "2 dk", 180 to "3 dk").forEach { (sec, l) ->
                        Chip(l, s.beatSeconds == sec, enabled, small = true) { vm.setBeatSeconds(sec) }
                    }
                }
                GradientButton(
                    if (s.beatName == null) "Beat oluştur" else "Yeni beat oluştur", Icons.Rounded.Casino,
                    enabled = enabled, height = 50,
                ) { vm.generateBeat() }
            }
            BeatMode.FILE -> {
                OutlinedButton(onClick = onPickFile, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.FileUpload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Telefondan beat seç (MP3, WAV…)")
                }
                Text("Tonu ve temposu otomatik bulunur.", color = VColors.Muted, fontSize = 12.sp)
            }
        }
        if (s.beatBusy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = VColors.Pink, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Beat hazırlanıyor…", color = VColors.Muted)
            }
        }
        if (s.beatMode != BeatMode.NONE && s.beatWave != null && !s.beatBusy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayButton(playing, size = 44) { vm.beatPlayer.toggle() }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    val len = vm.beatPlayer.length().coerceAtLeast(1)
                    Waveform(
                        s.beatWave, if (playing || pos > 0) pos.toFloat() / len else 0f, height = 48,
                        brush = Brush.horizontalGradient(listOf(VColors.Lilac, VColors.Violet)),
                        onSeek = { vm.beatPlayer.seekFraction(it) },
                    )
                    Text(s.beatName ?: "", color = VColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// ---------------- Söz defteri ----------------

@Composable
private fun LyricsCard(vm: MainViewModel, s: UiState) {
    var open by remember { mutableStateOf(false) }
    SectionCard {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Söz defteri", fontWeight = FontWeight.Bold, color = VColors.Text)
                Text(
                    if (s.lyrics.isBlank()) "Sözlerini yaz, kayıt sırasında ekranda görünsün" else s.lyrics.lines().first().take(40) + "…",
                    color = VColors.Muted, fontSize = 12.sp,
                )
            }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = VColors.Muted)
        }
        if (open) {
            OutlinedTextField(
                value = s.lyrics, onValueChange = vm::setLyrics,
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                placeholder = { Text("Şarkı sözlerini buraya yaz…") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VColors.Pink, unfocusedBorderColor = VColors.CardHi, cursorColor = VColors.Pink,
                ),
            )
        }
    }
}

// ---------------- 2. Kayıt ----------------

@Composable
private fun RecordCard(vm: MainViewModel, s: UiState, onRecord: () -> Unit, onImport: () -> Unit) {
    val recording = s.phase == Phase.RECORDING
    val level by vm.recorder.level.collectAsState()
    val secs by vm.recorder.seconds.collectAsState()
    val pos by vm.player.position.collectAsState()
    val playing by vm.player.isPlaying.collectAsState()
    val withBeat = s.beatMode != BeatMode.NONE && s.beatWave != null

    SectionCard("Kayıt", 2) {
        if (withBeat && !recording) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(VColors.CardHi).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Headphones, null, tint = VColors.Lilac, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Kulaklık tak: beat kulaklıktan çalar, mikrofon sadece sesini alır. Senkron otomatik ayarlanır.",
                    color = VColors.Text, fontSize = 12.sp,
                )
            }
        }
        if (recording && s.lyrics.isNotBlank()) {
            Box(
                Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(12.dp))
                    .background(VColors.CardHi).verticalScroll(rememberScrollState()).padding(14.dp),
            ) { Text(s.lyrics, color = VColors.Text, fontSize = 18.sp, lineHeight = 26.sp) }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val pulse = rememberInfiniteTransition(label = "pulse")
            val pScale by pulse.animateFloat(1f, 1.08f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "p")
            val lvl by animateFloatAsState(level, label = "lvl")
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(150.dp)) {
                if (recording) {
                    Box(
                        Modifier.size(150.dp).scale(0.75f + 0.375f * lvl.coerceIn(0f, 1f))
                            .clip(CircleShape).background(VColors.Pink.copy(alpha = 0.18f)),
                    )
                }
                Box(
                    Modifier
                        .size(104.dp)
                        .scale(if (recording) pScale else 1f)
                        .clip(CircleShape)
                        .background(if (recording) Brush.linearGradient(listOf(VColors.Pink, VColors.Pink)) else VColors.Accent)
                        .clickable(enabled = s.phase != Phase.PROCESSING && s.phase != Phase.LOADING && !s.beatBusy) {
                            if (recording) vm.stopRecording() else onRecord()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (recording) "Kaydı durdur" else "Kayda başla",
                        tint = Color.White, modifier = Modifier.size(48.dp),
                    )
                }
            }
            Text(
                when {
                    recording -> "Kaydediliyor  " + fmtTime(secs)
                    s.phase == Phase.LOADING -> s.progressText
                    withBeat -> "Beat ile kayda başlamak için dokun"
                    s.inputWave != null -> "Yeni kayıt için dokun"
                    else -> "Kayda başlamak için dokun"
                },
                color = if (recording) VColors.Pink else VColors.Muted,
                fontWeight = if (recording) FontWeight.Bold else FontWeight.Normal,
            )
        }
        if (!recording) {
            OutlinedButton(
                onClick = onImport,
                enabled = s.phase != Phase.PROCESSING && s.phase != Phase.LOADING,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.FileUpload, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Hazır vokal kaydı seç")
            }
        }
        if (s.inputWave != null && !recording && s.phase != Phase.DONE) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayButton(playing) { vm.setAB(false); vm.player.toggle() }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    val len = vm.player.length().coerceAtLeast(1)
                    Waveform(
                        s.inputWave, if (playing || pos > 0) pos.toFloat() / len else 0f,
                        brush = Brush.horizontalGradient(listOf(VColors.Lilac, VColors.Lilac)),
                        onSeek = { vm.player.seekFraction(it) },
                    )
                    Text("Ham vokal • ${fmtTime(s.inputSeconds)}", color = VColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, size: Int = 52, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(VColors.Accent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "Duraklat" else "Çal", tint = Color.White,
        )
    }
}

// ---------------- 3. Efektler ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EffectsCard(vm: MainViewModel, s: UiState) {
    val enabled = s.phase != Phase.PROCESSING && s.phase != Phase.RECORDING
    var advanced by remember { mutableStateOf(false) }
    SectionCard("Ses efekti", 3) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Preset.entries.forEach { p -> Chip(p.label, p == s.preset, enabled) { vm.selectPreset(p) } }
        }
        Text(s.preset.description, color = VColors.Muted, fontSize = 12.sp)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ton (gam)", color = VColors.Text)
                Text(
                    if (s.autoKey) (if (s.beatWave != null) "Otomatik (beat'ten)" else "Otomatik tespit") else "${NOTE_NAMES[s.keyRoot]} ${s.keyScale.label}",
                    color = VColors.Muted, fontSize = 12.sp,
                )
            }
            KeyMenu(
                label = if (s.autoKey) "Otomatik" else if (s.keyScale == ScaleType.CHROMATIC) "Kromatik" else "${NOTE_NAMES[s.keyRoot]} ${s.keyScale.label}",
                enabled = enabled, includeAuto = true, onAuto = { vm.setAutoKey(true) }, onKey = { r, sc -> vm.setKey(r, sc) },
            )
        }

        LabeledSlider("Doğallık (vibrato koruma)", "Robotik", "Doğal", s.humanize, enabled, vm::setHumanize)
        LabeledSlider("Reverb (yankı)", "Kuru", "Geniş", s.reverb, enabled, vm::setReverb)

        Row(
            Modifier.fillMaxWidth().clickable { advanced = !advanced }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Gelişmiş ayarlar", color = VColors.Lilac, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = VColors.Lilac)
        }
        if (advanced) {
            LabeledSlider("Düzeltme hızı", "Yumuşak", "Anında", s.speed, enabled, vm::setSpeed)
            LabeledSlider("Autotune gücü", "Az", "Tam", s.strength, enabled, vm::setStrength)
            LabeledSlider("Armoni", "Yok", "Belirgin", s.harmony, enabled, vm::setHarmony)
            LabeledSlider("Ses katlama", "Yok", "Geniş", s.doubler, enabled, vm::setDoubler)
            LabeledSlider("Eko (tempoya uygun)", "Yok", "Belirgin", s.echo, enabled, vm::setEcho)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Gürültü azaltma", color = VColors.Text)
                    Text("Uğultu ve arka plan sesini temizler", color = VColors.Muted, fontSize = 12.sp)
                }
                Switch(
                    s.noiseReduction, vm::setNoiseReduction, enabled = enabled,
                    colors = SwitchDefaults.colors(checkedTrackColor = VColors.Pink),
                )
            }
        }
    }
}

@Composable
private fun KeyMenu(label: String, enabled: Boolean, includeAuto: Boolean, onAuto: () -> Unit, onKey: (Int, ScaleType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(label) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (includeAuto) {
                DropdownMenuItem(text = { Text("Otomatik (önerilen)") }, onClick = { onAuto(); open = false })
                DropdownMenuItem(text = { Text("Kromatik (tüm notalar)") }, onClick = { onKey(0, ScaleType.CHROMATIC); open = false })
            }
            for (scale in listOf(ScaleType.MINOR, ScaleType.MAJOR)) {
                for (root in 0 until 12) {
                    DropdownMenuItem(text = { Text("${NOTE_NAMES[root]} ${scale.label}") }, onClick = { onKey(root, scale); open = false })
                }
            }
        }
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = VColors.Pink, activeTrackColor = VColors.Pink, inactiveTrackColor = VColors.CardHi)

@Composable
private fun LabeledSlider(
    title: String, left: String, right: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float> = 0f..1f, valueText: String = "${(value * 100).toInt()}%",
) {
    Column {
        Row {
            Text(title, color = VColors.Text, modifier = Modifier.weight(1f))
            Text(valueText, color = VColors.Lilac, fontSize = 13.sp)
        }
        Slider(value, onChange, enabled = enabled, valueRange = range, colors = sliderColors())
        Row {
            Text(left, color = VColors.Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(right, color = VColors.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun GradientButton(text: String, icon: ImageVector, enabled: Boolean = true, height: Int = 60, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) VColors.Accent else Brush.linearGradient(listOf(VColors.CardHi, VColors.CardHi)))
            .clickable(enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White)
            Spacer(Modifier.width(10.dp))
            Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (height >= 60) 17.sp else 15.sp)
        }
    }
}

@Composable
private fun ProcessButton(vm: MainViewModel, s: UiState) {
    if (s.phase == Phase.PROCESSING) {
        SectionCard {
            Text(s.progressText, color = VColors.Text, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                progress = { s.progress },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = VColors.Pink, trackColor = VColors.CardHi,
            )
            Text("${(s.progress * 100).toInt()}%", color = VColors.Muted, fontSize = 12.sp)
        }
        return
    }
    val show = s.phase == Phase.READY || (s.phase == Phase.DONE && s.settingsChanged)
    if (!show) return
    GradientButton(
        if (s.phase == Phase.DONE) "Yeni efekt ayarlarıyla tekrar işle" else "Profesyonel kayda çevir",
        Icons.Rounded.AutoAwesome,
    ) { vm.process() }
}

// ---------------- 4. Miks ve mastering ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MixCard(vm: MainViewModel, s: UiState) {
    val hasBeat = s.beatWave != null
    SectionCard("Miks ve mastering", 4) {
        LabeledSlider(
            "Vokal seviyesi", "-12 dB", "+12 dB", s.vocalDb, true, vm::setVocalDb,
            range = -12f..12f, valueText = dbText(s.vocalDb),
        )
        if (hasBeat) {
            LabeledSlider(
                "Beat seviyesi", "-12 dB", "+12 dB", s.beatDb, true, vm::setBeatDb,
                range = -12f..12f, valueText = dbText(s.beatDb),
            )
            LabeledSlider(
                "Senkron (vokal zamanlaması)", "Daha erken", "Daha geç", s.offsetMs, true, vm::setOffsetMs,
                range = -300f..300f, valueText = "${s.offsetMs.roundToInt()} ms",
            )
            Text(
                when (s.latencyMeasured) {
                    true -> "Gecikme cihazın saatinden ölçülüp otomatik düzeltildi. Gerekirse ince ayar yap."
                    false -> "Gecikme bu cihazda ölçülemedi, tahmini değer kullanıldı. Ses beat'ten kayıyorsa ayarla."
                    null -> "Vokal beat'in başından itibaren yerleştirildi. Gerekirse kaydır."
                },
                color = VColors.Muted, fontSize = 12.sp,
            )
        }
        Text("Mastering karakteri", color = VColors.Text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MasterStyle.entries.forEach { m -> Chip(m.label, m == s.masterStyle, small = true) { vm.setMasterStyle(m) } }
        }
        Text(s.masterStyle.description, color = VColors.Muted, fontSize = 12.sp)
        LabeledSlider("Mastering yoğunluğu", "Hafif", "Yoğun", s.intensity, true, vm::setIntensity)
        if (s.remixing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = VColors.Pink, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Miks güncelleniyor…", color = VColors.Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun dbText(v: Float) = (if (v > 0) "+" else "") + String.format(Locale.US, "%.1f dB", v)

// ---------------- Sonuç ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(vm: MainViewModel, s: UiState, a: Analysis, onSave: (ExportFormat, Boolean) -> Unit) {
    val pos by vm.player.position.collectAsState()
    val playing by vm.player.isPlaying.collectAsState()
    var processed by remember { mutableStateOf(true) }
    val hasBeat = s.beatWave != null

    SectionCard("Sonuç") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoChip("Ton", a.keyName + when (a.keySource) {
                KeySource.BEAT -> " (beat'ten)"; KeySource.VOICE -> " (sesten)"; else -> ""
            })
            InfoChip("Ortalama sapma", "${a.deviationCents.toInt()} cent")
            InfoChip("Nota", "${a.notes}")
            InfoChip("Ses yüksekliği", String.format(Locale.US, "%.1f LUFS", a.lufs))
            if (a.noiseReduced) InfoChip("Gürültü", "temizlendi")
        }
        Text(tuningComment(a.deviationCents), color = VColors.Muted, fontSize = 12.sp)

        PitchGraph(a.curve)

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(VColors.CardHi).padding(4.dp),
        ) {
            listOf(false to "Ham", true to "İşlenmiş").forEach { (proc, label) ->
                val sel = processed == proc
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) VColors.Accent else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                        .clickable { processed = proc; vm.setAB(proc) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = Color.White, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayButton(playing) { vm.setAB(processed); vm.player.toggle() }
            Spacer(Modifier.width(10.dp))
            val len = vm.player.length().coerceAtLeast(1)
            Waveform(
                s.outputWave ?: s.inputWave!!,
                if (playing || pos > 0) pos.toFloat() / len else 0f,
                modifier = Modifier.weight(1f),
                onSeek = { vm.player.seekFraction(it) },
            )
        }
        Text(
            if (hasBeat) "Beat ile birlikte çalar. Çalarken geçiş yaparak farkı duyabilirsin." else "Çalarken geçiş yaparak farkı anında duyabilirsin.",
            color = VColors.Muted, fontSize = 12.sp,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(Icons.Rounded.Save, "WAV kaydet", Modifier.weight(1f)) { onSave(ExportFormat.WAV, false) }
            ActionButton(Icons.Rounded.Save, "M4A kaydet", Modifier.weight(1f)) { onSave(ExportFormat.M4A, false) }
        }
        if (hasBeat) {
            ActionButton(Icons.Rounded.Save, "Sadece vokali kaydet (WAV)", Modifier.fillMaxWidth()) { onSave(ExportFormat.WAV, true) }
        }
        Button(
            onClick = { vm.share(ExportFormat.M4A) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = VColors.Pink),
        ) {
            Icon(Icons.Rounded.Share, null)
            Spacer(Modifier.width(8.dp))
            Text("Paylaş (WhatsApp, Instagram…)", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.height(48.dp), shape = RoundedCornerShape(14.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun InfoChip(title: String, value: String) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, VColors.CardHi, RoundedCornerShape(12.dp))
            .background(VColors.CardHi.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(title, color = VColors.Muted, fontSize = 11.sp)
        Text(value, color = VColors.Text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

private fun tuningComment(cents: Float) = when {
    cents < 12 -> "Harika! Zaten oldukça akortlu söylüyorsun; autotune ince ayar yaptı."
    cents < 25 -> "İyi bir performans. Küçük detonlar düzeltildi."
    cents < 40 -> "Belirgin detonlar vardı, autotune bunları notalara oturttu."
    else -> "Ses perdesi notalardan epey uzaktı. Farklı bir ton seçmeyi ya da \"Kromatik\" modu denemeyi düşünebilirsin."
}

private fun fmtTime(sec: Float): String {
    val t = sec.toInt()
    return String.format(Locale.US, "%d:%02d", t / 60, t % 60)
}
