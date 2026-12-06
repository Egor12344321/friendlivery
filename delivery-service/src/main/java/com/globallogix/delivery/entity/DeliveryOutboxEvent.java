package com.globallogix.delivery.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "delivery_outbox", schema = "delivery_schema")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeliveryOutboxEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "delivery_id", nullable = false)
    private Long deliveryId;

    @Column(nullable = false)
    private String topic;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(columnDefinition = "text")
    private String traceparent;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    public DeliveryOutboxEvent(Long deliveryId, String topic, String payload, String traceparent, Instant nextAttemptAt) {
        this.deliveryId = deliveryId;
        this.topic = topic;
        this.payload = payload;
        this.traceparent = traceparent;
        this.nextAttemptAt = nextAttemptAt;
    }

    public void retryAt(Instant nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }
}
