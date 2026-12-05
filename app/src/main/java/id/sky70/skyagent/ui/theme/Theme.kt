package id.sky70.skyagent.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Sky Agent's colour follows the phone, natively:
 *  - API 31+: Material You dynamic colour — the system wallpaper-based
 *    scheme, dark or light exactly as the system is set. No in-app
 *    colour choice exists, by design.
 *  - API 26-30: a neutral grey scheme that still follows the system's
 *    dark/light setting (no brand accent is imposed there either).
 */
private val NeutralDark = darkColorScheme(
    primary = Color(0xFFB8BDC7),
    onPrimary = Color(0xFF1B1E24),
    primaryContainer = Color(0xFF3A3F49),
    onPrimaryContainer = Color(0xFFE3E6EC),
    secondary = Color(0xFFC2C7D1),
    onSecondary = Color(0xFF22252B),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE3E6EC),
    surface = Color(0xFF191C21),
    onSurface = Color(0xFFE3E6EC),
    surfaceVariant = Color(0xFF262A31),
    onSurfaceVariant = Color(0xFFC2C7D1),
    outline = Color(0xFF5A606B),
)

private val NeutralLight = lightColorScheme(
    primary = Color(0xFF5A606B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDEE2EB),
    onPrimaryContainer = Color(0xFF22252B),
    secondary = Color(0xFF6A707B),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF1B1E24),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1E24),
    surfaceVariant = Color(0xFFE7EAF0),
    onSurfaceVariant = Color(0xFF4A4F59),
    outline = Color(0xFF9AA0AB),
)

@Composable
fun SkyAgentTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> NeutralDark
        else -> NeutralLight
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
