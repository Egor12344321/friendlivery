package com.globallogix.kafka;

import com.globallogix.service.payment.PaymentOperations;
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
        DeliveryEventDto event = record.value();
        log.debug("Handling payment creation: deliveryId={}", event.getDeliveryId());
        paymentService.createPayment(event.getDeliveryId(), event.getSenderId(), event.getPrice());
    }

    @KafkaListener(topics = "delivery.completed")
    public void handleDeliveryCompleted(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        log.debug("Handling capture and scheduling courier payout: deliveryId={}", event.getDeliveryId());
        paymentService.captureFunds(event.getDeliveryId(), event.getCourierId(), event.getPrice());
    }

    @KafkaListener(topics = "delivery.cancelled")
    public void handleDeliveryCancelled(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        log.debug("Handling payment cancellation or refund: deliveryId={}", event.getDeliveryId());
        paymentService.refundFunds(event.getDeliveryId(), event.getSenderId(), event.getPrice());
    }
}
