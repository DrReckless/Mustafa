package com.mustafa.vokalstudyo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object VColors {
    val Bg = Color(0xFF0E0B16)
    val Card = Color(0xFF181325)
    val CardHi = Color(0xFF221B34)
    val Pink = Color(0xFFFF4FA3)
    val Violet = Color(0xFF7C4DFF)
    val Lilac = Color(0xFFB388FF)
    val Text = Color(0xFFF2EEFA)
    val Muted = Color(0xFF9A93AD)
    val Raw = Color(0xFF5E5872)
    val Good = Color(0xFF4ADE80)
    val Accent = Brush.horizontalGradient(listOf(Violet, Pink))
}

@Composable
fun VokalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = VColors.Pink,
            secondary = VColors.Violet,
            tertiary = VColors.Lilac,
            background = VColors.Bg,
            surface = VColors.Card,
            surfaceVariant = VColors.CardHi,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = VColors.Text,
            onSurface = VColors.Text,
            onSurfaceVariant = VColors.Muted,
            outline = VColors.Raw,
        ),
        content = content,
    )
}
