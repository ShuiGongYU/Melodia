package com.lin0721.linmusic.desktop.player

import com.lin0721.linmusic.desktop.platform.windows.audio.externalMediaPlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExclusiveOutputArbitratorTest {
    private val state = ExclusiveOutputArbitrator()

    @Test
    fun manualResumeHasGraceButPausingAlwaysYields() {
        state.manualResume(100)
        assertEquals(OutputAction.NONE, state.update(OutputActivity.BUSY, 2099, true, false))
        assertEquals(OutputAction.PAUSE, state.update(OutputActivity.BUSY, 2100, true, false))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 9000, false, false))
        state.manualResume(9100)
        assertEquals(OutputAction.PAUSE, state.update(OutputActivity.BUSY, 9200, false, true))
    }

    @Test
    fun requireConsecutiveConfirmedQuietBeforeRestoring() {
        assertEquals(OutputAction.SHARE, state.update(OutputActivity.BUSY, 0, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 10, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.UNKNOWN, 3005, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 3100, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.BUSY, 3900, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 4000, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 6999, true, true))
        assertEquals(OutputAction.RESTORE, state.update(OutputActivity.QUIET, 7000, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 8000, true, true))
    }

    @Test
    fun changingFromShareToPauseWhileBusyYieldsOnNextObservation() {
        assertEquals(OutputAction.SHARE, state.update(OutputActivity.BUSY, 0, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.BUSY, 100, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.UNKNOWN, 200, true, false))
        assertEquals(OutputAction.PAUSE, state.update(OutputActivity.BUSY, 300, true, false))
    }

    @Test
    fun changedEndpointRequiresItsOwnQuietPeriod() {
        assertEquals(OutputAction.SHARE, state.update(OutputActivity.BUSY, 0, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 100, true, true))
        state.resetQuietPeriod()
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 4000, true, true))
        assertEquals(OutputAction.NONE, state.update(OutputActivity.QUIET, 6999, true, true))
        assertEquals(OutputAction.RESTORE, state.update(OutputActivity.QUIET, 7000, true, true))
    }

    @Test
    fun ignoreSelfAndPausedSources() {
        assertFalse(externalMediaPlaying("Melodia.exe", 4))
        assertFalse(externalMediaPlaying("javaw.exe", 4))
        assertFalse(externalMediaPlaying("Chrome", 5))
        assertFalse(externalMediaPlaying("Player", 2))
        assertTrue(externalMediaPlaying("Chrome", 2))
        assertTrue(externalMediaPlaying("Player", 4))
    }
}
