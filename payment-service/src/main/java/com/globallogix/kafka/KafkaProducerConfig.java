package com.globallogix.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.kafka.events.PaymentEventDto;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class KafkaProducerConfig {
    @Bean
    public ProducerFactory<String, Object> producerFactory(
            ObjectMapper objectMapper, KafkaProperties kafkaProperties
    ) {
        Map<String, Object> configProperties = new HashMap<>();
        configProperties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaProperties.getBootstrapServers());
        configProperties.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        configProperties.put(ProducerConfig.ACKS_CONFIG, "all");

        var jsonSerializer = new JsonSerializer<Object>(objectMapper);
        Map<Class<?>, Serializer<?>> valueSerializers = Map.of(
                PaymentEventDto.class, jsonSerializer,
                DeliveryEventDto.class, jsonSerializer,
                byte[].class, new ByteArraySerializer());

        return new DefaultKafkaProducerFactory<>(
                configProperties,
                new StringSerializer(),
                new DelegatingByTypeSerializer(valueSerializers)
        );
    }

    @Bean
    public KafkaTemplate<String, Object> kafkaTemplate(
            ProducerFactory<String, Object> producerFactory, ObservationRegistry observationRegistry
    ) {
        KafkaTemplate<String, Object> template = new KafkaTemplate<>(producerFactory);
        template.setObservationRegistry(observationRegistry);
        template.setObservationEnabled(true);
        return template;
    }

}

