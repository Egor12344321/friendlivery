package com.globallogix.service.yookassa;

import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import com.globallogix.dto.YooKassaRefundResponse;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.service.payment.PaymentProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Map;

@Component
@Slf4j
public class YokassaClient implements PaymentProvider {
    private static final String CURRENCY = "RUB";

    private final YooKassaPaymentApi paymentApi;
    private final String returnUrl;

    public YokassaClient(
            YooKassaPaymentApi paymentApi,
            @Value("${yookassa.return-url}") String returnUrl
    ) {
        this.paymentApi = paymentApi;
        this.returnUrl = returnUrl;
    }

    @Override
    public Confirmation createPayment(String operationKey, BigDecimal amount, String description,
                                      Map<String, String> metadata) {
        var request = new YooKassaPaymentRequest(
                new YooKassaPaymentRequest.Amount(amount.setScale(2, RoundingMode.UNNECESSARY), CURRENCY),
                false,
                new YooKassaPaymentRequest.Confirmation("redirect", returnUrl),
                description,
                metadata
        );

        var response = paymentApi.createPayment(operationKey, request);
        var confirmation = response.confirmation();
        if (response.id() == null || response.id().isBlank()
                || confirmation == null || confirmation.confirmationUrl() == null
                || confirmation.confirmationUrl().isBlank()) {
            throw new IllegalStateException("YooKassa did not return a payment ID and confirmation URL");
        }
        return new Confirmation(response.id(), confirmation.confirmationUrl(), description);
    }

    @Override
    public String getPaymentStatus(String paymentId) {
        return paymentApi.getPayment(paymentId).status();
    }

    @Override
    public boolean hasActiveHold(String paymentId, BigDecimal amount) {
        var payment = paymentApi.getPayment(paymentId);
        log.debug("YooKassa hold checked: status={}, expiresAt={}", payment.status(), payment.expiresAt());
        if (!"waiting_for_capture".equals(payment.status()) || payment.expiresAt() == null
                || !payment.expiresAt().isAfter(Instant.now())) {
            return false;
        }
        requireMatchingPayment(payment, paymentId, amount);
        return true;
    }

    @Override
    public void capturePayment(String operationKey, String paymentId, BigDecimal amount) {
        switch (tryCapturePayment(operationKey, paymentId, amount)) {
            case CAPTURED -> { }
            case CANCELLED -> throw new IllegalArgumentException("YooKassa payment was canceled");
            case AWAITING_PAYMENT -> throw new IllegalStateException("YooKassa payment is not ready for capture: pending");
        }
    }

    @Override
    public CaptureResult tryCapturePayment(String operationKey, String paymentId, BigDecimal amount) {
        var payment = paymentApi.getPayment(paymentId);
        return switch (payment.status()) {
            case "succeeded" -> {
                requireMatchingPayment(payment, paymentId, amount);
                yield CaptureResult.CAPTURED;
            }
            case "waiting_for_capture" -> {
                requireMatchingPayment(payment, paymentId, amount);
                var captureAmount = new YooKassaPaymentRequest.Amount(
                        amount.setScale(2, RoundingMode.UNNECESSARY), CURRENCY);
                var captured = paymentApi.capturePayment(operationKey, paymentId, captureAmount);
                if (!"succeeded".equals(captured.status())) {
                    throw new IllegalStateException("YooKassa did not confirm capture: " + captured.status());
                }
                requireMatchingPayment(captured, paymentId, amount);
                yield CaptureResult.CAPTURED;
            }
            case "pending" -> CaptureResult.AWAITING_PAYMENT;
            case "canceled" -> CaptureResult.CANCELLED;
            default -> throw new IllegalStateException("YooKassa payment is not ready for capture: " + payment.status());
        };
    }

    private void requireMatchingPayment(YooKassaPaymentResponse payment, String paymentId, BigDecimal amount) {
        if (!paymentId.equals(payment.id()) || !matchesAmount(payment.amount(), amount)) {
            throw new IllegalStateException("YooKassa returned a different payment ID, amount or currency");
        }
    }

    private boolean matchesAmount(YooKassaPaymentResponse.Amount returned, BigDecimal expected) {
        return returned != null && returned.value() != null
                && CURRENCY.equals(returned.currency()) && expected.compareTo(returned.value()) == 0;
    }

    @Override
    public void cancelPayment(String operationKey, String paymentId) {
        var payment = paymentApi.cancelPayment(operationKey, paymentId);
        log.info("YooKassa cancellation response: operationKey={}, status={}", operationKey, payment.status());
        if (!paymentId.equals(payment.id()) || !"canceled".equals(payment.status())) {
            throw new IllegalStateException("YooKassa did not confirm cancellation of the requested payment");
        }
    }

    @Override
    public Refund refundPayment(String operationKey, String paymentId, BigDecimal amount) {
        var requested = new YooKassaPaymentRequest.Amount(amount.setScale(2, RoundingMode.UNNECESSARY), CURRENCY);
        var refund = paymentApi.createRefund(operationKey, paymentId, requested);
        PaymentStatus status = refundStatus(refund, paymentId, amount);
        log.info("YooKassa refund response: operationKey={}, refundId={}, status={}",
                operationKey, refund.id(), status);
        return new Refund(refund.id(), status);
    }

    @Override
    public PaymentStatus getRefundStatus(String refundId, String paymentId, BigDecimal amount) {
        if (refundId == null || refundId.isBlank()) {
            throw new IllegalArgumentException("YooKassa refund ID is required");
        }
        var refund = paymentApi.getRefund(refundId);
        if (!refundId.equals(refund.id())) {
            throw new IllegalStateException("YooKassa returned a different refund ID");
        }
        return refundStatus(refund, paymentId, amount);
    }

    private PaymentStatus refundStatus(YooKassaRefundResponse refund, String paymentId, BigDecimal amount) {
        if (refund.id() == null || refund.id().isBlank() || !paymentId.equals(refund.paymentId())
                || !matchesAmount(refund.amount(), amount)) {
            throw new IllegalStateException("YooKassa returned a refund for a different payment, amount or currency");
        }
        return switch (refund.status()) {
            case "pending" -> PaymentStatus.REFUND_PENDING;
            case "succeeded" -> PaymentStatus.REFUNDED;
            case "canceled" -> PaymentStatus.REFUND_FAILED;
            default -> throw new IllegalStateException("Unexpected YooKassa refund status: " + refund.status());
        };
    }

}
