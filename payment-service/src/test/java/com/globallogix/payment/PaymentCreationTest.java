package com.globallogix.payment;

import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentNotificationOutbox;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.PaymentProvider;
import com.globallogix.service.PaymentService;
import com.globallogix.service.YokassaClient;
import com.globallogix.service.YooKassaPaymentApi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
    private PlatformTransactionManager transactionManager;

    @Mock
    private YooKassaPaymentApi paymentApi;

    @InjectMocks
    private PaymentService service;

    @Test
    void replayDoesNotCreateAnotherPaymentOrQueueAnotherLink() {
        stubTransaction();
        var amount = new BigDecimal("350.00");
        var existingPayment = Payment.builder().deliveryId(42L).senderId(7L).amount(amount).build();
        when(payments.findByDeliveryId(42L)).thenReturn(Optional.of(existingPayment));

        service.createPayment(42L, 7L, new BigDecimal("350"));

        verifyNoInteractions(provider, outbox);
    }

    @Test
    void replayWithDifferentAmountIsRejected() {
        var transaction = stubTransaction();
        var existingPayment = Payment.builder().deliveryId(42L).senderId(7L).amount(BigDecimal.TEN).build();
        when(payments.findByDeliveryId(42L)).thenReturn(Optional.of(existingPayment));

        assertThrows(IllegalArgumentException.class, () -> service.createPayment(42L, 7L, BigDecimal.ONE));

        verify(transactionManager).rollback(transaction);
        verifyNoInteractions(provider, outbox);
    }

    @Test
    void firstAttemptSavesPaymentAndOutboxEntryBeforeCommit() {
        var transaction = stubTransaction();
        var confirmation = stubNewPayment();

        service.createPayment(42L, 7L, BigDecimal.TEN);

        var calls = inOrder(payments, provider, outbox, transactionManager);
        calls.verify(payments).lockByDeliveryId(42L);
        calls.verify(payments).findByDeliveryId(42L);
        calls.verify(provider).createPayment("payment:create:42", BigDecimal.TEN, confirmation.description(),
                Map.of("delivery_id", "42", "sender_id", "7"));
        calls.verify(payments).save(any(Payment.class));
        calls.verify(outbox).save(argThat(entry -> entry.getDeliveryId().equals(42L)
                && entry.getSenderId().equals(7L) && entry.getConfirmationUrl().equals(confirmation.confirmationUrl())));
        calls.verify(transactionManager).commit(transaction);
    }

    @Test
    void rollsBackWhenOutboxSaveFails() {
        var transaction = stubTransaction();
        stubNewPayment();
        doThrow(new IllegalStateException("Outbox write failed")).when(outbox).save(any(PaymentNotificationOutbox.class));

        assertThrows(IllegalStateException.class, () -> service.createPayment(42L, 7L, BigDecimal.TEN));

        verify(payments).save(any(Payment.class));
        verify(transactionManager).rollback(transaction);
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

    private SimpleTransactionStatus stubTransaction() {
        var transaction = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(transaction);
        return transaction;
    }

    private PaymentProvider.Confirmation stubNewPayment() {
        var confirmation = new PaymentProvider.Confirmation("external-42", "https://example.test/confirm", "Оплата доставки #42");
        when(provider.createPayment("payment:create:42", BigDecimal.TEN, confirmation.description(),
                Map.of("delivery_id", "42", "sender_id", "7"))).thenReturn(confirmation);
        return confirmation;
    }
}
