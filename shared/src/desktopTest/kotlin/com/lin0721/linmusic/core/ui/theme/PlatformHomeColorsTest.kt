package com.lin0721.linmusic.core.ui.theme

import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformHomeColorsTest {

    @Test
    fun `平台配色上的文字对比度达标`() {
        for (platform in listOf(MusicPlatform.KUGOU, MusicPlatform.QQ)) {
            for (base in listOf(MelodiaPalettes.dark, MelodiaPalettes.light)) {
                val palette = PlatformHomeColors.of(platform, base.isDark)!!.applyTo(base)
                val pairs = mapOf(
                    "onAccent" to (palette.onAccent to palette.accent),
                    "accentText/pane" to (palette.accentText to palette.pane),
                    "accentText/card" to (palette.accentText to palette.cardSurface)
                )
                pairs.forEach { (name, pair) ->
                    val ratio = contrastRatio(pair.first, pair.second)
                    assertTrue("$platform dark=${base.isDark} $name = $ratio", ratio >= 4.5f)
                }
            }
        }
    }

    @Test
    fun `只替换强调色且其他平台不受影响`() {
        val base = MelodiaPalettes.dark
        val palette = PlatformHomeColors.of(MusicPlatform.QQ, isDark = true)!!.applyTo(base)
        assertEquals(base.pane, palette.pane)
        assertEquals(base.textPrimary, palette.textPrimary)
        assertNull(PlatformHomeColors.of(MusicPlatform.NETEASE, isDark = true))
    }
}
