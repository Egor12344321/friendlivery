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

    private final KafkaTemplate<String, PaymentEventDto> kafkaTemplate;

    @Override
    public void publishPaymentLink(Long senderId, String confirmationUrl, Long deliveryId) {
        PaymentEventDto event = new PaymentEventDto(senderId, confirmationUrl, deliveryId);
        log.info("SENDING PaymentEventDto: userId={}, url={}, deliveryId={}", senderId, confirmationUrl, deliveryId);
        kafkaTemplate.send("payment-notification", event);
        log.info("PAYMENT-SERVICE: Payment confirmation url sent to kafka, {}", event.getClass());
    }
}
