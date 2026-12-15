package com.globallogix.flight.kafka;

import com.globallogix.flight.kafka.events.DeliveryEventDto;
import com.globallogix.flight.service.DeliveryMatchRequest;
import com.globallogix.flight.service.MatchingOperations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;


@Slf4j
@RequiredArgsConstructor
@Service
public class FlightKafkaListener {
    private final MatchingOperations matchingService;

    @KafkaListener(topics = "delivery.created")
    public void handleDeliveryCreation(ConsumerRecord<String, DeliveryEventDto> record) {
        log.debug("FLIGHT-SERVICE: Delivery creation handled, starting matching");
        DeliveryEventDto event = record.value();
        matchingService.findMatchingCouriers(new DeliveryMatchRequest(event.getEventType(), event.getDeliveryId(),
                event.getTimestamp(), event.getSenderId(), event.getPrice(), event.getFromAirport(),
                event.getToAirport(), event.getDeliveryDeadline(), event.getWeight()));
    }

}
