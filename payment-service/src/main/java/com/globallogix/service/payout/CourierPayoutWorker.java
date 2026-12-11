package com.globallogix.service.payout;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "payment.payout.enabled", havingValue = "true")
class CourierPayoutWorker {
    private final CourierPayoutTransactions transactions;

    @Scheduled(fixedDelayString = "${payment.payout.poll-interval-ms}",
            initialDelayString = "${payment.payout.poll-interval-ms}")
    public void checkNext() {
        // Фиксируем токен до отправки запроса. При повторе карта и ключ останутся прежними.
        transactions.prepareNext();

        // Подготовка уже закоммичена. Здесь воркер подбирает одну выплату, которую пора обработать.
        transactions.processNext();
    }
}
