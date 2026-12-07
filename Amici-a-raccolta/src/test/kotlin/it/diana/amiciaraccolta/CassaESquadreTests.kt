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
class CassaESquadreTests(@Autowired val mvc: MockMvc) {

    private fun login(first: String, last: String, password: String? = null): MockHttpSession {
        val req = post("/login").param("firstName", first).param("lastName", last)
        if (password != null) req.param("password", password)
        return mvc.perform(req).andExpect(status().is3xxRedirection).andReturn().request.getSession(false) as MockHttpSession
    }

    private fun admin() = login("Diana", "Zappia", "test-password")

    private fun createEvent(admin: MockHttpSession, type: String, maxPeople: Int = 4): Long {
        val id = mvc.perform(
            post("/admin/events").session(admin)
                .param("type", type).param("title", "Evento $type")
                .param("startDate", "2026-12-12").param("endDate", "2026-12-13")
                .param("dayStart", "10:00").param("dayEnd", "14:00")
                .param("slotMinutes", if (type == "VOLLEYBALL") "0" else "120").param("stepMinutes", "120")
                .param("weekdays", "1", "2", "3", "4", "5", "6", "7")
                .param("maxPeople", "$maxPeople")
        ).andExpect(status().is3xxRedirection).andReturn().response.redirectedUrl!!.substringAfterLast('/').toLong()
        return id
    }

    private fun myId(s: MockHttpSession, event: Long): Long {
        val json = mvc.perform(get("/api/events/$event").session(s)).andReturn().response.contentAsString
        return Regex("\"me\":\\{\"id\":(\\d+)").find(json)!!.groupValues[1].toLong()
    }

    /** Signs up [n] new players; returns their sessions and ids. */
    private fun signUp(event: Long, prefix: String, n: Int): List<Pair<MockHttpSession, Long>> = (1..n).map { i ->
        val s = login("$prefix$i", "Giocatore")
        mvc.perform(put("/api/events/$event/membership").session(s).contentType(MediaType.APPLICATION_JSON)
            .content("""{"membership":"MEMBER"}""")).andExpect(status().isOk)
        s to myId(s, event)
    }

    private fun put(admin: MockHttpSession, url: String, body: String) =
        mvc.perform(put(url).session(admin).contentType(MediaType.APPLICATION_JSON).content(body))

    @Test
    fun `admin marks payments, others never see them and cannot change them`() {
        val admin = admin()
        val ev = createEvent(admin, "VOLLEYBALL", 4)
        val players = signUp(ev, "Pag", 2)
        val (friend, friendId) = players[0]

        put(admin, "/api/admin/events/$ev/participants/$friendId/paid", """{"paid":true}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.volleyball.roster[0].paid").value(true))
            .andExpect(jsonPath("$.volleyball.roster[1].paid").value(false))

        mvc.perform(get("/api/events/$ev").session(friend))
            .andExpect(jsonPath("$.volleyball.roster[0].paid").doesNotExist())
            .andExpect(jsonPath("$.volleyball.roster[0].strong").doesNotExist())

        put(friend, "/api/admin/events/$ev/participants/$friendId/paid", """{"paid":false}""").andExpect(status().isForbidden)
        put(friend, "/api/admin/events/$ev/participants/$friendId/strong", """{"strong":true}""").andExpect(status().isForbidden)
        mvc.perform(post("/api/admin/events/$ev/teams").session(friend)).andExpect(status().isForbidden)
        mvc.perform(get("/admin/events/$ev/cassa").session(friend)).andExpect(status().isForbidden)
        mvc.perform(get("/admin/events/$ev/cassa").session(admin)).andExpect(status().isOk)
    }

    @Test
    fun `teams need all places taken, are balanced, visible to all, and reset on removal`() {
        val admin = admin()
        val ev = createEvent(admin, "VOLLEYBALL", 4)
        val players = signUp(ev, "Sq", 3)

        mvc.perform(post("/api/admin/events/$ev/teams").session(admin))
            .andExpect(status().isConflict).andExpect(jsonPath("$.code").value("NOT_FULL"))

        val fourth = signUp(ev, "Sq4", 1)
        val all = players + fourth
        // Two strong players
        put(admin, "/api/admin/events/$ev/participants/${all[0].second}/strong", """{"strong":true}""").andExpect(status().isOk)
        put(admin, "/api/admin/events/$ev/participants/${all[1].second}/strong", """{"strong":true}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.volleyball.roster[1].strong").value(true))

        mvc.perform(post("/api/admin/events/$ev/teams").session(admin)).andExpect(status().isOk)
            .andExpect(jsonPath("$.volleyball.teamsReady").value(true))

        // A normal player sees the teams: 2 and 2, one strong each
        val json = mvc.perform(get("/api/events/$ev").session(all[2].first)).andReturn().response.contentAsString
        val teams = Regex("\"team\":(\\d)").findAll(json).map { it.groupValues[1] }.toList()
        kotlin.test.assertEquals(listOf("1", "1", "2", "2"), teams.sorted())
        val adminJson = mvc.perform(get("/api/events/$ev").session(admin)).andReturn().response.contentAsString
        val strongTeams = Regex("\"strong\":true,\"team\":(\\d)").findAll(adminJson).map { it.groupValues[1] }.toSet()
        kotlin.test.assertEquals(setOf("1", "2"), strongTeams)

        // Removing someone resets the teams
        mvc.perform(delete("/api/admin/events/$ev/participants/${all[3].second}").session(admin))
            .andExpect(status().isOk).andExpect(jsonPath("$.volleyball.teamsReady").value(false))
    }

    @Test
    fun `strong flag belongs to the person and is remembered in the next event`() {
        val admin = admin()
        val first = createEvent(admin, "VOLLEYBALL", 4)
        val (_, id) = signUp(first, "Memo", 1)[0]
        put(admin, "/api/admin/events/$first/participants/$id/strong", """{"strong":true}""").andExpect(status().isOk)

        val next = createEvent(admin, "VOLLEYBALL", 4)
        val s = login("Memo1", "Giocatore")
        mvc.perform(put("/api/events/$next/membership").session(s).contentType(MediaType.APPLICATION_JSON).content("""{"membership":"MEMBER"}"""))
        mvc.perform(get("/api/admin/events/$next").session(admin))
            .andExpect(jsonPath("$.volleyball.roster[0].strong").value(true))
    }

    @Test
    fun `cassa and teams are refused on non volleyball events`() {
        val admin = admin()
        val ev = createEvent(admin, "GENERIC")
        mvc.perform(post("/api/admin/events/$ev/teams").session(admin)).andExpect(status().isBadRequest)
        mvc.perform(get("/admin/events/$ev/cassa").session(admin)).andExpect(status().isNotFound)
    }
}
