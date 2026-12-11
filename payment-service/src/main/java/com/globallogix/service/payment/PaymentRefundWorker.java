package com.globallogix.service.payment;

import com.globallogix.entity.CourierPayout;
import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.CourierPayoutRepository;
import com.globallogix.repository.PaymentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@Slf4j
public class PaymentRefundWorker {
    private final PaymentRepository payments;
    private final PaymentProvider provider;
    private final CourierPayoutRepository payouts;
    private final long recheckDelaySeconds;

    public PaymentRefundWorker(PaymentRepository payments, PaymentProvider provider, CourierPayoutRepository payouts,
                               @Value("${payment.refund.recheck-delay-seconds}") long recheckDelaySeconds) {
        this.payments = payments;
        this.provider = provider;
        this.payouts = payouts;
        this.recheckDelaySeconds = recheckDelaySeconds;
    }

    @Scheduled(fixedDelayString = "${payment.refund.poll-interval-ms}",
            initialDelayString = "${payment.refund.poll-interval-ms}")
    @Transactional
    public void checkNext() {
        // Берём один возврат, у которого подошло время проверки.
        var payment = payments.findNextPendingRefund(Instant.now()).orElse(null);
        if (payment == null) {
            return;
        }

        checkStatus(payment);
    }

    private void checkStatus(Payment payment) {
        PaymentStatus status;
        try {
            status = provider.getRefundStatus(payment.getExternalRefundId(), payment.getExternalId(), payment.getAmount());
        } catch (RuntimeException failure) {
            // При сбое запроса знаем только прошлый статус, поэтому переносим проверку.
            postponeCheck(payment);
            log.warn("Refund check failed: deliveryId={}, refundId={}, nextCheckAt={}, errorType={}",
                    payment.getDeliveryId(), payment.getExternalRefundId(), payment.getNextRefundCheckAt(),
                    failure.getClass().getSimpleName());
            return;
        }

        payment.setStatus(status);
        if (status == PaymentStatus.REFUND_PENDING) {
            postponeCheck(payment);
            log.debug("Refund still pending: deliveryId={}, refundId={}, nextCheckAt={}",
                    payment.getDeliveryId(), payment.getExternalRefundId(), payment.getNextRefundCheckAt());
            return;
        }

        // При итоговом ответе прекращаем опрос и обновляем ожидающую выплату в той же транзакции.
        payment.setNextRefundCheckAt(null);
        settleWaitingPayout(payment.getDeliveryId(), status);

        log.info("Refund completed with status: deliveryId={}, refundId={}, status={}",
                payment.getDeliveryId(), payment.getExternalRefundId(), status);
    }

    private void postponeCheck(Payment payment) {
        payment.setNextRefundCheckAt(Instant.now().plusSeconds(recheckDelaySeconds));
    }

    // Успешный возврат отменяет ожидающую выплату. При отказе ЮKassa она снова готова к отправке.
    private void settleWaitingPayout(Long deliveryId, PaymentStatus refundStatus) {
        var payout = payouts.findForUpdate(deliveryId).orElse(null);
        if (payout == null || payout.getStatus() != CourierPayout.Status.WAITING_FOR_REFUND) {
            return;
        }

        if (refundStatus == PaymentStatus.REFUNDED) {
            payout.update(CourierPayout.Status.CANCELLED, null);
        } else if (refundStatus == PaymentStatus.REFUND_FAILED) {
            payout.update(CourierPayout.Status.READY, Instant.now());
        }

        log.info("Courier payout updated after final refund status: deliveryId={}, status={}", deliveryId, payout.getStatus());
    }
}
