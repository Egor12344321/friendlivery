package com.globallogix.kafka;


import com.globallogix.kafka.events.DeliveryEventDto;
import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.DeliveryEmailNotifications;
import com.globallogix.service.EmailLookup;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import java.util.function.BiConsumer;

@Slf4j
@RequiredArgsConstructor
@Service
public class NotificationKafkaListener {
    private final DeliveryEmailNotifications emailService;
    private final EmailLookup emailCacheService;

    @KafkaListener(topics = "delivery.created")
    public void handleDeliveryCreated(ConsumerRecord<String, DeliveryEventDto> record) {
        sendDeliveryEmail(record, record.value().getSenderId(), emailService::sendDeliveryCreated);
    }

    @KafkaListener(topics = "delivery.assigned")
    public void handleDeliveryAssigned(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        sendDeliveryEmail(record, event.getSenderId(), emailService::sendDeliveryAssignedToSender);
        sendDeliveryEmail(record, event.getCourierId(), emailService::sendDeliveryAssignedToCourier);
    }

    @KafkaListener(topics = "delivery.handover.confirmed")
    public void handleHandoverConfirmed(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        sendDeliveryEmail(record, event.getSenderId(), emailService::sendHandoverConfirmedToSender);
        sendDeliveryEmail(record, event.getCourierId(), emailService::sendHandoverConfirmedToCourier);
    }

    @KafkaListener(topics = "delivery.completed")
    public void handleDeliveryCompleted(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        sendDeliveryEmail(record, event.getSenderId(), emailService::sendDeliveryCompletedToSender);
        sendDeliveryEmail(record, event.getCourierId(), emailService::sendDeliveryCompletedToCourier);
    }

    @KafkaListener(topics = "delivery.cancelled")
    public void handleDeliveryCancelled(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        sendDeliveryEmail(record, event.getSenderId(), emailService::sendDeliveryCancelled);
        sendDeliveryEmail(record, event.getCourierId(), emailService::sendDeliveryCancelledToCourier);
    }

    @KafkaListener(topics = "courier.notifications")
    public void sendCourierForMatchedDelivery(ConsumerRecord<String, DeliveryEventDto> record) {
        sendDeliveryEmail(record, record.value().getCourierId(), emailService::sendMatchedDelivery);
    }

    private void sendDeliveryEmail(ConsumerRecord<String, DeliveryEventDto> record, Long userId,
                                   BiConsumer<Long, String> sendEmail) {
        Long deliveryId = record.value().getDeliveryId();
        if (userId == null) {
            log.debug("Delivery email skipped without a recipient: topic={}, deliveryId={}", record.topic(), deliveryId);
            return;
        }
        try {
            sendEmail.accept(deliveryId, emailCacheService.getEmail(userId));
            log.info("Delivery email sent: topic={}, deliveryId={}, userId={}", record.topic(), deliveryId, userId);
        } catch (RuntimeException failure) {
            log.error("Delivery email failed: topic={}, partition={}, offset={}, deliveryId={}, userId={}, errorType={}",
                    record.topic(), record.partition(), record.offset(), deliveryId, userId,
                    failure.getClass().getSimpleName());
        }
    }


    @KafkaListener(topics = "payment-notification",
            containerFactory = "paymentKafkaListenerContainerFactory")
    public void sendPaymentUrlToSender(ConsumerRecord<String, PaymentEventDto> record) {
        PaymentEventDto event = record.value();
        log.info("Processing payment email: deliveryId={}", event.getDeliveryId());
        try {
            String senderEmail = emailCacheService.getEmail(event.getUserId());
            emailService.sendPaymentUrl(event.getDeliveryId(), senderEmail, event.getConfirmationUrl());
            log.info("Payment email sent: deliveryId={}", event.getDeliveryId());
        } catch (RuntimeException e) {
            log.warn("Payment email failed: deliveryId={}, errorType={}",
                    event.getDeliveryId(), e.getClass().getSimpleName());
            throw e;
        }
    }




}
