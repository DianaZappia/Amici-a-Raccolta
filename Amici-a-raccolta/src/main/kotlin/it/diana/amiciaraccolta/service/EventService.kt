package it.diana.amiciaraccolta.service

import it.diana.amiciaraccolta.auth.AuthService
import it.diana.amiciaraccolta.auth.CurrentUser
import it.diana.amiciaraccolta.domain.*
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Error returned by the JSON API as {code, message}; the message is shown to the user. */
class ApiException(val status: HttpStatus, val code: String, override val message: String) : RuntimeException(message)

/** Volleyball fields (costs and gym) shared by the "new event" and "edit event" forms. */
open class VolleyballFields {
    var venueName: String? = null
    var venueAddress: String? = null
    var gymMessage: String? = null
    var courtHourlyCost: BigDecimal? = Pricing.DEFAULT.courtHourlyCost
    var courtHours: BigDecimal? = Pricing.DEFAULT.courtHours
    var maxPeople: Int? = Pricing.DEFAULT.people
    var dailyFee: BigDecimal? = Pricing.DEFAULT.dailyFee
    var membershipFee: BigDecimal? = Pricing.DEFAULT.membershipFee

    fun pricingErrors(): List<String> = buildList {
        val money = listOf(courtHourlyCost, dailyFee, membershipFee)
        if (money.any { it == null || it.signum() < 0 || it > BigDecimal(10_000) }) add("Inserisci costi validi (0 o più euro).")
        if (courtHours == null || courtHours!!.signum() <= 0 || courtHours!! > BigDecimal(24)) add("Ore di campo non valide.")
        if (maxPeople == null || maxPeople!! !in 1..100) add("Il numero di persone deve essere tra 1 e 100.")
        if ((venueName?.trim()?.length ?: 0) > 120) add("Nome della palestra troppo lungo (max 120 caratteri).")
        if ((venueAddress?.trim()?.length ?: 0) > 300) add("Indirizzo troppo lungo (max 300 caratteri).")
        if ((gymMessage?.length ?: 0) > GymMessage.MAX_LENGTH) add("Il messaggio della palestra è troppo lungo (max ${GymMessage.MAX_LENGTH} caratteri).")
    }

    fun toPricing() = Pricing(courtHourlyCost!!, courtHours!!, maxPeople!!, dailyFee!!, membershipFee!!)
}

/** Data entered by the admin in the "New event" form. */
class EventForm : VolleyballFields() {
    var type: EventType = EventType.GENERIC
    var title: String = ""
    var description: String? = null
    var startDate: LocalDate? = null
    var endDate: LocalDate? = null
    /** Length of each slot, in minutes (default 2 hours). 0 = one slot per day covering the whole window. */
    var slotMinutes: Int = 120
    /** Minutes between slot starts: equal to the length = back-to-back slots with no overlap. */
    var stepMinutes: Int = 120
    var dayStart: LocalTime? = LocalTime.of(10, 0)
    /** 00:00 means "midnight, end of the day". */
    var dayEnd: LocalTime? = LocalTime.of(22, 0)
    /** Included days of the week, 1 = Monday ... 7 = Sunday. */
    var weekdays: MutableList<Int> = (1..7).toMutableList()
}

/** Data of the admin "Edit event" form. */
class EventSettingsForm : VolleyballFields() {
    var title: String = ""
    var description: String? = null
    var votingOpen: Boolean = false
    var finalDate: LocalDate? = null
    var finalStart: LocalTime? = null
    var finalEnd: LocalTime? = null
}

data class GeneratedSlot(val date: LocalDate, val start: LocalTime, val end: LocalTime)

object SlotGenerator {
    const val MAX_DAYS = 120

    fun validate(f: EventForm): List<String> = buildList {
        if (f.title.isBlank()) add("Il titolo è obbligatorio.")
        if (f.title.length > 120) add("Titolo troppo lungo (max 120 caratteri).")
        if ((f.description?.length ?: 0) > 2000) add("Descrizione troppo lunga (max 2000 caratteri).")
        val s = f.startDate
        val e = f.endDate
        if (s == null || e == null) add("Scegli la data di inizio e di fine.")
        else if (e.isBefore(s)) add("La data di fine è prima di quella di inizio.")
        else if (ChronoUnit.DAYS.between(s, e) >= MAX_DAYS) add("Massimo $MAX_DAYS giorni.")
        if (f.slotMinutes != 0 && f.slotMinutes !in 15..720) add("Durata dello slot non valida.")
        if (f.slotMinutes != 0 && f.stepMinutes !in 15..720) add("Intervallo tra gli slot non valido.")
        if (f.dayStart == null || f.dayEnd == null) add("Scegli l'orario di inizio e di fine giornata.")
        if (f.weekdays.none { it in 1..7 }) add("Seleziona almeno un giorno della settimana.")
        if (f.type == EventType.VOLLEYBALL) addAll(f.pricingErrors())
        if (isEmpty() && generate(f).isEmpty()) add("Con queste impostazioni non c'è nessuno slot: controlla orari e durata.")
    }

    fun generate(f: EventForm): List<GeneratedSlot> {
        val startDate = f.startDate ?: return emptyList()
        val endDate = f.endDate ?: return emptyList()
        val dayStart = f.dayStart ?: return emptyList()
        val dayEnd = f.dayEnd ?: return emptyList()
        val startMin = dayStart.toSecondOfDay() / 60
        val endMin = if (dayEnd == LocalTime.MIDNIGHT) 24 * 60 else dayEnd.toSecondOfDay() / 60
        val wholeDay = f.slotMinutes == 0
        val length = if (wholeDay) endMin - startMin else f.slotMinutes
        val step = if (wholeDay) length else f.stepMinutes
        if (length <= 0 || step <= 0) return emptyList()
        val days = f.weekdays.toSet()

        val result = mutableListOf<GeneratedSlot>()
        var d = startDate
        while (!d.isAfter(endDate)) {
            if (d.dayOfWeek.value in days) {
                var m = startMin
                while (m + length <= endMin) {
                    result += GeneratedSlot(d, minutesToTime(m), minutesToTime(m + length))
                    m += step
                }
            }
            d = d.plusDays(1)
        }
        return result
    }

    private fun minutesToTime(m: Int) = LocalTime.ofSecondOfDay(((m % (24 * 60)) * 60).toLong())
}

// --- DTOs returned to the pages (JSON) -------------------------------------
data class SlotView(val id: Long, val start: String, val end: String, val active: Boolean)
data class DayView(val date: String, val label: String, val weekend: Boolean, val slots: List<SlotView>)
data class PersonView(val id: Long, val name: String, val admin: Boolean = false)
data class RosterEntry(
    val id: Long,
    val name: String,
    val admin: Boolean,
    val membership: Membership?,
    val fee: BigDecimal,
    /** false = on the waiting list (beyond the number of players). */
    val confirmed: Boolean,
    /** Admin only (null for everybody else). */
    val paid: Boolean? = null,
    /** Admin only (null for everybody else). */
    val strong: Boolean? = null,
    /** 1 or 2 once the teams are generated and valid, otherwise null. */
    val team: Int? = null,
)
data class VolleyballView(
    val courtHourlyCost: BigDecimal,
    val courtHours: BigDecimal,
    val people: Int,
    val dailyFee: BigDecimal,
    val membershipFee: BigDecimal,
    val courtTotal: BigDecimal,
    val share: BigDecimal,
    /** Sign-ups in order of arrival. */
    val roster: List<RosterEntry>,
    val myMembership: Membership?,
    /** Pre-selected choice, from what the person declared in previous events. */
    val suggestedMembership: Membership?,
    /** The teams were generated and cover every confirmed player. */
    val teamsReady: Boolean = false,
)
data class EventView(
    val id: Long,
    val type: EventType,
    val title: String,
    val description: String?,
    val votingOpen: Boolean,
    val finalLabel: String?,
    val isAdmin: Boolean,
    val times: List<String>,
    val days: List<DayView>,
    val participants: List<PersonView>,
    /** slotId -> ids of the available participants */
    val availability: Map<Long, List<Long>>,
    val me: PersonView,
    val mySlotIds: List<Long>,
    val volleyball: VolleyballView?,
)

data class EventSummary(
    val id: Long, val title: String, val period: String, val volleyball: Boolean, val finalLabel: String?,
    val votingOpen: Boolean, val responses: Int, val answeredByMe: Boolean,
)

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)
private val FINAL_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
private val PERIOD = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)

fun finalLabel(e: Event): String? {
    val date = e.finalDate ?: return null
    val day = date.format(FINAL_DAY)
    val start = e.finalStart ?: return "$day (orario da definire)"
    val end = e.finalEnd?.let { "–" + it.format(TIME) } ?: ""
    return "$day, ${start.format(TIME)}$end"
}

@Service
class EventService(
    private val events: EventRepository,
    private val slots: SlotRepository,
    private val participants: ParticipantRepository,
    private val availabilities: AvailabilityRepository,
    private val responses: EventResponseRepository,
    private val auth: AuthService,
) {
    @Transactional(readOnly = true)
    fun list(user: CurrentUser): List<EventSummary> =
        events.findAllByOrderByVotingOpenDescStartDateDesc().map { e ->
            val resp = responses.findByEventWithParticipant(e.id!!)
            EventSummary(
                e.id!!, e.title,
                "${e.startDate.format(PERIOD)} – ${e.endDate.format(PERIOD)}",
                e.type == EventType.VOLLEYBALL, finalLabel(e),
                e.votingOpen, resp.size, resp.any { it.participant.id == user.participantId },
            )
        }

    @Transactional
    fun create(form: EventForm): Long {
        val errors = SlotGenerator.validate(form)
        require(errors.isEmpty()) { errors.joinToString(" ") }
        val event = Event(
            title = form.title.trim(),
            description = form.description?.trim()?.ifBlank { null },
            startDate = form.startDate!!,
            endDate = form.endDate!!,
            slotMinutes = form.slotMinutes,
        )
        event.type = form.type
        if (form.type == EventType.VOLLEYBALL) {
            event.applyPricing(form.toPricing())
            event.applyVenue(form.venueName, form.venueAddress)
        }
        SlotGenerator.generate(form).forEach {
            event.slots += Slot(event = event, slotDate = it.date, startTime = it.start, endTime = it.end)
        }
        return events.save(event).id!!
    }

    @Transactional(readOnly = true)
    fun view(eventId: Long, user: CurrentUser, includeInactive: Boolean = false): EventView {
        val event = find(eventId)
        val allSlots = slots.findByEventIdOrderBySlotDateAscStartTimeAsc(eventId)
        val visible = if (includeInactive) allSlots else allSlots.filter { it.active }
        val activeIds = allSlots.filter { it.active }.map { it.id!! }.toSet()

        val availability = availabilities.findPairsByEvent(eventId)
            .map { (it[0] as Number).toLong() to (it[1] as Number).toLong() }
            .filter { it.first in activeIds }
        val bySlot = availability.groupBy({ it.first }, { it.second })

        val eventResponses = responses.findByEventWithParticipant(eventId)
        val people = eventResponses.map { PersonView(it.participant.id!!, it.participant.displayName, auth.isAdmin(it.participant)) }

        return EventView(
            id = eventId,
            type = event.type,
            title = event.title,
            description = event.description,
            votingOpen = event.votingOpen,
            finalLabel = finalLabel(event),
            isAdmin = user.admin,
            times = visible.map { it.startTime }.distinct().sorted().map { it.format(TIME) },
            days = visible.groupBy { it.slotDate }.map { (date, daySlots) ->
                DayView(
                    date = date.toString(),
                    label = date.format(DAY_LABEL),
                    weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY,
                    slots = daySlots.map { SlotView(it.id!!, it.startTime.format(TIME), it.endTime.format(TIME), it.active) },
                )
            },
            participants = people,
            availability = bySlot,
            me = PersonView(user.participantId, user.name, user.admin),
            mySlotIds = availability.filter { it.second == user.participantId }.map { it.first },
            volleyball = event.pricing()?.let { volleyballView(it, eventResponses, user) },
        )
    }

    private fun volleyballView(p: Pricing, eventResponses: List<EventResponse>, user: CurrentUser): VolleyballView {
        val ordered = eventResponses.sortedBy { it.id }
        // Teams are shown only while every confirmed player has one (a late change hides them).
        val teamsReady = ordered.take(p.people).let { c -> c.isNotEmpty() && c.all { it.team != null } }
        val roster = ordered.mapIndexed { i, r ->
            val confirmed = i < p.people
            RosterEntry(
                r.participant.id!!, r.participant.displayName, auth.isAdmin(r.participant),
                r.membership, p.fee(r.membership), confirmed = confirmed,
                paid = if (user.admin) r.paid == true else null,
                strong = if (user.admin) r.participant.strong == true else null,
                team = if (teamsReady && confirmed) r.team else null,
            )
        }
        val mine = ordered.find { it.participant.id == user.participantId }
        val suggested = participants.findByIdOrNull(user.participantId)?.member?.let {
            if (it) Membership.MEMBER else null
        }
        return VolleyballView(
            p.courtHourlyCost, p.courtHours, p.people, p.dailyFee, p.membershipFee, p.courtTotal, p.share,
            roster, mine?.membership, suggested, teamsReady,
        )
    }

    /**
     * Replaces all of the user's availabilities for the event with the given ones.
     * [registered] = the page believed the user had already answered: if the answer is gone,
     * the admin removed them, and they are told so instead of being silently re-added.
     */
    @Transactional
    fun saveAvailability(eventId: Long, user: CurrentUser, slotIds: Collection<Long>, registered: Boolean = false) {
        val event = find(eventId)
        checkOpen(event)
        val participant = participant(user)
        val response = responses.findByEventIdAndParticipantId(eventId, participant.id!!)
        if (response == null && registered) throw removed()
        if (event.type == EventType.VOLLEYBALL && response?.membership == null) {
            throw ApiException(HttpStatus.CONFLICT, "MEMBERSHIP_REQUIRED", "Prima dichiara se sei tesserato/a.")
        }

        val valid = slots.findByEventIdOrderBySlotDateAscStartTimeAsc(eventId)
            .filter { it.active && it.id in slotIds }

        availabilities.deleteByParticipantAndEvent(participant.id!!, eventId)
        availabilities.flush()
        availabilities.saveAll(valid.map { Availability(participant = participant, slot = it) })

        val r = response ?: EventResponse(event = event, participant = participant)
        r.updatedAt = Instant.now()
        responses.save(r)
    }

    /** Volleyball: the user declares their membership; this also signs them up for the event. */
    @Transactional
    fun setMembership(eventId: Long, user: CurrentUser, membership: Membership, registered: Boolean = false) {
        val event = find(eventId)
        checkOpen(event)
        requireVolleyball(event)
        val participant = participant(user)
        val response = responses.findByEventIdAndParticipantId(eventId, participant.id!!)
        if (response == null && registered) throw removed()
        val r = response ?: EventResponse(event = event, participant = participant)
        applyMembership(r, participant, membership)
        responses.save(r)
    }

    private fun applyMembership(r: EventResponse, p: Participant, m: Membership) {
        r.membership = m
        r.updatedAt = Instant.now()
        // Whoever joins on that day is a member from now on, for the next events too.
        p.member = m != Membership.DAILY
    }

    // --- Admin operations ---------------------------------------------------

    @Transactional(readOnly = true)
    fun get(eventId: Long): Event = find(eventId)

    fun settingsErrors(event: Event, f: EventSettingsForm): List<String> = buildList {
        if (f.title.isBlank() || f.title.length > 120) add("Titolo non valido.")
        if ((f.description?.length ?: 0) > 2000) add("Descrizione troppo lunga.")
        if (f.finalDate == null && (f.finalStart != null || f.finalEnd != null)) add("Per fissare l'orario scegli anche il giorno.")
        if (f.finalStart == null && f.finalEnd != null) add("Indica anche l'ora di inizio.")
        if (event.type == EventType.VOLLEYBALL) addAll(f.pricingErrors())
    }

    @Transactional
    fun update(eventId: Long, actor: CurrentUser, f: EventSettingsForm): Boolean {
        requireAdmin(actor)
        val e = find(eventId)
        val errors = settingsErrors(e, f)
        require(errors.isEmpty()) { errors.joinToString(" ") }
        e.title = f.title.trim()
        e.description = f.description?.trim()?.ifBlank { null }
        e.votingOpen = f.votingOpen
        e.finalDate = f.finalDate
        e.finalStart = f.finalDate?.let { f.finalStart }
        e.finalEnd = e.finalStart?.let { f.finalEnd }
        if (e.type == EventType.VOLLEYBALL) {
            e.applyPricing(f.toPricing())
            e.applyVenue(f.venueName, f.venueAddress)
            val message = f.gymMessage?.trim()?.ifBlank { null }
            val changed = message != e.gymMessage
            e.gymMessage = message
            // A new message fills in gym and time of the match from its confirmation line.
            val booking = if (changed) GymMessage.parseBooking(message) else null
            if (booking != null) return applyBooking(e, booking)
        }
        return false
    }

    /** Copies what could be read from the gym message; returns true if something was filled in. */
    private fun applyBooking(e: Event, b: Booking): Boolean {
        var any = false
        if (b.venueName != null) { e.applyVenue(b.venueName, b.venueAddress); any = true }
        if (b.date != null) {
            e.finalDate = b.date
            e.finalStart = b.start
            e.finalEnd = if (b.start != null) b.end else null
            if (b.start != null && b.end != null) {
                e.courtHours = BigDecimal(ChronoUnit.MINUTES.between(b.start, b.end)).divide(BigDecimal(60), 2, java.math.RoundingMode.HALF_UP)
            }
            any = true
        }
        return any
    }

    @Transactional
    fun setSlotActive(eventId: Long, actor: CurrentUser, slotId: Long, active: Boolean) {
        requireAdmin(actor)
        val slot = slots.findByIdOrNull(slotId)
        if (slot == null || slot.event.id != eventId) throw ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Fascia non trovata.")
        slot.active = active
    }

    /** Removes a person from this event only (answer + availabilities). They can join again later. */
    @Transactional
    fun removeParticipant(eventId: Long, actor: CurrentUser, participantId: Long) {
        requireAdmin(actor)
        find(eventId)
        val participant = participants.findByIdOrNull(participantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Persona non trovata.")
        if (auth.isAdmin(participant)) {
            throw ApiException(HttpStatus.CONFLICT, "ADMIN_NOT_REMOVABLE", "Non puoi rimuovere l'admin.")
        }
        val response = responses.findByEventIdAndParticipantId(eventId, participantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "NOT_PARTICIPANT", "Questa persona non partecipa all'evento.")
        availabilities.deleteByParticipantAndEvent(participantId, eventId)
        responses.delete(response)
        // The teams no longer match the players: the admin generates them again.
        responses.findByEventWithParticipant(eventId).forEach { it.team = null }
    }

    /** Volleyball: the admin ticks / unticks "has paid". */
    @Transactional
    fun setPaid(eventId: Long, actor: CurrentUser, participantId: Long, paid: Boolean) {
        requireAdmin(actor)
        requireVolleyball(find(eventId))
        participantResponse(eventId, participantId).paid = paid
    }

    /** Volleyball: only the admin decides who is strong (used to balance the teams). */
    @Transactional
    fun setStrong(eventId: Long, actor: CurrentUser, participantId: Long, strong: Boolean) {
        requireAdmin(actor)
        requireVolleyball(find(eventId))
        participantResponse(eventId, participantId).participant.strong = strong
    }

    /** Splits the confirmed players into two balanced teams; allowed only when all places are taken. */
    @Transactional
    fun generateTeams(eventId: Long, actor: CurrentUser) {
        requireAdmin(actor)
        val event = find(eventId)
        requireVolleyball(event)
        val places = event.pricing()!!.people
        val ordered = responses.findByEventWithParticipant(eventId).sortedBy { it.id }
        if (ordered.size < places) {
            throw ApiException(
                HttpStatus.CONFLICT, "NOT_FULL",
                "Servono $places iscritti per generare le squadre (ora sono ${ordered.size}).",
            )
        }
        val teams = TeamGenerator.split(ordered.take(places).map { it.participant.id!! to (it.participant.strong == true) })
        ordered.forEach { it.team = teams[it.participant.id] }
    }

    private fun participantResponse(eventId: Long, participantId: Long): EventResponse =
        responses.findByEventIdAndParticipantId(eventId, participantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "NOT_PARTICIPANT", "Questa persona non partecipa all'evento.")

    /** Admin correction of what a person declared about the membership. */
    @Transactional
    fun setMembershipAsAdmin(eventId: Long, actor: CurrentUser, participantId: Long, membership: Membership) {
        requireAdmin(actor)
        requireVolleyball(find(eventId))
        val response = responses.findByEventIdAndParticipantId(eventId, participantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "NOT_PARTICIPANT", "Questa persona non partecipa all'evento.")
        applyMembership(response, response.participant, membership)
    }

    @Transactional
    fun delete(eventId: Long, actor: CurrentUser) {
        requireAdmin(actor)
        val e = find(eventId)
        availabilities.deleteByEvent(eventId)
        responses.deleteByEvent(eventId)
        events.delete(e)
    }

    // --- helpers -----------------------------------------------------------

    private fun find(eventId: Long): Event =
        events.findByIdOrNull(eventId) ?: throw ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Evento non trovato.")

    private fun participant(user: CurrentUser): Participant =
        participants.findByIdOrNull(user.participantId)
            ?: throw ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Sessione non valida: rientra.")

    /** Second check besides the URL interceptor, so admin operations are safe wherever they are called from. */
    private fun requireAdmin(actor: CurrentUser) {
        if (!actor.admin) throw ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Operazione riservata all'admin.")
    }

    private fun requireVolleyball(event: Event) {
        if (event.type != EventType.VOLLEYBALL) {
            throw ApiException(HttpStatus.BAD_REQUEST, "NOT_VOLLEYBALL", "Questo evento non è di pallavolo.")
        }
    }

    private fun checkOpen(event: Event) {
        if (!event.votingOpen) throw ApiException(HttpStatus.CONFLICT, "VOTING_CLOSED", "Le votazioni sono chiuse.")
    }

    private fun removed() = ApiException(
        HttpStatus.CONFLICT, "REMOVED",
        "L'admin ti ha rimosso da questo evento. Se vuoi, puoi partecipare di nuovo.",
    )
}
