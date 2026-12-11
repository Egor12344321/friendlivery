package com.globallogix.repository;

import com.globallogix.entity.PaymentNotificationOutbox;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PaymentNotificationOutboxRepository extends JpaRepository<PaymentNotificationOutbox, Long> {
    Optional<PaymentNotificationOutbox> findByDeliveryId(Long deliveryId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT n FROM PaymentNotificationOutbox n WHERE n.deliveryId = :deliveryId")
    Optional<PaymentNotificationOutbox> findByDeliveryIdForUpdate(@Param("deliveryId") Long deliveryId);

    @Query(value = """
            SELECT n.* FROM payment_notification_outbox n
            WHERE published_at IS NULL AND next_attempt_at <= :now
                AND NOT EXISTS (
                    SELECT 1 FROM payments p
                    WHERE p.delivery_id = n.delivery_id AND p.status IN ('CANCELLATION_PENDING', 'CANCELLED')
                )
            ORDER BY n.next_attempt_at, n.id
            LIMIT 1 FOR UPDATE OF n SKIP LOCKED
            """, nativeQuery = true)
    Optional<PaymentNotificationOutbox> findNextReady(@Param("now") Instant now);
}
