package com.globallogix.delivery.service;


import com.globallogix.delivery.annotations.GeoAudit;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.repository.DeliveryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.Assert;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeliveryAssignmentService implements DeliveryLifecycle {
    private final DeliveryRepository deliveryRepository;
    private final EventPublisher eventPublisher;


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

        publishAfterCommit(() -> eventPublisher.sendDeliveryAssigned(delivery));
        return DeliveryMapper.mapToDeliveryResponse(delivery);
    }




    @Transactional
    @Override
    public void deleteDelivery(Long deliveryId, Long userId) {
        log.debug("SERVICE: Starting removal delivery: {}", deliveryId);
        Delivery delivery = findForUpdate(deliveryId);
        if ((delivery.getStatus() != DeliveryStatus.SEARCHING && delivery.getStatus() != DeliveryStatus.CREATED)
                || delivery.getCourierId() != null) {
            throw new DeliveryNotAvailableException("Delivery is not available to delete");
        }
        if (!delivery.getSenderId().equals(userId)){
            throw new RuntimeException("Not authorized");
        }
        deliveryRepository.deleteById(deliveryId);
        log.info("Delivery deleted from db");
        publishAfterCommit(() -> eventPublisher.sendDeliveryCancelled(delivery));
    }


    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmDeliveryBySender(Long deliveryId, Long senderId) {
        log.debug("SERVICE: confirmDeliveryBySender started");
        Delivery delivery = findForUpdate(deliveryId);
        if (!delivery.getSenderId().equals(senderId)) {
            throw new RuntimeException("Not authorized");
        }
        requireStatus(delivery, DeliveryStatus.COURIER_FOUND);
        delivery.setStatus(DeliveryStatus.PICKUP_PENDING);
        delivery.setSenderAcceptedAt(LocalDateTime.now());

        publishAfterCommit(() -> eventPublisher.sendHandoverConfirmed(delivery));
        return DeliveryMapper.mapToDeliveryResponse(deliveryRepository.save(delivery));
    }


    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmDeliveryByCourier(Long deliveryId, Long courierId) {
        log.debug("SERVICE: confirmDeliveryByCourier started");
        Delivery delivery = findForUpdate(deliveryId);
        if (courierId == null || !courierId.equals(delivery.getCourierId())) {
            throw new RuntimeException("Not authorized");
        }
        requireStatus(delivery, DeliveryStatus.PICKUP_PENDING);
        delivery.setCourierAcceptedAt(LocalDateTime.now());
        delivery.setStatus(DeliveryStatus.IN_PROGRESS);
        return DeliveryMapper.mapToDeliveryResponse(deliveryRepository.save(delivery));
    }


    @Transactional
    @GeoAudit
    @Override
    public DeliveryResponse confirmDelivery(Long deliveryId, Long courierId) {
        log.debug("SERVICE: confirmDeliveryArrive by courier started");

        Delivery delivery = findForUpdate(deliveryId);
        if (courierId == null || !courierId.equals(delivery.getCourierId())) {
            throw new RuntimeException("Not authorized");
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
            throw new RuntimeException("Not authorized");
        }
        requireStatus(delivery, DeliveryStatus.ARRIVED);
        delivery.setStatus(DeliveryStatus.DELIVERED);
        publishAfterCommit(() -> eventPublisher.sendDeliveryCompleted(delivery));
        return DeliveryMapper.mapToDeliveryResponse(deliveryRepository.save(delivery));
    }

    private Delivery findForUpdate(Long deliveryId) {
        return deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new DeliveryNotFoundException("Delivery not found"));
    }

    private void requireStatus(Delivery delivery, DeliveryStatus expected) {
        if (delivery.getStatus() != expected) {
            throw new DeliveryNotAvailableException("Delivery must be in " + expected + " to confirm this step");
        }
    }

    private void publishAfterCommit(Runnable publishEvent) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publishEvent.run();
            }
        });
    }
}
