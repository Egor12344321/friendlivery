package com.globallogix.service;

import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService implements PaymentOperations {
    private final PaymentProvider paymentProvider;
    private final PaymentRepository paymentRepository;
    private final PaymentTransactions transactions;

    @Override
    public void createPayment(Long deliveryId, Long senderId, BigDecimal amount) {
        if (transactions.createPaymentIfMissing(deliveryId, senderId, amount)) {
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

        // Commit the capture before attempting payout so a failed payout can be retried separately.
        if (transactions.capturePendingPayment(deliveryId, courierId, amount)) {
            log.info("Payment captured: deliveryId={}", deliveryId);
        }

        if (transactions.payCourierIfNeeded(deliveryId, courierId, amount)) {
            log.info("Courier payout completed: deliveryId={}, courierId={}", deliveryId, courierId);
        }
    }

    @Override
    public void refundFunds(Long deliveryId, Long senderId, BigDecimal amount) {
        PaymentStatus newStatus = transactions.cancelOrRefundPayment(deliveryId, senderId, amount);
        if (newStatus != null) {
            log.info("Payment status updated: deliveryId={}, status={}", deliveryId, newStatus);
        }
    }
}
