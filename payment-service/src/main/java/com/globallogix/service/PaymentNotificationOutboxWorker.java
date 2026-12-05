package com.globallogix.service;

import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@Slf4j
public class PaymentNotificationOutboxWorker {
    private final PaymentNotificationOutboxRepository outbox;
    private final PaymentNotificationPublisher publisher;
    private final long retryDelaySeconds;

    public PaymentNotificationOutboxWorker(PaymentNotificationOutboxRepository outbox,
                                           PaymentNotificationPublisher publisher,
                                           @Value("${payment.outbox.retry-delay-seconds}") long retryDelaySeconds) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.retryDelaySeconds = retryDelaySeconds;
    }

    @Scheduled(fixedDelayString = "${payment.outbox.poll-interval-ms}",
            initialDelayString = "${payment.outbox.poll-interval-ms}")
    @Transactional
    public void publishNext() {
        PaymentNotificationOutbox notification = outbox.findNextReady(Instant.now()).orElse(null);
        if (notification == null) {
            return;
        }

        try {
            publisher.publishPaymentLink(notification.getSenderId(), notification.getConfirmationUrl(),
                    notification.getDeliveryId());
        } catch (RuntimeException failure) {
            Instant nextAttemptAt = Instant.now().plusSeconds(retryDelaySeconds);
            notification.setNextAttemptAt(nextAttemptAt);
            log.warn("Payment notification will be retried: deliveryId={}, nextAttemptAt={}",
                    notification.getDeliveryId(), nextAttemptAt, failure);
            return;
        }

        notification.setPublishedAt(Instant.now());
    }
}
