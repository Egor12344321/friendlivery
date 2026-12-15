package com.globallogix.chat.kafka;

import com.globallogix.chat.kafka.events.DeliveryEventDto;
import com.globallogix.chat.service.ChatEvent;
import com.globallogix.chat.service.ChatOperations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;


@Slf4j
@RequiredArgsConstructor
@Service
public class ChatKafkaListener {
    private final ChatOperations chatService;

    @KafkaListener(topics = "delivery.assigned")
    public void handleDeliveryAssigned(DeliveryEventDto event) {
        record(event, ChatEvent.CHAT_CREATED);
    }

    @KafkaListener(topics = "delivery.picked-up")
    public void handleDeliveryPickedUp(DeliveryEventDto event) {
        record(event, ChatEvent.DELIVERY_PICKED_UP);
    }

    @KafkaListener(topics = "delivery.completed")
    public void handleDeliveryCompleted(DeliveryEventDto event) {
        record(event, ChatEvent.DELIVERY_COMPLETED);
    }

    private void record(DeliveryEventDto delivery, ChatEvent event) {
        chatService.recordDeliveryEvent(delivery.getDeliveryId(), delivery.getSenderId(), delivery.getCourierId(), event);
        log.debug("Событие доставки обработано чатом: deliveryId={}, event={}", delivery.getDeliveryId(), event);
    }
}
