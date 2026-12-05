package it.diana.amiciaraccolta.domain

import jakarta.persistence.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** A person who logged in at least once (identified by first and last name). */
@Entity
@Table(name = "participants")
class Participant(
    @Column(nullable = false) var displayName: String,
    /** Normalized name (lowercase, no accents/double spaces): avoids duplicates like "mario  ROSSI". */
    @Column(nullable = false, unique = true) var nameKey: String,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

/** An event for which availabilities are collected. */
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

/** A time slot on a given day (e.g. December 7, 18:00-20:00). */
@Entity
@Table(name = "slots")
class Slot(
    @ManyToOne(fetch = FetchType.LAZY, optional = false) var event: Event,
    @Column(nullable = false) var slotDate: LocalDate,
    @Column(nullable = false) var startTime: LocalTime,
    @Column(nullable = false) var endTime: LocalTime,
    /** The admin can disable single slots without recreating the event. */
    @Column(nullable = false) var active: Boolean = true,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

/** "This person is available in this slot". */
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

/** Who answered an event (including people available in no slot at all). */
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
