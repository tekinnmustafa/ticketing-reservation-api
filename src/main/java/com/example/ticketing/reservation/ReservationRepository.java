package com.example.ticketing.reservation;

import com.example.ticketing.event.SeatOccupancy;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.jpa.SpecHints;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

public interface ReservationRepository extends JpaRepository<Reservation, UUID>, SeatOccupancy {

    /** PENDING seats count as taken. Otherwise more people could be promised a seat than there are seats. */
    @Override
    @Query("""
            select coalesce(sum(r.seats), 0) from Reservation r
            where r.eventId = :eventId and r.status in (PENDING, CONFIRMED)""")
    long occupiedSeats(UUID eventId);

    /** The part of {@link #occupiedSeats} that belongs to one customer. */
    @Query("""
            select coalesce(sum(r.seats), 0) from Reservation r
            where r.eventId = :eventId and r.userId = :userId and r.status in (PENDING, CONFIRMED)""")
    long occupiedSeatsOfCustomer(UUID eventId, UUID userId);

    Page<Reservation> findByUserId(UUID userId, Pageable page);

    /** Makes concurrent status changes of one reservation happen one after another. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(UUID id);

    /**
     * Locks and returns overdue reservations. The lock timeout -2 means SKIP LOCKED: rows that are being confirmed or
     * cancelled right now, or handled by another instance of this application, are left out instead of waited for.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = SpecHints.HINT_SPEC_LOCK_TIMEOUT, value = "-2"))
    @Query("select r from Reservation r where r.status = PENDING and r.createdAt <= :cutoff order by r.createdAt")
    List<Reservation> findOverdueForUpdate(Instant cutoff, Limit limit);
}
