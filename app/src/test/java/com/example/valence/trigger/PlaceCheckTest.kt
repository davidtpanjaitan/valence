package com.example.valence.trigger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceCheckTest {
    @Test fun `clear readings are inside or outside`() {
        assertEquals(PlaceSignal.INSIDE, PlaceCheck.signal(20f, 10f, 150))
        assertEquals(PlaceSignal.INSIDE, PlaceCheck.signal(150f, 10f, 150))
        assertEquals(PlaceSignal.OUTSIDE, PlaceCheck.signal(400f, 10f, 150))
    }

    @Test fun `drift just past the edge is not leaving`() {
        assertNull(PlaceCheck.signal(170f, 5f, 150))
        assertNull(PlaceCheck.signal(200f, 60f, 150))
        assertEquals(PlaceSignal.OUTSIDE, PlaceCheck.signal(211f, 60f, 150))
    }

    @Test fun `vague readings are ignored`() {
        assertNull(PlaceCheck.signal(0f, 800f, 150))
        assertEquals(PlaceSignal.INSIDE, PlaceCheck.signal(0f, 300f, 500))
    }

    @Test fun `checks are frequent near the edge and rare far away`() {
        assertEquals(15L, PlaceCheck.intervalSeconds(0f))
        assertEquals(40L, PlaceCheck.intervalSeconds(1_000f))
        assertEquals(180L, PlaceCheck.intervalSeconds(50_000f))
    }
}
