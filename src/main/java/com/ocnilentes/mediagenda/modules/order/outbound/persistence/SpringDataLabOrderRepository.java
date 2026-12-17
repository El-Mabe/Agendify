package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SpringDataLabOrderRepository extends JpaRepository<LabOrderJpaEntity, String> {

    // Sin parámetros nulos: Postgres no infiere el tipo de un null en LIKE (varchar ~~ bytea).
    // "Cualquier texto" es query = "" y "cualquier estado" es la lista completa.
    @Query("""
            select o from LabOrderJpaEntity o
            where o.arrivalDate between :from and :to
              and o.status in :statuses
              and o.searchText like concat('%', :query, '%')
            order by o.arrivalDate desc, o.createdAt desc
            """)
    List<LabOrderJpaEntity> searchByArrivalDate(
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("query") String query,
            @Param("statuses") Collection<LabOrderStatus> statuses
    );

    @Query("""
            select o from LabOrderJpaEntity o
            where o.saleDate between :from and :to
              and o.status in :statuses
              and o.searchText like concat('%', :query, '%')
            order by o.saleDate desc, o.createdAt desc
            """)
    List<LabOrderJpaEntity> searchBySaleDate(
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("query") String query,
            @Param("statuses") Collection<LabOrderStatus> statuses
    );

    @Query("""
            select o from LabOrderJpaEntity o
            where o.status in :statuses
              and o.searchText like concat('%', :query, '%')
            order by o.arrivalDate desc, o.createdAt desc
            """)
    List<LabOrderJpaEntity> searchAllNewestFirst(
            @Param("query") String query,
            @Param("statuses") Collection<LabOrderStatus> statuses,
            Pageable page
    );

    @Query("""
            select o from LabOrderJpaEntity o
            where o.status in :statuses
              and o.searchText like concat('%', :query, '%')
            order by o.arrivalDate asc, o.createdAt desc
            """)
    List<LabOrderJpaEntity> searchAllOldestFirst(
            @Param("query") String query,
            @Param("statuses") Collection<LabOrderStatus> statuses,
            Pageable page
    );

    long countByStatus(LabOrderStatus status);

    long countByStatusAndArrivalDateLessThanEqual(LabOrderStatus status, LocalDate date);

    @Query("select min(o.arrivalDate) from LabOrderJpaEntity o where o.status = :status")
    LocalDate findOldestArrivalDate(@Param("status") LabOrderStatus status);

    Optional<LabOrderJpaEntity> findByOrderNumber(String orderNumber);

    @Query("select o.orderNumber from LabOrderJpaEntity o where o.orderNumber in :orderNumbers")
    List<String> findExistingOrderNumbers(@Param("orderNumbers") Collection<String> orderNumbers);

    List<LabOrderJpaEntity> findByStatusAndArrivalDateGreaterThanEqualOrderByArrivalDateAsc(
            LabOrderStatus status,
            LocalDate from
    );

    List<LabOrderJpaEntity> findByStatusAndDeliveredAtGreaterThanEqualAndDeliveredAtLessThanOrderByDeliveredAtAsc(
            LabOrderStatus status,
            Instant from,
            Instant to
    );
}
