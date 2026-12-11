package com.globallogix.repository;

import com.globallogix.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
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

    @Query(value = """
            SELECT * FROM payments
            WHERE status = 'CANCELLATION_PENDING' AND next_cancellation_check_at <= :now
            ORDER BY next_cancellation_check_at, id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<Payment> findNextPendingCancellation(@Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.deliveryId = :deliveryId")
    Optional<Payment> findByDeliveryIdForUpdate(@Param("deliveryId") Long deliveryId);

    // A competing insert for this delivery waits for the first transaction to finish.
    @Modifying
    @Query(value = """
            INSERT INTO payments (payment_id, delivery_id, sender_id, amount, status,
                                  created_at, updated_at, expired_at, payout_completed)
            VALUES (:paymentId, :deliveryId, :senderId, :amount, :status,
                    localtimestamp, localtimestamp, localtimestamp + interval '24 hours', false)
            ON CONFLICT (delivery_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfMissing(@Param("paymentId") String paymentId, @Param("deliveryId") Long deliveryId,
                        @Param("senderId") Long senderId, @Param("amount") BigDecimal amount,
                        @Param("status") String status);
}
