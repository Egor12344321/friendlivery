package com.globallogix.service;

import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentNotificationOutboxWorker {
    private static final long RETRY_DELAY_SECONDS = 10;

    private final PaymentNotificationOutboxRepository outbox;
    private final PaymentNotificationPublisher publisher;

    @Scheduled(fixedDelayString = "${payment.outbox.poll-interval-ms:1000}",
            initialDelayString = "${payment.outbox.poll-interval-ms:1000}")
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
            Instant nextAttemptAt = Instant.now().plusSeconds(RETRY_DELAY_SECONDS);
            notification.setNextAttemptAt(nextAttemptAt);
            log.warn("Payment notification will be retried: deliveryId={}, nextAttemptAt={}",
                    notification.getDeliveryId(), nextAttemptAt, failure);
            return;
        }

        notification.setPublishedAt(Instant.now());
    }
}
