package com.example

import androidx.core.graphics.ColorUtils
import com.example.data.lyrics.LrcLine
import com.example.player.PcmTapBus
import com.example.ui.screens.LyricAlignment
import com.example.ui.screens.LyricsStyle
import com.example.ui.screens.POSTER_ENTER_LEAD_MS
import com.example.ui.screens.POSTER_RIM_EXPAND_DP
import com.example.ui.screens.POSTER_RIM_REST_DP
import com.example.ui.screens.POSTER_RIM_TOUCH_TOLERANCE_DP
import com.example.ui.screens.POSTER_RIM_VISUALIZER_OFFSET_DP
import com.example.ui.screens.PosterLyricEntry
import com.example.ui.screens.PosterMeshDefaults
import com.example.ui.screens.PosterSpectrumTap
import com.example.ui.screens.balancedPosterWrap
import com.example.ui.screens.binarySearchMaxFit
import com.example.ui.screens.posterMaxBaseSp
import com.example.ui.screens.posterOverlapsOf
import com.example.ui.screens.posterPrepareLines
import com.example.ui.screens.posterSideOf
import com.example.ui.screens.posterSplitsIntoLetters
import com.example.ui.screens.posterStackFitScale
import com.example.ui.screens.posterSungLength
import com.example.ui.screens.posterTimedWords
import com.example.ui.screens.posterWordScales
import com.example.ui.screens.resolveLyricsLines
import com.example.ui.screens.tunePosterMeshColors
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosterLayoutAndLyricsTest {

    @Test
    fun posterConstants_matchExactSpec() {
        assertEquals(4.2f, POSTER_RIM_REST_DP, 0.001f)
        assertEquals(7.0f, POSTER_RIM_REST_DP + POSTER_RIM_EXPAND_DP, 0.001f)
        assertEquals(30f, POSTER_RIM_TOUCH_TOLERANCE_DP, 0.001f)
        assertEquals(6.5f, POSTER_RIM_VISUALIZER_OFFSET_DP, 0.001f)
        assertEquals(420L, POSTER_ENTER_LEAD_MS)
    }

    @Test
    fun posterMeshColors_usesFallbacksAndTunesHslRanges() {
        val fallback = tunePosterMeshColors(emptyList())
        assertEquals(4, fallback.orbColors.size)
        val baseHsl = FloatArray(3)
        ColorUtils.colorToHSL(fallback.baseColor.toArgb(), baseHsl)
        assertEquals(PosterMeshDefaults.BASE_LIGHTNESS, baseHsl[2], 0.02f)

        fallback.orbColors.forEach { color ->
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color.toArgb(), hsl)
            assertTrue("Orb lightness ${hsl[2]} out of 0.28..0.58", hsl[2] in 0.26f..0.60f)
        }
    }

    @Test
    fun posterSpectrumTap_observesOnlyWhenForeground_lyricsSyncIsIndependent() {
        val tap = PosterSpectrumTap()
        assertFalse(tap.observing)
        tap.active = true
        assertFalse(tap.observing)
        tap.uiForeground = true
        assertTrue(tap.observing)
        tap.uiForeground = false
        assertFalse(tap.observing)

        // Local lyric sync is a separate PCM consumer: it keeps the tap
        // hearing without forcing the Poster visual to observe, and
        // closing Poster must not stop lyric calibration.
        val previousVisual = PcmTapBus.visualEnabled
        val previousLyrics = PcmTapBus.lyricsSyncEnabled
        try {
            PcmTapBus.visualEnabled = false
            PcmTapBus.lyricsSyncEnabled = true
            assertTrue(PcmTapBus.enabled)
            assertFalse(tap.observing)
            tap.release()
            assertTrue(PcmTapBus.enabled)
            PcmTapBus.lyricsSyncEnabled = false
            assertFalse(PcmTapBus.enabled)
        } finally {
            PcmTapBus.visualEnabled = previousVisual
            PcmTapBus.lyricsSyncEnabled = previousLyrics
        }
    }

    @Test
    fun lyricsStyle_matchesMotionLiftWaveAndPlainSpecs() {
        val motion = LyricsStyle.MOTION.spec()
        assertTrue(motion.continuousGlowAlpha > 0.4f)
        assertTrue(motion.heldGlowAlpha > motion.continuousGlowAlpha)
        assertTrue(motion.rise)
        assertTrue(motion.feather)
        assertFalse(motion.shimmer)

        val lift = LyricsStyle.LIFT.spec()
        assertEquals(0f, lift.continuousGlowAlpha, 0.001f)
        assertEquals(0f, lift.heldGlowAlpha, 0.001f)
        assertTrue(lift.rise)
        assertTrue(lift.riseDp >= motion.riseDp * 2f)
        assertTrue(lift.wordPopScale > 1.02f)
        assertFalse(lift.feather)
        assertFalse(lift.shimmer)

        val wave = LyricsStyle.WAVE.spec()
        assertTrue(wave.shimmer)
        assertFalse(wave.rise)

        val plain = LyricsStyle.PLAIN.spec()
        assertEquals(0f, plain.continuousGlowAlpha, 0.001f)
        assertEquals(0f, plain.heldGlowAlpha, 0.001f)
        assertFalse(plain.rise)
        assertFalse(plain.feather)
        assertFalse(plain.shimmer)
    }

    @Test
    fun posterTypographyAndWrapHelpers_matchSpec() {
        assertTrue(posterMaxBaseSp(310f, 150f, false) > 56f)
        assertTrue(posterMaxBaseSp(380f, 140f, true) > 44f)
        assertTrue(posterMaxBaseSp(180f, 80f, false) <= 44f)
        assertEquals(14f, posterMaxBaseSp(10f, 10f, false), 0.001f)
        assertEquals(116f, posterMaxBaseSp(1000f, 1000f, false), 0.001f)

        assertEquals(48f, binarySearchMaxFit(14f, 48f) { true }, 0.001f)
        val fitted = binarySearchMaxFit(14f, 48f) { it <= 30f }
        assertTrue(fitted in 29f..30.1f)

        assertEquals(listOf(1.0f), posterWordScales(listOf("hello")))
        val scales = posterWordScales(listOf("you", "extraordinary", "heart"))
        assertEquals(1.55f, scales[0], 0.001f)
        assertEquals(0.74f, scales[1], 0.001f)

        // 5 equal words that cannot all fit on 1 line should wrap 3+2 or 2+3, NOT 4+1
        val wrapped = balancedPosterWrap(listOf(30f, 30f, 30f, 30f, 30f), space = 5f, fitWidth = 140f)
        assertEquals(2, wrapped.size)
        assertTrue("Last line should not be 1 orphan word: $wrapped", wrapped.last().count() >= 2)
    }

    @Test
    fun posterScriptsTimingSwapAndOverlaps_matchSpec() {
        assertTrue(posterSplitsIntoLetters("hello"))
        assertTrue(posterSplitsIntoLetters("안녕"))
        assertFalse(posterSplitsIntoLetters("مرحبا"))
        assertFalse(posterSplitsIntoLetters("君の名は"))
        assertTrue(posterSungLength("君の名は") > posterSungLength("abcd"))

        val cjkWords = posterTimedWords(LrcLine(1000L, "君の名は。", endTimeMs = 3000L), nextStartMs = 3500L)
        assertTrue(cjkWords.size >= 3)
        assertTrue(cjkWords.last().text.contains("。"))
        for (i in 1 until cjkWords.size) {
            assertTrue(cjkWords[i].startMs >= cjkWords[i - 1].startMs)
        }

        val primary = listOf(LrcLine(0L, "Hello"), LrcLine(2000L, "World"))
        val kept = resolveLyricsLines(primary, null, swap = true)
        assertEquals("Hello", kept.first.first().text)
        val swapped = resolveLyricsLines(primary, mapOf(0 to "Halo", 1 to "Dunia"), swap = true)
        assertEquals("Halo", swapped.first.first().text)
        assertEquals("Hello", swapped.second[0])

        val prepared = posterPrepareLines(
            lines = primary,
            secondaryMap = mapOf(0 to "Halo"),
            backgroundMap = mapOf(0 to LrcLine(500L, "(ooh)", endTimeMs = 2400L))
        )
        val bg = prepared.first { it.isBackground }
        assertEquals(LyricAlignment.End, bg.alignment)
        assertEquals("Halo", prepared.first { !it.isBackground && it.startMs == 0L }.subText)

        // Same-voice short tail (<=200ms) is ignored; different-voice overlap stacks
        val sameVoice = listOf(
            PosterLyricEntry("A", 0L, 2100L, emptyList(), isBackground = false, alignment = LyricAlignment.Start),
            PosterLyricEntry("B", 2000L, 4000L, emptyList(), isBackground = false, alignment = LyricAlignment.Start)
        )
        assertEquals(1, posterOverlapsOf(sameVoice, 2050L).size)

        val duetOverlap = listOf(
            PosterLyricEntry("A", 0L, 3000L, emptyList(), isBackground = false, alignment = LyricAlignment.Start),
            PosterLyricEntry("B", 1000L, 3500L, emptyList(), isBackground = true, alignment = LyricAlignment.End)
        )
        assertEquals(2, posterOverlapsOf(duetOverlap, 1500L).size)
        assertTrue(posterStackFitScale(2) < 1.0f)

        assertEquals(LyricAlignment.End, posterSideOf(duetOverlap[0], duet = true, rtl = true))
        assertEquals(LyricAlignment.Start, posterSideOf(duetOverlap[1], duet = true, rtl = true))
    }
}
