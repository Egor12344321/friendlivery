package com.globallogix.payment;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.PaymentService;
import com.globallogix.service.YokassaClient;
import com.globallogix.service.YooKassaPaymentApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class YokassaRefundTest {
    private static final String PAYMENT_URL = "https://api.yookassa.ru/v3/payments/external-42";
    private final PaymentRepository repository = mock(PaymentRepository.class);
    private MockRestServiceServer server;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var api = new YooKassaPaymentApi(builder, "shop", "secret", "https://api.yookassa.ru");
        var client = new YokassaClient(api, "https://example.test/return");
        var transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        service = new PaymentService(client, repository, mock(PaymentNotificationOutboxRepository.class), transactionManager);
    }

    @Test
    void cancelsTheHoldAndRecordsConfirmedCancellation() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("waiting_for_capture");
        server.expect(requestTo(PAYMENT_URL + "/cancel"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic c2hvcDpzZWNyZXQ="))
                .andExpect(header("Idempotence-Key", "payment:cancel:42"))
                .andRespond(withSuccess("""
                        {"id":"external-42","status":"canceled"}
                        """, MediaType.APPLICATION_JSON));

        service.refundFunds(42L, BigDecimal.TEN);

        assertEquals(PaymentStatus.CANCELLED, payment.getStatus());
        server.verify();
    }

    @Test
    void acceptsAnAlreadyCanceledPaymentWithoutAnotherWrite() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("canceled");

        service.refundFunds(42L, BigDecimal.TEN);

        assertEquals(PaymentStatus.CANCELLED, payment.getStatus());
        server.verify();
    }

    @Test
    void keepsPendingStateWhenYooKassaCannotCancelYet() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("pending");

        assertThrows(IllegalStateException.class, () -> service.refundFunds(42L, BigDecimal.TEN));

        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        server.verify();
    }

    @Test
    void refundsPaymentCapturedRemotelyBeforeLocalCommit() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("succeeded");
        expectRefund("succeeded");

        service.refundFunds(42L, BigDecimal.TEN);

        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        server.verify();
    }

    @Test
    void retriesPendingRefundWithTheSameKeyAndWaitsForSuccess() {
        var payment = localPayment(PaymentStatus.CAPTURED);
        expectRefund("pending");
        expectRefund("succeeded");

        assertThrows(IllegalStateException.class, () -> service.refundFunds(42L, BigDecimal.TEN));
        assertEquals(PaymentStatus.CAPTURED, payment.getStatus());
        service.refundFunds(42L, BigDecimal.TEN);
        service.refundFunds(42L, BigDecimal.TEN);

        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        server.verify();
    }

    @Test
    void rejectsRefundForADifferentAmount() {
        var payment = localPayment(PaymentStatus.CAPTURED);

        assertThrows(IllegalArgumentException.class, () -> service.refundFunds(42L, BigDecimal.ONE));

        assertEquals(PaymentStatus.CAPTURED, payment.getStatus());
    }

    @Test
    void acceptsCancellationBeforePaymentCreation() {
        assertDoesNotThrow(() -> service.refundFunds(42L, BigDecimal.TEN));
    }

    private Payment localPayment(PaymentStatus status) {
        var payment = Payment.builder().deliveryId(42L).externalId("external-42")
                .amount(BigDecimal.TEN).status(status).build();
        when(repository.findByDeliveryId(42L)).thenReturn(Optional.of(payment));
        return payment;
    }

    private void expectStatus(String status) {
        server.expect(requestTo(PAYMENT_URL)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"id":"external-42","status":"%s"}
                        """.formatted(status), MediaType.APPLICATION_JSON));
    }

    private void expectRefund(String status) {
        server.expect(requestTo("https://api.yookassa.ru/v3/refunds"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic c2hvcDpzZWNyZXQ="))
                .andExpect(header("Idempotence-Key", "payment:refund:42"))
                .andExpect(content().json("""
                        {"payment_id":"external-42","amount":{"value":"10.00","currency":"RUB"}}
                        """))
                .andRespond(withSuccess("""
                        {"id":"refund-42","payment_id":"external-42","status":"%s",
                         "amount":{"value":"10.00","currency":"RUB"}}
                        """.formatted(status), MediaType.APPLICATION_JSON));
    }
}
