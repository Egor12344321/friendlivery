package com.globallogix.service;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
public class PaymentTransactions {
    private static final BigDecimal COURIER_SHARE = new BigDecimal("0.8");

    private final PaymentProvider paymentProvider;
    private final PaymentRepository paymentRepository;
    private final PaymentNotificationOutboxRepository notificationOutbox;
    private final PaymentOutboxTracing tracing;

    public boolean createPaymentIfMissing(Long deliveryId, Long senderId, BigDecimal amount) {
        boolean created = insertPayment(deliveryId, senderId, amount, PaymentStatus.PENDING);
        Payment payment = findPaymentWithLock(deliveryId);
        if (!created) {
            if (!payment.getSenderId().equals(senderId)
                    || payment.getAmount().compareTo(amount) != 0) {
                throw new IllegalArgumentException("Payment details differ for delivery: " + deliveryId);
            }
            log.debug("Payment already exists: deliveryId={}", deliveryId);
            return false;
        }

        String operationKey = "payment:create:" + deliveryId;
        PaymentProvider.Confirmation response = paymentProvider.createPayment(operationKey, amount,
                "Оплата доставки #" + deliveryId,
                Map.of("delivery_id", deliveryId.toString(), "sender_id", senderId.toString()));
        payment.setExternalId(response.id());
        payment.setConfirmationUrl(response.confirmationUrl());
        payment.setDescription(response.description());
        notificationOutbox.save(new PaymentNotificationOutbox(deliveryId, senderId, response.confirmationUrl(),
                tracing.captureTraceparent(), Instant.now()));
        return true;
    }

    public boolean capturePendingPayment(Long deliveryId, Long courierId, BigDecimal amount) {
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

    public boolean payCourierIfNeeded(Long deliveryId, Long courierId, BigDecimal amount) {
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
        return paymentRepository.findByDeliveryIdForUpdate(deliveryId)
                .orElseThrow(() -> new IllegalStateException("Payment not found for delivery: " + deliveryId));
    }

    public PaymentStatus cancelOrRefundPayment(Long deliveryId, Long senderId, BigDecimal amount) {
        // A cancellation that arrives first prevents a later create event from opening a payment.
        if (insertPayment(deliveryId, senderId, amount, PaymentStatus.CANCELLED)) {
            log.info("Delivery canceled before payment creation: deliveryId={}", deliveryId);
            return PaymentStatus.CANCELLED;
        }
        Payment payment = findPaymentWithLock(deliveryId);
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

    private boolean insertPayment(Long deliveryId, Long senderId, BigDecimal amount, PaymentStatus status) {
        return paymentRepository.insertIfMissing("pay_" + UUID.randomUUID(), deliveryId, senderId, amount,
                status.name()) == 1;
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
