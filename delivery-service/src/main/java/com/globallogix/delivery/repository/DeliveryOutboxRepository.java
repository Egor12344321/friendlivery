package com.globallogix.delivery.repository;

import com.globallogix.delivery.entity.DeliveryOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface DeliveryOutboxRepository extends JpaRepository<DeliveryOutboxEvent, Long> {
    @Query(value = """
            SELECT event.* FROM delivery_schema.delivery_outbox event
            WHERE event.next_attempt_at <= :now
              AND NOT EXISTS (
                  SELECT 1 FROM delivery_schema.delivery_outbox older
                  WHERE older.delivery_id = event.delivery_id AND older.id < event.id
              )
            ORDER BY event.next_attempt_at, event.id
            LIMIT 1 FOR UPDATE OF event SKIP LOCKED
            """, nativeQuery = true)
    Optional<DeliveryOutboxEvent> findNextReady(@Param("now") Instant now);
}
