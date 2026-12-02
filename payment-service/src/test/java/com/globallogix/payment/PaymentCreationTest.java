package com.globallogix.payment;

import com.globallogix.entity.Payment;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.PaymentNotificationPublisher;
import com.globallogix.service.PaymentProvider;
import com.globallogix.service.PaymentService;
import com.globallogix.service.YokassaClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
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
    private PaymentNotificationPublisher notifications;

    @InjectMocks
    private PaymentService service;

    @Test
    void replayDoesNotCreateAnotherPaymentOrPublishAnotherLink() {
        var amount = new BigDecimal("350.00");
        var existingPayment = Payment.builder().deliveryId(42L).senderId(7L).amount(amount).build();
        when(payments.findByDeliveryId(42L)).thenReturn(Optional.of(existingPayment));

        service.createPayment(42L, 7L, new BigDecimal("350"));

        verifyNoInteractions(provider, notifications);
    }

    @Test
    void replayWithDifferentAmountIsRejected() {
        var existingPayment = Payment.builder().deliveryId(42L).senderId(7L).amount(BigDecimal.TEN).build();
        when(payments.findByDeliveryId(42L)).thenReturn(Optional.of(existingPayment));

        assertThrows(IllegalArgumentException.class, () -> service.createPayment(42L, 7L, BigDecimal.ONE));

        verifyNoInteractions(provider, notifications);
    }

    @Test
    void firstAttemptSavesPaymentAndPublishesItsLinkAfterCommit() {
        var metadata = Map.of("delivery_id", "42", "sender_id", "7");
        var confirmation = new PaymentProvider.Confirmation("external-42", "https://example.test/confirm", "Оплата доставки #42");
        when(payments.findByDeliveryId(42L)).thenReturn(Optional.empty());
        when(provider.createPayment("payment:create:42", BigDecimal.TEN, confirmation.description(), metadata))
                .thenReturn(confirmation);

        TransactionSynchronizationManager.initSynchronization();
        try {
            service.createPayment(42L, 7L, BigDecimal.TEN);

            var calls = inOrder(payments, provider);
            calls.verify(payments).lockPaymentCreation(42L);
            calls.verify(payments).findByDeliveryId(42L);
            calls.verify(provider).createPayment("payment:create:42", BigDecimal.TEN, confirmation.description(), metadata);
            calls.verify(payments).save(any(Payment.class));
            verifyNoInteractions(notifications);

            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());

            verify(notifications).publishPaymentLink(7L, confirmation.confirmationUrl(), 42L);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void simulatedProviderReturnsTheSameConfirmationForTheSameOperationKey() {
        var stub = new YokassaClient();
        var first = stub.createPayment("payment:create:42", BigDecimal.TEN, "Payment", Map.of());
        var replay = stub.createPayment("payment:create:42", BigDecimal.TEN, "Payment", Map.of());
        var other = stub.createPayment("payment:create:43", BigDecimal.TEN, "Payment", Map.of());

        assertEquals(first, replay);
        assertNotEquals(first.id(), other.id());
    }
}
