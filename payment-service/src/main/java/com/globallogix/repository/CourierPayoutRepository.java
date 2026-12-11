package com.globallogix.repository;

import com.globallogix.entity.CourierPayout;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface CourierPayoutRepository extends JpaRepository<CourierPayout, Long> {
    // При возврате ждём текущую обработку выплаты, чтобы принять решение по свежему статусу.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM CourierPayout p WHERE p.deliveryId = :deliveryId")
    Optional<CourierPayout> findForUpdate(@Param("deliveryId") Long deliveryId);

    // Пропускаем выплаты, которые уже взял другой воркер, и выплаты без привязанной карты.
    @Query(value = """
            SELECT p.* FROM courier_payouts p
            WHERE p.mode = 'STANDARD' AND p.status = 'READY' AND p.next_attempt_at <= :now
                AND EXISTS (SELECT 1 FROM courier_payout_destinations d WHERE d.courier_id = p.courier_id)
            ORDER BY p.next_attempt_at, p.delivery_id
            LIMIT 1 FOR UPDATE OF p SKIP LOCKED
            """, nativeQuery = true)
    Optional<CourierPayout> findReady(@Param("now") Instant now);

    @Query(value = """
            SELECT payout_token FROM courier_payout_destinations WHERE courier_id = :courierId
            """, nativeQuery = true)
    Optional<String> findDestinationToken(@Param("courierId") Long courierId);

    // Берём только те выплаты, для которых пора отправить POST или проверить результат через GET.
    @Query(value = """
            SELECT * FROM courier_payouts
            WHERE mode = 'STANDARD' AND status IN ('SUBMITTING', 'PENDING') AND next_attempt_at <= :now
            ORDER BY next_attempt_at, delivery_id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<CourierPayout> findDue(@Param("now") Instant now);
}
