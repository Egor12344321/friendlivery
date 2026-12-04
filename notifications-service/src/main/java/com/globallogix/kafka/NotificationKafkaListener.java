package com.globallogix.kafka;


import com.globallogix.client.UserClient;
import com.globallogix.kafka.events.DeliveryEventDto;
import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.EmailLookup;
import com.globallogix.service.DeliveryEmailNotifications;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;


@Slf4j
@RequiredArgsConstructor
@Service
public class NotificationKafkaListener {
    private final DeliveryEmailNotifications emailService;
    private final EmailLookup emailCacheService;

    @KafkaListener(topics = "delivery.created")
    public void handleDeliveryCreated(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        try {
            log.info("NOTIFICATIONS-KAFKA-LISTENER: Delivery {} created by sender {}",
                    event.getDeliveryId(), event.getSenderId());

            String senderEmail = emailCacheService.getEmail(record.value().getSenderId());


            emailService.sendDeliveryCreated(event.getDeliveryId(), senderEmail);

        } catch (Exception e) {
            log.error("Error processing delivery created: {}", event, e);
        }
    }

    @KafkaListener(topics = "delivery.assigned")
    public void handleDeliveryAssigned(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        try {
            log.info("NOTIFICATIONS-KAFKA-LISTENER: Delivery {} assigned to courier {}", event.getDeliveryId(), event.getSenderId());

            String senderEmail = emailCacheService.getEmail(record.value().getSenderId());

            emailService.sendDeliveryAssigned(event.getDeliveryId(), senderEmail);

        } catch (Exception e) {
            log.error("Error processing delivery assigned: {}", event, e);
        }
    }

    @KafkaListener(topics = "delivery.handover.confirmed")
    public void handleHandoverConfirmed(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        try {
            log.info("NOTIFICATIONS-KAFKA-LISTENER: Delivery {} handover confirmed", event.getDeliveryId());

            String senderEmail = emailCacheService.getEmail(record.value().getSenderId());
            String courierEmail = emailCacheService.getEmail(record.value().getCourierId());

            emailService.sendHandoverConfirmedToSender(event.getDeliveryId(), senderEmail);
            emailService.sendHandoverConfirmedToCourier(event.getDeliveryId(), courierEmail);

        } catch (Exception e) {
            log.error("Error processing handover confirmed: {}", event, e);
        }
    }

    @KafkaListener(topics = "delivery.completed")
    public void handleDeliveryCompleted(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        try {
            log.info("NOTIFICATIONS-KAFKA-LISTENER: Delivery {} completed", event.getDeliveryId());

            String senderEmail = emailCacheService.getEmail(record.value().getSenderId());
            String courierEmail = emailCacheService.getEmail(record.value().getCourierId());

            emailService.sendDeliveryCompletedToSender(event.getDeliveryId(), senderEmail);
            emailService.sendDeliveryCompletedToCourier(event.getDeliveryId(), courierEmail);

        } catch (Exception e) {
            log.error("Error processing delivery completed: {}", event, e);
        }
    }

    @KafkaListener(topics = "delivery.cancelled")
    public void handleDeliveryCancelled(ConsumerRecord<String, DeliveryEventDto> record) {
        DeliveryEventDto event = record.value();
        try {
            log.info("NOTIFICATIONS-KAFKA-LISTENER: Delivery {} cancelled", event.getDeliveryId());

            String senderEmail = emailCacheService.getEmail(record.value().getSenderId());
            emailService.sendDeliveryCancelled(event.getDeliveryId(), senderEmail);

            if (event.getCourierId() != null) {
                String courierEmail = emailCacheService.getEmail(record.value().getCourierId());
                emailService.sendDeliveryCancelledToCourier(event.getDeliveryId(), courierEmail);
            }

        } catch (Exception e) {
            log.error("Error processing delivery cancelled: {}", event, e);
        }
    }

    @KafkaListener(topics = "courier.notifications")
    public void sendCourierForMatchedDelivery(ConsumerRecord<String, DeliveryEventDto> record){
        DeliveryEventDto event = record.value();
        try {
            log.info("NOTIFICATIONS-KAFKA-LISTENER: New delivery for courier: {}", event.getCourierId());

            String courierEmail = emailCacheService.getEmail(record.value().getCourierId());
            emailService.sendMatchedDelivery(event.getDeliveryId(), courierEmail);


        } catch (Exception e) {
            log.error("Error processing courier notification: {}", event, e);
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
