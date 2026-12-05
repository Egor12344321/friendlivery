package com.globallogix.repository;

import com.globallogix.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;


@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByDeliveryId(Long id);

    @Query(value = """
            SELECT * FROM payments
            WHERE status = 'REFUND_PENDING' AND next_refund_check_at <= :now
            ORDER BY next_refund_check_at, id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Payment> findNextPendingRefund(@Param("now") Instant now);

    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(CAST(:deliveryId AS bigint))", nativeQuery = true)
    int lockByDeliveryId(@Param("deliveryId") Long deliveryId);
}
