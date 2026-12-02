package com.globallogix.kafka;

import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.PaymentNotificationPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class KafkaPaymentNotificationPublisher implements PaymentNotificationPublisher {
    private static final String TOPIC = "payment-notification";

    private final KafkaTemplate<String, PaymentEventDto> kafkaTemplate;

    @Override
    public void publishPaymentLink(Long senderId, String confirmationUrl, Long deliveryId) {
        PaymentEventDto event = new PaymentEventDto(senderId, confirmationUrl, deliveryId);
        kafkaTemplate.send(TOPIC, event).whenComplete((result, failure) -> {
            if (failure != null) {
                log.error("Failed to publish payment notification: deliveryId={}", deliveryId, failure);
                return;
            }
            log.info("Payment notification published: deliveryId={}", deliveryId);
        });
    }
}
