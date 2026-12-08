package com.mustafa.vokalstudyo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustafa.vokalstudyo.PitchCurve
import kotlin.math.ceil
import kotlin.math.floor

/** Dalga formu; dokunarak oynatma konumu seçilebilir. */
@Composable
fun Waveform(
    peaks: FloatArray,
    progress: Float,
    modifier: Modifier = Modifier,
    brush: Brush = VColors.Accent,
    height: Int = 72,
    onSeek: ((Float) -> Unit)? = null,
) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(VColors.CardHi)
            .let { m ->
                if (onSeek == null) m else m.pointerInput(Unit) {
                    detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
                }
            },
    ) {
        val n = peaks.size
        if (n == 0) return@Canvas
        val barW = size.width / n
        val mid = size.height / 2
        val playX = size.width * progress
        for (i in 0 until n) {
            val h = (peaks[i] * (size.height * 0.85f)).coerceAtLeast(2f)
            val x = i * barW
            val played = x <= playX
            drawRoundRect(
                brush = if (played) brush else Brush.linearGradient(listOf(VColors.Raw, VColors.Raw)),
                topLeft = Offset(x + barW * 0.15f, mid - h / 2),
                size = Size(barW * 0.7f, h),
                cornerRadius = CornerRadius(barW * 0.35f),
            )
        }
        if (progress > 0f) drawLine(Color.White, Offset(playX, 0f), Offset(playX, size.height), strokeWidth = 2f)
    }
}

/** Perde grafiği: gri = orijinal ses, renkli = autotune sonrası; yatay çizgiler dizideki notalar. */
@Composable
fun PitchGraph(curve: PitchCurve, modifier: Modifier = Modifier) {
    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(VColors.CardHi),
        ) {
            val inp = curve.input
            val out = curve.output
            val n = inp.size
            var lo = Float.MAX_VALUE
            var hi = -Float.MAX_VALUE
            for (v in inp) if (!v.isNaN()) { if (v < lo) lo = v; if (v > hi) hi = v }
            for (v in out) if (!v.isNaN()) { if (v < lo) lo = v; if (v > hi) hi = v }
            if (lo > hi) return@Canvas
            lo = floor(lo) - 1f
            hi = ceil(hi) + 1f
            fun y(m: Float) = size.height * (1f - (m - lo) / (hi - lo))
            // Dizideki notaların çizgileri
            for (note in lo.toInt()..hi.toInt()) {
                if (!curve.key.contains(note)) continue
                val isRoot = ((note % 12) + 12) % 12 == curve.key.root
                drawLine(
                    color = if (isRoot) VColors.Lilac.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.07f),
                    start = Offset(0f, y(note.toFloat())),
                    end = Offset(size.width, y(note.toFloat())),
                    strokeWidth = if (isRoot) 2f else 1f,
                )
            }
            fun path(data: FloatArray): Path {
                val p = Path()
                var pen = false
                val step = maxOf(1, n / 900)
                var i = 0
                while (i < n) {
                    val v = data[i]
                    val x = size.width * i / n
                    if (v.isNaN()) pen = false
                    else if (!pen) { p.moveTo(x, y(v)); pen = true } else p.lineTo(x, y(v))
                    i += step
                }
                return p
            }
            drawPath(path(inp), VColors.Muted.copy(alpha = 0.8f), style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path(out), VColors.Accent, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Box(Modifier.padding(top = 6.dp)) {
            Text(
                "Gri: senin sesin  •  Renkli: autotune sonrası  •  Çizgiler: dizideki notalar",
                color = VColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Normal,
            )
        }
    }
}
