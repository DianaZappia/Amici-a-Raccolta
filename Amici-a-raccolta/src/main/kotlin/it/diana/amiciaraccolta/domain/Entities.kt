package it.diana.amiciaraccolta.domain

import jakarta.persistence.*
import org.hibernate.annotations.ColumnDefault
import java.math.BigDecimal
import java.math.RoundingMode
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
) {
    /** Volleyball club membership: null = never declared. Updated when the person declares it for an event. */
    var member: Boolean? = null

    /** Volleyball: set by the admin only, used to balance the teams. Null = not strong. */
    var strong: Boolean? = null
}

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

    @Convert(converter = EventTypeConverter::class)
    @ColumnDefault("'GENERIC'")
    @Column(name = "event_type", nullable = false)
    var type: EventType = EventType.GENERIC

    // Final date/time chosen by the admin once the group has decided (time may stay undecided).
    var finalDate: LocalDate? = null
    var finalStart: LocalTime? = null
    var finalEnd: LocalTime? = null

    // Where the event takes place (volleyball: gym name and address), shown with a map.
    @Column(length = 120) var venueName: String? = null
    @Column(length = 300) var venueAddress: String? = null

    /** Text to search on Google Maps, or null when no place was entered. */
    fun mapQuery(): String? = listOfNotNull(venueName, venueAddress).joinToString(", ").ifBlank { null }

    /** Message from the gym owner (booking confirmation and rules), pasted by the admin and shown to everybody. */
    @Column(length = 4000) var gymMessage: String? = null

    fun applyVenue(name: String?, address: String?) {
        venueName = name?.trim()?.ifBlank { null }
        venueAddress = address?.trim()?.ifBlank { null }
    }

    // Volleyball costs (null for other event types).
    var courtHourlyCost: BigDecimal? = null
    var courtHours: BigDecimal? = null
    /** Number of players: maximum sign-ups and divisor of the court cost. */
    var maxPeople: Int? = null
    var dailyFee: BigDecimal? = null
    var membershipFee: BigDecimal? = null

    fun pricing(): Pricing? = if (type != EventType.VOLLEYBALL) null else Pricing(
        courtHourlyCost = courtHourlyCost ?: Pricing.DEFAULT.courtHourlyCost,
        courtHours = courtHours ?: Pricing.DEFAULT.courtHours,
        people = maxPeople ?: Pricing.DEFAULT.people,
        dailyFee = dailyFee ?: Pricing.DEFAULT.dailyFee,
        membershipFee = membershipFee ?: Pricing.DEFAULT.membershipFee,
    )

    fun applyPricing(p: Pricing) {
        courtHourlyCost = p.courtHourlyCost
        courtHours = p.courtHours
        maxPeople = p.people
        dailyFee = p.dailyFee
        membershipFee = p.membershipFee
    }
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
) {
    /** Volleyball only: what the person declared about the membership for this event. */
    @Convert(converter = MembershipConverter::class)
    var membership: Membership? = null

    /** Volleyball: the admin collected the money. Null = not paid. */
    var paid: Boolean? = null

    /** Volleyball: team 1 or 2 once the admin generated the teams. */
    var team: Int? = null
}

enum class EventType { GENERIC, VOLLEYBALL }

enum class Membership {
    /** Already a member: pays only the court share. */
    MEMBER,
    /** Not a member, pays the daily membership fee. */
    DAILY,
    /** Not a member, becomes one on that day: pays the membership fee, then counts as a member. */
    NEW_MEMBER,
}

/** Volleyball costs of an event. */
data class Pricing(
    val courtHourlyCost: BigDecimal,
    val courtHours: BigDecimal,
    val people: Int,
    val dailyFee: BigDecimal,
    val membershipFee: BigDecimal,
) {
    val courtTotal: BigDecimal get() = courtHourlyCost.multiply(courtHours)
    val share: BigDecimal get() = courtTotal.divide(people.toBigDecimal(), 2, RoundingMode.HALF_UP)

    fun fee(membership: Membership?): BigDecimal = when (membership) {
        Membership.MEMBER, null -> share
        Membership.DAILY -> share + dailyFee
        Membership.NEW_MEMBER -> share + membershipFee
    }

    companion object {
        val DEFAULT = Pricing(BigDecimal("50"), BigDecimal("2"), 12, BigDecimal("3"), BigDecimal("15"))
    }
}

// Enums stored as plain strings (no DB check constraint), so new values can be added later.
@Converter
class EventTypeConverter : AttributeConverter<EventType, String> {
    override fun convertToDatabaseColumn(attribute: EventType?): String? = attribute?.name
    override fun convertToEntityAttribute(dbData: String?): EventType? = dbData?.let(EventType::valueOf)
}

@Converter
class MembershipConverter : AttributeConverter<Membership, String> {
    override fun convertToDatabaseColumn(attribute: Membership?): String? = attribute?.name
    override fun convertToEntityAttribute(dbData: String?): Membership? = dbData?.let(Membership::valueOf)
}
