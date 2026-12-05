package it.diana.amiciaraccolta

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*

@SpringBootTest
@AutoConfigureMockMvc
class AmiciARaccoltaApplicationTests(@Autowired val mvc: MockMvc) {

    private fun login(first: String, last: String, password: String? = null): MockHttpSession {
        val req = post("/login").param("firstName", first).param("lastName", last)
        if (password != null) req.param("password", password)
        val result = mvc.perform(req).andExpect(status().is3xxRedirection).andReturn()
        return result.request.getSession(false) as MockHttpSession
    }

    @Test
    fun `senza login si viene mandati al login`() {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection)
            .andExpect(redirectedUrlPattern("/login?next=*"))
        mvc.perform(get("/api/events/1")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `l'admin deve inserire la password`() {
        mvc.perform(post("/login").param("firstName", "Diana").param("lastName", "Zappia"))
            .andExpect(status().isOk).andExpect(model().attribute("askPassword", true))
        mvc.perform(post("/login").param("firstName", "Diana").param("lastName", "Zappia").param("password", "sbagliata"))
            .andExpect(status().isOk).andExpect(model().attribute("error", "Password errata."))
    }

    @Test
    fun `flusso completo crea evento, vota e vedi risultati`() {
        val admin = login("diana", "zappia", "test-password")
        val friend = login("Mario", "Rossi")

        // Un amico non puo' creare eventi
        mvc.perform(get("/admin/events/new").session(friend)).andExpect(status().isForbidden)

        val location = mvc.perform(
            post("/admin/events").session(admin)
                .param("title", "Cena di Natale")
                .param("startDate", "2026-12-07").param("endDate", "2026-12-31")
                .param("dayStart", "10:00").param("dayEnd", "22:00")
                .param("slotMinutes", "120").param("stepMinutes", "120")
                .param("weekdays", "1", "2", "3", "4", "5", "6", "7")
        ).andExpect(status().is3xxRedirection).andReturn().response.redirectedUrl!!
        val id = location.substringAfterLast('/').toLong()

        mvc.perform(get("/admin/events/$id").session(admin)).andExpect(status().isOk)
        mvc.perform(get("/events/$id").session(friend)).andExpect(status().isOk)

        val view = mvc.perform(get("/api/events/$id").session(friend))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.days.length()").value(25))
            .andExpect(jsonPath("$.times.length()").value(6))
            .andReturn().response.contentAsString
        val firstSlot = Regex("\"slots\":\\[\\{\"id\":(\\d+)").find(view)!!.groupValues[1]

        mvc.perform(
            put("/api/events/$id/availability").session(friend)
                .contentType(MediaType.APPLICATION_JSON).content("""{"slotIds":[$firstSlot, 999999]}""")
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.participants[0].name").value("Mario Rossi"))
            .andExpect(jsonPath("$.mySlotIds.length()").value(1))
            .andExpect(jsonPath("$.availability.$firstSlot.length()").value(1))

        // Disattivato dall'admin, lo slot sparisce dai risultati
        mvc.perform(
            put("/api/admin/events/$id/slots/$firstSlot").session(admin)
                .contentType(MediaType.APPLICATION_JSON).content("""{"active":false}""")
        ).andExpect(status().isOk)
        mvc.perform(get("/api/events/$id").session(friend))
            .andExpect(jsonPath("$.mySlotIds.length()").value(0))

        // Votazioni chiuse: niente piu' modifiche
        mvc.perform(post("/admin/events/$id").session(admin).param("title", "Cena di Natale"))
            .andExpect(status().is3xxRedirection)
        mvc.perform(
            put("/api/events/$id/availability").session(friend)
                .contentType(MediaType.APPLICATION_JSON).content("""{"slotIds":[]}""")
        ).andExpect(status().isConflict)

        mvc.perform(post("/admin/events/$id/delete").session(admin)).andExpect(status().is3xxRedirection)
        mvc.perform(get("/events/$id").session(friend)).andExpect(status().isNotFound)
    }
}
