package it.diana.amiciaraccolta.domain

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ParticipantRepository : JpaRepository<Participant, Long> {
    fun findByNameKey(nameKey: String): Participant?
}

interface EventRepository : JpaRepository<Event, Long> {
    fun findAllByOrderByVotingOpenDescStartDateDesc(): List<Event>
}

interface SlotRepository : JpaRepository<Slot, Long> {
    fun findByEventIdOrderBySlotDateAscStartTimeAsc(eventId: Long): List<Slot>
}

interface AvailabilityRepository : JpaRepository<Availability, Long> {
    @Query("select a.slot.id, a.participant.id from Availability a where a.slot.event.id = :eventId")
    fun findPairsByEvent(eventId: Long): List<Array<Any>>

    @Modifying
    @Query("delete from Availability a where a.participant.id = :participantId and a.slot.id in (select s.id from Slot s where s.event.id = :eventId)")
    fun deleteByParticipantAndEvent(participantId: Long, eventId: Long)

    @Modifying
    @Query("delete from Availability a where a.slot.id in (select s.id from Slot s where s.event.id = :eventId)")
    fun deleteByEvent(eventId: Long)
}

interface EventResponseRepository : JpaRepository<EventResponse, Long> {
    fun findByEventIdAndParticipantId(eventId: Long, participantId: Long): EventResponse?

    @Query("select r from EventResponse r join fetch r.participant where r.event.id = :eventId order by r.participant.displayName")
    fun findByEventWithParticipant(eventId: Long): List<EventResponse>

    @Modifying
    @Query("delete from EventResponse r where r.event.id = :eventId")
    fun deleteByEvent(eventId: Long)
}
