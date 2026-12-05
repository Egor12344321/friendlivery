package com.globallogix.service;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Service
@Slf4j
public class PaymentService implements PaymentOperations {
    private static final BigDecimal COURIER_SHARE = new BigDecimal("0.8");

    private final PaymentProvider paymentProvider;
    private final PaymentRepository paymentRepository;
    private final PaymentNotificationOutboxRepository notificationOutbox;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(PaymentProvider paymentProvider, PaymentRepository paymentRepository,
                          PaymentNotificationOutboxRepository notificationOutbox,
                          PlatformTransactionManager transactionManager) {
        this.paymentProvider = paymentProvider;
        this.paymentRepository = paymentRepository;
        this.notificationOutbox = notificationOutbox;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        // Each payment step commits before the next one starts.
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transactionTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public void createPayment(Long deliveryId, Long senderId, BigDecimal amount) {
        boolean paymentCreated = transactionTemplate.execute(
                ignored -> createPaymentIfMissing(deliveryId, senderId, amount));
        if (paymentCreated) {
            log.info("Payment created and notification queued: deliveryId={}", deliveryId);
        }
    }

    @Override
    public boolean hasActiveHold(Long deliveryId) {
        var payment = paymentRepository.findByDeliveryId(deliveryId).orElse(null);
        if (payment == null || payment.getStatus() != PaymentStatus.PENDING
                || payment.getExternalId() == null || payment.getExternalId().isBlank()) {
            log.info("Pickup hold unavailable in local payment record: deliveryId={}", deliveryId);
            return false;
        }
        boolean active = paymentProvider.hasActiveHold(payment.getExternalId(), payment.getAmount());
        log.info("Pickup hold verified: deliveryId={}, active={}", deliveryId, active);
        return active;
    }

    @Override
    public void captureFunds(Long deliveryId, Long courierId, BigDecimal amount) {
        if (courierId == null) {
            throw new IllegalArgumentException("Courier is required for delivery: " + deliveryId);
        }

        boolean paymentCaptured = transactionTemplate.execute(
                ignored -> capturePendingPayment(deliveryId, courierId, amount));
        if (paymentCaptured) {
            log.info("Payment captured: deliveryId={}", deliveryId);
        }

        boolean payoutCompleted = transactionTemplate.execute(
                ignored -> payCourierIfNeeded(deliveryId, courierId, amount));
        if (payoutCompleted) {
            log.info("Courier payout completed: deliveryId={}, courierId={}", deliveryId, courierId);
        }
    }

    @Override
    public void refundFunds(Long deliveryId, BigDecimal amount) {
        PaymentStatus newStatus = transactionTemplate.execute(ignored -> cancelOrRefundPayment(deliveryId, amount));
        if (newStatus != null) {
            log.info("Payment status updated: deliveryId={}, status={}", deliveryId, newStatus);
        }
    }

    private boolean createPaymentIfMissing(Long deliveryId, Long senderId, BigDecimal amount) {
        // A row lock cannot protect the first request before a payment exists.
        paymentRepository.lockByDeliveryId(deliveryId);
        Payment existingPayment = paymentRepository.findByDeliveryId(deliveryId).orElse(null);
        if (existingPayment != null) {
            if (!existingPayment.getSenderId().equals(senderId)
                    || existingPayment.getAmount().compareTo(amount) != 0) {
                throw new IllegalArgumentException("Payment details differ for delivery: " + deliveryId);
            }
            log.debug("Payment already exists: deliveryId={}", deliveryId);
            return false;
        }

        String operationKey = "payment:create:" + deliveryId;
        PaymentProvider.Confirmation response = paymentProvider.createPayment(operationKey, amount,
                "Оплата доставки #" + deliveryId,
                Map.of("delivery_id", deliveryId.toString(), "sender_id", senderId.toString()));
        Payment payment = Payment.builder()
                .deliveryId(deliveryId)
                .senderId(senderId)
                .amount(amount)
                .status(PaymentStatus.PENDING)
                .externalId(response.id())
                .confirmationUrl(response.confirmationUrl())
                .description(response.description())
                .build();
        paymentRepository.save(payment);
        notificationOutbox.save(new PaymentNotificationOutbox(deliveryId, senderId, response.confirmationUrl(),
                Instant.now()));
        return true;
    }

    private boolean capturePendingPayment(Long deliveryId, Long courierId, BigDecimal amount) {
        Payment payment = findPaymentWithLock(deliveryId);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.debug("Skipping capture for non-pending payment: deliveryId={}, status={}",
                    deliveryId, payment.getStatus());
            return false;
        }
        requireMatchingAmount(payment, amount);
        String operationKey = "payment:capture:" + deliveryId;
        paymentProvider.capturePayment(operationKey, payment.getExternalId(), payment.getAmount());
        payment.setStatus(PaymentStatus.CAPTURED);
        payment.setPayoutCourierId(courierId);
        return true;
    }

    private boolean payCourierIfNeeded(Long deliveryId, Long courierId, BigDecimal amount) {
        Payment payment = findPaymentWithLock(deliveryId);
        // Legacy captured payments have no recorded payout intent.
        if (payment.getStatus() != PaymentStatus.CAPTURED || payment.getPayoutCourierId() == null) {
            log.debug("No courier payout scheduled: deliveryId={}, status={}", deliveryId, payment.getStatus());
            return false;
        }
        requireMatchingAmount(payment, amount);
        if (!payment.getPayoutCourierId().equals(courierId)) {
            throw new IllegalArgumentException("Payout courier differs for delivery: " + deliveryId);
        }
        if (payment.isPayoutCompleted()) {
            log.debug("Courier payout already completed: deliveryId={}", deliveryId);
            return false;
        }
        String operationKey = "payment:payout:" + deliveryId;
        BigDecimal payoutAmount = payment.getAmount().multiply(COURIER_SHARE);
        paymentProvider.payoutToCourier(operationKey, courierId, payoutAmount);
        payment.setPayoutCompleted(true);
        return true;
    }

    private void requireMatchingAmount(Payment payment, BigDecimal amount) {
        if (payment.getAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount differs for delivery: " + payment.getDeliveryId());
        }
    }

    private Payment findPaymentWithLock(Long deliveryId) {
        paymentRepository.lockByDeliveryId(deliveryId);
        return paymentRepository.findByDeliveryId(deliveryId)
                .orElseThrow(() -> new IllegalStateException("Payment not found for delivery: " + deliveryId));
    }

    private PaymentStatus cancelOrRefundPayment(Long deliveryId, BigDecimal amount) {
        paymentRepository.lockByDeliveryId(deliveryId);
        var payment = paymentRepository.findByDeliveryId(deliveryId).orElse(null);
        if (payment == null) {
            log.info("Delivery canceled before payment creation: deliveryId={}", deliveryId);
            return null;
        }
        if (payment.getStatus() == PaymentStatus.PENDING) {
            String externalStatus = paymentProvider.getPaymentStatus(payment.getExternalId());
            log.info("YooKassa status before cancellation: deliveryId={}, status={}", deliveryId, externalStatus);
            switch (externalStatus) {
                case "waiting_for_capture" ->
                        paymentProvider.cancelPayment("payment:cancel:" + deliveryId, payment.getExternalId());
                case "canceled" -> {
                    // The hold already ended at YooKassa.
                }
                case "succeeded" -> {
                    return refundCapturedPayment(payment, amount);
                }
                default -> throw new IllegalStateException("YooKassa payment cannot be canceled yet: " + externalStatus);
            }
            payment.setStatus(PaymentStatus.CANCELLED);
            return PaymentStatus.CANCELLED;
        }
        if (payment.getStatus() == PaymentStatus.CAPTURED) {
            return refundCapturedPayment(payment, amount);
        }
        return null;
    }

    private PaymentStatus refundCapturedPayment(Payment payment, BigDecimal amount) {
        requireMatchingAmount(payment, amount);
        var refund = paymentProvider.refundPayment("payment:refund:" + payment.getDeliveryId(),
                payment.getExternalId(), payment.getAmount());
        payment.setExternalRefundId(refund.id());
        payment.setStatus(refund.status());
        if (refund.status() == PaymentStatus.REFUND_PENDING) {
            payment.setNextRefundCheckAt(Instant.now());
        }
        return refund.status();
    }
}
