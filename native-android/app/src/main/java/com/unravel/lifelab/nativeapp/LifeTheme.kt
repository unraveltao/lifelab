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
import androidx.compose.ui.graphics.luminance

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
    private const val DISPLAY_MODE_KEY = "display_mode"
    private const val ACCENT_PALETTE_KEY = "accent_palette"

    fun loadResolved(context: Context): ResolvedSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return TraceSettingsPolicy.resolve(
            RawSettings(
                legacyTheme = prefs.getString(THEME_KEY, null),
                displayModeKey = prefs.getString(DISPLAY_MODE_KEY, null),
                accentPaletteKey = prefs.getString(ACCENT_PALETTE_KEY, null)
            )
        )
    }

    fun loadSettings(context: Context): TraceSettings = loadResolved(context).settings

    fun save(context: Context, settings: TraceSettings) {
        val raw = settings.toRawForExplicitSave()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(DISPLAY_MODE_KEY, raw.displayModeKey)
            .putString(ACCENT_PALETTE_KEY, raw.accentPaletteKey)
            .apply()
    }

    fun load(context: Context): LifeThemeOption {
        val settings = loadSettings(context)
        return when (settings.displayMode) {
            DisplayMode.Dark -> LifeThemeOption.DARK
            DisplayMode.System -> LifeThemeOption.SYSTEM
            DisplayMode.Light -> when (settings.accentPalette) {
                AccentPalette.Graphite -> LifeThemeOption.LIGHT
                AccentPalette.Teal -> LifeThemeOption.TEAL
                AccentPalette.Blue -> LifeThemeOption.BLUE
                AccentPalette.Pink -> LifeThemeOption.PINK
                AccentPalette.WarmYellow -> LifeThemeOption.YELLOW
                AccentPalette.Sage -> LifeThemeOption.LIGHT
            }
        }
    }

    fun save(context: Context, option: LifeThemeOption) {
        val settings = TraceSettingsPolicy.resolve(RawSettings(legacyTheme = option.key)).settings
        save(context, settings)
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

private fun swatchColor(hex: String): Color = Color(("FF$hex").toLong(16).toInt())

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val lighter = if (la > lb) la else lb
    val darker = if (la > lb) lb else la
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun bestOnColor(background: Color, swatches: List<Color>): Color =
    (swatches + listOf(Color.Black, Color.White)).maxByOrNull { contrastRatio(background, it) } ?: Color.Black

private fun traceColorScheme(palette: AccentPalette, dark: Boolean): ColorScheme {
    val swatches = palette.tokens.map { swatchColor(it) }
    val base = if (dark) Rev4Dark else Rev4Light
    val primary = if (dark) swatches[1] else swatches[4]
    val primaryContainer = if (dark) swatches[4] else swatches[1]
    return base.copy(
        primary = primary,
        onPrimary = bestOnColor(primary, swatches),
        primaryContainer = primaryContainer,
        onPrimaryContainer = bestOnColor(primaryContainer, swatches)
    )
}

@Composable
fun LifeLabTheme(option: LifeThemeOption, content: @Composable () -> Unit) {
    LifeLabTheme(
        settings = TraceSettingsPolicy.resolve(RawSettings(legacyTheme = option.key)).settings,
        content = content
    )
}

@Composable
fun LifeLabTheme(settings: TraceSettings, content: @Composable () -> Unit) {
    val dark = when (settings.displayMode) {
        DisplayMode.System -> isSystemInDarkTheme()
        DisplayMode.Dark -> true
        DisplayMode.Light -> false
    }
    val colorScheme = traceColorScheme(settings.accentPalette, dark)
    MaterialTheme(colorScheme = colorScheme) {
        androidx.compose.material3.Surface(
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            color = colorScheme.background,
            contentColor = colorScheme.onBackground,
            content = content
        )
    }
}
