package com.mustafa.vokalstudyo.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.mustafa.vokalstudyo.MainActivity
import com.mustafa.vokalstudyo.MainViewModel
import androidx.lifecycle.ViewModelProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** Arayüzün ekran görüntülerini üretir (görsel kontrol için). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h880dp-xxhdpi", sdk = [34])
class ScreenshotTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[MainViewModel::class.java]

    @Test
    fun screens() {
        rule.onRoot().captureRoboImage("build/screens/1_bos.png")

        // Beat üret
        rule.runOnUiThread { vm().setBeatMode(com.mustafa.vokalstudyo.BeatMode.GENERATE); vm().setBeatSeconds(60); vm().generateBeat() }
        rule.waitUntil(60_000) { vm().state.beatWave != null }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/1b_beat.png")

        val sr = 44100
        val melody = intArrayOf(57, 60, 64, 62, 60, 59, 57, 64)
        var phase = 0.0
        val x = FloatArray(sr * 6) { i ->
            val t = i.toFloat() / sr
            val ni = (t / 0.75f).toInt().coerceAtMost(melody.size - 1)
            val f = 440.0 * 2.0.pow((melody[ni] + 0.35 + 0.2 * sin(2 * PI * 5.5 * t) - 69) / 12.0)
            phase += 2 * PI * f / sr
            val inNote = t - ni * 0.75f
            val env = if (inNote > 0.68f) 0f else 1f
            (0.3 * env * (sin(phase) + 0.4 * sin(2 * phase))).toFloat()
        }
        rule.runOnUiThread {
            val m = vm()
            val method = MainViewModel::class.java.getDeclaredMethod("setInput", FloatArray::class.java, Int::class.java, java.lang.Boolean::class.java)
            method.isAccessible = true
            method.invoke(m, x, 44100, true)
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/2_kayit_hazir.png")

        rule.runOnUiThread { vm().selectPreset(com.mustafa.vokalstudyo.dsp.Preset.HARMONY) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/2b_efektler.png")
        rule.runOnUiThread { vm().process() }
        rule.waitUntil(120_000) { vm().state.phase == com.mustafa.vokalstudyo.Phase.DONE }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/3_sonuc.png")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/4_sonuc_alt.png")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/5_sonuc_en_alt.png")
    }
}
