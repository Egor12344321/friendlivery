package com.globallogix.flight.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.flight.kafka.events.DeliveryEventDto;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultAfterRollbackProcessor;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.transaction.KafkaTransactionManager;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

@EnableKafka
@Configuration
public class KafkaConsumerConfig {

    @Bean
    public ConsumerFactory<String, DeliveryEventDto> consumerFactory(
            ObjectMapper objectMapper
    ) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092");
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "flight-group");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 1000);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 10000);

        JsonDeserializer<DeliveryEventDto> jsonDeserializer =
                new JsonDeserializer<>(DeliveryEventDto.class, objectMapper);

        return new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                new ErrorHandlingDeserializer<>(jsonDeserializer)
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, DeliveryEventDto> kafkaListenerContainerFactory(
            ConsumerFactory<String, DeliveryEventDto> consumerFactory,
            ProducerFactory<String, DeliveryEventDto> producerFactory,
            @Value("${flight.kafka.retry-delay-ms}") long retryDelayMs
    ) {
        var containerFactory = new ConcurrentKafkaListenerContainerFactory<String, DeliveryEventDto>();
        containerFactory.setConcurrency(1);
        containerFactory.setConsumerFactory(consumerFactory);

        // Уведомления и offset входного события фиксируются одной транзакцией Kafka.
        // Менеджер относится только к listener. Обычные @Transactional работают с PostgreSQL.
        var containerProperties = containerFactory.getContainerProperties();
        containerProperties.setAckMode(ContainerProperties.AckMode.RECORD);
        containerProperties.setKafkaAwareTransactionManager(new KafkaTransactionManager<>(producerFactory));

        // При временном сбое Kafka повторит обработку с паузой, не теряя исходное событие.
        containerFactory.setAfterRollbackProcessor(new DefaultAfterRollbackProcessor<>(
                new FixedBackOff(retryDelayMs, FixedBackOff.UNLIMITED_ATTEMPTS)));
        return containerFactory;
    }

}
