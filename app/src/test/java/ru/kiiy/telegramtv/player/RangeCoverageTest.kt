package ru.kiiy.telegramtv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RangeCoverageTest {
    @Test fun acceptsAbsoluteDownloadOffset() {
        assertTrue(RangeCoverage.covers(10_000, 4_000, 2_000, 5_000, 1_000, false))
        assertFalse(RangeCoverage.covers(10_000, 4_000, 500, 5_000, 1_000, false))
    }

    @Test fun clampsLastWindowToEof() {
        assertTrue(RangeCoverage.covers(5_304_576, 5_267_526, 37_050, 5_267_526, 2_097_152, false))
    }

    @Test fun rejectsInvalidRange() {
        assertFalse(RangeCoverage.covers(10_000, 0, 100, -1, 10, false))
        assertFalse(RangeCoverage.covers(10_000, 0, 100, 0, 0, false))
        assertFalse(RangeCoverage.covers(10_000, 4_000, 2_000, 2_000, 1_000, false))
    }
}
