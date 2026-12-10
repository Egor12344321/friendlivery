package com.globallogix.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.ObservationRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

@EnableKafka
@Configuration
@Slf4j
public class KafkaConsumerConfig {
    private static final String PAYMENT_DLT = "payment-service.DLT";

    @Bean
    public ConsumerFactory<String, DeliveryEventDto> consumerFactory(
            ObjectMapper objectMapper, KafkaProperties kafkaProperties
    ) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaProperties.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "payment-service-group");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 1000);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 10000);

        JsonDeserializer<DeliveryEventDto> jsonDeserializer =
                new JsonDeserializer<>(DeliveryEventDto.class, objectMapper, false);

        return new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                new ErrorHandlingDeserializer<>(jsonDeserializer)
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, DeliveryEventDto> kafkaListenerContainerFactory(
            ConsumerFactory<String, DeliveryEventDto> consumerFactory, DefaultErrorHandler paymentErrorHandler,
            ObservationRegistry observationRegistry
    ) {
        var containerFactory = new ConcurrentKafkaListenerContainerFactory<String, DeliveryEventDto>();
        containerFactory.setConcurrency(1);
        containerFactory.setConsumerFactory(consumerFactory);
        containerFactory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        containerFactory.getContainerProperties().setObservationRegistry(observationRegistry);
        containerFactory.getContainerProperties().setObservationEnabled(true);
        containerFactory.setCommonErrorHandler(paymentErrorHandler);
        return containerFactory;
    }

    @Bean
    public NewTopic paymentDeadLetterTopic() {
        return TopicBuilder.name(PAYMENT_DLT).build();
    }

    @Bean
    public DefaultErrorHandler paymentErrorHandler(
            KafkaTemplate<String, Object> kafkaTemplate,
            @Value("${payment.kafka.retry-delay-ms}") long retryDelayMs,
            @Value("${payment.kafka.max-retries}") long maxRetries
    ) {
        // The DLT stores payment failures from multiple input topics and retains their original offsets in headers.
        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, failure) -> new TopicPartition(PAYMENT_DLT, -1));
        recoverer.setFailIfSendResultIsError(true);

        log.debug("Payment Kafka retry settings: delayMs={}, maxRetries={}", retryDelayMs, maxRetries);
        var errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(retryDelayMs, maxRetries));
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
        errorHandler.setSeekAfterError(false);
        errorHandler.setRetryListeners(new RetryListener() {
            @Override
            public void failedDelivery(ConsumerRecord<?, ?> record, Exception failure, int attempt) {
                Long deliveryId = record.value() instanceof DeliveryEventDto event ? event.getDeliveryId() : null;
                log.warn("Payment event failed: deliveryId={}, topic={}, partition={}, offset={}, attempt={}",
                        deliveryId, record.topic(), record.partition(), record.offset(), attempt, failure);
            }

            @Override
            public void recovered(ConsumerRecord<?, ?> record, Exception failure) {
                log.warn("Payment event sent to {}: topic={}, partition={}, offset={}",
                        PAYMENT_DLT, record.topic(), record.partition(), record.offset());
            }
        });
        return errorHandler;
    }
}
