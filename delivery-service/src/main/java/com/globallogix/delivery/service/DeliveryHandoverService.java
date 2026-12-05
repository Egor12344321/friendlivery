package com.globallogix.delivery.service;

import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryAccessDeniedException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.repository.DeliveryRepository;
import com.globallogix.delivery.security.HandoverTokens;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@Slf4j
public class DeliveryHandoverService {
    private final DeliveryRepository deliveries;
    private final HandoverTokens tokens;
    private final long ttlSeconds;

    public DeliveryHandoverService(DeliveryRepository deliveries, HandoverTokens tokens,
                                   @Value("${delivery.handover-token.ttl-seconds}") long ttlSeconds) {
        this.deliveries = deliveries;
        this.tokens = tokens;
        this.ttlSeconds = ttlSeconds;
    }

    @Transactional
    public String issueToken(Long deliveryId, Long senderId) {
        var delivery = deliveries.findByIdForUpdate(deliveryId).orElseThrow(() -> {
            log.info("Handover token request for missing delivery: deliveryId={}, userId={}", deliveryId, senderId);
            return new DeliveryNotFoundException("Delivery not found");
        });
        if (!delivery.getSenderId().equals(senderId)) {
            log.warn("Handover token request denied: deliveryId={}, userId={}", deliveryId, senderId);
            throw new DeliveryAccessDeniedException();
        }
        if (delivery.getStatus() != DeliveryStatus.PICKUP_PENDING || delivery.getCourierId() == null) {
            log.info("Delivery is not ready for handover token: deliveryId={}, senderId={}, status={}",
                    deliveryId, senderId, delivery.getStatus());
            throw new DeliveryNotAvailableException("Delivery must be awaiting pickup by an assigned courier");
        }

        String token = tokens.generate();
        delivery.setHandoverTokenHash(tokens.hash(token));
        delivery.setHandoverTokenExpiresAt(Instant.now().plusSeconds(ttlSeconds));
        return token;
    }
}
