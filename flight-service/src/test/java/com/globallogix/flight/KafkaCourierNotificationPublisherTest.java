package com.globallogix.flight;

import com.globallogix.flight.kafka.KafkaCourierNotificationPublisher;
import com.globallogix.flight.kafka.events.DeliveryEventDto;
import com.globallogix.flight.service.DeliveryMatchRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class KafkaCourierNotificationPublisherTest {

    @Mock
    private KafkaTemplate<String, DeliveryEventDto> kafkaTemplate;

    @Test
    void keepsDeliveryFieldsAndSendsASeparateEventForEachCourier() {
        var timestamp = LocalDateTime.of(2026, 1, 1, 12, 0);
        var deadline = LocalDate.of(2026, 1, 15);
        var price = BigDecimal.valueOf(350);
        var delivery = new DeliveryMatchRequest("DELIVERY_CREATED", 42L, timestamp, 7L, price,
                "SVO", "JFK", deadline);
        var publisher = new KafkaCourierNotificationPublisher(kafkaTemplate);

        publisher.notifyMatchedCourier(15L, delivery);
        publisher.notifyMatchedCourier(16L, delivery);

        verify(kafkaTemplate).send("courier.notifications", new DeliveryEventDto(
                "DELIVERY_CREATED", 42L, timestamp, 7L, 15L, price, "SVO", "JFK", deadline));
        verify(kafkaTemplate).send("courier.notifications", new DeliveryEventDto(
                "DELIVERY_CREATED", 42L, timestamp, 7L, 16L, price, "SVO", "JFK", deadline));
    }
}
