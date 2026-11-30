package com.globallogix.delivery.kafka;


import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.kafka.events.DeliveryEventDto;
import com.globallogix.delivery.service.EventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
@Primary
public class DeliveryKafkaProducer implements EventPublisher {
    private final KafkaTemplate<String, DeliveryEventDto> kafkaTemplate;



    public void sendDeliveryCreated(Delivery delivery) {
        DeliveryEventDto event = mapDeliveryToEvent(delivery, "DELIVERY_CREATED");
        sendEvent("delivery.created", event);
    }

    public void sendHandoverConfirmed(Delivery delivery) {
        DeliveryEventDto event = mapDeliveryToEvent(delivery, "HANDOVER_CONFIRMED");
        sendEvent("delivery.handover.confirmed", event);
    }

    public void sendDeliveryCompleted(Delivery delivery) {
        DeliveryEventDto event = mapDeliveryToEvent(delivery, "DELIVERY_COMPLETED");
        sendEvent("delivery.completed", event);
    }

    public void sendDeliveryAssigned(Delivery delivery){
        DeliveryEventDto event = mapDeliveryToEvent(delivery, "DELIVERY_ASSIGNED");
        sendEvent("delivery.assigned", event);
    }


    public void sendDeliveryCancelled(Delivery delivery) {
        DeliveryEventDto event = mapDeliveryToEvent(delivery, "DELIVERY_CANCELLED");
        sendEvent("delivery.cancelled", event);
    }

    private void sendEvent(String topic, DeliveryEventDto event) {
        try {
            kafkaTemplate.send(topic, event.getDeliveryId().toString(), event)
                    .whenComplete((result, failure) -> {
                        if (failure != null) {
                            log.error("Kafka delivery event failed: topic={}, deliveryId={}",
                                    topic, event.getDeliveryId(), failure);
                            return;
                        }
                        log.debug("Kafka acknowledged delivery event: topic={}, deliveryId={}, partition={}, offset={}",
                                topic, event.getDeliveryId(), result.getRecordMetadata().partition(),
                                result.getRecordMetadata().offset());
                    });
        } catch (RuntimeException failure) {
            log.error("Could not enqueue Kafka delivery event: topic={}, deliveryId={}",
                    topic, event.getDeliveryId(), failure);
        }
    }
    private DeliveryEventDto mapDeliveryToEvent(Delivery delivery, String eventType) {
        DeliveryEventDto event = new DeliveryEventDto(eventType, delivery.getId());

        event.setSenderId(delivery.getSenderId());
        event.setCourierId(delivery.getCourierId());
        event.setPrice(delivery.getPrice());
        event.setFromAirport(delivery.getFromAirport());
        event.setToAirport(delivery.getToAirport());
        event.setDeliveryDeadline(delivery.getDeliveryDeadline());

        return event;
    }
}
