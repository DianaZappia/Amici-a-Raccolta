package it.diana.amiciaraccolta.service

import it.diana.amiciaraccolta.auth.CurrentUser
import it.diana.amiciaraccolta.domain.*
import org.springframework.data.repository.findByIdOrNull
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Dati inseriti dall'admin nel form "Nuovo evento". */
class EventForm {
    var title: String = ""
    var description: String? = null
    var startDate: LocalDate? = null
    var endDate: LocalDate? = null
    /** Durata di ogni slot, in minuti (default 2 ore). */
    var slotMinutes: Int = 120
    /** Ogni quanti minuti inizia uno slot: uguale alla durata = slot consecutivi senza sovrapposizioni. */
    var stepMinutes: Int = 120
    var dayStart: LocalTime? = LocalTime.of(10, 0)
    /** 00:00 significa "mezzanotte, fine giornata". */
    var dayEnd: LocalTime? = LocalTime.of(22, 0)
    /** Giorni della settimana inclusi, 1 = lunedi' ... 7 = domenica. */
    var weekdays: MutableList<Int> = (1..7).toMutableList()
}

data class GeneratedSlot(val date: LocalDate, val start: LocalTime, val end: LocalTime)

object SlotGenerator {
    const val MAX_DAYS = 120

    fun validate(f: EventForm): List<String> = buildList {
        if (f.title.isBlank()) add("Il titolo e' obbligatorio.")
        if (f.title.length > 120) add("Titolo troppo lungo (max 120 caratteri).")
        if ((f.description?.length ?: 0) > 2000) add("Descrizione troppo lunga (max 2000 caratteri).")
        val s = f.startDate
        val e = f.endDate
        if (s == null || e == null) add("Scegli la data di inizio e di fine.")
        else if (e.isBefore(s)) add("La data di fine e' prima di quella di inizio.")
        else if (ChronoUnit.DAYS.between(s, e) >= MAX_DAYS) add("Massimo $MAX_DAYS giorni.")
        if (f.slotMinutes !in 15..720) add("Durata dello slot non valida.")
        if (f.stepMinutes !in 15..720) add("Intervallo tra gli slot non valido.")
        if (f.dayStart == null || f.dayEnd == null) add("Scegli l'orario di inizio e di fine giornata.")
        if (f.weekdays.none { it in 1..7 }) add("Seleziona almeno un giorno della settimana.")
        if (isEmpty() && generate(f).isEmpty()) add("Con queste impostazioni non c'e' nessuno slot: controlla orari e durata.")
    }

    fun generate(f: EventForm): List<GeneratedSlot> {
        val startDate = f.startDate ?: return emptyList()
        val endDate = f.endDate ?: return emptyList()
        val dayStart = f.dayStart ?: return emptyList()
        val dayEnd = f.dayEnd ?: return emptyList()
        val startMin = dayStart.toSecondOfDay() / 60
        val endMin = if (dayEnd == LocalTime.MIDNIGHT) 24 * 60 else dayEnd.toSecondOfDay() / 60
        val days = f.weekdays.toSet()

        val result = mutableListOf<GeneratedSlot>()
        var d = startDate
        while (!d.isAfter(endDate)) {
            if (d.dayOfWeek.value in days) {
                var m = startMin
                while (m + f.slotMinutes <= endMin) {
                    result += GeneratedSlot(d, minutesToTime(m), minutesToTime(m + f.slotMinutes))
                    m += f.stepMinutes
                }
            }
            d = d.plusDays(1)
        }
        return result
    }

    private fun minutesToTime(m: Int) = LocalTime.ofSecondOfDay(((m % (24 * 60)) * 60).toLong())
}

// --- DTO restituiti alle pagine (JSON) -------------------------------------
data class SlotView(val id: Long, val start: String, val end: String, val active: Boolean)
data class DayView(val date: String, val label: String, val weekend: Boolean, val slots: List<SlotView>)
data class PersonView(val id: Long, val name: String)
data class EventView(
    val id: Long,
    val title: String,
    val description: String?,
    val votingOpen: Boolean,
    val times: List<String>,
    val days: List<DayView>,
    val participants: List<PersonView>,
    /** slotId -> id dei partecipanti disponibili */
    val availability: Map<Long, List<Long>>,
    val me: PersonView,
    val mySlotIds: List<Long>,
)

data class EventSummary(
    val id: Long, val title: String, val period: String,
    val votingOpen: Boolean, val responses: Int, val answeredByMe: Boolean,
)

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)
private val PERIOD = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)

@Service
class EventService(
    private val events: EventRepository,
    private val slots: SlotRepository,
    private val participants: ParticipantRepository,
    private val availabilities: AvailabilityRepository,
    private val responses: EventResponseRepository,
) {
    @Transactional(readOnly = true)
    fun list(user: CurrentUser): List<EventSummary> =
        events.findAllByOrderByVotingOpenDescStartDateDesc().map { e ->
            val resp = responses.findByEventWithParticipant(e.id!!)
            EventSummary(
                e.id!!, e.title,
                "${e.startDate.format(PERIOD)} – ${e.endDate.format(PERIOD)}",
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

        val people = responses.findByEventWithParticipant(eventId)
            .map { PersonView(it.participant.id!!, it.participant.displayName) }

        return EventView(
            id = eventId,
            title = event.title,
            description = event.description,
            votingOpen = event.votingOpen,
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
            me = PersonView(user.participantId, user.name),
            mySlotIds = availability.filter { it.second == user.participantId }.map { it.first },
        )
    }

    /** Sostituisce tutte le disponibilita' dell'utente per l'evento con quelle indicate. */
    @Transactional
    fun saveAvailability(eventId: Long, user: CurrentUser, slotIds: Collection<Long>) {
        val event = find(eventId)
        if (!event.votingOpen) throw ResponseStatusException(HttpStatus.CONFLICT, "Le votazioni sono chiuse.")
        val participant = participants.findByIdOrNull(user.participantId)
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)

        val valid = slots.findByEventIdOrderBySlotDateAscStartTimeAsc(eventId)
            .filter { it.active && it.id in slotIds }

        availabilities.deleteByParticipantAndEvent(participant.id!!, eventId)
        availabilities.flush()
        availabilities.saveAll(valid.map { Availability(participant = participant, slot = it) })

        val response = responses.findByEventIdAndParticipantId(eventId, participant.id!!)
            ?: EventResponse(event = event, participant = participant)
        response.updatedAt = Instant.now()
        responses.save(response)
    }

    // --- Operazioni admin ---------------------------------------------------

    @Transactional(readOnly = true)
    fun get(eventId: Long): Event = find(eventId)

    @Transactional
    fun update(eventId: Long, title: String, description: String?, votingOpen: Boolean) {
        val e = find(eventId)
        require(title.isNotBlank() && title.length <= 120) { "Titolo non valido." }
        require((description?.length ?: 0) <= 2000) { "Descrizione troppo lunga." }
        e.title = title.trim()
        e.description = description?.trim()?.ifBlank { null }
        e.votingOpen = votingOpen
    }

    @Transactional
    fun setSlotActive(eventId: Long, slotId: Long, active: Boolean) {
        val slot = slots.findByIdOrNull(slotId)
        if (slot == null || slot.event.id != eventId) throw ResponseStatusException(HttpStatus.NOT_FOUND)
        slot.active = active
    }

    @Transactional
    fun delete(eventId: Long) {
        val e = find(eventId)
        availabilities.deleteByEvent(eventId)
        responses.deleteByEvent(eventId)
        events.delete(e)
    }

    private fun find(eventId: Long): Event =
        events.findByIdOrNull(eventId) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Evento non trovato")
}
