package com.globallogix.payment;

import com.globallogix.kafka.DeliveryEventDto;
import com.globallogix.kafka.KafkaPaymentNotificationPublisher;
import com.globallogix.kafka.PaymentKafkaListener;
import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.PaymentOperations;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentKafkaAdaptersTest {

    @Mock
    private PaymentOperations payments;

    @Mock
    private KafkaTemplate<String, PaymentEventDto> kafkaTemplate;

    @Test
    void mapsDeliveryEventsToPaymentOperations() {
        var amount = BigDecimal.valueOf(350);
        var event = new DeliveryEventDto();
        event.setDeliveryId(42L);
        event.setSenderId(7L);
        event.setCourierId(15L);
        event.setPrice(amount);
        var listener = new PaymentKafkaListener(payments);

        listener.handleHandoverConfirmed(new ConsumerRecord<>("delivery.handover.confirmed", 0, 0, null, event));
        listener.handleDeliveryCompleted(new ConsumerRecord<>("delivery.completed", 0, 0, null, event));
        listener.handleDeliveryCancelled(new ConsumerRecord<>("delivery.cancelled", 0, 0, null, event));

        verify(payments).createPayment(42L, 7L, amount);
        verify(payments).captureFunds(42L, 15L, amount);
        verify(payments).refundFunds(42L, amount);
    }

    @Test
    void keepsThePaymentNotificationTopicAndPayload() {
        var publisher = new KafkaPaymentNotificationPublisher(kafkaTemplate);
        String confirmationUrl = "https://example.test/confirm";

        publisher.publishPaymentLink(7L, confirmationUrl, 42L);

        verify(kafkaTemplate).send("payment-notification", new PaymentEventDto(7L, confirmationUrl, 42L));
    }
}
