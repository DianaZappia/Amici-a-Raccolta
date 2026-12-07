package it.diana.amiciaraccolta.web

import it.diana.amiciaraccolta.auth.*
import it.diana.amiciaraccolta.domain.Event
import it.diana.amiciaraccolta.domain.EventType
import org.springframework.http.HttpStatus
import it.diana.amiciaraccolta.domain.Membership
import it.diana.amiciaraccolta.domain.Pricing
import it.diana.amiciaraccolta.service.*
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpSession
import org.springframework.context.annotation.Configuration
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import java.time.LocalDate

@Configuration
class WebConfig(private val authInterceptor: AuthInterceptor) : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(authInterceptor)
            .addPathPatterns("/**")
            .excludePathPatterns("/login", "/css/**", "/js/**", "/favicon.ico", "/error")
    }
}

/** Exposes "currentUser" to every template. */
@ControllerAdvice
class CurrentUserAdvice {
    @ModelAttribute(CURRENT_USER_ATTR)
    fun currentUser(request: HttpServletRequest): CurrentUser? = request.getAttribute(CURRENT_USER_ATTR) as? CurrentUser
}

@Controller
class LoginController(private val auth: AuthService) {

    @GetMapping("/login")
    fun loginPage(@RequestParam(required = false) next: String?, model: Model): String {
        model.addAttribute("next", safeNext(next))
        return "login"
    }

    @PostMapping("/login")
    fun login(
        @RequestParam firstName: String,
        @RequestParam lastName: String,
        @RequestParam(required = false) password: String?,
        @RequestParam(required = false) next: String?,
        request: HttpServletRequest,
        model: Model,
    ): String {
        when (val result = auth.login(firstName, lastName, password)) {
            is LoginResult.Ok -> {
                // New session after login (prevents session fixation)
                request.getSession(false)?.invalidate()
                auth.storeInSession(request.getSession(true), result.user)
                return "redirect:" + safeNext(next)
            }
            is LoginResult.PasswordRequired -> {
                model.addAttribute("askPassword", true)
            }
            is LoginResult.Error -> {
                model.addAttribute("error", result.message)
                model.addAttribute("askPassword", auth.isAdminName(firstName, lastName))
            }
        }
        model.addAttribute("firstName", firstName)
        model.addAttribute("lastName", lastName)
        model.addAttribute("next", safeNext(next))
        return "login"
    }

    @PostMapping("/logout")
    fun logout(session: HttpSession): String {
        session.invalidate()
        return "redirect:/login"
    }

    /** Accepts only internal paths, so it cannot be abused as a redirect to other sites. */
    private fun safeNext(next: String?): String =
        if (next != null && next.startsWith("/") && !next.startsWith("//") && !next.contains('\\')) next else "/"
}

@Controller
class EventPageController(private val events: EventService) {

    @GetMapping("/")
    fun home(request: HttpServletRequest, model: Model): String {
        val list = events.list(request.currentUser())
        // With a single open event, go straight to the grid: fewer clicks for friends.
        val open = list.filter { it.votingOpen }
        if (open.size == 1 && list.size == 1 && !request.currentUser().admin) return "redirect:/events/${open[0].id}"
        model.addAttribute("events", list)
        return "index"
    }

    @GetMapping("/events/{id}")
    fun event(@PathVariable id: Long, model: Model): String {
        val event = events.get(id)
        model.addAttribute("event", event)
        model.addAttribute("gymHtml", GymMessage.toHtml(event.gymMessage))
        return "event"
    }
}

@RestController
@RequestMapping("/api/events/{id}")
class EventApiController(private val events: EventService) {

    /** [registered]: the page thought the user had already answered (used to detect a removal). */
    data class AvailabilityRequest(val slotIds: List<Long> = emptyList(), val registered: Boolean = false)
    data class MembershipRequest(val membership: Membership, val registered: Boolean = false)

    @GetMapping
    fun view(@PathVariable id: Long, request: HttpServletRequest): EventView =
        events.view(id, request.currentUser())

    @PutMapping("/availability")
    fun save(@PathVariable id: Long, @RequestBody body: AvailabilityRequest, request: HttpServletRequest): EventView {
        val user = request.currentUser()
        events.saveAvailability(id, user, body.slotIds.toSet(), body.registered)
        return events.view(id, user)
    }

    @PutMapping("/membership")
    fun membership(@PathVariable id: Long, @RequestBody body: MembershipRequest, request: HttpServletRequest): EventView {
        val user = request.currentUser()
        events.setMembership(id, user, body.membership, body.registered)
        return events.view(id, user)
    }
}

@Controller
@RequestMapping("/admin/events")
class AdminController(private val events: EventService) {

    @GetMapping("/new")
    fun newEvent(model: Model): String {
        val today = LocalDate.now()
        model.addAttribute("form", EventForm().apply { startDate = today; endDate = today.plusWeeks(3) })
        return "admin/new-event"
    }

    @PostMapping
    fun create(@ModelAttribute("form") form: EventForm, model: Model, redirect: RedirectAttributes): String {
        val errors = SlotGenerator.validate(form)
        if (errors.isNotEmpty()) {
            model.addAttribute("errors", errors)
            return "admin/new-event"
        }
        val id = events.create(form)
        redirect.addFlashAttribute("message", "Evento creato! Condividi il link con i tuoi amici.")
        return "redirect:/admin/events/$id"
    }

    @GetMapping("/{id}")
    fun manage(@PathVariable id: Long, model: Model, request: HttpServletRequest): String {
        val event = events.get(id)
        model.addAttribute("event", event)
        if (!model.containsAttribute("form")) model.addAttribute("form", settingsForm(event))
        model.addAttribute("shareUrl", request.requestURL.toString().replace(Regex("/admin/events/$id$"), "/events/$id"))
        return "admin/manage"
    }

    @PostMapping("/{id}")
    fun update(
        @PathVariable id: Long,
        @ModelAttribute("form") form: EventSettingsForm,
        request: HttpServletRequest,
        model: Model,
        redirect: RedirectAttributes,
    ): String {
        val event = events.get(id)
        val errors = events.settingsErrors(event, form)
        if (errors.isNotEmpty()) {
            model.addAttribute("errors", errors)
            return manage(id, model, request)
        }
        val filled = events.update(id, request.currentUser(), form)
        redirect.addFlashAttribute(
            "message",
            if (filled) "Modifiche salvate. Ho compilato palestra, indirizzo, data e orario leggendo il messaggio: controlla che sia tutto giusto."
            else "Modifiche salvate.",
        )
        return "redirect:/admin/events/$id"
    }

    /** Volleyball cash desk: who has to pay how much, with a tick when they paid. */
    @GetMapping("/{id}/cassa")
    fun cassa(@PathVariable id: Long, model: Model): String {
        val event = events.get(id)
        if (event.type != EventType.VOLLEYBALL) {
            throw ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Questa pagina esiste solo per la pallavolo.")
        }
        model.addAttribute("event", event)
        return "admin/cassa"
    }

    @PostMapping("/{id}/delete")
    fun delete(@PathVariable id: Long, request: HttpServletRequest): String {
        events.delete(id, request.currentUser())
        return "redirect:/"
    }

    private fun settingsForm(e: Event) = EventSettingsForm().apply {
        title = e.title
        description = e.description
        votingOpen = e.votingOpen
        finalDate = e.finalDate
        finalStart = e.finalStart
        finalEnd = e.finalEnd
        venueName = e.venueName
        venueAddress = e.venueAddress
        gymMessage = e.gymMessage
        (e.pricing() ?: Pricing.DEFAULT).let {
            courtHourlyCost = it.courtHourlyCost
            courtHours = it.courtHours
            maxPeople = it.people
            dailyFee = it.dailyFee
            membershipFee = it.membershipFee
        }
    }
}

@RestController
@RequestMapping("/api/admin/events/{id}")
class AdminApiController(private val events: EventService) {

    data class ActiveRequest(val active: Boolean)
    data class MembershipRequest(val membership: Membership)
    data class PaidRequest(val paid: Boolean)
    data class StrongRequest(val strong: Boolean)

    @GetMapping
    fun view(@PathVariable id: Long, request: HttpServletRequest): EventView =
        events.view(id, request.currentUser(), includeInactive = true)

    @PutMapping("/participants/{participantId}/paid")
    fun paid(@PathVariable id: Long, @PathVariable participantId: Long, @RequestBody body: PaidRequest, request: HttpServletRequest): EventView {
        val admin = request.currentUser()
        events.setPaid(id, admin, participantId, body.paid)
        return events.view(id, admin)
    }

    @PutMapping("/participants/{participantId}/strong")
    fun strong(@PathVariable id: Long, @PathVariable participantId: Long, @RequestBody body: StrongRequest, request: HttpServletRequest): EventView {
        val admin = request.currentUser()
        events.setStrong(id, admin, participantId, body.strong)
        return events.view(id, admin)
    }

    @PostMapping("/teams")
    fun teams(@PathVariable id: Long, request: HttpServletRequest): EventView {
        val admin = request.currentUser()
        events.generateTeams(id, admin)
        return events.view(id, admin)
    }

    @PutMapping("/slots/{slotId}")
    fun setActive(@PathVariable id: Long, @PathVariable slotId: Long, @RequestBody body: ActiveRequest, request: HttpServletRequest) =
        events.setSlotActive(id, request.currentUser(), slotId, body.active)

    /** Removes the person from this event; returns the updated event as seen by the admin. */
    @DeleteMapping("/participants/{participantId}")
    fun remove(@PathVariable id: Long, @PathVariable participantId: Long, request: HttpServletRequest): EventView {
        val admin = request.currentUser()
        events.removeParticipant(id, admin, participantId)
        return events.view(id, admin)
    }

    @PutMapping("/participants/{participantId}/membership")
    fun membership(
        @PathVariable id: Long, @PathVariable participantId: Long,
        @RequestBody body: MembershipRequest, request: HttpServletRequest,
    ): EventView {
        val admin = request.currentUser()
        events.setMembershipAsAdmin(id, admin, participantId, body.membership)
        return events.view(id, admin)
    }
}

/** ApiException -> JSON {code, message} for the API, plain HTTP error for pages. */
@ControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(ApiException::class)
    fun handle(e: ApiException, request: HttpServletRequest, response: HttpServletResponse): ResponseEntity<Map<String, String>>? {
        if (request.requestURI.removePrefix(request.contextPath).startsWith("/api/")) {
            return ResponseEntity.status(e.status).body(mapOf("code" to e.code, "message" to e.message))
        }
        response.sendError(e.status.value(), e.message)
        return null
    }
}
