package com.globallogix.flight.kafka;

import com.globallogix.flight.kafka.events.DeliveryEventDto;
import com.globallogix.flight.service.CourierNotificationPublisher;
import com.globallogix.flight.service.DeliveryMatchRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@Component
@RequiredArgsConstructor
public class KafkaCourierNotificationPublisher implements CourierNotificationPublisher {

    private final KafkaTemplate<String, DeliveryEventDto> kafkaTemplate;

    @Override
    public void notifyMatchedCouriers(List<Long> courierIds, DeliveryMatchRequest delivery) {
        CompletableFuture<?>[] publications = courierIds.stream()
                .map(courierId -> sendNotification(courierId, delivery))
                .toArray(CompletableFuture<?>[]::new);

        // Ошибка любой публикации должна дойти до listener и откатить Kafka-транзакцию.
        CompletableFuture.allOf(publications).join();
    }

    private CompletableFuture<?> sendNotification(Long courierId, DeliveryMatchRequest delivery) {
        DeliveryEventDto event = new DeliveryEventDto(delivery.eventType(), delivery.deliveryId(),
                delivery.timestamp(), delivery.senderId(), courierId, delivery.price(),
                delivery.fromAirport(), delivery.toAirport(), delivery.deliveryDeadline(), null);
        return kafkaTemplate.send("courier.notifications", delivery.deliveryId().toString(), event);
    }
}
