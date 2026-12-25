package com.unravel.lifelab.nativeapp

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class LifeThemeOption(val key: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    TEAL("teal", "Teal"),
    BLUE("blue", "Blue"),
    PINK("pink", "Pink"),
    YELLOW("yellow", "Warm Yellow"),
    SYSTEM("system", "System");

    companion object {
        fun fromKey(key: String?): LifeThemeOption =
            entries.firstOrNull { it.key == key } ?: LIGHT
    }
}

object LifeThemeStore {
    private const val PREFS_NAME = "lifelab_settings"
    private const val THEME_KEY = "theme"

    fun load(context: Context): LifeThemeOption {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return LifeThemeOption.fromKey(prefs.getString(THEME_KEY, null))
    }

    fun save(context: Context, option: LifeThemeOption) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(THEME_KEY, option.key)
            .apply()
    }
}

private val Rev4Light = lightColorScheme(
    primary = Color(0xFF41444A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFECEEF1),
    onPrimaryContainer = Color(0xFF202124),
    secondary = Color(0xFF62656D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF0F1F2),
    onSecondaryContainer = Color(0xFF202124),
    tertiary = Color(0xFF858A92),
    onTertiary = Color(0xFF202124),
    error = Color(0xFFA13D35),
    onError = Color(0xFFFFFFFF),
    background = Color(0xFFF7F7F8),
    onBackground = Color(0xFF202124),
    surface = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F7F8),
    surfaceContainer = Color(0xFFF0F1F2),
    surfaceContainerHigh = Color(0xFFECEEF1),
    surfaceContainerHighest = Color(0xFFECEEF1),
    surfaceTint = Color(0xFF41444A),
    onSurface = Color(0xFF202124),
    surfaceVariant = Color(0xFFECEEF1),
    onSurfaceVariant = Color(0xFF62656D),
    outline = Color(0xFFE5E7EB),
    outlineVariant = Color(0xFFE5E7EB),
    scrim = Color(0xFF91949A)
)

private val Rev4Dark = darkColorScheme(
    primary = Color(0xFFD8DBE2),
    onPrimary = Color(0xFF111214),
    primaryContainer = Color(0xFF303238),
    onPrimaryContainer = Color(0xFFF1F2F4),
    secondary = Color(0xFFA5A7AF),
    onSecondary = Color(0xFF111214),
    secondaryContainer = Color(0xFF26282D),
    onSecondaryContainer = Color(0xFFF1F2F4),
    tertiary = Color(0xFF81858F),
    onTertiary = Color(0xFF111214),
    error = Color(0xFFF3A29A),
    onError = Color(0xFF111214),
    background = Color(0xFF111214),
    onBackground = Color(0xFFF1F2F4),
    surface = Color(0xFF1B1C20),
    surfaceContainerLowest = Color(0xFF111214),
    surfaceContainerLow = Color(0xFF1B1C20),
    surfaceContainer = Color(0xFF26282D),
    surfaceContainerHigh = Color(0xFF303238),
    surfaceContainerHighest = Color(0xFF303238),
    surfaceTint = Color(0xFFD8DBE2),
    onSurface = Color(0xFFF1F2F4),
    surfaceVariant = Color(0xFF303238),
    onSurfaceVariant = Color(0xFFA5A7AF),
    outline = Color(0xFF2E3035),
    outlineVariant = Color(0xFF2E3035),
    scrim = Color(0xFF08090A)
)

private fun legacyScheme(
    background: Color,
    surface: Color,
    ink: Color,
    muted: Color,
    border: Color,
    accent: Color,
    accentStrong: Color,
    selected: Color,
    onAccent: Color
): ColorScheme = lightColorScheme(
    primary = accentStrong,
    onPrimary = onAccent,
    primaryContainer = selected,
    onPrimaryContainer = ink,
    secondary = muted,
    onSecondary = onAccent,
    secondaryContainer = border,
    onSecondaryContainer = ink,
    tertiary = accentStrong,
    onTertiary = onAccent,
    error = Color(0xFFA13D35),
    onError = Color(0xFFFFFFFF),
    background = background,
    onBackground = ink,
    surface = surface,
    surfaceContainerLowest = surface,
    surfaceContainerLow = background,
    surfaceContainer = selected,
    surfaceContainerHigh = selected,
    surfaceContainerHighest = border,
    surfaceTint = accent,
    onSurface = ink,
    surfaceVariant = selected,
    onSurfaceVariant = muted,
    outline = border,
    outlineVariant = border,
    scrim = Color(0xFF91949A)
)

private val TealScheme = legacyScheme(
    Color(0xFFF4F2E8),
    Color(0xFFFFFEF8),
    Color(0xFF263C32),
    Color(0xFF64766A),
    Color(0xFFDFE4D6),
    Color(0xFF426B50),
    Color(0xFF284C39),
    Color(0xFFDDE8D6),
    Color(0xFFFFFFFF)
)

private val BlueScheme = legacyScheme(
    Color(0xFFEAF1F8),
    Color(0xFFFAFCFF),
    Color(0xFF25394C),
    Color(0xFF5B7082),
    Color(0xFFD4E1ED),
    Color(0xFF50769B),
    Color(0xFF315675),
    Color(0xFFD8E6F3),
    Color(0xFFFFFFFF)
)

private val PinkScheme = legacyScheme(
    Color(0xFFF8EBEF),
    Color(0xFFFFFAFC),
    Color(0xFF4F3740),
    Color(0xFF82616E),
    Color(0xFFEAD7DF),
    Color(0xFFA45E79),
    Color(0xFF85475F),
    Color(0xFFF1DCE5),
    Color(0xFFFFFFFF)
)

private val YellowScheme = legacyScheme(
    Color(0xFFFBF2D9),
    Color(0xFFFFFDF4),
    Color(0xFF47391D),
    Color(0xFF7A6946),
    Color(0xFFE9DDBA),
    Color(0xFF9B742E),
    Color(0xFF75591E),
    Color(0xFFF4E5BD),
    Color(0xFFFFFFFF)
)

object LifeSemanticColors {
    fun red(dark: Boolean): Color = if (dark) Color(0xFFF3A29A) else Color(0xFFA13D35)
    fun amber(dark: Boolean): Color = if (dark) Color(0xFFE8B771) else Color(0xFF8D571D)
    fun blue(dark: Boolean): Color = if (dark) Color(0xFF9BC4F3) else Color(0xFF3A638D)
    fun violet(dark: Boolean): Color = if (dark) Color(0xFFC6B4F5) else Color(0xFF68528D)
}

@Composable
fun LifeLabTheme(option: LifeThemeOption, content: @Composable () -> Unit) {
    val dark = when (option) {
        LifeThemeOption.SYSTEM -> isSystemInDarkTheme()
        LifeThemeOption.DARK -> true
        LifeThemeOption.LIGHT,
        LifeThemeOption.TEAL,
        LifeThemeOption.BLUE,
        LifeThemeOption.PINK,
        LifeThemeOption.YELLOW -> false
    }
    val colorScheme = when (option) {
        LifeThemeOption.LIGHT -> Rev4Light
        LifeThemeOption.DARK -> Rev4Dark
        LifeThemeOption.TEAL -> TealScheme
        LifeThemeOption.BLUE -> BlueScheme
        LifeThemeOption.PINK -> PinkScheme
        LifeThemeOption.YELLOW -> YellowScheme
        LifeThemeOption.SYSTEM -> if (dark) Rev4Dark else Rev4Light
    }
    MaterialTheme(colorScheme = colorScheme) {
        androidx.compose.material3.Surface(
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            color = colorScheme.background,
            contentColor = colorScheme.onBackground,
            content = content
        )
    }
}
