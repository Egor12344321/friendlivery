package com.globallogix.flight.kafka;

import com.globallogix.flight.kafka.events.DeliveryEventDto;
import com.globallogix.flight.service.CourierNotificationPublisher;
import com.globallogix.flight.service.DeliveryMatchRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class KafkaCourierNotificationPublisher implements CourierNotificationPublisher {

    private final KafkaTemplate<String, DeliveryEventDto> kafkaTemplate;

    @Override
    public void notifyMatchedCourier(Long courierId, DeliveryMatchRequest delivery) {
        DeliveryEventDto event = new DeliveryEventDto(delivery.eventType(), delivery.deliveryId(),
                delivery.timestamp(), delivery.senderId(), courierId, delivery.price(),
                delivery.fromAirport(), delivery.toAirport(), delivery.deliveryDeadline());
        kafkaTemplate.send("courier.notifications", event);
    }
}
