package com.smartalarm.app.ui

import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartalarm.app.data.AccentTheme
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.data.ThemeMode

class HapticController(
    private val view: View,
    private val enabled: Boolean,
    private val timePickerEnabled: Boolean
) {
    fun click() {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }
    fun toggle() {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }
    fun tick() {
        if (enabled && timePickerEnabled) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    fun confirm() {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }
}

@Composable
fun SmartAlarmTheme(
    settings: AppSettings,
    isSystemDark: Boolean,
    content: @Composable () -> Unit
) {
    val dark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val primary = Color(settings.accentTheme.primaryHex)
    val secondary = Color(settings.accentTheme.secondaryHex)

    val colorScheme = if (dark) {
        darkColorScheme(
            primary = primary,
            secondary = secondary,
            background = Color(0xFF070A12),
            surface = Color(0xFF0F1524),
            surfaceVariant = Color(0xFF182238)
        )
    } else {
        lightColorScheme(
            primary = primary,
            secondary = secondary,
            background = Color(0xFFF6F8FC),
            surface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFFEAF0F8)
        )
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}

@Composable
fun AmPmPill(isPm: Boolean, modifier: Modifier = Modifier) {
    val bg = if (isPm) Color(0xFFFFE599) else Color(0xFF1D4ED8).copy(alpha = 0.25f)
    val fg = if (isPm) Color(0xFF7C2D12) else Color(0xFF93C5FD)
    Box(
        modifier = modifier
            .background(bg, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isPm) "PM" else "AM",
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

fun applyAlarmStreamVolume(context: android.content.Context, volumePercent: Int) {
    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
    val target = ((volumePercent.coerceIn(0, 100) / 100f) * maxVol).toInt()
    am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
}
