package com.globallogix.chat.repository;


import com.globallogix.chat.entity.Chat;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ChatRepository extends JpaRepository<Chat, Long> {
    Optional<Chat> findByDeliveryId(Long id);

    @Modifying
    @Query(value = """
            INSERT INTO chats (delivery_id, sender_id, courier_id, created_at, is_active)
            VALUES (:deliveryId, :senderId, :courierId, CURRENT_TIMESTAMP, true)
            ON CONFLICT (delivery_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfMissing(@Param("deliveryId") Long deliveryId, @Param("senderId") Long senderId,
                        @Param("courierId") Long courierId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select chat from Chat chat where chat.deliveryId = :deliveryId")
    Optional<Chat> findForUpdate(@Param("deliveryId") Long deliveryId);
}
