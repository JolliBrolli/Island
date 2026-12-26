package com.sameerasw.island

import androidx.compose.ui.unit.dp
import com.sameerasw.island.ui.peekWidthBeside
import org.junit.Assert.assertEquals
import org.junit.Test

class PeekSideTest {
    @Test
    fun `peek narrows to leave room for both bubbles`() =
        assertEquals(272.dp, peekWidthBeside(peekWidth = 360.dp, span = 432.dp, reserve = 80.dp, floor = 120.dp))

    @Test
    fun `peek that already leaves room keeps its width`() =
        assertEquals(200.dp, peekWidthBeside(peekWidth = 200.dp, span = 432.dp, reserve = 80.dp, floor = 120.dp))

    @Test
    fun `peek never narrows below its floor`() =
        assertEquals(120.dp, peekWidthBeside(peekWidth = 360.dp, span = 200.dp, reserve = 80.dp, floor = 120.dp))
}
