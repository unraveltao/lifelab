package com.unravel.lifelab.nativeapp

enum class DisplayMode(val stableKey: String) {
    Light("light"),
    Dark("dark"),
    System("system");

    companion object {
        private val keys: Map<String, DisplayMode> =
            DisplayMode.values().associateBy { it.stableKey }

        fun fromKey(key: String?): DisplayMode? = key?.let { keys[it] }
    }
}

enum class AccentPalette(val stableKey: String, val tokens: List<String>) {
    Graphite("graphite", listOf("F4F4F5", "DFE1E4", "A0A4AB", "626872", "353940")),
    Teal("teal", listOf("E9F5F1", "CFE8E0", "89BEB0", "448C7D", "246459")),
    Blue("blue", listOf("EBF2FC", "CFDFF6", "90B0E1", "527DBE", "30578E")),
    Pink("pink", listOf("FCEDF2", "F3D3E1", "D99AB9", "B76391", "90436D")),
    WarmYellow("warm_yellow", listOf("FCF7E8", "F2E5BD", "DFCC87", "AD8D37", "80651F")),
    Sage("sage", listOf("EFF3EA", "DCE6D3", "A8BC97", "758D62", "506744"));

    companion object {
        private val keys: Map<String, AccentPalette> =
            AccentPalette.values().associateBy { it.stableKey }

        fun fromKey(key: String?): AccentPalette? = key?.let { keys[it] }
    }
}

data class RawSettings(
    val legacyTheme: String? = null,
    val displayModeKey: String? = null,
    val accentPaletteKey: String? = null
)

data class TraceSettings(
    val displayMode: DisplayMode,
    val accentPalette: AccentPalette
) {
    fun toRawForExplicitSave(): RawSettings = RawSettings(
        legacyTheme = null,
        displayModeKey = displayMode.stableKey,
        accentPaletteKey = accentPalette.stableKey
    )
}

data class TraceSettingsKeys(
    val displayMode: String,
    val accentPalette: String
)

fun TraceSettings.toKeys(): TraceSettingsKeys =
    TraceSettingsKeys(displayMode.stableKey, accentPalette.stableKey)

fun TraceSettingsKeys.toSettingsOrNull(): TraceSettings? {
    val mode = DisplayMode.fromKey(displayMode) ?: return null
    val palette = AccentPalette.fromKey(accentPalette) ?: return null
    return TraceSettings(mode, palette)
}

data class ResolvedSettings(
    val settings: TraceSettings,
    val raw: RawSettings
)

object TraceSettingsPolicy {
    val defaultSettings: TraceSettings =
        TraceSettings(DisplayMode.Light, AccentPalette.Graphite)

    fun resolve(raw: RawSettings): ResolvedSettings {
        val mode = resolveDisplayMode(raw)
        val palette = resolveAccentPalette(raw)
        return ResolvedSettings(TraceSettings(mode, palette), raw)
    }

    private fun resolveDisplayMode(raw: RawSettings): DisplayMode {
        if (raw.displayModeKey != null) {
            return DisplayMode.fromKey(raw.displayModeKey) ?: DisplayMode.Light
        }
        return legacyDisplayMode(raw.legacyTheme) ?: DisplayMode.Light
    }

    private fun resolveAccentPalette(raw: RawSettings): AccentPalette {
        if (raw.accentPaletteKey != null) {
            return AccentPalette.fromKey(raw.accentPaletteKey) ?: AccentPalette.Graphite
        }
        return legacyAccentPalette(raw.legacyTheme) ?: AccentPalette.Graphite
    }

    private fun legacyDisplayMode(legacy: String?): DisplayMode? = when (legacy) {
        "light" -> DisplayMode.Light
        "dark" -> DisplayMode.Dark
        "system" -> DisplayMode.System
        "teal", "blue", "pink", "yellow" -> DisplayMode.Light
        else -> null
    }

    private fun legacyAccentPalette(legacy: String?): AccentPalette? = when (legacy) {
        "light", "dark", "system" -> AccentPalette.Graphite
        "teal" -> AccentPalette.Teal
        "blue" -> AccentPalette.Blue
        "pink" -> AccentPalette.Pink
        "yellow" -> AccentPalette.WarmYellow
        else -> null
    }
}

enum class AppLanguage(val stableKey: String) {
    English("en")
}

object TraceLocalization {
    val availableLanguages: List<AppLanguage> = listOf(AppLanguage.English)
    val availableLanguageKeys: List<String> = availableLanguages.map { it.stableKey }

    private val englishLabels: Map<String, String> = mapOf(
        "settings.display_mode.light" to "Light",
        "settings.display_mode.dark" to "Dark",
        "settings.display_mode.system" to "System",
        "settings.accent_palette.graphite" to "Graphite",
        "settings.accent_palette.teal" to "Teal",
        "settings.accent_palette.blue" to "Blue",
        "settings.accent_palette.pink" to "Pink",
        "settings.accent_palette.warm_yellow" to "Warm Yellow",
        "settings.accent_palette.sage" to "Sage",
        "settings.language.english" to "English"
    )

    fun displayModeSemanticKey(mode: DisplayMode): String =
        "settings.display_mode.${mode.stableKey}"

    fun accentPaletteSemanticKey(palette: AccentPalette): String =
        "settings.accent_palette.${palette.stableKey}"

    fun semanticKeys(): Set<String> = englishLabels.keys

    fun resolveLanguage(requestedLocale: String?): AppLanguage {
        val normalized = requestedLocale?.trim()?.lowercase()
        return when {
            normalized == null || normalized.isEmpty() -> AppLanguage.English
            normalized == "system" || normalized == "default" -> AppLanguage.English
            normalized == "en" || normalized.startsWith("en-") -> AppLanguage.English
            else -> AppLanguage.English
        }
    }

    fun label(semanticKey: String, requestedLocale: String? = null): String? {
        return when (resolveLanguage(requestedLocale)) {
            AppLanguage.English -> englishLabels[semanticKey]
        }
    }
}

data class UserOwnedContent(
    val text: String,
    val fileName: String,
    val metricName: String
)

object TraceContentBoundary {
    fun preserveUserContent(content: UserOwnedContent): UserOwnedContent = content

    fun preserveTaskGlyph(glyph: String): String = glyph
}
