package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceSettingsPolicyTest {
    @Test
    fun migratesAllLegacyOptions() {
        val expected = mapOf(
            "light" to TraceSettings(DisplayMode.Light, AccentPalette.Graphite),
            "dark" to TraceSettings(DisplayMode.Dark, AccentPalette.Graphite),
            "system" to TraceSettings(DisplayMode.System, AccentPalette.Graphite),
            "teal" to TraceSettings(DisplayMode.Light, AccentPalette.Teal),
            "blue" to TraceSettings(DisplayMode.Light, AccentPalette.Blue),
            "pink" to TraceSettings(DisplayMode.Light, AccentPalette.Pink),
            "yellow" to TraceSettings(DisplayMode.Light, AccentPalette.WarmYellow)
        )

        expected.forEach { (legacy, settings) ->
            val raw = RawSettings(legacyTheme = legacy)
            val resolved = TraceSettingsPolicy.resolve(raw)
            assertEquals(settings, resolved.settings)
            assertEquals(raw, resolved.raw)
        }
    }

    @Test
    fun stableKeysRoundTrip() {
        DisplayMode.values().forEach { mode ->
            assertEquals(mode, DisplayMode.fromKey(mode.stableKey))
        }
        AccentPalette.values().forEach { palette ->
            assertEquals(palette, AccentPalette.fromKey(palette.stableKey))
        }

        val settings = TraceSettings(DisplayMode.Dark, AccentPalette.Sage)
        val keys = settings.toKeys()
        assertEquals(TraceSettingsKeys("dark", "sage"), keys)
        assertEquals(settings, keys.toSettingsOrNull())
        assertNull(TraceSettingsKeys("unknown", "sage").toSettingsOrNull())
        assertNull(TraceSettingsKeys("dark", "unknown").toSettingsOrNull())
    }

    @Test
    fun paletteValuesAreAccurate() {
        assertEquals(6, AccentPalette.values().size)

        val expected = mapOf(
            AccentPalette.Graphite to listOf("F4F4F5", "DFE1E4", "A0A4AB", "626872", "353940"),
            AccentPalette.Teal to listOf("E9F5F1", "CFE8E0", "89BEB0", "448C7D", "246459"),
            AccentPalette.Blue to listOf("EBF2FC", "CFDFF6", "90B0E1", "527DBE", "30578E"),
            AccentPalette.Pink to listOf("FCEDF2", "F3D3E1", "D99AB9", "B76391", "90436D"),
            AccentPalette.WarmYellow to listOf("FCF7E8", "F2E5BD", "DFCC87", "AD8D37", "80651F"),
            AccentPalette.Sage to listOf("EFF3EA", "DCE6D3", "A8BC97", "758D62", "506744")
        )

        expected.forEach { (palette, tokens) ->
            assertEquals(5, palette.tokens.size)
            assertEquals(tokens, palette.tokens)
        }
        assertEquals(30, expected.values.flatten().size)
    }

    @Test
    fun unknownAndNullValuesFallBackWithoutChangingRaw() {
        val nullRaw = RawSettings()
        val nullResolved = TraceSettingsPolicy.resolve(nullRaw)
        assertEquals(TraceSettingsPolicy.defaultSettings, nullResolved.settings)
        assertEquals(nullRaw, nullResolved.raw)

        val unknownRaw = RawSettings(legacyTheme = "purple")
        val unknownResolved = TraceSettingsPolicy.resolve(unknownRaw)
        assertEquals(
            TraceSettings(DisplayMode.Light, AccentPalette.Graphite),
            unknownResolved.settings
        )
        assertEquals("purple", unknownResolved.raw.legacyTheme)

        val invalidStoredRaw = RawSettings(
            legacyTheme = "teal",
            displayModeKey = "neon",
            accentPaletteKey = "plaid"
        )
        val invalidResolved = TraceSettingsPolicy.resolve(invalidStoredRaw)
        assertEquals(
            TraceSettings(DisplayMode.Light, AccentPalette.Graphite),
            invalidResolved.settings
        )
        assertEquals(invalidStoredRaw, invalidResolved.raw)
        assertEquals(
            RawSettings(displayModeKey = "light", accentPaletteKey = "graphite"),
            invalidResolved.settings.toRawForExplicitSave()
        )
    }

    @Test
    fun validSeparateStoredSettingsArePreserved() {
        val raw = RawSettings(
            legacyTheme = "teal",
            displayModeKey = "dark",
            accentPaletteKey = "sage"
        )
        val resolved = TraceSettingsPolicy.resolve(raw)
        assertEquals(TraceSettings(DisplayMode.Dark, AccentPalette.Sage), resolved.settings)
        assertEquals(raw, resolved.raw)
    }

    @Test
    fun onlyEnglishIsAvailableAndUnsupportedLocalesFallBack() {
        assertEquals(listOf("en"), TraceLocalization.availableLanguageKeys)
        assertEquals(listOf(AppLanguage.English), TraceLocalization.availableLanguages)
        assertFalse(TraceLocalization.availableLanguageKeys.contains("system"))
        assertFalse(TraceLocalization.availableLanguageKeys.contains("default"))
        assertFalse(TraceLocalization.availableLanguageKeys.contains("fr"))

        assertEquals(AppLanguage.English, TraceLocalization.resolveLanguage(null))
        assertEquals(AppLanguage.English, TraceLocalization.resolveLanguage("system"))
        assertEquals(AppLanguage.English, TraceLocalization.resolveLanguage("default"))
        assertEquals(AppLanguage.English, TraceLocalization.resolveLanguage("fr"))
    }

    @Test
    fun appOwnedLabelsUseStableSemanticKeys() {
        DisplayMode.values().forEach { mode ->
            val key = TraceLocalization.displayModeSemanticKey(mode)
            assertTrue(TraceLocalization.semanticKeys().contains(key))
            assertNotNull(TraceLocalization.label(key, "fr"))
        }
        AccentPalette.values().forEach { palette ->
            val key = TraceLocalization.accentPaletteSemanticKey(palette)
            assertTrue(TraceLocalization.semanticKeys().contains(key))
            assertNotNull(TraceLocalization.label(key, "system"))
        }

        assertEquals("Light", TraceLocalization.label("settings.display_mode.light", "fr"))
        assertEquals(
            "Warm Yellow",
            TraceLocalization.label("settings.accent_palette.warm_yellow", "default")
        )
        assertNull(TraceLocalization.label("user.text", "en"))
        assertNull(TraceLocalization.label("file.name", "en"))
        assertNull(TraceLocalization.label("metric.name", "en"))
    }

    @Test
    fun userContentAndTaskGlyphsStayIdentical() {
        val sample = UserOwnedContent(
            text = "こんにちは — café — مرحبا — 你好",
            fileName = "報告書_2026-12-26.pdf",
            metricName = "睡眠時間 / sleep duration / وقت النوم"
        )
        val preserved = TraceContentBoundary.preserveUserContent(sample)
        assertSame(sample, preserved)
        assertEquals(sample, preserved)

        val glyph = "◆"
        assertEquals(glyph, TraceContentBoundary.preserveTaskGlyph(glyph))
    }
}
