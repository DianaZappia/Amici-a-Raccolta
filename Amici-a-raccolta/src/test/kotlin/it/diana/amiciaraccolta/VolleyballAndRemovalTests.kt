package it.diana.amiciaraccolta

import it.diana.amiciaraccolta.auth.CurrentUser
import it.diana.amiciaraccolta.domain.Membership
import it.diana.amiciaraccolta.domain.Pricing
import it.diana.amiciaraccolta.service.ApiException
import it.diana.amiciaraccolta.service.EventService
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import java.math.BigDecimal
import kotlin.test.assertEquals

class PricingTest {
    @Test
    fun `court share and fees with default settings`() {
        val p = Pricing.DEFAULT // 50 €/h x 2 h / 12 people
        assertEquals(BigDecimal("100"), p.courtTotal)
        assertEquals(BigDecimal("8.33"), p.share)
        assertEquals(BigDecimal("8.33"), p.fee(Membership.MEMBER))
        assertEquals(BigDecimal("11.33"), p.fee(Membership.DAILY))
        assertEquals(BigDecimal("23.33"), p.fee(Membership.NEW_MEMBER))
    }

    @Test
    fun `admin can change the number of people`() {
        assertEquals(BigDecimal("9.09"), Pricing.DEFAULT.copy(people = 11).share)
        assertEquals(BigDecimal("7.69"), Pricing.DEFAULT.copy(people = 13).share)
    }
}

@SpringBootTest
@AutoConfigureMockMvc
class VolleyballAndRemovalTests(@Autowired val mvc: MockMvc, @Autowired val service: EventService) {

    private fun login(first: String, last: String, password: String? = null): MockHttpSession {
        val req = post("/login").param("firstName", first).param("lastName", last)
        if (password != null) req.param("password", password)
        return mvc.perform(req).andExpect(status().is3xxRedirection).andReturn().request.getSession(false) as MockHttpSession
    }

    private fun admin() = login("Diana", "Zappia", "test-password")

    private fun createEvent(admin: MockHttpSession, type: String = "GENERIC", slotMinutes: String = "120"): Long {
        val location = mvc.perform(
            post("/admin/events").session(admin)
                .param("type", type)
                .param("title", "Evento $type")
                .param("startDate", "2026-12-12").param("endDate", "2026-12-13")
                .param("dayStart", "10:00").param("dayEnd", "14:00")
                .param("slotMinutes", slotMinutes).param("stepMinutes", "120")
                .param("weekdays", "1", "2", "3", "4", "5", "6", "7")
        ).andExpect(status().is3xxRedirection).andReturn().response.redirectedUrl!!
        return location.substringAfterLast('/').toLong()
    }

    private fun slotIds(session: MockHttpSession, eventId: Long): List<Long> {
        val json = mvc.perform(get("/api/events/$eventId").session(session)).andReturn().response.contentAsString
        return Regex("\\{\"id\":(\\d+),\"start\"").findAll(json).map { it.groupValues[1].toLong() }.toList()
    }

    private fun myId(session: MockHttpSession, eventId: Long): Long {
        val json = mvc.perform(get("/api/events/$eventId").session(session)).andReturn().response.contentAsString
        return Regex("\"me\":\\{\"id\":(\\d+)").find(json)!!.groupValues[1].toLong()
    }

    private fun vote(session: MockHttpSession, eventId: Long, slots: List<Long>, registered: Boolean = false) =
        mvc.perform(
            put("/api/events/$eventId/availability").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("""{"slotIds":${slots},"registered":$registered}""")
        )

    private fun declare(session: MockHttpSession, eventId: Long, membership: String) =
        mvc.perform(
            put("/api/events/$eventId/membership").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("""{"membership":"$membership"}""")
        )

    // --- volleyball ---------------------------------------------------------

    @Test
    fun `volleyball one slot per day, membership required, fees and waiting list`() {
        val admin = admin()
        val id = createEvent(admin, type = "VOLLEYBALL", slotMinutes = "0")
        val luca = login("Luca", "Pallavolo")
        val sara = login("Sara", "Schiacciata")

        val slots = slotIds(luca, id)
        assertEquals(2, slots.size) // 12 and 13 December, one slot each

        // Membership must be declared before voting
        vote(luca, id, slots).andExpect(status().isConflict).andExpect(jsonPath("$.code").value("MEMBERSHIP_REQUIRED"))

        declare(luca, id, "NEW_MEMBER").andExpect(status().isOk)
            .andExpect(jsonPath("$.volleyball.roster[0].fee").value(23.33))
            .andExpect(jsonPath("$.volleyball.myMembership").value("NEW_MEMBER"))
        vote(luca, id, slots).andExpect(status().isOk)
        declare(sara, id, "DAILY").andExpect(status().isOk)
            .andExpect(jsonPath("$.volleyball.roster[1].fee").value(11.33))

        // The admin sets the final day/time and only 1 player: Sara goes on the waiting list
        mvc.perform(
            post("/admin/events/$id").session(admin)
                .param("title", "Partita").param("votingOpen", "true")
                .param("finalDate", "2026-12-12").param("finalStart", "18:00").param("finalEnd", "20:00")
                .param("courtHourlyCost", "50").param("courtHours", "2").param("maxPeople", "1")
                .param("dailyFee", "3").param("membershipFee", "15")
        ).andExpect(status().is3xxRedirection)
        mvc.perform(get("/api/events/$id").session(sara))
            .andExpect(jsonPath("$.finalLabel").value("sabato 12 dicembre, 18:00–20:00"))
            .andExpect(jsonPath("$.volleyball.roster[0].confirmed").value(true))
            .andExpect(jsonPath("$.volleyball.roster[1].confirmed").value(false))
            .andExpect(jsonPath("$.volleyball.share").value(100.0))

        // Luca joined that day: in the next event he is suggested as a member
        val next = createEvent(admin, type = "VOLLEYBALL")
        mvc.perform(get("/api/events/$next").session(luca))
            .andExpect(jsonPath("$.volleyball.suggestedMembership").value("MEMBER"))
            .andExpect(jsonPath("$.volleyball.myMembership").doesNotExist())
    }

    @Test
    fun `gym and address are saved and shown with a Google Maps link and preview`() {
        val admin = admin()
        val id = createEvent(admin, type = "VOLLEYBALL")
        val friend = login("Mappa", "Amica")

        // No place yet: no map on the page
        mvc.perform(get("/events/$id").session(friend))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("google.com/maps"))))

        mvc.perform(
            post("/admin/events/$id").session(admin)
                .param("title", "Partita").param("votingOpen", "true")
                .param("courtHourlyCost", "50").param("courtHours", "2").param("maxPeople", "12")
                .param("dailyFee", "3").param("membershipFee", "15")
                .param("venueName", " Palestra Comunale ").param("venueAddress", "Via Roma 1, Torino")
        ).andExpect(status().is3xxRedirection)

        mvc.perform(get("/admin/events/$id").session(admin))
            .andExpect(model().attribute("form", org.hamcrest.Matchers.hasProperty<Any>("venueName", org.hamcrest.Matchers.equalTo("Palestra Comunale"))))

        val html = mvc.perform(get("/events/$id").session(friend)).andExpect(status().isOk)
            .andReturn().response.contentAsString
        val query = "Palestra%20Comunale,%20Via%20Roma%201,%20Torino"
        kotlin.test.assertContains(html, "Via Roma 1, Torino")
        kotlin.test.assertContains(html, "https://www.google.com/maps/search/?api=1&amp;query=$query")
        kotlin.test.assertContains(html, "https://www.google.com/maps?q=$query&amp;output=embed")
    }

    // --- participant removal ------------------------------------------------

    @Test
    fun `admin removes a participant from one event only, with their availabilities`() {
        val admin = admin()
        val id = createEvent(admin)
        val other = createEvent(admin)
        val marco = login("Marco", "Rimosso")
        val marcoId = myId(marco, id)
        vote(marco, id, slotIds(marco, id)).andExpect(status().isOk)
        vote(marco, other, slotIds(marco, other)).andExpect(status().isOk)

        mvc.perform(delete("/api/admin/events/$id/participants/$marcoId").session(admin))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.participants.length()").value(0))
            .andExpect(jsonPath("$.availability").isEmpty())

        // Still there in the other event
        mvc.perform(get("/api/events/$other").session(marco))
            .andExpect(jsonPath("$.participants[0].id").value(marcoId))
            .andExpect(jsonPath("$.mySlotIds.length()").value(4))
    }

    @Test
    fun `a removed person still logged in is told, and can join again`() {
        val admin = admin()
        val id = createEvent(admin)
        val anna = login("Anna", "Collegata")
        val slots = slotIds(anna, id)
        vote(anna, id, slots).andExpect(status().isOk)

        mvc.perform(delete("/api/admin/events/$id/participants/${myId(anna, id)}").session(admin)).andExpect(status().isOk)

        // Her open page still believes she is registered: the next save is refused with REMOVED
        vote(anna, id, slots, registered = true)
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("REMOVED"))
        mvc.perform(get("/api/events/$id").session(anna)).andExpect(jsonPath("$.mySlotIds.length()").value(0))

        // After reloading, voting again means joining again
        vote(anna, id, slots.take(1)).andExpect(status().isOk)
            .andExpect(jsonPath("$.participants.length()").value(1))
            .andExpect(jsonPath("$.mySlotIds.length()").value(1))
    }

    @Test
    fun `the admin cannot be removed`() {
        val admin = admin()
        val id = createEvent(admin)
        vote(admin, id, slotIds(admin, id)).andExpect(status().isOk)
        mvc.perform(delete("/api/admin/events/$id/participants/${myId(admin, id)}").session(admin))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("ADMIN_NOT_REMOVABLE"))
    }

    @Test
    fun `only the admin can remove, also checked in the service`() {
        val admin = admin()
        val id = createEvent(admin)
        val gino = login("Gino", "Furbo")
        val pia = login("Pia", "Vittima")
        vote(pia, id, slotIds(pia, id)).andExpect(status().isOk)
        val piaId = myId(pia, id)

        mvc.perform(delete("/api/admin/events/$id/participants/$piaId").session(gino)).andExpect(status().isForbidden)
        mvc.perform(delete("/api/admin/events/$id/participants/$piaId")).andExpect(status().isUnauthorized)

        val notAdmin = CurrentUser(myId(gino, id), "Gino Furbo", admin = false)
        val e = assertThrows<ApiException> { service.removeParticipant(id, notAdmin, piaId) }
        assertEquals(HttpStatus.FORBIDDEN, e.status)

        mvc.perform(get("/api/events/$id").session(pia)).andExpect(jsonPath("$.participants.length()").value(1))
    }

    @Test
    fun `removing someone who is not in the event gives 404`() {
        val admin = admin()
        val id = createEvent(admin)
        val nobody = myId(login("Nessuno", "Iscritto"), id)
        mvc.perform(delete("/api/admin/events/$id/participants/$nobody").session(admin))
            .andExpect(status().isNotFound).andExpect(jsonPath("$.code").value("NOT_PARTICIPANT"))
    }
}
