package it.diana.amiciaraccolta

import it.diana.amiciaraccolta.auth.Names
import it.diana.amiciaraccolta.service.EventForm
import it.diana.amiciaraccolta.service.SlotGenerator
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SlotGeneratorTest {
    private fun form(block: EventForm.() -> Unit = {}) = EventForm().apply {
        title = "Test"
        startDate = LocalDate.of(2026, 12, 7)
        endDate = LocalDate.of(2026, 12, 31)
        dayStart = LocalTime.of(10, 0)
        dayEnd = LocalTime.of(22, 0)
    }.apply(block)

    @Test
    fun `slot consecutivi da 2 ore dal 7 al 31 dicembre`() {
        val slots = SlotGenerator.generate(form())
        assertEquals(25 * 6, slots.size)
        assertEquals(LocalTime.of(10, 0), slots.first().start)
        assertEquals(LocalTime.of(22, 0), slots[5].end)
        assertTrue(SlotGenerator.validate(form()).isEmpty())
    }

    @Test
    fun `mezzanotte come fine giornata`() {
        val slots = SlotGenerator.generate(form { dayStart = LocalTime.of(20, 0); dayEnd = LocalTime.MIDNIGHT })
        assertEquals(25 * 2, slots.size)
        assertEquals(LocalTime.MIDNIGHT, slots[1].end)
    }

    @Test
    fun `slot sovrapposti e solo weekend`() {
        val slots = SlotGenerator.generate(form { stepMinutes = 60; weekdays = mutableListOf(6, 7) })
        // 7-31 dicembre 2026: sabati 12,19,26 e domeniche 13,20,27 = 6 giorni; 10..20 = 11 inizi
        assertEquals(6 * 11, slots.size)
    }

    @Test
    fun `errori di validazione`() {
        assertTrue(SlotGenerator.validate(form { endDate = LocalDate.of(2026, 12, 1) }).isNotEmpty())
        assertTrue(SlotGenerator.validate(form { dayEnd = LocalTime.of(11, 0) }).isNotEmpty())
        assertTrue(SlotGenerator.validate(form { title = " " }).isNotEmpty())
    }
}

class NamesTest {
    @Test
    fun `nomi scritti in modi diversi sono la stessa persona`() {
        assertEquals(Names.key("Diana", "Zappia"), Names.key("  diana ", "ZAPPIA"))
        assertEquals(Names.key("Nicolò", "Rossi"), Names.key("nicolo", "rossi"))
        assertEquals("Anna Maria D'Angelo-Bianchi", Names.display("anna  maria", "d'angelo-bianchi"))
    }
}
