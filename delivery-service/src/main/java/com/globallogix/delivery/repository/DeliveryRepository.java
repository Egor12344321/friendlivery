package com.globallogix.delivery.repository;

import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;


@Repository
public interface DeliveryRepository extends JpaRepository<Delivery, Long> {
    List<Delivery> findBySenderIdOrCourierId(Long senderId, Long courierId);
    List<Delivery> findByStatusAndCourierIdIsNull(DeliveryStatus status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Delivery d
            set d.courierId = :courierId, d.status = :assignedStatus, d.updatedAt = :updatedAt
            where d.id = :deliveryId and d.status = :searchingStatus and d.courierId is null
            """)
    int assignIfSearching(@Param("deliveryId") Long deliveryId, @Param("courierId") Long courierId,
                          @Param("searchingStatus") DeliveryStatus searchingStatus,
                          @Param("assignedStatus") DeliveryStatus assignedStatus,
                          @Param("updatedAt") LocalDateTime updatedAt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Delivery d where d.id = :deliveryId")
    Optional<Delivery> findByIdForUpdate(@Param("deliveryId") Long deliveryId);
}
