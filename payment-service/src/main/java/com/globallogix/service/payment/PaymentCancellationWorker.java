package com.globallogix.service.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentCancellationWorker {
    private final PaymentTransactions transactions;
    private final long recheckDelaySeconds;

    public PaymentCancellationWorker(PaymentTransactions transactions,
                                     @Value("${payment.cancellation.recheck-delay-seconds}") long recheckDelaySeconds) {
        this.transactions = transactions;
        this.recheckDelaySeconds = recheckDelaySeconds;
    }

    @Scheduled(fixedDelayString = "${payment.cancellation.poll-interval-ms}",
            initialDelayString = "${payment.cancellation.poll-interval-ms}")
    public void checkNext() {
        transactions.retryPendingCancellation(recheckDelaySeconds);
    }
}
