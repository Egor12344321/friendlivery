package com.globallogix.repository;

import com.globallogix.entity.PaymentNotificationOutbox;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PaymentNotificationOutboxRepository extends JpaRepository<PaymentNotificationOutbox, Long> {
    Optional<PaymentNotificationOutbox> findByDeliveryId(Long deliveryId);

    @Query(value = """
            SELECT * FROM payment_notification_outbox
            WHERE published_at IS NULL AND next_attempt_at <= :now
            ORDER BY next_attempt_at, id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<PaymentNotificationOutbox> findNextReady(@Param("now") Instant now);
}
