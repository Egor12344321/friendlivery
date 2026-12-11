package com.globallogix.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.kafka.DeliveryEventDto;
import com.globallogix.kafka.KafkaConsumerConfig;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.service.notification.PaymentNotificationOutboxWorker;
import com.globallogix.service.notification.PaymentNotificationPublisher;
import com.globallogix.service.notification.PaymentOutboxTracing;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentRuntimeSettingsTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void delaysFailedNotificationByTheConfiguredNumberOfSeconds() {
        var outbox = mock(PaymentNotificationOutboxRepository.class);
        var publisher = mock(PaymentNotificationPublisher.class);
        var notification = new PaymentNotificationOutbox(42L, 7L, "https://example.test/confirm", Instant.now());
        when(outbox.findNextReady(any())).thenReturn(Optional.of(notification));
        doThrow(new IllegalStateException("Kafka unavailable"))
                .when(publisher).publishPaymentLink(7L, "https://example.test/confirm", 42L);

        runner.withPropertyValues("payment.outbox.retry-delay-seconds=42")
                .withUserConfiguration(PaymentNotificationOutboxWorker.class, PaymentOutboxTracing.class)
                .withBean(Tracer.class, () -> Tracer.NOOP)
                .withBean(PaymentNotificationOutboxRepository.class, () -> outbox)
                .withBean(PaymentNotificationPublisher.class, () -> publisher)
                .run(context -> {
                    Instant before = Instant.now();
                    context.getBean(PaymentNotificationOutboxWorker.class).publishNext();
                    assertThat(notification.getNextAttemptAt()).isBetween(before.plusSeconds(42),
                            Instant.now().plusSeconds(42));
                    assertThat(notification.getPublishedAt()).isNull();
                });
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsFailedPaymentEventToDeadLetterTopicImmediatelyWhenRetriesAreDisabled() {
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, Object> published = invocation.getArgument(0);
            var metadata = new RecordMetadata(new TopicPartition(published.topic(), 0), 0L, 0, 0L, 0, 0);
            return CompletableFuture.completedFuture(new SendResult<>(published, metadata));
        });

        runner.withPropertyValues("payment.kafka.retry-delay-ms=0", "payment.kafka.max-retries=0")
                .withUserConfiguration(KafkaConsumerConfig.class)
                .withBean(KafkaTemplate.class, () -> kafkaTemplate)
                .withBean(ObjectMapper.class)
                .withBean(KafkaProperties.class)
                .withBean(ObservationRegistry.class, ObservationRegistry::create)
                .run(context -> {
                    var handler = context.getBean(DefaultErrorHandler.class);
                    var event = new ConsumerRecord<>("delivery.completed", 0, 0, "42", new DeliveryEventDto());
                    boolean recovered = handler.handleOne(new IllegalStateException("Payment API unavailable"), event,
                            mock(Consumer.class), mock(MessageListenerContainer.class));
                    assertThat(recovered).isTrue();
                    verify(kafkaTemplate).send(any(ProducerRecord.class));
                });
    }
}
