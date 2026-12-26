package com.lin0721.linmusic.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidPaletteTest {
    @Test
    fun darkTextIsReadableWithoutRecoloringButtons() {
        val accents = ThemeAccents.dark.map { it.color } + listOf(Color.Black, Color(0xFF0A1633))
        for (accent in accents) {
            val original = MelodiaPalettes.dark.withAccent(accent)
            val palette = original.withReadableDarkText()
            assertEquals(original.accent, palette.accent)
            assertEquals(original.onAccent, palette.onAccent)
            for (background in listOf(palette.pane, palette.surface, palette.cardSurface, palette.popupSurface)) {
                for (text in listOf(palette.accentText, palette.textTertiary, palette.error)) {
                    assertTrue("$text on $background", contrastRatio(text.compositeOver(background), background) >= 4.5f)
                }
            }
            assertTrue(contrastRatio(palette.accentText, palette.accentContainer.compositeOver(palette.pane)) >= 4.5f)
        }
    }

    @Test
    fun lightThemeAndAlreadyReadableSkinTextArePreserved() {
        assertSame(MelodiaPalettes.light, MelodiaPalettes.light.withReadableDarkText())
        val skin = MelodiaPalettes.dark.copy(accentText = Color.Yellow, textTertiary = Color.LightGray)
        assertEquals(skin, skin.withReadableDarkText())
    }

    @Test
    fun dialogsAndErrorsUseTheDarkPalette() {
        val palette = MelodiaPalettes.dark.withReadableDarkText()
        val scheme = melodiaColorScheme(palette)
        assertEquals(palette.popupSurface, scheme.surfaceContainerHigh)
        assertEquals(palette.surface, scheme.surfaceContainer)
        assertEquals(palette.textPrimary, scheme.onSurface)
        assertEquals(palette.error, scheme.error)
        assertTrue(contrastRatio(scheme.error, scheme.onError) >= 4.5f)
    }
}
