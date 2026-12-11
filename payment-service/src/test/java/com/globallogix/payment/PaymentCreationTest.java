package com.globallogix.payment;

import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.payment.PaymentProvider;
import com.globallogix.service.notification.PaymentOutboxTracing;
import com.globallogix.service.payment.PaymentTransactions;
import com.globallogix.service.yookassa.YokassaClient;
import com.globallogix.service.yookassa.YooKassaPaymentApi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentCreationTest {

    @Mock
    private PaymentRepository payments;

    @Mock
    private PaymentProvider provider;

    @Mock
    private PaymentNotificationOutboxRepository outbox;

    @Mock
    private PaymentOutboxTracing tracing;

    @Mock
    private YooKassaPaymentApi paymentApi;

    @InjectMocks
    private PaymentTransactions service;

    @Test
    void replayDoesNotCreateAnotherPaymentOrQueueAnotherLink() {
        var amount = new BigDecimal("350.00");
        var existingPayment = Payment.builder().deliveryId(42L).senderId(7L).amount(amount).build();
        when(payments.findByDeliveryIdForUpdate(42L)).thenReturn(Optional.of(existingPayment));

        service.createPaymentIfMissing(42L, 7L, new BigDecimal("350"));

        verifyNoInteractions(provider, outbox);
    }

    @Test
    void replayWithDifferentAmountIsRejected() {
        var existingPayment = Payment.builder().deliveryId(42L).senderId(7L).amount(BigDecimal.TEN).build();
        when(payments.findByDeliveryIdForUpdate(42L)).thenReturn(Optional.of(existingPayment));

        assertThrows(IllegalArgumentException.class, () -> service.createPaymentIfMissing(42L, 7L, BigDecimal.ONE));

        verifyNoInteractions(provider, outbox);
    }

    @Test
    void reservesPaymentBeforeCallingProviderAndQueuesLink() {
        var payment = stubReservedPayment();
        var confirmation = stubNewPayment();

        service.createPaymentIfMissing(42L, 7L, BigDecimal.TEN);

        var calls = inOrder(payments, provider, outbox);
        calls.verify(payments).insertIfMissing(any(), eq(42L), eq(7L), eq(BigDecimal.TEN), eq("PENDING"));
        calls.verify(payments).findByDeliveryIdForUpdate(42L);
        calls.verify(provider).createPayment("payment:create:42", BigDecimal.TEN, confirmation.description(),
                Map.of("delivery_id", "42", "sender_id", "7"));
        calls.verify(outbox).save(argThat(entry -> entry.getDeliveryId().equals(42L)
                && entry.getSenderId().equals(7L) && entry.getConfirmationUrl().equals(confirmation.confirmationUrl())));
        assertEquals(confirmation.id(), payment.getExternalId());
    }

    @Test
    void propagatesOutboxFailureToTheTransaction() {
        stubReservedPayment();
        stubNewPayment();
        doThrow(new IllegalStateException("Outbox write failed")).when(outbox).save(any(PaymentNotificationOutbox.class));

        assertThrows(IllegalStateException.class, () -> service.createPaymentIfMissing(42L, 7L, BigDecimal.TEN));

        verify(outbox).save(any(PaymentNotificationOutbox.class));
    }

    @Test
    void createsTwoStagePaymentAndReturnsProviderConfirmation() {
        var client = new YokassaClient(paymentApi, "https://example.test/return");
        var amount = new BigDecimal("10.00");
        var metadata = Map.of("delivery_id", "42");
        var request = new YooKassaPaymentRequest(
                new YooKassaPaymentRequest.Amount(amount, "RUB"),
                false,
                new YooKassaPaymentRequest.Confirmation("redirect", "https://example.test/return"),
                "Payment",
                metadata
        );
        when(paymentApi.createPayment("payment:create:42", request)).thenReturn(
                new YooKassaPaymentResponse("external-42", "pending",
                        new YooKassaPaymentResponse.Confirmation("https://example.test/confirm"), "Payment",
                        new YooKassaPaymentResponse.Amount(amount, "RUB"), null));

        assertEquals(new PaymentProvider.Confirmation("external-42", "https://example.test/confirm", "Payment"),
                client.createPayment("payment:create:42", BigDecimal.TEN, "Payment", metadata));
    }

    private Payment stubReservedPayment() {
        var payment = Payment.builder().deliveryId(42L).senderId(7L).amount(BigDecimal.TEN).build();
        when(payments.insertIfMissing(any(), eq(42L), eq(7L), eq(BigDecimal.TEN), eq("PENDING"))).thenReturn(1);
        when(payments.findByDeliveryIdForUpdate(42L)).thenReturn(Optional.of(payment));
        return payment;
    }

    private PaymentProvider.Confirmation stubNewPayment() {
        var confirmation = new PaymentProvider.Confirmation("external-42", "https://example.test/confirm", "Оплата доставки #42");
        when(provider.createPayment("payment:create:42", BigDecimal.TEN, confirmation.description(),
                Map.of("delivery_id", "42", "sender_id", "7"))).thenReturn(confirmation);
        return confirmation;
    }
}
