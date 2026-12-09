/*
 * FolderChipLabelTest.kt
 * JVM tests for the number a chip carries: the same two-space gap and the same rule for the
 * fixed chips and the folder chips, and nothing at all behind a zero.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderChipLabelTest {

    /* A chip with something behind it prints the count two spaces after its label. */
    @Test
    fun aCountSitsTwoSpacesBehindTheLabel() {
        assertEquals("국내  59", folderChipLabel("국내", 59))
        assertEquals("모든 방송국  151", folderChipLabel("모든 방송국", 151))
        assertEquals("즐겨찾기  12", folderChipLabel("즐겨찾기", 12))
    }

    /* Nothing behind it: the label alone, rather than a zero the chip does not need. */
    @Test
    fun anEmptyChipHasNoNumber() {
        assertEquals("즐겨찾기", folderChipLabel("즐겨찾기", 0))
        assertEquals("", folderChipLabel("", 0))
    }
}
