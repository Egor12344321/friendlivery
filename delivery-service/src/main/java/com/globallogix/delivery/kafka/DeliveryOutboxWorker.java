package com.globallogix.delivery.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.delivery.entity.DeliveryOutboxEvent;
import com.globallogix.delivery.kafka.events.DeliveryEventDto;
import com.globallogix.delivery.repository.DeliveryOutboxRepository;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeliveryOutboxWorker {
    private static final long RETRY_DELAY_SECONDS = 10;

    private final DeliveryOutboxRepository outbox;
    private final ObjectMapper objectMapper;
    private final KafkaTemplate<String, DeliveryEventDto> kafkaTemplate;
    private final DeliveryOutboxTracing tracing;
    private final Tracer tracer;

    @Scheduled(fixedDelayString = "${delivery.outbox.poll-interval-ms:1000}",
            initialDelayString = "${delivery.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishNext() {
        DeliveryOutboxEvent pending = outbox.findNextReady(Instant.now()).orElse(null);
        if (pending == null) {
            return;
        }

        Span span = tracing.startPublishSpan(pending.getTraceparent());
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            publish(pending, span);
        } finally {
            span.end();
        }
    }

    private void publish(DeliveryOutboxEvent pending, Span span) {
        try {
            DeliveryEventDto event = objectMapper.readValue(pending.getPayload(), DeliveryEventDto.class);
            kafkaTemplate.send(pending.getTopic(), pending.getDeliveryId().toString(), event)
                    .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            span.tag("error.type", interrupted.getClass().getSimpleName());
            Thread.currentThread().interrupt();
            return;
        } catch (JsonProcessingException | ExecutionException | TimeoutException | RuntimeException failure) {
            span.tag("error.type", failure.getClass().getSimpleName());
            Instant nextAttempt = Instant.now().plusSeconds(RETRY_DELAY_SECONDS);
            pending.retryAt(nextAttempt);
            log.warn("Delivery event will be retried: eventId={}, deliveryId={}, topic={}, nextAttempt={}",
                    pending.getId(), pending.getDeliveryId(), pending.getTopic(), nextAttempt, failure);
            return;
        }

        outbox.delete(pending);
        log.info("Kafka acknowledged delivery event: eventId={}, deliveryId={}, topic={}",
                pending.getId(), pending.getDeliveryId(), pending.getTopic());
    }
}
