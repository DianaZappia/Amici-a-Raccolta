package it.diana.amiciaraccolta

import it.diana.amiciaraccolta.service.GymMessage
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class GymMessageTests {
    private val sample = """
- Per chiedere la tessera digitale scrivere a *Segreteria@gmail.com*
- Attenzione, dal *1 settembre 2026* si deve rinnovare

Conferma *1 campo, pal. Vigone, v. Vigone 70, Sab. 05/12/26, ore 16/18* a nome *Diana.*.

*REGOLE PER ENTRARE NELL’IMPIANTO*
* spogliatoi (si docce)
- Contributo di *50€*/ora
""".trim()

    @Test
    fun `bold, bullets and paragraphs`() {
        val html = GymMessage.toHtml(sample)!!
        assertContains(html, "<li>Per chiedere la tessera digitale scrivere a <strong>Segreteria@gmail.com</strong></li>")
        assertContains(html, "<p>Conferma <strong>1 campo, pal. Vigone, v. Vigone 70, Sab. 05/12/26, ore 16/18</strong> a nome <strong>Diana.</strong>.</p>")
        assertContains(html, "<p><strong>REGOLE PER ENTRARE NELL’IMPIANTO</strong></p>")
        assertContains(html, "<li>spogliatoi (si docce)</li>")
        assertEquals(4, Regex("<li>").findAll(html).count())
    }

    @Test
    fun `html typed in the message is escaped`() {
        val html = GymMessage.toHtml("- <script>alert(1)</script> *ok* & <b>x</b>")!!
        assertFalse(html.contains("<script>"))
        assertFalse(html.contains("<b>"))
        assertContains(html, "&lt;script&gt;")
        assertContains(html, "<strong>ok</strong> &amp;")
    }

    @Test
    fun `blank message gives nothing`() {
        assertNull(GymMessage.toHtml(null))
        assertNull(GymMessage.toHtml("  \n "))
    }

    @Test
    fun `booking line fills gym, address, date and time`() {
        val b = GymMessage.parseBooking(sample)!!
        assertEquals("pal. Vigone", b.venueName)
        assertEquals("v. Vigone 70", b.venueAddress)
        assertEquals(java.time.LocalDate.of(2026, 12, 5), b.date)
        assertEquals(java.time.LocalTime.of(16, 0), b.start)
        assertEquals(java.time.LocalTime.of(18, 0), b.end)
    }

    @Test
    fun `booking line with minutes, no address, or unreadable parts`() {
        val b = GymMessage.parseBooking("Conferma *2 campi, Palestra Rossi, Dom. 6/12/2026, ore 17.30/19* a nome *X*")!!
        assertEquals("Palestra Rossi", b.venueName)
        assertNull(b.venueAddress)
        assertEquals(java.time.LocalDate.of(2026, 12, 6), b.date)
        assertEquals(java.time.LocalTime.of(17, 30), b.start)
        assertEquals(java.time.LocalTime.of(19, 0), b.end)

        // The unfilled template of the owner (no real data) and a text without the line give nothing sensible
        val t = GymMessage.parseBooking("Conferma *Numero di campi, nome della palestra, Indirizzo della palestra, giorno e data, orario* a nome *Diana.*")!!
        assertNull(t.date); assertNull(t.start)
        assertNull(GymMessage.parseBooking("Nessuna conferma qui"))
        assertNull(GymMessage.parseBooking(null))
    }
}
