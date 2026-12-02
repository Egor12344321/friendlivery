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
            log.info("Received handover confirmed: {}", record.value());

            DeliveryEventDto event = record.value();
            paymentService.createPayment(event.getDeliveryId(), event.getSenderId(), event.getPrice());
        } catch (Exception e) {
            log.error("Error processing handover confirmed event: {}", record.value(), e);
        }
    }

    @KafkaListener(topics = "delivery.completed")
    public void handleDeliveryCompleted(ConsumerRecord<String, DeliveryEventDto> record) {
        try {
            log.info("Received delivery completed: {}", record.value());

            DeliveryEventDto event = record.value();
            paymentService.captureFunds(event.getDeliveryId(), event.getCourierId(), event.getPrice());
        } catch (Exception e) {
            log.error("Error processing delivery completed event: {}", record.value(), e);
        }
    }

    @KafkaListener(topics = "delivery.cancelled")
    public void handleDeliveryCancelled(ConsumerRecord<String, DeliveryEventDto> record) {

        try {
            log.info("Received delivery cancelled: {}", record.value());
            DeliveryEventDto event = record.value();
            paymentService.refundFunds(event.getDeliveryId(), event.getPrice());
        } catch (Exception e) {
            log.error("Error processing delivery cancelled event: {}", record.value(), e);
        }
    }


}
