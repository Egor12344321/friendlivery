package com.globallogix.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "courier_payouts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CourierPayout {
    public enum Status {
        // Запись уже есть. Воркер возьмёт её, когда у курьера появится карта.
        READY,

        // Карта зафиксирована. POST ещё предстоит отправить или его результат пока неизвестен.
        SUBMITTING,

        // ЮKassa приняла выплату и вернула ID. Ждём итоговый статус.
        PENDING,
        SUCCEEDED,
        FAILED,

        // Перевод ещё не запускали. Решение о выплате зависит от результата возврата.
        WAITING_FOR_REFUND,
        CANCELLED,

        // Автоматическая обработка остановлена до ручной сверки.
        REVIEW_REQUIRED
    }

    @Id
    private Long deliveryId;
    private Long courierId;
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private Payment.PayoutMode mode;

    @Enumerated(EnumType.STRING)
    private Status status;

    // Эти данные нужны для повторного POST. После сохранения ID выплаты токен карты удаляем.
    private String operationKey;
    @Column(columnDefinition = "text")
    private String payoutToken;
    private String externalId;

    // По первой дате ограничиваем повторы POST. По второй воркер выбирает готовые записи.
    private Instant firstSubmissionAt;
    private Instant nextAttemptAt;
    @Setter
    private int attempts;

    public CourierPayout(Long deliveryId, Long courierId, BigDecimal amount, Payment.PayoutMode mode, Instant now) {
        this.deliveryId = deliveryId;
        this.courierId = courierId;
        this.amount = amount;
        this.mode = mode;

        this.status = Status.READY;
        this.operationKey = "payment:payout:" + deliveryId;
        this.nextAttemptAt = now;
    }

    public void prepareSubmission(String payoutToken, Instant now) {
        this.payoutToken = payoutToken;
        this.firstSubmissionAt = now;

        this.status = Status.SUBMITTING;
        this.nextAttemptAt = now;
    }

    public void update(Status status, Instant nextAttemptAt) {
        this.status = status;
        this.nextAttemptAt = nextAttemptAt;
    }

    public void acceptProviderResult(String externalId, Status status, Instant nextAttemptAt) {
        this.externalId = externalId;
        this.payoutToken = null;

        update(status, nextAttemptAt);
    }
}
