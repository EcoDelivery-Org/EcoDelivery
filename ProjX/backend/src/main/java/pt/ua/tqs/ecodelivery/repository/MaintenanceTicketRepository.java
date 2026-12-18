package pt.ua.tqs.ecodelivery.repository;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pt.ua.tqs.ecodelivery.model.MaintenanceTicket;
import pt.ua.tqs.ecodelivery.model.TicketStatus;

/** Data access for MaintenanceTicket. */
@Repository
public interface MaintenanceTicketRepository extends JpaRepository<MaintenanceTicket, Long> {

    boolean existsByBikeIdAndStatusNot(Long bikeId, TicketStatus status);

    List<MaintenanceTicket> findByStatusOrderByOpenedAtDesc(TicketStatus status);

    List<MaintenanceTicket> findByTechnicianOrderBySlaDeadlineAsc(String technician);

    List<MaintenanceTicket> findByTechnicianAndStatusOrderBySlaDeadlineAsc(String technician, TicketStatus status);

    List<MaintenanceTicket> findByStatusNotOrderBySlaDeadlineAsc(TicketStatus status);

    List<MaintenanceTicket> findAllByOrderByOpenedAtDesc();

    /** US07: tickets closed, or with their SLA deadline, in {@code [from, to]}. */
    @Query("""
            select t from MaintenanceTicket t
            where (t.closedAt >= :from and t.closedAt <= :to)
               or (t.slaDeadline >= :from and t.slaDeadline <= :to)
            """)
    List<MaintenanceTicket> findClosedOrDueBetween(@Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);
}
