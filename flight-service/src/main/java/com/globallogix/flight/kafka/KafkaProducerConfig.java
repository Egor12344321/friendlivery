package com.globallogix.flight.kafka;


import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.flight.kafka.events.DeliveryEventDto;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class KafkaProducerConfig {
    @Bean
    public ProducerFactory<String, DeliveryEventDto> producerFactory(
            ObjectMapper objectMapper,
            @Value("${flight.kafka.transaction-id-prefix}") String transactionIdPrefix
    ) {
        Map<String, Object> configProperties = new HashMap<>();
        configProperties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092");

        JsonSerializer<DeliveryEventDto> serializer = new JsonSerializer<>(objectMapper);
        serializer.setAddTypeInfo(false);

        var factory = new DefaultKafkaProducerFactory<>(
                configProperties,
                new StringSerializer(),
                serializer
        );
        factory.setTransactionIdPrefix(transactionIdPrefix);
        return factory;
    }

    @Bean
    public KafkaTemplate<String, DeliveryEventDto> kafkaTemplate(
            ProducerFactory<String, DeliveryEventDto> producerFactory
    ) {
        return new KafkaTemplate<>(producerFactory);
    }

}

