package pt.ua.tqs.ecodelivery.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.Reservation;
import pt.ua.tqs.ecodelivery.model.ReservationStatus;

/** Data access for Reservation. Query methods are added with the stories that need them. */
@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    long countByStatus(ReservationStatus status);

    List<Reservation> findByBikeIdAndStatus(Long bikeId, ReservationStatus status);

    /**
     * BR3: whether the bike has an active reservation (RESERVED or IN_USE) overlapping
     * {@code [start, end]}. Both boundaries are included: a period that starts exactly when another
     * ends, or ends exactly when another starts, overlaps.
     */
    @Query("""
            select count(r) > 0 from Reservation r
            where r.bike.id = :bikeId
              and r.status in (pt.ua.tqs.ecodelivery.model.ReservationStatus.RESERVED,
                               pt.ua.tqs.ecodelivery.model.ReservationStatus.IN_USE)
              and r.plannedStart <= :end
              and :start <= r.plannedEnd
            """)
    boolean existsConflictingReservation(@Param("bikeId") Long bikeId,
                                         @Param("start") LocalDateTime start,
                                         @Param("end") LocalDateTime end);

    /** DEC-4: number of the courier's reservations in the given states. */
    long countByCourierIdAndStatusIn(Long courierId, Collection<ReservationStatus> statuses);

    /**
     * US09: Finds reservations in RESERVED state whose hold has expired (plannedEnd < now or
     * plannedStart <= startCutoff).
     */
    @Query("""
            select r from Reservation r
            where r.status = pt.ua.tqs.ecodelivery.model.ReservationStatus.RESERVED
              and (r.plannedEnd < :now or r.plannedStart <= :startCutoff)
            """)
    List<Reservation> findExpiredReservations(@Param("now") LocalDateTime now,
                                              @Param("startCutoff") LocalDateTime startCutoff);

    /** The courier's reservations in the given state (e.g. his session in use). */
    List<Reservation> findByCourierIdAndStatus(Long courierId, ReservationStatus status);

    /**
     * US 12 (DEC-28, DEC-34, DEC-42): the courier's trips, i.e. completed sessions, that started in
     * {@code [from, to)}, newest first.
     */
    @Query("""
            select r from Reservation r
            where r.courier.id = :courierId
              and r.status = pt.ua.tqs.ecodelivery.model.ReservationStatus.COMPLETED
              and r.actualStart >= :from
              and r.actualStart < :to
            order by r.actualStart desc
            """)
    List<Reservation> findTrips(@Param("courierId") Long courierId,
                                @Param("from") LocalDateTime from,
                                @Param("to") LocalDateTime to);

    /**
     * US07: usage sessions of a company's couriers that overlap {@code [from, to)}, including the
     * ones still in use.
     */
    @Query("""
            select r from Reservation r
            where r.courier.company.id = :companyId
              and r.status in (pt.ua.tqs.ecodelivery.model.ReservationStatus.IN_USE,
                               pt.ua.tqs.ecodelivery.model.ReservationStatus.COMPLETED)
              and r.actualStart < :to
              and (r.actualEnd is null or r.actualEnd > :from)
            """)
    List<Reservation> findCompanySessions(@Param("companyId") Long companyId,
                                          @Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);

    /** Finds all reservations belonging to a courier, ordered from newest to oldest. */
    List<Reservation> findByCourierIdOrderByPlannedStartDesc(Long courierId);
}
