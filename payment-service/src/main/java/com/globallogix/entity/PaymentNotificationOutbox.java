package com.globallogix.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "payment_notification_outbox")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentNotificationOutbox {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long deliveryId;

    @Column(nullable = false)
    private Long senderId;

    @Column(nullable = false)
    private String confirmationUrl;

    @Column(columnDefinition = "text")
    private String traceparent;

    @Setter
    @Column(nullable = false)
    private Instant nextAttemptAt;

    @Setter
    private Instant publishedAt;

    public PaymentNotificationOutbox(Long deliveryId, Long senderId, String confirmationUrl, Instant nextAttemptAt) {
        this(deliveryId, senderId, confirmationUrl, null, nextAttemptAt);
    }

    public PaymentNotificationOutbox(Long deliveryId, Long senderId, String confirmationUrl,
                                     String traceparent, Instant nextAttemptAt) {
        this.deliveryId = deliveryId;
        this.senderId = senderId;
        this.confirmationUrl = confirmationUrl;
        this.traceparent = traceparent;
        this.nextAttemptAt = nextAttemptAt;
    }

    public void queueNewLink(String confirmationUrl, String traceparent, Instant now) {
        this.confirmationUrl = confirmationUrl;
        this.traceparent = traceparent;
        this.nextAttemptAt = now;
        this.publishedAt = null;
    }
}
