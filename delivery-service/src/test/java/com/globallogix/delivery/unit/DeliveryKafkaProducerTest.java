package com.globallogix.delivery.unit;

import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.kafka.DeliveryKafkaProducer;
import com.globallogix.delivery.kafka.events.DeliveryEventDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeliveryKafkaProducerTest {
    @Mock
    private KafkaTemplate<String, DeliveryEventDto> template;

    @Test
    void usesDeliveryIdAsTheKeyForEveryLifecycleEvent() {
        var delivery = Delivery.builder().id(42L).senderId(5L).build();
        var producer = new DeliveryKafkaProducer(template);
        when(template.send(any(String.class), eq("42"), any(DeliveryEventDto.class)))
                .thenAnswer(call -> new CompletableFuture<>());

        producer.sendDeliveryCreated(delivery);
        producer.sendDeliveryAssigned(delivery);
        producer.sendHandoverConfirmed(delivery);
        producer.sendDeliveryCompleted(delivery);
        producer.sendDeliveryCancelled(delivery);

        for (String topic : new String[]{"delivery.created", "delivery.assigned",
                "delivery.handover.confirmed", "delivery.completed", "delivery.cancelled"}) {
            verify(template).send(eq(topic), eq("42"), argThat(event -> Long.valueOf(42).equals(event.getDeliveryId())));
        }
    }
}
