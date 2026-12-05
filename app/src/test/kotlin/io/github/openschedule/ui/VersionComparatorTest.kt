package io.github.openschedule.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun `detects newer remote versions across major minor patch`() {
        assertTrue(VersionComparator.isNewerVersion("v0.2.1", "0.2.0"))
        assertTrue(VersionComparator.isNewerVersion("v0.3.0", "0.2.9"))
        assertTrue(VersionComparator.isNewerVersion("1.0.0", "0.9.9"))
        assertTrue(VersionComparator.isNewerVersion("v0.2.10", "0.2.2"))
    }

    @Test
    fun `returns false for same or older versions`() {
        assertFalse(VersionComparator.isNewerVersion("v0.2.1", "0.2.1"))
        assertFalse(VersionComparator.isNewerVersion("v0.2.0", "0.2.1"))
        assertFalse(VersionComparator.isNewerVersion("v0.2.0", "0.3.6"))
        assertFalse(VersionComparator.isNewerVersion("v0.2.1-beta1", "0.2.1"))
        assertFalse(VersionComparator.isNewerVersion("", "0.2.1"))
    }
}
