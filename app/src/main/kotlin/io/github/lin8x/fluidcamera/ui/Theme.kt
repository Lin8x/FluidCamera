package io.github.lin8x.fluidcamera.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The approved mockup's colours (mockups/camera/styles.css). */
object Brand {
    val accentOnDark = Color(0xFF5FD4D0)
    val rec = Color(0xFFFF4B3E)
    val ok = Color(0xFF3DDC84)
    val scrim = Color(0x99000000)
    val pill = Color(0x73000000)
}

private val Dark = darkColorScheme(
    primary = Color(0xFF5FD4D0), onPrimary = Color(0xFF00312F),
    primaryContainer = Color(0xFF11403E), onPrimaryContainer = Color(0xFFC4ECEA),
    secondaryContainer = Color(0xFF11403E), onSecondaryContainer = Color(0xFFC4ECEA),
    background = Color(0xFF0C1112), onBackground = Color(0xFFE2EBEA),
    surface = Color(0xFF0C1112), onSurface = Color(0xFFE2EBEA),
    surfaceVariant = Color(0xFF1F2A2B), onSurfaceVariant = Color(0xFF9DB0AE),
    surfaceContainerLowest = Color(0xFF070B0B), surfaceContainerLow = Color(0xFF121A1B),
    surfaceContainer = Color(0xFF172021), surfaceContainerHigh = Color(0xFF1F2A2B), surfaceContainerHighest = Color(0xFF2A3536),
    outline = Color(0xFF4A5958), outlineVariant = Color(0xFF2A3536),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    tertiary = Color(0xFFFFB68D),
)

private val Light = lightColorScheme(
    primary = Color(0xFF00696A), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC4ECEA), onPrimaryContainer = Color(0xFF00201F),
    secondaryContainer = Color(0xFFC4ECEA), onSecondaryContainer = Color(0xFF00201F),
    background = Color(0xFFEEF3F2), onBackground = Color(0xFF0F1615),
    surface = Color(0xFFEEF3F2), onSurface = Color(0xFF0F1615),
    surfaceVariant = Color(0xFFE3ECEA), onSurfaceVariant = Color(0xFF4A5958),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF5F9F8),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFE3ECEA), surfaceContainerHighest = Color(0xFFD3DEDC),
    outline = Color(0xFF6F7F7E), outlineVariant = Color(0xFFD3DEDC),
    tertiary = Color(0xFF9A3B00),
)

@Composable
fun FluidTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    SystemBars(lightBackground = !dark)
    val scheme = if (dark) Dark else Light
    // Text, icons and checkboxes drawn straight on the screen (not inside a Surface) take the theme's colour,
    // so nothing comes out black on a dark screen.
    MaterialTheme(colorScheme = scheme) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onBackground, content = content)
    }
}

/** The camera itself is always dark, like every camera app. */
@Composable
fun CameraTheme(content: @Composable () -> Unit) {
    SystemBars(lightBackground = false)
    MaterialTheme(colorScheme = Dark) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Dark.onBackground, content = content)
    }
}

/** Dark status bar icons on light screens, light icons on dark ones. */
@Composable
private fun SystemBars(lightBackground: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightBackground
            isAppearanceLightNavigationBars = lightBackground
        }
    }
}
