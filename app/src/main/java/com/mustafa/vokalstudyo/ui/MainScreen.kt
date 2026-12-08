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
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import com.mustafa.vokalstudyo.MainViewModel
import com.mustafa.vokalstudyo.Phase
import com.mustafa.vokalstudyo.UiState
import com.mustafa.vokalstudyo.audio.ExportFormat
import com.mustafa.vokalstudyo.dsp.NOTE_NAMES
import com.mustafa.vokalstudyo.dsp.Preset
import com.mustafa.vokalstudyo.dsp.ScaleType
import java.util.Locale

@Composable
fun MainScreen(vm: MainViewModel) {
    val s = vm.state
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startRecording()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { vm.importFile(it) }
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    fun record() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            vm.startRecording()
        } else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun save(fmt: ExportFormat) {
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        vm.export(fmt)
    }

    Scaffold(
        containerColor = VColors.Bg,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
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
            RecordCard(vm, s, onRecord = ::record, onImport = { picker.launch("audio/*") })
            if (s.inputWave != null) {
                SettingsCard(vm, s)
                ProcessButton(vm, s)
            }
            AnimatedVisibility(s.phase == Phase.DONE && s.analysis != null) {
                s.analysis?.let { ResultCard(vm, s, it, ::save) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Header() {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text("Vokal Stüdyo", fontSize = 30.sp, fontWeight = FontWeight.Black, color = VColors.Text)
        Text(
            "Kaydet • Analiz et • Otomatik autotune + mastering",
            fontSize = 13.sp, color = VColors.Muted,
        )
    }
}

@Composable
private fun SectionCard(title: String? = null, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(VColors.Card)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = VColors.Text)
        content()
    }
}

@Composable
private fun RecordCard(vm: MainViewModel, s: UiState, onRecord: () -> Unit, onImport: () -> Unit) {
    val recording = s.phase == Phase.RECORDING
    val level by vm.recorder.level.collectAsState()
    val secs by vm.recorder.seconds.collectAsState()
    val pos by vm.player.position.collectAsState()
    val playing by vm.player.isPlaying.collectAsState()

    SectionCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val pulse = rememberInfiniteTransition(label = "pulse")
            val pScale by pulse.animateFloat(1f, 1.08f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "p")
            val lvl by animateFloatAsState(level, label = "lvl")
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(150.dp)) {
                if (recording) {
                    Box(
                        Modifier
                            .size(150.dp)
                            .scale(0.75f + 0.25f * lvl.coerceIn(0f, 1f) * 1.5f)
                            .clip(CircleShape)
                            .background(VColors.Pink.copy(alpha = 0.18f)),
                    )
                }
                Box(
                    Modifier
                        .size(104.dp)
                        .scale(if (recording) pScale else 1f)
                        .clip(CircleShape)
                        .background(if (recording) Brush.linearGradient(listOf(VColors.Pink, VColors.Pink)) else VColors.Accent)
                        .clickable(enabled = s.phase != Phase.PROCESSING && s.phase != Phase.LOADING) {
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
                    s.inputWave != null -> "Yeni kayıt için dokun"
                    else -> "Kayda başlamak için dokun"
                },
                color = if (recording) VColors.Pink else VColors.Muted,
                fontWeight = if (recording) FontWeight.Bold else FontWeight.Normal,
            )
            if (recording) {
                Text(
                    "İpucu: Telefonu ağzından ~20 cm uzakta tut, sessiz bir ortamda söyle.",
                    color = VColors.Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (!recording) {
            OutlinedButton(
                onClick = onImport,
                enabled = s.phase != Phase.PROCESSING && s.phase != Phase.LOADING,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.FileUpload, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Telefondan ses dosyası seç")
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
                    Text("Ham kayıt • ${fmtTime(s.inputSeconds)}", color = VColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(VColors.Accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "Duraklat" else "Çal", tint = Color.White,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCard(vm: MainViewModel, s: UiState) {
    val enabled = s.phase != Phase.PROCESSING && s.phase != Phase.RECORDING
    SectionCard("Ayarlar") {
        Text("Tarz", color = VColors.Muted, fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Preset.entries.forEach { p ->
                val sel = p == s.preset
                Column(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) VColors.Accent else Brush.linearGradient(listOf(VColors.CardHi, VColors.CardHi)))
                        .clickable(enabled) { vm.selectPreset(p) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(p.label, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
                }
            }
        }
        Text(s.preset.description, color = VColors.Muted, fontSize = 12.sp)

        KeySelector(vm, s, enabled)

        LabeledSlider("Düzeltme hızı", "Yumuşak", "Anında", s.speed, enabled, vm::setSpeed)
        LabeledSlider("Autotune gücü", "Az", "Tam", s.strength, enabled, vm::setStrength)
        LabeledSlider("Doğallık (vibrato koruma)", "Robotik", "Doğal", s.humanize, enabled, vm::setHumanize)
        LabeledSlider("Reverb (yankı)", "Kuru", "Geniş", s.reverb, enabled, vm::setReverb)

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

@Composable
private fun KeySelector(vm: MainViewModel, s: UiState, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Ton (gam)", color = VColors.Text)
            Text(
                if (s.autoKey) "Otomatik tespit edilecek" else "${NOTE_NAMES[s.keyRoot]} ${s.keyScale.label}",
                color = VColors.Muted, fontSize = 12.sp,
            )
        }
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled) {
                Text(if (s.autoKey) "Otomatik" else if (s.keyScale == ScaleType.CHROMATIC) "Kromatik" else "${NOTE_NAMES[s.keyRoot]} ${s.keyScale.label}")
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Otomatik (önerilen)") }, onClick = { vm.setAutoKey(true); open = false })
                DropdownMenuItem(text = { Text("Kromatik (tüm notalar)") }, onClick = { vm.setKey(0, ScaleType.CHROMATIC); open = false })
                for (scale in listOf(ScaleType.MAJOR, ScaleType.MINOR)) {
                    for (root in 0 until 12) {
                        DropdownMenuItem(
                            text = { Text("${NOTE_NAMES[root]} ${scale.label}") },
                            onClick = { vm.setKey(root, scale); open = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledSlider(title: String, left: String, right: String, value: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(title, color = VColors.Text, modifier = Modifier.weight(1f))
            Text("${(value * 100).toInt()}%", color = VColors.Lilac, fontSize = 13.sp)
        }
        Slider(
            value, onChange, enabled = enabled,
            colors = SliderDefaults.colors(thumbColor = VColors.Pink, activeTrackColor = VColors.Pink, inactiveTrackColor = VColors.CardHi),
        )
        Row {
            Text(left, color = VColors.Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(right, color = VColors.Muted, fontSize = 11.sp)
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
    Box(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(VColors.Accent)
            .clickable { vm.process() },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White)
            Spacer(Modifier.width(10.dp))
            Text(
                if (s.phase == Phase.DONE) "Yeni ayarlarla tekrar işle" else "Profesyonel kayda çevir",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(vm: MainViewModel, s: UiState, a: Analysis, onSave: (ExportFormat) -> Unit) {
    val pos by vm.player.position.collectAsState()
    val playing by vm.player.isPlaying.collectAsState()
    var processed by remember { mutableStateOf(true) }

    SectionCard("Sonuç") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoChip("Ton", a.keyName + if (a.keyDetected) " (otomatik)" else "")
            InfoChip("Ortalama sapma", "${a.deviationCents.toInt()} cent")
            InfoChip("Nota", "${a.notes}")
            InfoChip("Ses yüksekliği", String.format(Locale.US, "%.1f LUFS", a.lufs))
            if (a.noiseReduced) InfoChip("Gürültü", "temizlendi")
        }
        Text(tuningComment(a.deviationCents), color = VColors.Muted, fontSize = 12.sp)

        PitchGraph(a.curve)

        // A/B karşılaştırma
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(VColors.CardHi)
                .padding(4.dp),
        ) {
            listOf(false to "Ham kayıt", true to "İşlenmiş").forEach { (proc, label) ->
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
                if (processed) s.outputWave ?: s.inputWave!! else s.inputWave!!,
                if (playing || pos > 0) pos.toFloat() / len else 0f,
                modifier = Modifier.weight(1f),
                onSeek = { vm.player.seekFraction(it) },
            )
        }
        Text("Çalarken geçiş yaparak farkı anında duyabilirsin.", color = VColors.Muted, fontSize = 12.sp)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(Icons.Rounded.Save, "WAV kaydet", Modifier.weight(1f)) { onSave(ExportFormat.WAV) }
            ActionButton(Icons.Rounded.Save, "M4A kaydet", Modifier.weight(1f)) { onSave(ExportFormat.M4A) }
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
        Text(label, fontSize = 13.sp)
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
