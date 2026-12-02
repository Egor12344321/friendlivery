package com.globallogix.kafka;

import com.globallogix.service.PaymentOperations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Slf4j
@RequiredArgsConstructor
@Service
public class PaymentKafkaListener {
    private final PaymentOperations paymentService;

    @KafkaListener(topics = "delivery.handover.confirmed")
    public void handleHandoverConfirmed(ConsumerRecord<String, DeliveryEventDto> record) {
        try {
            DeliveryEventDto event = record.value();
            log.debug("Handling payment creation: deliveryId={}", event.getDeliveryId());
            paymentService.createPayment(event.getDeliveryId(), event.getSenderId(), event.getPrice());
        } catch (Exception e) {
            logProcessingFailure(record, e);
        }
    }

    @KafkaListener(topics = "delivery.completed")
    public void handleDeliveryCompleted(ConsumerRecord<String, DeliveryEventDto> record) {
        try {
            DeliveryEventDto event = record.value();
            log.debug("Handling capture and courier payout: deliveryId={}", event.getDeliveryId());
            paymentService.captureFunds(event.getDeliveryId(), event.getCourierId(), event.getPrice());
        } catch (Exception e) {
            logProcessingFailure(record, e);
        }
    }

    @KafkaListener(topics = "delivery.cancelled")
    public void handleDeliveryCancelled(ConsumerRecord<String, DeliveryEventDto> record) {
        try {
            DeliveryEventDto event = record.value();
            log.debug("Handling payment cancellation or refund: deliveryId={}", event.getDeliveryId());
            paymentService.refundFunds(event.getDeliveryId(), event.getPrice());
        } catch (Exception e) {
            logProcessingFailure(record, e);
        }
    }

    private void logProcessingFailure(ConsumerRecord<String, DeliveryEventDto> record, Exception failure) {
        DeliveryEventDto event = record.value();
        Long deliveryId = event == null ? null : event.getDeliveryId();
        log.error("Payment event failed: deliveryId={}, topic={}, partition={}, offset={}",
                deliveryId, record.topic(), record.partition(), record.offset(), failure);
    }
}
