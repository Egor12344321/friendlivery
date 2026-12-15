package com.globallogix.delivery.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryOutboxEvent;
import com.globallogix.delivery.kafka.events.DeliveryEventDto;
import com.globallogix.delivery.repository.DeliveryOutboxRepository;
import com.globallogix.delivery.service.EventPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.UncheckedIOException;
import java.time.Instant;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class DeliveryEventOutbox implements EventPublisher {
    private final DeliveryOutboxRepository outbox;
    private final ObjectMapper objectMapper;
    private final DeliveryOutboxTracing tracing;

    @Override
    public void enqueueDeliveryCreated(Delivery delivery) {
        enqueue("delivery.created", "DELIVERY_CREATED", delivery);
    }

    @Override
    public void enqueueHandoverConfirmed(Delivery delivery) {
        enqueue("delivery.handover.confirmed", "HANDOVER_CONFIRMED", delivery);
    }

    @Override
    public void enqueueDeliveryPickedUp(Delivery delivery) {
        enqueue("delivery.picked-up", "DELIVERY_PICKED_UP", delivery);
    }

    @Override
    public void enqueueDeliveryCompleted(Delivery delivery) {
        enqueue("delivery.completed", "DELIVERY_COMPLETED", delivery);
    }

    @Override
    public void enqueueDeliveryAssigned(Delivery delivery) {
        enqueue("delivery.assigned", "DELIVERY_ASSIGNED", delivery);
    }

    @Override
    public void enqueueDeliveryCancelled(Delivery delivery) {
        enqueue("delivery.cancelled", "DELIVERY_CANCELLED", delivery);
    }

    private void enqueue(String topic, String eventType, Delivery delivery) {
        DeliveryEventDto event = new DeliveryEventDto(eventType, delivery.getId());
        event.setSenderId(delivery.getSenderId());
        event.setCourierId(delivery.getCourierId());
        event.setPrice(delivery.getPrice());
        event.setFromAirport(delivery.getFromAirport());
        event.setToAirport(delivery.getToAirport());
        event.setDeliveryDeadline(delivery.getDeliveryDeadline());
        if ("DELIVERY_CREATED".equals(eventType)) {
            event.setWeight(delivery.getWeight());
        }

        try {
            String payload = objectMapper.writeValueAsString(event);
            outbox.save(new DeliveryOutboxEvent(
                    delivery.getId(), topic, payload, tracing.captureTraceparent(), Instant.now()));
        } catch (JsonProcessingException failure) {
            throw new UncheckedIOException("Could not serialize delivery event " + eventType, failure);
        }
    }
}
