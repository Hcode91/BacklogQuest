package com.backlogquest.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FullScreenSheetTest {
    private val clear = ScreenBox(0, 112, 1080, 2205)

    @Test
    fun windowPushedBelowTheStatusBarStillClearsTheNavigationBar() =
        assertEquals(ScreenBox(0, 0, 0, 247), sheetInsets(ScreenBox(0, 112, 1080, 2452), clear))

    @Test
    fun windowCoveringTheScreenClearsBothBars() =
        assertEquals(ScreenBox(0, 112, 0, 135), sheetInsets(ScreenBox(0, 0, 1080, 2340), clear))

    @Test
    fun windowAlreadyBetweenTheBarsAddsNothing() =
        assertEquals(ScreenBox(0, 0, 0, 0), sheetInsets(clear, clear))
}
