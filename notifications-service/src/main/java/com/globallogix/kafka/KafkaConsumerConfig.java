package com.globallogix.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.kafka.events.DeliveryEventDto;
import com.globallogix.kafka.events.PaymentEventDto;
import io.micrometer.observation.ObservationRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

@EnableKafka
@Configuration
@Slf4j
public class KafkaConsumerConfig {

    @Bean
    public ConsumerFactory<String, DeliveryEventDto> consumerFactory(
            ObjectMapper objectMapper
    ) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092");
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "notification-group");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        // После отката транзакции подбора уведомления не должны попадать в рассылку.
        props.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 1000);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 10000);

        JsonDeserializer<DeliveryEventDto> jsonDeserializer =
                new JsonDeserializer<>(DeliveryEventDto.class, objectMapper);
        jsonDeserializer.addTrustedPackages("*");
        ErrorHandlingDeserializer<DeliveryEventDto> errorHandlingDeserializer =
                new ErrorHandlingDeserializer<>(jsonDeserializer);
        return new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                errorHandlingDeserializer
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, DeliveryEventDto> kafkaListenerContainerFactory(
            ConsumerFactory<String, DeliveryEventDto> consumerFactory,
            ObservationRegistry observationRegistry
    ) {
        var containerFactory = new ConcurrentKafkaListenerContainerFactory<String, DeliveryEventDto>();
        containerFactory.setConcurrency(1);
        containerFactory.setConsumerFactory(consumerFactory);
        containerFactory.getContainerProperties().setObservationRegistry(observationRegistry);
        containerFactory.getContainerProperties().setObservationEnabled(true);
        return containerFactory;
    }

    @Bean
    public ConsumerFactory<String, PaymentEventDto> paymentConsumerFactory(
            ObjectMapper objectMapper
    ) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092");
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "notification-group-1");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 1000);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 10000);


        JsonDeserializer<PaymentEventDto> jsonDeserializer =
                new JsonDeserializer<>(PaymentEventDto.class, objectMapper, false);
        ErrorHandlingDeserializer<PaymentEventDto> errorHandlingDeserializer =
                new ErrorHandlingDeserializer<>(jsonDeserializer);
        return new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                errorHandlingDeserializer
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, PaymentEventDto> paymentKafkaListenerContainerFactory(
            ConsumerFactory<String, PaymentEventDto> consumerFactory,
            ObservationRegistry observationRegistry
    ) {
        log.info("Creating PAYMENT container factory");
        var containerFactory = new ConcurrentKafkaListenerContainerFactory<String, PaymentEventDto>();
        containerFactory.setConcurrency(1);
        containerFactory.setConsumerFactory(consumerFactory);
        containerFactory.getContainerProperties().setObservationRegistry(observationRegistry);
        containerFactory.getContainerProperties().setObservationEnabled(true);
        return containerFactory;
    }
}
