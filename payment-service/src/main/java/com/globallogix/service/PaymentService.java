package com.globallogix.service;


import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;


@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService implements PaymentOperations {
    private final PaymentProvider paymentProvider;
    private final PaymentRepository paymentRepository;
    private final PaymentNotificationPublisher notificationPublisher;

    @Override
    public void createPayment(Long deliveryId, Long senderId, BigDecimal amount) {
        log.info("Creating payment");

        try{
            PaymentProvider.Confirmation response = paymentProvider.createPayment(amount,
                    "Оплата доставки #" + deliveryId,
                    Map.of("delivery_id", deliveryId.toString(), "sender_id", deliveryId.toString()));
            Payment payment = Payment.builder()
                    .deliveryId(deliveryId)
                    .senderId(senderId)
                    .amount(amount)
                    .status(PaymentStatus.PENDING)
                    .externalId(response.id())
                    .confirmationUrl(response.confirmationUrl())
                    .description(response.description())
                    .build();

            paymentRepository.save(payment);
            log.info("Payment saved successfully");
            notificationPublisher.publishPaymentLink(senderId, response.confirmationUrl(), deliveryId);
        } catch (Exception e){
            log.error("Failed to create payment for delivery: {}", deliveryId);
        }
    }


    @Override
    public void captureFunds(Long deliveryId, Long courierId, BigDecimal amount) {
        try {
            log.info("Capturing funds for delivery: {}, courier: {}, amount: {}",
                    deliveryId, courierId, amount);

            Payment payment = paymentRepository.findByDeliveryId(deliveryId)
                    .orElseThrow(() -> new RuntimeException("Payment not found for delivery: " + deliveryId));

            if (payment.getStatus() != PaymentStatus.PENDING) {
                throw new RuntimeException("Payment is not in PENDING status for delivery: " + deliveryId);
            }

            paymentProvider.capturePayment(payment.getExternalId(), amount);

            payment.setStatus(PaymentStatus.CAPTURED);
            paymentRepository.save(payment);

            payoutToCourier(courierId, amount);

            log.info("Funds captured successfully for delivery: {}", deliveryId);

        } catch (Exception e) {
            log.error("Failed to capture funds for delivery: {}", deliveryId, e);
        }
    }


    @Override
    public void refundFunds(Long deliveryId, BigDecimal amount) {
        try {
            log.info("Refunding funds for delivery: {}", deliveryId);

            Payment payment = paymentRepository.findByDeliveryId(deliveryId)
                    .orElseThrow(() -> new RuntimeException("Payment not found for delivery: " + deliveryId));

            if (payment.getStatus() == PaymentStatus.PENDING) {
                paymentProvider.cancelPayment(payment.getExternalId());
                payment.setStatus(PaymentStatus.CANCELLED);
                paymentRepository.save(payment);
                log.info("Payment cancelled for delivery: {}", deliveryId);
            }
            else if (payment.getStatus() == PaymentStatus.CAPTURED) {
                paymentProvider.refundPayment(payment.getExternalId(), amount);
                payment.setStatus(PaymentStatus.REFUNDED);
                paymentRepository.save(payment);
                log.info("Payment refunded for delivery: {}", deliveryId);
            }

        } catch (Exception e) {
            log.error("Failed to refund funds for delivery: {}", deliveryId, e);
        }
    }


    private void payoutToCourier(Long courierId, BigDecimal amount) {
        try {
            BigDecimal courierAmount = amount.multiply(BigDecimal.valueOf(0.8));

            paymentProvider.payoutToCourier(courierId, courierAmount);

            log.info("Paid out to courier: {}, amount: {}", courierId, courierAmount);

        } catch (Exception e) {
            log.error("Failed to payout to courier: {}", courierId, e);
        }
    }
}
