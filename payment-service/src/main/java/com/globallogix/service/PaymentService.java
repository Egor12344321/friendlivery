package com.globallogix.service;


import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentRepository;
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
    private final TransactionTemplate transactions;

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

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                notificationPublisher.publishPaymentLink(senderId, response.confirmationUrl(), deliveryId);
            }
        });
    }


    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void captureFunds(Long deliveryId, Long courierId, BigDecimal amount) {
        if (courierId == null) {
            throw new IllegalArgumentException("Courier is required for delivery: " + deliveryId);
        }
        // Commit the capture before attempting the payout so each phase can be retried independently.
        transactions.executeWithoutResult(transaction -> capturePayment(deliveryId, courierId, amount));
        transactions.executeWithoutResult(transaction -> completePayout(deliveryId, courierId, amount));
    }

    private void capturePayment(Long deliveryId, Long courierId, BigDecimal amount) {
        Payment payment = lockPayment(deliveryId);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return;
        }
        requireMatchingAmount(payment, amount);
        paymentProvider.capturePayment("payment:capture:" + deliveryId, payment.getExternalId(), payment.getAmount());
        payment.setStatus(PaymentStatus.CAPTURED);
        payment.setPayoutCourierId(courierId);
    }

    private void completePayout(Long deliveryId, Long courierId, BigDecimal amount) {
        Payment payment = lockPayment(deliveryId);
        // Legacy captured payments have no recorded payout intent.
        if (payment.getStatus() != PaymentStatus.CAPTURED || payment.getPayoutCourierId() == null) {
            return;
        }
        requireMatchingAmount(payment, amount);
        if (!payment.getPayoutCourierId().equals(courierId)) {
            throw new IllegalArgumentException("Payout courier differs for delivery: " + deliveryId);
        }
        if (payment.isPayoutCompleted()) {
            return;
        }
        paymentProvider.payoutToCourier("payment:payout:" + deliveryId, courierId,
                payment.getAmount().multiply(COURIER_SHARE));
        payment.setPayoutCompleted(true);
    }

    private void requireMatchingAmount(Payment payment, BigDecimal amount) {
        if (payment.getAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount differs for delivery: " + payment.getDeliveryId());
        }
    }

    private Payment lockPayment(Long deliveryId) {
        paymentRepository.lockByDeliveryId(deliveryId);
        return paymentRepository.findByDeliveryId(deliveryId)
                .orElseThrow(() -> new IllegalStateException("Payment not found for delivery: " + deliveryId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void refundFunds(Long deliveryId, BigDecimal amount) {
        try {
            log.info("Refunding funds for delivery: {}", deliveryId);

            Payment payment = lockPayment(deliveryId);

            if (payment.getStatus() == PaymentStatus.PENDING) {
                paymentProvider.cancelPayment(payment.getExternalId());
                payment.setStatus(PaymentStatus.CANCELLED);
                paymentRepository.save(payment);
                log.info("Payment cancelled for delivery: {}", deliveryId);
            }
            else if (payment.getStatus() == PaymentStatus.CAPTURED) {
                paymentProvider.refundPayment(payment.getExternalId(), amount);
                payment.setStatus(PaymentStatus.REFUNDED);
                paymentRepository.save(payment);
                log.info("Payment refunded for delivery: {}", deliveryId);
            }

        } catch (Exception e) {
            log.error("Failed to refund funds for delivery: {}", deliveryId, e);
        }
    }
}
