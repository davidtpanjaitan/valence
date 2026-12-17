package com.example.valence.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class PlaceNamesTest {
    private val now = LocalDateTime.of(2026, 12, 17, 15, 20)
    private val places = mapOf(
        "Pondok Indah Mall" to 1L, "Kopi Kenangan" to 2L, "copy the content" to 2L, "Gedung Sate" to 3L,
        "Kemang" to 4L, "come on" to 4L, "Home" to 5L,
    )

    private fun placeIn(text: String) = ReminderParser.parse(text, now, places)

    @Test fun `keeps different versions and drops the name itself`() {
        assertEquals(
            listOf("g dung satay", "gedung sati"),
            PlaceNames.learn("Gedung Sate", listOf("G-Dung Satay.", "Gedung sate", "gedung sati!", "gedung sati", "a")),
        )
    }

    @Test fun `suggests the version heard most`() {
        assertEquals("Grand Indonesia", PlaceNames.suggest(listOf("Brand Indonesia.", "grand indonesia", "Grand Indonesia!")))
        assertEquals("", PlaceNames.suggest(listOf("", "...")))
    }

    /** The misspellings are what the speech model really wrote. */
    @Test fun `finds misheard places in sentences`() {
        assertEquals(1L, placeIn("Remind me to buy coffee when I get to Pondok in Dahmal.")!!.placeId)
        assertEquals(1L, placeIn("ingatkan saya beli kopi kalau sampai dipondok indahmore.")!!.placeId)
        assertEquals(2L, placeIn("Remind me to buy coffee when I get to copy kenangan.")!!.placeId)
        assertEquals(2L, placeIn("When I get to copy the content, remind me to pay")!!.placeId)
        assertEquals(3L, placeIn("Ingatkan saya ambil foto di gedung sati")!!.placeId)
        assertEquals(4L, placeIn("Remind me to buy coffee when I get to come on.")!!.placeId)
    }

    @Test fun `leaves the misheard place out of the task`() {
        assertEquals("Buy coffee", placeIn("Remind me to buy coffee when I get to Pondok in Dahmal.")!!.task)
        assertEquals("Ambil foto", placeIn("Ingatkan saya ambil foto di gedung sati")!!.task)
    }

    @Test fun `does not force a match`() {
        val parsed = placeIn("Remind me to buy fish when I get to the supermarket")!!
        assertNull(parsed.placeId)
        assertEquals("Supermarket", parsed.unknownPlace)
        assertNull(placeIn("Remind me to stand at attention tomorrow")!!.placeId)
        assertNull(PlaceNames.closest("pasar sanu", listOf("Pasar Sana" to 1L, "Pasar Sani" to 2L)))
    }
}
