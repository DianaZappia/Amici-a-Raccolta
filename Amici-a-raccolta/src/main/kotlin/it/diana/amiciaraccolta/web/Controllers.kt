package it.diana.amiciaraccolta.web

import it.diana.amiciaraccolta.auth.*
import it.diana.amiciaraccolta.service.EventForm
import it.diana.amiciaraccolta.service.EventService
import it.diana.amiciaraccolta.service.EventView
import it.diana.amiciaraccolta.service.SlotGenerator
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.context.annotation.Configuration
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

/** Rende disponibile "currentUser" in tutti i template. */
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
                // Nuova sessione dopo il login (evita session fixation)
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

    /** Accetta solo percorsi interni, per non poter essere usato come redirect verso altri siti. */
    private fun safeNext(next: String?): String =
        if (next != null && next.startsWith("/") && !next.startsWith("//") && !next.contains('\\')) next else "/"
}

@Controller
class EventPageController(private val events: EventService) {

    @GetMapping("/")
    fun home(request: HttpServletRequest, model: Model): String {
        val list = events.list(request.currentUser())
        // Con un solo evento aperto si va diretti alla griglia: meno click per gli amici.
        val open = list.filter { it.votingOpen }
        if (open.size == 1 && list.size == 1 && !request.currentUser().admin) return "redirect:/events/${open[0].id}"
        model.addAttribute("events", list)
        return "index"
    }

    @GetMapping("/events/{id}")
    fun event(@PathVariable id: Long, model: Model): String {
        model.addAttribute("event", events.get(id))
        return "event"
    }
}

@RestController
@RequestMapping("/api/events/{id}")
class EventApiController(private val events: EventService) {

    data class AvailabilityRequest(val slotIds: List<Long> = emptyList())

    @GetMapping
    fun view(@PathVariable id: Long, request: HttpServletRequest): EventView =
        events.view(id, request.currentUser())

    @PutMapping("/availability")
    fun save(@PathVariable id: Long, @RequestBody body: AvailabilityRequest, request: HttpServletRequest): EventView {
        val user = request.currentUser()
        events.saveAvailability(id, user, body.slotIds.toSet())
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
        model.addAttribute("event", events.get(id))
        model.addAttribute("shareUrl", request.requestURL.toString().replace(Regex("/admin/events/$id$"), "/events/$id"))
        return "admin/manage"
    }

    @PostMapping("/{id}")
    fun update(
        @PathVariable id: Long,
        @RequestParam title: String,
        @RequestParam(required = false) description: String?,
        @RequestParam(defaultValue = "false") votingOpen: Boolean,
        redirect: RedirectAttributes,
    ): String {
        try {
            events.update(id, title, description, votingOpen)
            redirect.addFlashAttribute("message", "Modifiche salvate.")
        } catch (e: IllegalArgumentException) {
            redirect.addFlashAttribute("error", e.message)
        }
        return "redirect:/admin/events/$id"
    }

    @PostMapping("/{id}/delete")
    fun delete(@PathVariable id: Long): String {
        events.delete(id)
        return "redirect:/"
    }
}

@RestController
@RequestMapping("/api/admin/events/{id}")
class AdminApiController(private val events: EventService) {

    data class ActiveRequest(val active: Boolean)

    @GetMapping
    fun view(@PathVariable id: Long, request: HttpServletRequest): EventView =
        events.view(id, request.currentUser(), includeInactive = true)

    @PutMapping("/slots/{slotId}")
    fun setActive(@PathVariable id: Long, @PathVariable slotId: Long, @RequestBody body: ActiveRequest) =
        events.setSlotActive(id, slotId, body.active)
}
