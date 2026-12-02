package com.globallogix.service;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService implements PaymentOperations {
    private static final BigDecimal COURIER_SHARE = new BigDecimal("0.8");

    private final PaymentProvider paymentProvider;
    private final PaymentRepository paymentRepository;
    private final PaymentNotificationPublisher notificationPublisher;
    private final TransactionTemplate transactionTemplate;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void createPayment(Long deliveryId, Long senderId, BigDecimal amount) {
        // A row lock cannot protect the first request before a payment exists.
        paymentRepository.lockByDeliveryId(deliveryId);
        Payment existingPayment = paymentRepository.findByDeliveryId(deliveryId).orElse(null);
        if (existingPayment != null) {
            if (!existingPayment.getSenderId().equals(senderId) || existingPayment.getAmount().compareTo(amount) != 0) {
                throw new IllegalArgumentException("Payment details differ for delivery: " + deliveryId);
            }
            log.debug("Payment already exists: deliveryId={}", deliveryId);
            return;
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

        afterCommit(() -> {
            log.info("Payment created: deliveryId={}", deliveryId);
            notificationPublisher.publishPaymentLink(senderId, response.confirmationUrl(), deliveryId);
        });
    }


    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void captureFunds(Long deliveryId, Long courierId, BigDecimal amount) {
        if (courierId == null) {
            throw new IllegalArgumentException("Courier is required for delivery: " + deliveryId);
        }
        // Commit the capture before attempting the payout so each phase can be retried independently.
        transactionTemplate.executeWithoutResult(ignored -> capturePendingPayment(deliveryId, courierId, amount));
        transactionTemplate.executeWithoutResult(ignored -> payCourierIfNeeded(deliveryId, courierId, amount));
    }

    private void capturePendingPayment(Long deliveryId, Long courierId, BigDecimal amount) {
        Payment payment = findPaymentWithLock(deliveryId);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.debug("Skipping capture for non-pending payment: deliveryId={}, status={}",
                    deliveryId, payment.getStatus());
            return;
        }
        requireMatchingAmount(payment, amount);
        String operationKey = "payment:capture:" + deliveryId;
        paymentProvider.capturePayment(operationKey, payment.getExternalId(), payment.getAmount());
        payment.setStatus(PaymentStatus.CAPTURED);
        payment.setPayoutCourierId(courierId);
        afterCommit(() -> log.info("Payment captured: deliveryId={}", deliveryId));
    }

    private void payCourierIfNeeded(Long deliveryId, Long courierId, BigDecimal amount) {
        Payment payment = findPaymentWithLock(deliveryId);
        // Legacy captured payments have no recorded payout intent.
        if (payment.getStatus() != PaymentStatus.CAPTURED || payment.getPayoutCourierId() == null) {
            log.debug("No courier payout scheduled: deliveryId={}, status={}", deliveryId, payment.getStatus());
            return;
        }
        requireMatchingAmount(payment, amount);
        if (!payment.getPayoutCourierId().equals(courierId)) {
            throw new IllegalArgumentException("Payout courier differs for delivery: " + deliveryId);
        }
        if (payment.isPayoutCompleted()) {
            log.debug("Courier payout already completed: deliveryId={}", deliveryId);
            return;
        }
        String operationKey = "payment:payout:" + deliveryId;
        BigDecimal payoutAmount = payment.getAmount().multiply(COURIER_SHARE);
        paymentProvider.payoutToCourier(operationKey, courierId, payoutAmount);
        payment.setPayoutCompleted(true);
        afterCommit(() -> log.info("Courier payout completed: deliveryId={}, courierId={}", deliveryId, courierId));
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

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void refundFunds(Long deliveryId, BigDecimal amount) {
        try {
            Payment payment = findPaymentWithLock(deliveryId);

            if (payment.getStatus() == PaymentStatus.PENDING) {
                paymentProvider.cancelPayment(payment.getExternalId());
                payment.setStatus(PaymentStatus.CANCELLED);
                paymentRepository.save(payment);
                afterCommit(() -> log.info("Payment cancelled: deliveryId={}", deliveryId));
            } else if (payment.getStatus() == PaymentStatus.CAPTURED) {
                paymentProvider.refundPayment(payment.getExternalId(), amount);
                payment.setStatus(PaymentStatus.REFUNDED);
                paymentRepository.save(payment);
                afterCommit(() -> log.info("Payment refunded: deliveryId={}", deliveryId));
            }

        } catch (Exception e) {
            log.error("Failed to refund funds for delivery: {}", deliveryId, e);
        }
    }

    private void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
