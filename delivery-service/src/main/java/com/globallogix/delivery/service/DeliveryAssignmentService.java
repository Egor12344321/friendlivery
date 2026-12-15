package com.globallogix.delivery.service;


import com.globallogix.delivery.annotations.GeoAudit;
import com.globallogix.delivery.client.PickupPaymentClient;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryAccessDeniedException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.repository.DeliveryRepository;
import com.globallogix.delivery.security.HandoverTokens;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.time.Instant;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeliveryAssignmentService implements DeliveryLifecycle {
    private final DeliveryRepository deliveryRepository;
    private final EventPublisher eventPublisher;
    private final PickupPaymentClient pickupPaymentClient;
    private final HandoverTokens handoverTokens;


    @Transactional
    @Override
    public DeliveryResponse assignToDelivery(Long courierId, Long deliveryId) {
        Assert.notNull(courierId, "Courier ID is required");
        int updated = deliveryRepository.assignIfSearching(deliveryId, courierId, DeliveryStatus.SEARCHING,
                DeliveryStatus.COURIER_FOUND, LocalDateTime.now());
        Delivery delivery = deliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new DeliveryNotFoundException("Delivery not found"));

        if (updated == 0) {
            throw new DeliveryNotAvailableException("Delivery is not available to assign");
        }

        eventPublisher.enqueueDeliveryAssigned(delivery);
        return DeliveryMapper.mapToDeliveryResponse(delivery);
    }




    @Transactional
    @Override
    public void deleteDelivery(Long deliveryId, Long userId) {
        log.debug("SERVICE: Starting removal delivery: {}", deliveryId);
        Delivery delivery = findForUpdate(deliveryId);
        if (!delivery.getSenderId().equals(userId)) {
            throw new DeliveryAccessDeniedException();
        }

        // Отмена и подтверждение передачи берут одну блокировку. После передачи отмену отклоняем.
        switch (delivery.getStatus()) {
            case CREATED, SEARCHING, COURIER_FOUND, PICKUP_PENDING -> {
                deliveryRepository.deleteById(deliveryId);
                eventPublisher.enqueueDeliveryCancelled(delivery);
                log.info("Delivery cancelled before pickup: deliveryId={}", deliveryId);
            }
            default -> throw new DeliveryNotAvailableException("Delivery is not available to delete");
        }
    }


    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmDeliveryBySender(Long deliveryId, Long senderId) {
        log.debug("SERVICE: confirmDeliveryBySender started");
        Delivery delivery = findForUpdate(deliveryId);
        if (!delivery.getSenderId().equals(senderId)) {
            throw new DeliveryAccessDeniedException();
        }
        requireStatus(delivery, DeliveryStatus.COURIER_FOUND);
        delivery.setStatus(DeliveryStatus.PICKUP_PENDING);
        delivery.setSenderAcceptedAt(LocalDateTime.now());

        eventPublisher.enqueueHandoverConfirmed(delivery);
        log.info("Handover confirmed by sender, payment requested: deliveryId={}", deliveryId);
        return DeliveryMapper.mapToDeliveryResponse(deliveryRepository.save(delivery));
    }


    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmDeliveryByCourier(Long deliveryId, Long courierId, String token) {
        log.debug("Courier pickup requested: deliveryId={}, courierId={}", deliveryId, courierId);
        Delivery delivery = findForUpdate(deliveryId);
        if (courierId == null || !courierId.equals(delivery.getCourierId())) {
            log.warn("Courier pickup denied for unassigned user: deliveryId={}, courierId={}", deliveryId, courierId);
            throw new DeliveryAccessDeniedException();
        }

        // Если ответ на первый QR потерялся после коммита, курьер увидит уже подтверждённую передачу.
        if (delivery.getStatus() == DeliveryStatus.IN_PROGRESS) {
            return DeliveryMapper.mapToDeliveryResponse(delivery);
        }

        requireStatus(delivery, DeliveryStatus.PICKUP_PENDING);
        requireValidHandoverToken(delivery, courierId, token);

        var payment = pickupPaymentClient.captureForPickup(deliveryId, courierId);
        if (payment != PickupPaymentClient.Result.CAPTURED) {
            log.info("Courier pickup waiting for payment: deliveryId={}, courierId={}, status={}",
                    deliveryId, courierId, payment);
            if (payment == PickupPaymentClient.Result.NEW_LINK_REQUESTED) {
                throw new DeliveryNotAvailableException("A new payment link was requested for the sender. Try after payment.");
            }
            throw new DeliveryNotAvailableException("Payment is required before pickup");
        }

        // QR можно погасить, только когда оплата подтверждена.
        delivery.setHandoverTokenHash(null);
        delivery.setHandoverTokenExpiresAt(null);
        delivery.setCourierAcceptedAt(LocalDateTime.now());
        delivery.setStatus(DeliveryStatus.IN_PROGRESS);
        Delivery savedDelivery = deliveryRepository.save(delivery);
        eventPublisher.enqueueDeliveryPickedUp(savedDelivery);
        return DeliveryMapper.mapToDeliveryResponse(savedDelivery);
    }

    private void requireValidHandoverToken(Delivery delivery, Long courierId, String token) {
        Instant expiresAt = delivery.getHandoverTokenExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(Instant.now())
                || !handoverTokens.matches(token, delivery.getHandoverTokenHash())) {
            log.warn("Courier pickup denied by invalid or expired QR: deliveryId={}, courierId={}",
                    delivery.getId(), courierId);
            throw new DeliveryNotAvailableException("Handover QR is invalid or expired");
        }
    }


    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmDelivery(Long deliveryId, Long courierId) {
        log.debug("SERVICE: confirmDeliveryArrive by courier started");

        Delivery delivery = findForUpdate(deliveryId);
        if (courierId == null || !courierId.equals(delivery.getCourierId())) {
            throw new DeliveryAccessDeniedException();
        }
        requireStatus(delivery, DeliveryStatus.IN_PROGRESS);
        delivery.setStatus(DeliveryStatus.ARRIVED);
        return DeliveryMapper.mapToDeliveryResponse(deliveryRepository.save(delivery));
    }

    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmArriveDelivery(Long deliveryId, Long senderId) {
        log.debug("SERVICE: confirmDeliveryArrive by sender started");

        Delivery delivery = findForUpdate(deliveryId);
        if (!delivery.getSenderId().equals(senderId)) {
            throw new DeliveryAccessDeniedException();
        }
        requireStatus(delivery, DeliveryStatus.ARRIVED);
        delivery.setStatus(DeliveryStatus.DELIVERED);
        eventPublisher.enqueueDeliveryCompleted(delivery);
        return DeliveryMapper.mapToDeliveryResponse(deliveryRepository.save(delivery));
    }

    private Delivery findForUpdate(Long deliveryId) {
        return deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new DeliveryNotFoundException("Delivery not found"));
    }

    private void requireStatus(Delivery delivery, DeliveryStatus expected) {
        if (delivery.getStatus() != expected) {
            log.info("Delivery status rejected: deliveryId={}, status={}, expected={}",
                    delivery.getId(), delivery.getStatus(), expected);
            throw new DeliveryNotAvailableException("Delivery must be in " + expected + " to confirm this step");
        }
    }

}
