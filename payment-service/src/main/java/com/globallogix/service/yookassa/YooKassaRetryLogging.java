package com.globallogix.service.yookassa;

import io.github.resilience4j.retry.RetryRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
class YooKassaRetryLogging {

    YooKassaRetryLogging(RetryRegistry retryRegistry) {
        retryRegistry.retry("yookassa").getEventPublisher().onRetry(event ->
                log.warn("Retrying YooKassa HTTP call: retry={}, delayMs={}, reason={}",
                        event.getNumberOfRetryAttempts(),
                        event.getWaitInterval().toMillis(),
                        event.getLastThrowable().getClass().getSimpleName()));
    }
}
