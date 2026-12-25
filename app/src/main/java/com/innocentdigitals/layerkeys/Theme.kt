package com.innocentdigitals.layerkeys

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Colour palette for one app theme. */
data class LkPalette(
    val name: String,
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val display: Color,       // the "LCD" now-playing panel
    val displayText: Color,
    val displayMuted: Color,
    val good: Color = Color(0xFF3DDC84),
    val danger: Color = Color(0xFFE5484D)
)

val LK_THEMES: List<LkPalette> = listOf(
    LkPalette(
        name = "Stage Red", dark = true,
        bg = Color(0xFF0F0F10), surface = Color(0xFF1A1A1C), surfaceHigh = Color(0xFF242427), border = Color(0xFF2E2E32),
        text = Color(0xFFEDEDED), muted = Color(0xFF8C8C93), accent = Color(0xFFD7261E), onAccent = Color.White,
        display = Color(0xFF151517), displayText = Color.White, displayMuted = Color(0xFF8C8C93)
    ),
    LkPalette(
        name = "Midnight Blue", dark = true,
        bg = Color(0xFF0B0D12), surface = Color(0xFF151A22), surfaceHigh = Color(0xFF1D242F), border = Color(0xFF263040),
        text = Color(0xFFE8ECF2), muted = Color(0xFF7F8999), accent = Color(0xFF3D8BFF), onAccent = Color.White,
        display = Color(0xFF10151C), displayText = Color.White, displayMuted = Color(0xFF7F8999)
    ),
    LkPalette(
        name = "Studio Grey", dark = false,
        bg = Color(0xFFCDD0D4), surface = Color(0xFFE1E3E6), surfaceHigh = Color(0xFFD5D8DC), border = Color(0xFFB3B7BD),
        text = Color(0xFF1E2227), muted = Color(0xFF5A6068), accent = Color(0xFFE0561C), onAccent = Color.White,
        display = Color(0xFF1C2127), displayText = Color(0xFFF4F6F8), displayMuted = Color(0xFF9AA2AD)
    )
)

val LocalLk = staticCompositionLocalOf { LK_THEMES[1] }

@Composable
fun LayerKeysTheme(themeIndex: Int, content: @Composable () -> Unit) {
    val p = LK_THEMES[themeIndex.coerceIn(0, LK_THEMES.size - 1)]
    val scheme = if (p.dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.onAccent, secondary = p.accent, onSecondary = p.onAccent,
            primaryContainer = p.accent.copy(alpha = 0.25f), onPrimaryContainer = p.text,
            background = p.bg, onBackground = p.text, surface = p.surface, onSurface = p.text,
            surfaceVariant = p.surfaceHigh, onSurfaceVariant = p.muted, outline = p.border, outlineVariant = p.border,
            error = p.danger
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.onAccent, secondary = p.accent, onSecondary = p.onAccent,
            primaryContainer = p.accent.copy(alpha = 0.2f), onPrimaryContainer = p.text,
            background = p.bg, onBackground = p.text, surface = p.surface, onSurface = p.text,
            surfaceVariant = p.surfaceHigh, onSurfaceVariant = p.muted, outline = p.border, outlineVariant = p.border,
            error = p.danger
        )
    }
    val view = LocalView.current
    SideEffect {
        val ctx = view.context
        if (ctx is Activity) {
            val w = ctx.window
            w.statusBarColor = p.bg.toArgb()
            w.navigationBarColor = p.bg.toArgb()
            val c = WindowCompat.getInsetsController(w, view)
            c.isAppearanceLightStatusBars = !p.dark
            c.isAppearanceLightNavigationBars = !p.dark
        }
    }
    CompositionLocalProvider(LocalLk provides p) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(24.dp)
            ),
            content = content
        )
    }
}

/** Flat matte card with a hairline border, like a hardware panel. */
@Composable
fun LkCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalLk.current
    Column(
        modifier
            .fillMaxWidth()
            .background(p.surface, RoundedCornerShape(14.dp))
            .border(BorderStroke(1.dp, p.border), RoundedCornerShape(14.dp))
            .padding(12.dp),
        content = content
    )
}

/** Card whose body collapses, so long editors stay easy to scan. */
@Composable
fun SectionCard(title: String, subtitle: String? = null, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(startOpen) }
    val p = LocalLk.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(p.surface, RoundedCornerShape(14.dp))
            .border(BorderStroke(1.dp, p.border), RoundedCornerShape(14.dp))
            .animateContentSize()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                if (subtitle != null) Text(subtitle, fontSize = 11.sp, color = p.muted)
            }
            TextButton(onClick = { open = !open }) { Text(if (open) "Hide" else "Edit") }
        }
        if (open) {
            Column(Modifier.padding(bottom = 8.dp), content = content)
        }
    }
}
