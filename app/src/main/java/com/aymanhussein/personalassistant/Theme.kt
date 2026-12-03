package com.aymanhussein.personalassistant

import android.content.Context
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Palette {
    val Background = Color(0xFF313338)
    val Surface = Color(0xFF2B2D31)
    val SurfaceDeep = Color(0xFF1E1F22)
    val SurfaceHigh = Color(0xFF383A40)
    val SurfaceElevated = Color(0xFF3F4249)
    val Accent = Color(0xFF5865F2)
    val AccentSoft = Color(0xFF4752C4)
    val AccentGlow = Color(0x405865F2)
    val Text = Color(0xFFDBDEE1)
    val TextStrong = Color(0xFFF2F3F5)
    val TextSecondary = Color(0xFF949BA4)
    val Danger = Color(0xFFF23F43)
    val Success = Color(0xFF23A55A)
    val Hairline = Color(0x1FFFFFFF)

    /** The accent fill used for the user's own bubbles and the send button. */
    val AccentBrush = Brush.linearGradient(listOf(Color(0xFF6D78F5), AccentSoft))

    /** A soft light behind the empty state, so the screen is not a flat block of grey. */
    val EmptyGlow = Brush.radialGradient(
        colors = listOf(AccentGlow, Color.Transparent),
        radius = 620f
    )

    /** Subtle depth at the top of the chat: darker at the edge, settling into the background. */
    val ScreenShade = Brush.verticalGradient(
        colors = listOf(SurfaceDeep.copy(alpha = 0.55f), Background, Background)
    )
}

private val Scheme = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Color.White,
    background = Palette.Background,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Surface,
    onSurfaceVariant = Palette.TextSecondary,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.SurfaceHigh,
    error = Palette.Danger
)

/** Spacing on an 8dp grid. Use these instead of loose numbers. */
object Space {
    val half = 4.dp
    val x1 = 8.dp
    val x2 = 16.dp
    val x3 = 24.dp
    val x4 = 32.dp
}

/** One type scale for the whole app. */
val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    bodyLarge = TextStyle(fontSize = 15.5.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp)
)

/**
 * True when the phone has animations turned off. Every animation in the app checks this and, when it is
 * on, jumps straight to the end state instead of moving.
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Reads the system animation scale once per app start. */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (e: Exception) {
            false
        }
    }
}

/** Dark only, on purpose. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val reduce = rememberReduceMotion()
    CompositionLocalProvider(LocalReduceMotion provides reduce) {
        MaterialTheme(colorScheme = Scheme, typography = AppTypography, content = content)
    }
}

/** How long a motion should take: zero when the phone has animations off. */
@Composable
fun motionMillis(ms: Int): Int = if (LocalReduceMotion.current) 0 else ms

/** Context is only used to read the system setting; kept out of the public API on purpose. */
internal fun animationsOff(context: Context): Boolean = try {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (e: Exception) {
    false
}
