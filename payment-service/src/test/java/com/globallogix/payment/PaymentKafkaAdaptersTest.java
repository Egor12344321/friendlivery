package com.globallogix.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.kafka.DeliveryEventDto;
import com.globallogix.kafka.KafkaPaymentNotificationPublisher;
import com.globallogix.kafka.KafkaProducerConfig;
import com.globallogix.kafka.PaymentKafkaListener;
import com.globallogix.kafka.events.PaymentEventDto;
import com.globallogix.service.payment.PaymentOperations;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class PaymentKafkaAdaptersTest {

    @Mock
    private PaymentOperations payments;

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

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
        verify(payments).refundFunds(42L, 7L, amount);
    }

    @Test
    void propagatesPaymentFailureToTheKafkaContainer() {
        var amount = BigDecimal.valueOf(350);
        var event = new DeliveryEventDto();
        event.setDeliveryId(42L);
        event.setCourierId(15L);
        event.setPrice(amount);
        var listener = new PaymentKafkaListener(payments);
        var failure = new IllegalStateException("Temporary payout error");
        doThrow(failure).when(payments).captureFunds(42L, 15L, amount);

        assertThatThrownBy(() -> listener.handleDeliveryCompleted(
                new ConsumerRecord<>("delivery.completed", 0, 0, null, event)))
                .isSameAs(failure);
    }

    @Test
    void publishesPaymentLinkAndLogsSuccessAfterKafkaConfirmation(CapturedOutput output) {
        var publisher = new KafkaPaymentNotificationPublisher(kafkaTemplate);
        String confirmationUrl = "https://example.test/confirm";
        var event = new PaymentEventDto(7L, confirmationUrl, 42L);
        var confirmation = CompletableFuture.<SendResult<String, Object>>completedFuture(null);
        when(kafkaTemplate.send("payment-notification", event)).thenReturn(confirmation);

        publisher.publishPaymentLink(7L, confirmationUrl, 42L);

        verify(kafkaTemplate).send("payment-notification", event);
        assertThat(output.getAll()).contains("Payment notification published: deliveryId=42")
                .doesNotContain(confirmationUrl);
    }

    @Test
    void serializesThePaymentLinkForNotificationsService() throws Exception {
        String topic = "payment-notification";
        String link = "https://example.test/confirm";
        var event = new PaymentEventDto(7L, link, 42L);
        when(kafkaTemplate.send(topic, event)).thenReturn(CompletableFuture.completedFuture(null));

        new KafkaPaymentNotificationPublisher(kafkaTemplate).publishPaymentLink(7L, link, 42L);

        var sent = ArgumentCaptor.forClass(PaymentEventDto.class);
        verify(kafkaTemplate).send(org.mockito.ArgumentMatchers.eq(topic), sent.capture());
        var mapper = new ObjectMapper();
        var producer = (DefaultKafkaProducerFactory<String, Object>) new KafkaProducerConfig()
                .producerFactory(mapper, new KafkaProperties());

        var actual = mapper.readTree(producer.getValueSerializer().serialize(topic, new RecordHeaders(), sent.getValue()));
        var expected = mapper.readTree("""
                {"userId":7,"confirmationUrl":"https://example.test/confirm","deliveryId":42}
                """);
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void reportsRejectedKafkaSendToOutboxWorker() {
        var publisher = new KafkaPaymentNotificationPublisher(kafkaTemplate);
        var event = new PaymentEventDto(7L, "https://example.test/confirm", 42L);
        var failure = new IllegalStateException("Kafka unavailable");
        when(kafkaTemplate.send("payment-notification", event)).thenReturn(CompletableFuture.failedFuture(failure));

        assertThatThrownBy(() -> publisher.publishPaymentLink(7L, "https://example.test/confirm", 42L))
                .hasCause(failure);
    }
}
