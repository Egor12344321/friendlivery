package com.globallogix.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.kafka.DeliveryEventDto;
import com.globallogix.kafka.KafkaConsumerConfig;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.SendResult;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentKafkaErrorHandlerTest {

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private Consumer<String, DeliveryEventDto> consumer;

    @Mock
    private MessageListenerContainer container;

    private final KafkaConsumerConfig configuration = new KafkaConsumerConfig();
    private final ConsumerRecord<String, DeliveryEventDto> record =
            new ConsumerRecord<>("delivery.completed", 1, 42, "delivery-42", new DeliveryEventDto());

    @Test
    void commitsByRecordWithConsumerAutoCommitDisabled() {
        var consumerFactory = configuration.consumerFactory(new ObjectMapper(), new KafkaProperties());
        var factory = configuration.kafkaListenerContainerFactory(consumerFactory,
                configuration.paymentErrorHandler(kafkaTemplate, 1000, 2), ObservationRegistry.NOOP);

        assertThat(consumerFactory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        assertThat(factory.getContainerProperties().getAckMode()).isEqualTo(ContainerProperties.AckMode.RECORD);
    }

    @Test
    void retriesTwiceThenPublishesToPaymentDeadLetterTopic() {
        var handler = configuration.paymentErrorHandler(kafkaTemplate, 1000, 2);
        var failure = new IllegalStateException("Temporary payout error");
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, Object> published = invocation.getArgument(0);
            assertThat(published.topic()).isEqualTo("payment-service.DLT");
            assertThat(published.key()).isEqualTo(record.key());
            assertThat(published.value()).isSameAs(record.value());
            assertThat(ByteBuffer.wrap(published.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET).value())
                    .getLong()).isEqualTo(record.offset());
            var metadata = new RecordMetadata(new TopicPartition(published.topic(), 0), 0L, 0, 0L, 0, 0);
            return CompletableFuture.completedFuture(new SendResult<>(published, metadata));
        });

        assertThat(handler.handleOne(failure, record, consumer, container)).isFalse();
        assertThat(handler.handleOne(failure, record, consumer, container)).isFalse();
        verify(kafkaTemplate, never()).send(any(ProducerRecord.class));

        assertThat(handler.handleOne(failure, record, consumer, container)).isTrue();
        verify(kafkaTemplate).send(any(ProducerRecord.class));
    }

    @Test
    void failedDeadLetterPublicationLeavesRecordUnrecovered() {
        var handler = configuration.paymentErrorHandler(kafkaTemplate, 1000, 2);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka unavailable")));

        assertThat(handler.handleOne(new IllegalArgumentException("Invalid payment details"), record, consumer, container))
                .isFalse();
        verify(kafkaTemplate).send(any(ProducerRecord.class));
    }
}
