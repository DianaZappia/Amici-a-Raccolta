package it.diana.amiciaraccolta.domain

import jakarta.persistence.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Una persona che ha fatto login almeno una volta (identificata da nome e cognome). */
@Entity
@Table(name = "participants")
class Participant(
    @Column(nullable = false) var displayName: String,
    /** Nome normalizzato (minuscolo, senza accenti/spazi doppi): evita doppioni come "mario  ROSSI". */
    @Column(nullable = false, unique = true) var nameKey: String,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

/** Un evento per cui raccogliere le disponibilita'. */
@Entity
@Table(name = "events")
class Event(
    @Column(nullable = false) var title: String,
    @Column(length = 2000) var description: String?,
    @Column(nullable = false) var startDate: LocalDate,
    @Column(nullable = false) var endDate: LocalDate,
    @Column(nullable = false) var slotMinutes: Int,
    @Column(nullable = false) var votingOpen: Boolean = true,
    @Column(nullable = false) var createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
) {
    @OneToMany(mappedBy = "event", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("slotDate ASC, startTime ASC")
    var slots: MutableList<Slot> = mutableListOf()
}

/** Una fascia oraria di un giorno (es. 7 dicembre 18:00-20:00). */
@Entity
@Table(name = "slots")
class Slot(
    @ManyToOne(fetch = FetchType.LAZY, optional = false) var event: Event,
    @Column(nullable = false) var slotDate: LocalDate,
    @Column(nullable = false) var startTime: LocalTime,
    @Column(nullable = false) var endTime: LocalTime,
    /** L'admin puo' disattivare singole fasce senza ricreare l'evento. */
    @Column(nullable = false) var active: Boolean = true,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

/** "Questa persona e' disponibile in questo slot". */
@Entity
@Table(
    name = "availabilities",
    uniqueConstraints = [UniqueConstraint(columnNames = ["participant_id", "slot_id"])],
)
class Availability(
    @ManyToOne(fetch = FetchType.LAZY, optional = false) var participant: Participant,
    @ManyToOne(fetch = FetchType.LAZY, optional = false) var slot: Slot,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

/** Chi ha risposto a un evento (anche chi non e' disponibile in nessuno slot). */
@Entity
@Table(
    name = "event_responses",
    uniqueConstraints = [UniqueConstraint(columnNames = ["event_id", "participant_id"])],
)
class EventResponse(
    @ManyToOne(fetch = FetchType.LAZY, optional = false) var event: Event,
    @ManyToOne(fetch = FetchType.LAZY, optional = false) var participant: Participant,
    @Column(nullable = false) var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)
