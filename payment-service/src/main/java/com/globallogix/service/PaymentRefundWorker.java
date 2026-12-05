package com.globallogix.service;

import com.globallogix.entity.PaymentStatus;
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
    private final long recheckDelaySeconds;

    public PaymentRefundWorker(PaymentRepository payments, PaymentProvider provider,
                               @Value("${payment.refund.recheck-delay-seconds}") long recheckDelaySeconds) {
        this.payments = payments;
        this.provider = provider;
        this.recheckDelaySeconds = recheckDelaySeconds;
    }

    @Scheduled(fixedDelayString = "${payment.refund.poll-interval-ms}",
            initialDelayString = "${payment.refund.poll-interval-ms}")
    @Transactional
    public void checkNext() {
        var payment = payments.findNextPendingRefund(Instant.now()).orElse(null);
        if (payment == null) {
            return;
        }

        PaymentStatus status;
        try {
            status = provider.getRefundStatus(payment.getExternalRefundId(), payment.getExternalId(), payment.getAmount());
        } catch (RuntimeException failure) {
            var nextCheck = Instant.now().plusSeconds(recheckDelaySeconds);
            payment.setNextRefundCheckAt(nextCheck);
            log.warn("Refund check failed: deliveryId={}, refundId={}, nextCheckAt={}, errorType={}",
                    payment.getDeliveryId(), payment.getExternalRefundId(), nextCheck, failure.getClass().getSimpleName());
            return;
        }

        payment.setStatus(status);
        if (status == PaymentStatus.REFUND_PENDING) {
            var nextCheck = Instant.now().plusSeconds(recheckDelaySeconds);
            payment.setNextRefundCheckAt(nextCheck);
            log.debug("Refund still pending: deliveryId={}, refundId={}, nextCheckAt={}",
                    payment.getDeliveryId(), payment.getExternalRefundId(), nextCheck);
        } else {
            payment.setNextRefundCheckAt(null);
            log.info("Refund completed with status: deliveryId={}, refundId={}, status={}",
                    payment.getDeliveryId(), payment.getExternalRefundId(), status);
        }
    }
}
