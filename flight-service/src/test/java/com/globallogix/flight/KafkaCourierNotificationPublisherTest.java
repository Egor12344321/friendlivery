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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
                "SVO", "JFK", deadline, 3.0);
        var publisher = new KafkaCourierNotificationPublisher(kafkaTemplate);
        when(kafkaTemplate.send(eq("courier.notifications"), eq("42"), any(DeliveryEventDto.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.notifyMatchedCouriers(List.of(15L, 16L), delivery);

        verify(kafkaTemplate).send("courier.notifications", "42", new DeliveryEventDto(
                "DELIVERY_CREATED", 42L, timestamp, 7L, 15L, price, "SVO", "JFK", deadline, null));
        verify(kafkaTemplate).send("courier.notifications", "42", new DeliveryEventDto(
                "DELIVERY_CREATED", 42L, timestamp, 7L, 16L, price, "SVO", "JFK", deadline, null));
    }

    @Test
    void propagatesFailedPublicationToTheListener() {
        var brokerFailure = new IllegalStateException("Broker unavailable");
        var delivery = new DeliveryMatchRequest("DELIVERY_CREATED", 42L, null, 7L,
                null, "SVO", "JFK", LocalDate.of(2026, 1, 15), 3.0);
        when(kafkaTemplate.send(eq("courier.notifications"), eq("42"), any(DeliveryEventDto.class)))
                .thenReturn(CompletableFuture.completedFuture(null))
                .thenReturn(CompletableFuture.failedFuture(brokerFailure));

        assertThatThrownBy(() -> new KafkaCourierNotificationPublisher(kafkaTemplate)
                .notifyMatchedCouriers(List.of(15L, 16L), delivery))
                .isInstanceOf(CompletionException.class)
                .hasCause(brokerFailure);
    }
}
