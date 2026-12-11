package com.globallogix.service.payment;

import com.globallogix.entity.CourierPayout;
import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.CourierPayoutRepository;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.notification.PaymentOutboxTracing;
import com.globallogix.service.payment.PaymentOperations.PickupPaymentStatus;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
public class PaymentTransactions {
    private static final BigDecimal COURIER_SHARE = new BigDecimal("0.8");

    private final PaymentProvider paymentProvider;
    private final PaymentRepository paymentRepository;
    private final PaymentNotificationOutboxRepository notificationOutbox;
    private final PaymentOutboxTracing tracing;
    private final CourierPayoutRepository payouts;

    public boolean createPaymentIfMissing(Long deliveryId, Long senderId, BigDecimal amount) {
        // Уникальная строка по deliveryId защищает создание платежа, пока запрос в ЮKassa ещё выполняется.
        boolean created = insertPayment(deliveryId, senderId, amount, PaymentStatus.PENDING);
        Payment payment = findPaymentWithLock(deliveryId);

        if (!created) {
            if (!payment.getSenderId().equals(senderId)
                    || payment.getAmount().compareTo(amount) != 0) {
                throw new IllegalArgumentException("Payment details differ for delivery: " + deliveryId);
            }
            log.debug("Payment already exists: deliveryId={}", deliveryId);
            return false;
        }

        String confirmationUrl = createProviderPayment(payment, "payment:create:" + deliveryId);
        notificationOutbox.save(new PaymentNotificationOutbox(deliveryId, senderId, confirmationUrl,
                tracing.captureTraceparent(), Instant.now()));
        return true;
    }

    public PickupPaymentStatus captureForPickup(Long deliveryId, Long courierId) {
        var payment = paymentRepository.findByDeliveryIdForUpdate(deliveryId).orElse(null);
        if (payment == null) {
            return PickupPaymentStatus.PAYMENT_REQUIRED;
        }

        if (payment.getStatus() == PaymentStatus.CAPTURED_AT_PICKUP) {
            requireMatchingCourier(payment, courierId);
            return PickupPaymentStatus.CAPTURED;
        }
        if (payment.getStatus() != PaymentStatus.PENDING || payment.getExternalId() == null) {
            return PickupPaymentStatus.PAYMENT_REQUIRED;
        }

        // Повторы сканирования используют один ключ для одного платежа ЮKassa.
        var result = paymentProvider.tryCapturePayment(providerKey("payment:pickup:", payment.getExternalId()),
                payment.getExternalId(), payment.getAmount());

        return switch (result) {
            case CAPTURED -> {
                payment.setStatus(PaymentStatus.CAPTURED_AT_PICKUP);
                payment.setPayoutCourierId(courierId);
                yield PickupPaymentStatus.CAPTURED;
            }
            case AWAITING_PAYMENT -> PickupPaymentStatus.PAYMENT_REQUIRED;
            case CANCELLED -> {
                renewPaymentLink(payment);
                yield PickupPaymentStatus.NEW_LINK_REQUESTED;
            }
        };
    }

    private void renewPaymentLink(Payment payment) {
        // Используем ID отменённого платежа. Повтор создаст ту же замену, даже если коммит БД не прошёл.
        String key = providerKey("payment:renew:", payment.getExternalId());
        String link = createProviderPayment(payment, key);

        Long deliveryId = payment.getDeliveryId();
        var notification = notificationOutbox.findByDeliveryIdForUpdate(deliveryId).orElse(null);
        if (notification == null) {
            notificationOutbox.save(new PaymentNotificationOutbox(deliveryId, payment.getSenderId(), link,
                    tracing.captureTraceparent(), Instant.now()));
        } else {
            notification.queueNewLink(link, tracing.captureTraceparent(), Instant.now());
        }
        log.info("Replacement payment link queued: deliveryId={}", deliveryId);
    }

    private String createProviderPayment(Payment payment, String operationKey) {
        Long deliveryId = payment.getDeliveryId();
        var response = paymentProvider.createPayment(operationKey, payment.getAmount(),
                "Оплата доставки #" + deliveryId,
                Map.of("delivery_id", deliveryId.toString(), "sender_id", payment.getSenderId().toString()));

        payment.setExternalId(response.id());
        payment.setConfirmationUrl(response.confirmationUrl());
        payment.setDescription(response.description());
        return response.confirmationUrl();
    }

    private String providerKey(String prefix, String externalId) {
        return prefix + UUID.nameUUIDFromBytes(externalId.getBytes(StandardCharsets.UTF_8));
    }

    public boolean capturePendingPayment(Long deliveryId, Long courierId, BigDecimal amount) {
        // Если CAPTURED уже сохранён, повтор события увидит его под блокировкой и пропустит списание.
        Payment payment = findPaymentWithLock(deliveryId);

        if (payment.getStatus() == PaymentStatus.CAPTURED_AT_PICKUP) {
            requireMatchingAmount(payment, amount);
            requireMatchingCourier(payment, courierId);
            queuePayout(payment, courierId);
            return true;
        }

        if (payment.getStatus() != PaymentStatus.PENDING) {
            validateRepeatedCapture(payment, courierId, amount);
            log.debug("Skipping capture for non-pending payment: deliveryId={}, status={}",
                    deliveryId, payment.getStatus());
            return false;
        }

        requireMatchingAmount(payment, amount);

        // Старые доставки могли уйти в путь до переноса списания на первый QR.
        String operationKey = "payment:capture:" + deliveryId;
        paymentProvider.capturePayment(operationKey, payment.getExternalId(), payment.getAmount());
        queuePayout(payment, courierId);
        return true;
    }

    private void queuePayout(Payment payment, Long courierId) {
        // Фиксируем CAPTURED и запись выплаты в одной транзакции БД.
        BigDecimal payoutAmount = payment.getAmount().multiply(COURIER_SHARE).setScale(2, RoundingMode.HALF_UP);
        payment.setStatus(PaymentStatus.CAPTURED);
        payment.setPayoutCourierId(courierId);
        payouts.save(new CourierPayout(payment.getDeliveryId(), courierId, payoutAmount,
                payment.getPayoutMode(), Instant.now()));
    }

    private void validateRepeatedCapture(Payment payment, Long courierId, BigDecimal amount) {
        if (payment.getStatus() != PaymentStatus.CAPTURED || payment.getPayoutCourierId() == null) {
            return;
        }

        // Повтор события должен содержать ту же сумму и того же курьера.
        requireMatchingAmount(payment, amount);
        requireMatchingCourier(payment, courierId);
    }

    private void requireMatchingCourier(Payment payment, Long courierId) {
        if (!payment.getPayoutCourierId().equals(courierId)) {
            throw new IllegalArgumentException("Payout courier differs for delivery: " + payment.getDeliveryId());
        }
    }

    private void requireMatchingAmount(Payment payment, BigDecimal amount) {
        if (payment.getAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount differs for delivery: " + payment.getDeliveryId());
        }
    }

    private Payment findPaymentWithLock(Long deliveryId) {
        return paymentRepository.findByDeliveryIdForUpdate(deliveryId)
                .orElseThrow(() -> new IllegalStateException("Payment not found for delivery: " + deliveryId));
    }

    public PaymentStatus cancelOrRefundPayment(Long deliveryId, Long senderId, BigDecimal amount) {
        // Если отмена пришла первой, запись CANCELLED не даст позднему событию создать платёж.
        if (insertPayment(deliveryId, senderId, amount, PaymentStatus.CANCELLED)) {
            log.info("Delivery canceled before payment creation: deliveryId={}", deliveryId);
            return PaymentStatus.CANCELLED;
        }

        Payment payment = findPaymentWithLock(deliveryId);

        if (payment.getStatus() == PaymentStatus.PENDING) {
            return checkCancellation(payment, amount, Instant.now());
        }
        if (payment.getStatus() == PaymentStatus.CAPTURED || payment.getStatus() == PaymentStatus.CAPTURED_AT_PICKUP) {
            return refundCapturedPayment(payment, amount);
        }
        return null;
    }

    public void retryPendingCancellation(long recheckDelaySeconds) {
        var payment = paymentRepository.findNextPendingCancellation(Instant.now()).orElse(null);
        if (payment == null) {
            return;
        }

        checkCancellation(payment, payment.getAmount(), Instant.now().plusSeconds(recheckDelaySeconds));
    }

    private PaymentStatus checkCancellation(Payment payment, BigDecimal amount, Instant nextCheckAt) {
        try {
            return cancelPendingPayment(payment, amount, nextCheckAt);
        } catch (RestClientException | CallNotPermittedException | RequestNotPermitted failure) {
            // Сохраняем отмену при сетевом сбое. Воркер позже сверит состояние платежа.
            log.warn("Payment cancellation deferred: deliveryId={}, errorType={}",
                    payment.getDeliveryId(), failure.getClass().getSimpleName());
            return postponeCancellation(payment, nextCheckAt);
        }
    }

    private PaymentStatus cancelPendingPayment(Payment payment, BigDecimal amount, Instant nextCheckAt) {
        Long deliveryId = payment.getDeliveryId();
        String externalStatus = paymentProvider.getPaymentStatus(payment.getExternalId());
        log.info("YooKassa status before cancellation: deliveryId={}, status={}", deliveryId, externalStatus);

        // ЮKassa могла списать деньги до сбоя локальной транзакции. Тогда нужен возврат.
        if ("succeeded".equals(externalStatus)) {
            PaymentStatus refundStatus = refundCapturedPayment(payment, amount);
            payment.setNextCancellationCheckAt(null);
            return refundStatus;
        }

        // Пока платёж ждёт подтверждения клиента, ЮKassa не примет отмену холда.
        if ("pending".equals(externalStatus)) {
            return postponeCancellation(payment, nextCheckAt);
        }

        if ("waiting_for_capture".equals(externalStatus)) {
            paymentProvider.cancelPayment("payment:cancel:" + deliveryId, payment.getExternalId());
        } else if (!"canceled".equals(externalStatus)) {
            throw new IllegalStateException("YooKassa payment cannot be canceled yet: " + externalStatus);
        }

        payment.setStatus(PaymentStatus.CANCELLED);
        payment.setNextCancellationCheckAt(null);
        return PaymentStatus.CANCELLED;
    }

    private PaymentStatus postponeCancellation(Payment payment, Instant nextCheckAt) {
        payment.setStatus(PaymentStatus.CANCELLATION_PENDING);
        payment.setNextCancellationCheckAt(nextCheckAt);
        return PaymentStatus.CANCELLATION_PENDING;
    }

    private boolean insertPayment(Long deliveryId, Long senderId, BigDecimal amount, PaymentStatus status) {
        return paymentRepository.insertIfMissing("pay_" + UUID.randomUUID(), deliveryId, senderId, amount,
                status.name()) == 1;
    }

    private PaymentStatus refundCapturedPayment(Payment payment, BigDecimal amount) {
        requireMatchingAmount(payment, amount);

        // Блокируем выплату до ответа ЮKassa, чтобы воркер не начал перевод одновременно с возвратом.
        var payout = payouts.findForUpdate(payment.getDeliveryId()).orElse(null);
        var refund = paymentProvider.refundPayment("payment:refund:" + payment.getDeliveryId(),
                payment.getExternalId(), payment.getAmount());

        payment.setExternalRefundId(refund.id());
        payment.setStatus(refund.status());
        if (refund.status() == PaymentStatus.REFUND_PENDING) {
            payment.setNextRefundCheckAt(Instant.now());
        }

        updatePayoutAfterRefund(payout, refund.status());
        return refund.status();
    }

    private void updatePayoutAfterRefund(CourierPayout payout, PaymentStatus refundStatus) {
        if (payout == null || refundStatus == PaymentStatus.REFUND_FAILED) {
            return;
        }

        // Если ответ на POST выплаты потерялся, сначала нужно сверить операцию с ЮKassa.
        if (payout.getStatus() == CourierPayout.Status.SUBMITTING) {
            payout.update(CourierPayout.Status.REVIEW_REQUIRED, null);
            log.warn("Refund requested while courier payout result was unknown: deliveryId={}", payout.getDeliveryId());
            return;
        }

        if (payout.getStatus() == CourierPayout.Status.READY) {
            var status = refundStatus == PaymentStatus.REFUND_PENDING
                    ? CourierPayout.Status.WAITING_FOR_REFUND : CourierPayout.Status.CANCELLED;
            payout.update(status, null);
            log.info("Courier payout updated after refund request: deliveryId={}, status={}", payout.getDeliveryId(), status);
        }
    }
}
