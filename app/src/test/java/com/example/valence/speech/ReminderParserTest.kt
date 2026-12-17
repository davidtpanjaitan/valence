package com.example.valence.speech

import com.example.valence.trigger.Transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ReminderParserTest {
    /** Thursday, 15:20. */
    private val now = LocalDateTime.of(2026, 12, 17, 15, 20)
    private val today: LocalDate = now.toLocalDate()
    private val places = mapOf("Home" to 1L, "Office" to 2L, "Grand Indonesia" to 3L)

    private fun parse(text: String, at: LocalDateTime = now) =
        ReminderParser.parse(text, at, places).also { assertNotNull("not understood: $text", it) }!!

    private fun check(
        text: String, task: String, date: LocalDate? = null, start: String? = null, end: String? = null,
        days: Set<DayOfWeek> = emptySet(), place: Long? = null, unknown: String? = null,
        transition: Transition = Transition.ARRIVE,
    ) = assertEquals(
        text,
        ParsedReminder(task, date, days, start?.let(LocalTime::parse), end?.let(LocalTime::parse), place, unknown, transition),
        parse(text),
    )

    @Test fun `english times`() {
        check("Remind me to buy milk tomorrow at 5 p.m.", "Buy milk", today.plusDays(1), "17:00")
        check("Remind me to call Mom at 6:30 PM.", "Call Mom", today, "18:30")
        check("Tomorrow at 7 remind me to take out the trash", "Take out the trash", today.plusDays(1), "07:00")
        check("Don't forget to pay rent at half past nine in the evening", "Pay rent", today, "21:30")
        check("Set an alarm for 5:45 am", "", today.plusDays(1), "05:45")
        check("Lunch with Sarah at noon tomorrow", "Lunch with Sarah", today.plusDays(1), "12:00")
        check("Remind me at five thirty to pick up the kids.", "Pick up the kids", today, "17:30")
    }

    @Test fun `indonesian times`() {
        check("Ingatkan saya beli susu besok jam 5 sore", "Beli susu", today.plusDays(1), "17:00")
        check("Ingatkan aku untuk telepon Ibu jam 7 malam.", "Telepon Ibu", today, "19:00")
        check("Besok pagi jam 8 rapat dengan tim", "Rapat dengan tim", today.plusDays(1), "08:00")
        check("Jangan lupa bayar listrik lusa pukul 09.30", "Bayar listrik", today.plusDays(2), "09:30")
        check("Ingatkan saya minum obat jam setengah enam sore", "Minum obat", today, "17:30")
        check("Ingatkan saya jam lima sore untuk jemput anak", "Jemput anak", today, "17:00")
        check("Nanti malam jam 9 ingatkan saya kunci pintu", "Kunci pintu", today, "21:00")
        check("Ingatkan saya rapat jam 1 siang besok", "Rapat", today.plusDays(1), "13:00")
    }

    /** Exactly as Whisper wrote them on the phone. */
    @Test fun `text as whisper writes it`() {
        check("Remind me to buy milk tomorrow at 5pm.", "Buy milk", today.plusDays(1), "17:00")
        check("Call the dentist at 6:30pm.", "Call the dentist", today, "18:30")
        check("Remint me to pay the electricity bill on Friday morning.", "Pay the electricity bill", today.plusDays(1), "09:00")
        check("Remind me to swim between 5 and 8pm when I leave work", "Swim", today, "17:00", "20:00", place = 2, transition = Transition.LEAVE)
        check("ingatkan saya beli susu besok jam 5 sore.", "Beli susu", today.plusDays(1), "17:00")
        check("ingatkan saya rapat dengan tim hari senin jam 10 pagi.", "Rapat dengan tim", today.plusDays(4), "10:00")
    }

    @Test fun `bare hours pick the next likely time`() {
        assertEquals(LocalTime.of(17, 0), parse("Remind me to leave at 5").start)
        check("Remind me to stretch at 3", "Stretch", today.plusDays(1), "15:00")
        check("Ingatkan saya olahraga besok jam 6", "Olahraga", today.plusDays(1), "18:00")
    }

    @Test fun `relative times`() {
        check("Remind me in 10 minutes to check the oven", "Check the oven", today, "15:30")
        check("Remind me to stretch in half an hour", "Stretch", today, "15:50")
        check("Ingatkan saya 2 jam lagi untuk angkat jemuran", "Angkat jemuran", today, "17:20")
        check("Setengah jam lagi ingatkan saya matikan kompor", "Matikan kompor", today, "15:50")
        assertEquals(today.plusDays(1), parse("Remind me in an hour to sleep", now.withHour(23).withMinute(30)).date)
    }

    @Test fun `days and dates`() {
        check("Dentist on Monday at 10 a.m.", "Dentist", today.plusDays(4), "10:00")
        check("Ingatkan saya servis motor hari Sabtu jam 10 pagi", "Servis motor", today.plusDays(2), "10:00")
        check("Ingatkan saya ke gereja hari Minggu jam 8 pagi", "Ke gereja", today.plusDays(3), "08:00")
        check("Remind me to renew my passport on January 5th", "Renew my passport", LocalDate.of(2027, 1, 5), "09:00")
        check("Ingatkan saya bayar pajak tanggal 20 Desember jam 9 pagi", "Bayar pajak", LocalDate.of(2026, 12, 20), "09:00")
        check("Remind me to water the plants tomorrow morning", "Water the plants", today.plusDays(1), "09:00")
        check("Remind me to call John on Thursday at 2 pm", "Call John", today.plusDays(7), "14:00")
    }

    @Test fun repeats() {
        check("Remind me to take vitamins every day at 8 am", "Take vitamins", start = "08:00", days = DayOfWeek.entries.toSet())
        check(
            "Every Monday and Wednesday at 6 pm gym", "Gym", start = "18:00",
            days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
        )
        check("Ingatkan saya minum obat setiap hari jam 7 pagi", "Minum obat", start = "07:00", days = DayOfWeek.entries.toSet())
        check("Setiap Senin dan Kamis jam 5 sore les piano", "Les piano", start = "17:00", days = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
        check("Ibadah setiap hari Minggu jam 8 pagi", "Ibadah", start = "08:00", days = setOf(DayOfWeek.SUNDAY))
    }

    @Test fun `places arriving and leaving`() {
        check("When I get home remind me to feed the cat", "Feed the cat", place = 1)
        check("Remind me to submit the report when I arrive at the office.", "Submit the report", place = 2)
        check("Remind me to buy bread when I leave work", "Buy bread", place = 2, transition = Transition.LEAVE)
        check("Kalau saya sampai di rumah ingatkan saya siram tanaman", "Siram tanaman", place = 1)
        check("Ingatkan saya beli roti saat keluar dari kantor", "Beli roti", place = 2, transition = Transition.LEAVE)
        check("Ingatkan saya ambil paket kalau sudah sampai di Grand Indonesia", "Ambil paket", place = 3)
        check("Remind me at the office to print the contract", "Print the contract", place = 2)
    }

    @Test fun `unsaved places are kept for the user to add`() {
        check("When I get to the supermarket, remind me to buy eggs", "Buy eggs", unknown = "Supermarket")
        check("Ingatkan saya beli telur kalau sampai di pasar", "Beli telur", unknown = "Pasar")
    }

    @Test fun `place with a time range`() {
        check("Remind me to buy milk when I get home between 5 and 8 pm", "Buy milk", today, "17:00", "20:00", place = 1)
        check("Ingatkan saya beli susu kalau sampai rumah antara jam 5 sampai jam 8 malam", "Beli susu", today, "17:00", "20:00", place = 1)
        check("When I get to the office tomorrow remind me to print slides", "Print slides", today.plusDays(1), "00:00", "23:59", place = 2)
        check("Remind me to call Dad when I get home after 6 pm", "Call Dad", today, "18:00", "23:59", place = 1)
    }

    @Test fun `midnight belongs to the coming night`() =
        check("Remind me to lock up at midnight", "Lock up", today.plusDays(1), "00:00")

    @Test fun `intent without details still suggests a reminder`() = check("Remind me to call the bank", "Call the bank")

    @Test fun `ordinary notes are left alone`() {
        for (note in listOf(
            "Today I felt really good about the project.",
            "Buy 3 to 5 eggs and 2 cartons of milk",
            "Ide untuk aplikasi baru, warna ungu dan biru",
            "Hari ini cuacanya bagus sekali",
            "The recipe needs 2 cups of flour",
            "",
        )) {
            assertNull(note, ReminderParser.parse(note, now, places))
        }
    }
}
