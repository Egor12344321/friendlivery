package com.globallogix.delivery.service;


import com.globallogix.delivery.dto.response.AvailableDeliveryResponse;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryAccessDeniedException;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotFoundException;
import com.globallogix.delivery.repository.DeliveryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeliveryQueryService implements DeliveryQueries {
    private final DeliveryRepository deliveryRepository;


    @Transactional(readOnly = true)
    @Override
    public DeliveryResponse getDelivery(Long deliveryId, Long userId) {
        Delivery delivery = deliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new DeliveryNotFoundException("Delivery not found"));

        boolean participant = userId != null
                && (userId.equals(delivery.getSenderId()) || userId.equals(delivery.getCourierId()));
        if (!participant) {
            log.info("Доступ к доставке отклонён: deliveryId={}, userId={}", deliveryId, userId);
            throw new DeliveryAccessDeniedException();
        }

        return DeliveryMapper.mapToDeliveryResponse(delivery);
    }


    @Transactional(readOnly = true)
    @Override
    public List<DeliveryResponse> getUserDeliveries(Long userId) {
        Assert.notNull(userId, "User ID is required");
        log.debug("Getting user's: {} deliveries started", userId);
        List<Delivery> deliveries = deliveryRepository.findBySenderIdOrCourierId(userId, userId);
        return deliveries.stream().map(DeliveryMapper::mapToDeliveryResponse).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<AvailableDeliveryResponse> findAvailableDeliveries() {
        log.debug("Getting all available deliveries");
        List<Delivery> deliveries = findUnassignedDeliveries(DeliveryStatus.SEARCHING);
        // Для поиска курьеру нужны маршрут и параметры посылки. Данные участников доступны в карточке.
        return deliveries.stream().map(DeliveryMapper::mapToAvailableDeliveryResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Delivery> findUnassignedDeliveries(DeliveryStatus status) {
        return deliveryRepository.findByStatusAndCourierIdIsNull(status);
    }
}
