package com.globallogix.payment;

import com.globallogix.entity.CourierPayout;
import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.CourierPayoutRepository;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.notification.PaymentNotificationPublisher;
import com.globallogix.service.notification.PaymentNotificationOutboxWorker;
import com.globallogix.service.payment.PaymentOperations;
import com.globallogix.service.notification.PaymentOutboxTracing;
import com.globallogix.service.payment.PaymentProvider;
import com.globallogix.service.payment.PaymentRefundWorker;
import com.globallogix.service.payment.PaymentService;
import com.globallogix.service.payment.PaymentTransactions;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "payment.test.jdbc-url", matches = "jdbc:postgresql:.*")
@DataJpaTest(properties = {
        "spring.datasource.url=${payment.test.jdbc-url}",
        "payment.outbox.poll-interval-ms=3600000",
        "payment.refund.poll-interval-ms=3600000"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PaymentService.class, PaymentNotificationOutboxWorker.class, PaymentRefundWorker.class,
        PaymentTransactions.class, PaymentOutboxTracing.class, ConcurrentPaymentCreationTest.TracingConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConcurrentPaymentCreationTest {
    @TestConfiguration(proxyBeanMethods = false)
    static class TracingConfig {
        @Bean
        Tracer tracer() {
            return Tracer.NOOP;
        }
    }

    @Autowired
    private PaymentOperations service;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private CourierPayoutRepository payouts;

    @Autowired
    private PaymentNotificationOutboxRepository outbox;

    @Autowired
    private PaymentNotificationOutboxWorker outboxWorker;

    @Autowired
    private PaymentRefundWorker refundWorker;

    @MockitoBean
    private PaymentProvider provider;

    @MockitoBean
    private PaymentNotificationPublisher notifications;

    @Test
    void simultaneousAttemptsCreateOnePayment() throws Exception {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");
        String operationKey = "payment:create:" + deliveryId;
        String description = "Оплата доставки #" + deliveryId;
        var metadata = Map.of("delivery_id", Long.toString(deliveryId), "sender_id", "7");
        String link = "https://example.test/confirm";
        when(provider.createPayment(operationKey, amount, description, metadata))
                .thenReturn(new PaymentProvider.Confirmation("external-42", link, description));

        var barrier = new CyclicBarrier(2);
        Callable<Void> attempt = () -> {
            barrier.await(10, TimeUnit.SECONDS);
            service.createPayment(deliveryId, 7L, amount);
            return null;
        };
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(attempt);
            var second = workers.submit(attempt);

            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);

            assertEquals("external-42", payments.findByDeliveryId(deliveryId).orElseThrow().getExternalId());
            verify(provider).createPayment(operationKey, amount, description, metadata);
            PaymentNotificationOutbox notification = outbox.findByDeliveryId(deliveryId).orElseThrow();
            assertEquals(link, notification.getConfirmationUrl());
            assertNull(notification.getPublishedAt());
            verifyNoInteractions(notifications);
        } finally {
            outbox.findByDeliveryId(deliveryId).ifPresent(outbox::delete);
            payments.findByDeliveryId(deliveryId).ifPresent(payments::delete);
        }
    }

    @Test
    void captureAndReplaysQueueOnlyOneCourierPayout() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");
        var payment = payments.save(Payment.builder().deliveryId(deliveryId).senderId(7L)
                .amount(amount).status(PaymentStatus.PENDING).externalId("external-42").build());
        try {
            service.captureFunds(deliveryId, 15L, amount);
            Payment captured = payments.findById(payment.getId()).orElseThrow();
            assertEquals(PaymentStatus.CAPTURED, captured.getStatus());

            assertThrows(IllegalArgumentException.class, () -> service.captureFunds(deliveryId, 16L, amount));
            service.captureFunds(deliveryId, 15L, amount);
            service.captureFunds(deliveryId, 15L, amount);

            verify(provider).capturePayment("payment:capture:" + deliveryId, "external-42", amount);
            CourierPayout payout = payouts.findById(deliveryId).orElseThrow();
            assertEquals(CourierPayout.Status.READY, payout.getStatus());
            assertEquals(Payment.PayoutMode.STANDARD, payout.getMode());
            assertEquals(15L, payout.getCourierId());
            assertEquals(new BigDecimal("280.00"), payout.getAmount());
            assertEquals("payment:payout:" + deliveryId, payout.getOperationKey());
        } finally {
            payouts.deleteById(deliveryId);
            payments.deleteById(payment.getId());
        }
    }

    @Test
    void replayForLegacyCaptureDoesNotInitiateAnUntrackedPayout() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");
        var payment = payments.save(Payment.builder().deliveryId(deliveryId).senderId(7L)
                .amount(amount).status(PaymentStatus.CAPTURED).externalId("legacy").build());
        try {
            service.captureFunds(deliveryId, 15L, amount);
            assertFalse(payouts.existsById(deliveryId));
            verifyNoInteractions(provider);
        } finally {
            payments.deleteById(payment.getId());
        }
    }

    @Test
    void failedRefundKeepsTheCapturedStateAndReusesTheOperationKey() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");
        var payment = payments.save(Payment.builder().deliveryId(deliveryId).senderId(7L)
                .amount(amount).status(PaymentStatus.CAPTURED).externalId("external-42").build());
        String operationKey = "payment:refund:" + deliveryId;
        when(provider.refundPayment(operationKey, "external-42", amount))
                .thenThrow(new IllegalStateException("Temporary refund error"))
                .thenReturn(new PaymentProvider.Refund("refund-42", PaymentStatus.REFUNDED));

        try {
            assertThrows(IllegalStateException.class, () -> service.refundFunds(deliveryId, 7L, amount));
            assertEquals(PaymentStatus.CAPTURED, payments.findById(payment.getId()).orElseThrow().getStatus());

            service.refundFunds(deliveryId, 7L, amount);
            service.refundFunds(deliveryId, 7L, amount);

            assertEquals(PaymentStatus.REFUNDED, payments.findById(payment.getId()).orElseThrow().getStatus());
            verify(provider, times(2)).refundPayment(operationKey, "external-42", amount);
        } finally {
            payments.deleteById(payment.getId());
        }
    }

    @Test
    void persistsPendingRefundAndReconcilesItFromTheDatabase() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");
        var payment = payments.save(Payment.builder().deliveryId(deliveryId).senderId(7L)
                .amount(amount).status(PaymentStatus.CAPTURED).externalId("external-42").build());
        when(provider.refundPayment("payment:refund:" + deliveryId, "external-42", amount))
                .thenReturn(new PaymentProvider.Refund("refund-42", PaymentStatus.REFUND_PENDING));
        when(provider.getRefundStatus("refund-42", "external-42", amount)).thenReturn(PaymentStatus.REFUNDED);

        try {
            service.refundFunds(deliveryId, 7L, amount);
            var pending = payments.findById(payment.getId()).orElseThrow();
            assertEquals(PaymentStatus.REFUND_PENDING, pending.getStatus());
            assertEquals("refund-42", pending.getExternalRefundId());
            assertNotNull(pending.getNextRefundCheckAt());

            refundWorker.checkNext();

            var completed = payments.findById(payment.getId()).orElseThrow();
            assertEquals(PaymentStatus.REFUNDED, completed.getStatus());
            assertNull(completed.getNextRefundCheckAt());
        } finally {
            payments.deleteById(payment.getId());
        }
    }

    @Test
    void cancellationBeforeCreationPreventsAProviderCall() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");

        try {
            service.refundFunds(deliveryId, 7L, amount);
            service.createPayment(deliveryId, 7L, amount);

            var payment = payments.findByDeliveryId(deliveryId).orElseThrow();
            assertEquals(PaymentStatus.CANCELLED, payment.getStatus());
            assertNull(payment.getExternalId());
            assertTrue(outbox.findByDeliveryId(deliveryId).isEmpty());
            verifyNoInteractions(provider);
        } finally {
            payments.findByDeliveryId(deliveryId).ifPresent(payments::delete);
        }
    }

    @Test
    void rollsBackPaymentIfPostgresRejectsTheOutboxEntry() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        var amount = new BigDecimal("350.00");
        String link = "https://example.test/confirm";
        String description = "Оплата доставки #" + deliveryId;
        var metadata = Map.of("delivery_id", Long.toString(deliveryId), "sender_id", "7");
        var existingEntry = outbox.save(new PaymentNotificationOutbox(deliveryId, 7L, link, Instant.now()));
        when(provider.createPayment("payment:create:" + deliveryId, amount, description, metadata))
                .thenReturn(new PaymentProvider.Confirmation("external-42", link, description));

        try {
            assertThrows(DataIntegrityViolationException.class,
                    () -> service.createPayment(deliveryId, 7L, amount));

            assertTrue(payments.findByDeliveryId(deliveryId).isEmpty());
        } finally {
            outbox.deleteById(existingEntry.getId());
            payments.findByDeliveryId(deliveryId).ifPresent(payments::delete);
        }
    }

    @Test
    void retriesPendingNotificationAndMarksItPublishedAfterSuccess() {
        long deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        String link = "https://example.test/confirm";
        var entry = outbox.save(new PaymentNotificationOutbox(deliveryId, 7L, link, Instant.now()));
        doThrow(new IllegalStateException("Kafka unavailable")).doNothing()
                .when(notifications).publishPaymentLink(7L, link, deliveryId);

        try {
            Instant attemptStartedAt = Instant.now();
            outboxWorker.publishNext();

            var pending = outbox.findById(entry.getId()).orElseThrow();
            assertNull(pending.getPublishedAt());
            assertTrue(pending.getNextAttemptAt().isAfter(attemptStartedAt.plusSeconds(9)));
            verify(notifications).publishPaymentLink(7L, link, deliveryId);

            pending.setNextAttemptAt(Instant.now().minusSeconds(1));
            outbox.save(pending);
            outboxWorker.publishNext();
            outboxWorker.publishNext();

            assertNotNull(outbox.findById(entry.getId()).orElseThrow().getPublishedAt());
            verify(notifications, times(2)).publishPaymentLink(7L, link, deliveryId);
        } finally {
            outbox.deleteById(entry.getId());
        }
    }
}
