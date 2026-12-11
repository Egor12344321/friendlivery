package com.globallogix.service.payout;

import com.globallogix.entity.CourierPayout;
import com.globallogix.entity.CourierPayout.Status;
import com.globallogix.repository.CourierPayoutRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "payment.payout.enabled", havingValue = "true")
class CourierPayoutTransactions {
    // ЮKassa хранит ключ 24 часа. Оставляем запас на запрос, который ещё выполняется.
    private static final Duration SUBMISSION_WINDOW = Duration.ofHours(23);

    // Время следующей попытки пишем в БД. Последняя задержка остаётся верхней границей.
    private static final List<Integer> RETRY_DELAYS_SECONDS = List.of(30, 60, 120, 240, 480);

    private final CourierPayoutRepository payouts;
    private final YooKassaPayoutApi api;

    @Transactional
    public void prepareNext() {
        var now = Instant.now();
        var payout = payouts.findReady(now).orElse(null);
        if (payout == null) {
            return;
        }

        // Между выбором выплаты и чтением токена курьер мог отвязать карту.
        var token = payouts.findDestinationToken(payout.getCourierId()).orElse(null);
        if (token == null) {
            return;
        }

        // Запоминаем карту на момент отправки. Курьер может заменить её, пока мы ждём ответа.
        payout.prepareSubmission(token, now);

        log.info("Courier payout prepared: deliveryId={}, courierId={}", payout.getDeliveryId(), payout.getCourierId());
    }

    @Transactional
    public void processNext() {
        var payout = payouts.findDue(Instant.now()).orElse(null);
        if (payout == null) {
            return;
        }

        process(payout);
    }

    private void process(CourierPayout payout) {
        // Ограничение относится к созданию выплаты. Проверять уже выданный ID можно и позже.
        if (payout.getStatus() == Status.SUBMITTING
                && !Instant.now().isBefore(payout.getFirstSubmissionAt().plus(SUBMISSION_WINDOW))) {
            requireReview(payout, "submission_window_expired");
            return;
        }

        try {
            saveResult(payout, requestPayout(payout));
        } catch (HttpClientErrorException.TooManyRequests | HttpServerErrorException | ResourceAccessException failure) {
            // Сохраняем текущий статус. На следующем запуске повторится тот же POST или GET.
            scheduleNext(payout, failure.getClass().getSimpleName());
        } catch (HttpClientErrorException failure) {
            requireReview(payout, "http_" + failure.getStatusCode().value());
        } catch (RestClientException failure) {
            requireReview(payout, failure.getClass().getSimpleName());
        }
    }

    private YooKassaPayoutApi.Response requestPayout(CourierPayout payout) {
        // При PENDING ЮKassa уже выдала ID выплаты, поэтому дальше проверяем статус через GET.
        if (payout.getStatus() == Status.PENDING) {
            return api.get(payout.getExternalId());
        }

        return api.create(payout.getOperationKey(), payout.getPayoutToken(), payout.getAmount(), payout.getDeliveryId());
    }

    private void saveResult(CourierPayout payout, YooKassaPayoutApi.Response response) {
        Status status = providerStatus(response, payout);
        if (status == Status.REVIEW_REQUIRED) {
            requireReview(payout, "unexpected_provider_response");
            return;
        }

        // Только незавершённой выплате назначаем следующую проверку.
        boolean statusChanged = status != payout.getStatus();
        Instant nextAttemptAt = null;
        if (status == Status.PENDING) {
            nextAttemptAt = nextAttempt(payout);
        }

        payout.acceptProviderResult(response.id(), status, nextAttemptAt);

        if (statusChanged) {
            log.info("Courier payout status updated: deliveryId={}, payoutId={}, status={}",
                    payout.getDeliveryId(), payout.getExternalId(), status);
        }
    }

    private Status providerStatus(YooKassaPayoutApi.Response response, CourierPayout payout) {
        if (response == null || response.id() == null || response.id().isBlank() || response.status() == null) {
            return Status.REVIEW_REQUIRED;
        }

        // Ответ GET должен относиться к той же выплате и совпадать с нашей суммой.
        if (payout.getExternalId() != null && !payout.getExternalId().equals(response.id())) {
            return Status.REVIEW_REQUIRED;
        }

        var amount = response.amount();
        if (amount == null || amount.value() == null || !"RUB".equals(amount.currency())
                || payout.getAmount().compareTo(amount.value()) != 0) {
            return Status.REVIEW_REQUIRED;
        }

        return switch (response.status()) {
            case "pending" -> Status.PENDING;
            case "succeeded" -> Status.SUCCEEDED;
            case "canceled" -> Status.FAILED;
            default -> Status.REVIEW_REQUIRED;
        };
    }

    private void scheduleNext(CourierPayout payout, String reason) {
        Instant nextAttemptAt = nextAttempt(payout);
        payout.update(payout.getStatus(), nextAttemptAt);

        log.warn("Courier payout will be checked again: deliveryId={}, status={}, nextAttemptAt={}, reason={}",
                payout.getDeliveryId(), payout.getStatus(), nextAttemptAt, reason);
    }

    private Instant nextAttempt(CourierPayout payout) {
        int delayIndex = Math.min(payout.getAttempts(), RETRY_DELAYS_SECONDS.size() - 1);
        payout.setAttempts(delayIndex + 1);
        return Instant.now().plusSeconds(RETRY_DELAYS_SECONDS.get(delayIndex));
    }

    private void requireReview(CourierPayout payout, String reason) {
        payout.update(Status.REVIEW_REQUIRED, null);
        log.warn("Courier payout requires review: deliveryId={}, payoutId={}, reason={}",
                payout.getDeliveryId(), payout.getExternalId(), reason);
    }
}
