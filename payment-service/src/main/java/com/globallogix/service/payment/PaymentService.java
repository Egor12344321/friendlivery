package com.globallogix.service.payment;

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
    public PickupPaymentStatus captureForPickup(Long deliveryId, Long courierId) {
        var status = transactions.captureForPickup(deliveryId, courierId);
        log.info("Pickup payment checked: deliveryId={}, courierId={}, status={}", deliveryId, courierId, status);
        return status;
    }

    @Override
    public void captureFunds(Long deliveryId, Long courierId, BigDecimal amount) {
        if (courierId == null) {
            throw new IllegalArgumentException("Courier is required for delivery: " + deliveryId);
        }

        // Для новых доставок здесь только ставим выплату в очередь. Списание уже прошло на первом QR.
        if (transactions.capturePendingPayment(deliveryId, courierId, amount)) {
            log.info("Courier payout queued after delivery: deliveryId={}, courierId={}", deliveryId, courierId);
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
