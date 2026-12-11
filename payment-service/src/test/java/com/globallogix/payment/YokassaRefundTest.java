package com.globallogix.payment;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.CourierPayoutRepository;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.payment.PaymentRefundWorker;
import com.globallogix.service.payment.PaymentService;
import com.globallogix.service.notification.PaymentOutboxTracing;
import com.globallogix.service.payment.PaymentTransactions;
import com.globallogix.service.yookassa.YokassaClient;
import com.globallogix.service.yookassa.YooKassaPaymentApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

class YokassaRefundTest {
    private static final String PAYMENT_URL = "https://api.yookassa.ru/v3/payments/external-42";
    private final PaymentRepository repository = mock(PaymentRepository.class);
    private MockRestServiceServer server;
    private PaymentService service;
    private PaymentRefundWorker refundWorker;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var api = new YooKassaPaymentApi(builder, "shop", "secret", "https://api.yookassa.ru");
        var client = new YokassaClient(api, "https://example.test/return");
        var payouts = mock(CourierPayoutRepository.class);
        var transactions = new PaymentTransactions(client, repository, mock(PaymentNotificationOutboxRepository.class),
                mock(PaymentOutboxTracing.class), payouts);
        service = new PaymentService(client, repository, transactions);
        refundWorker = new PaymentRefundWorker(repository, client, payouts, 30);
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

        service.refundFunds(42L, 7L, BigDecimal.TEN);

        assertEquals(PaymentStatus.CANCELLED, payment.getStatus());
        server.verify();
    }

    @Test
    void acceptsAnAlreadyCanceledPaymentWithoutAnotherWrite() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("canceled");

        service.refundFunds(42L, 7L, BigDecimal.TEN);

        assertEquals(PaymentStatus.CANCELLED, payment.getStatus());
        server.verify();
    }

    @Test
    void schedulesCancellationWhenYooKassaCannotCancelYet() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("pending");

        service.refundFunds(42L, 7L, BigDecimal.TEN);

        assertEquals(PaymentStatus.CANCELLATION_PENDING, payment.getStatus());
        assertNotNull(payment.getNextCancellationCheckAt());
        server.verify();
    }

    @Test
    void refundsPaymentCapturedRemotelyBeforeLocalCommit() {
        var payment = localPayment(PaymentStatus.PENDING);
        expectStatus("succeeded");
        expectRefund("succeeded");

        service.refundFunds(42L, 7L, BigDecimal.TEN);

        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        server.verify();
    }

    @Test
    void storesThePendingRefundAndChecksItWithoutAnotherPost() {
        var payment = localPayment(PaymentStatus.CAPTURED);
        expectRefund("pending");
        expectRefundLookup().andRespond(refundResponse("succeeded"));
        when(repository.findNextPendingRefund(any())).thenReturn(Optional.of(payment));

        service.refundFunds(42L, 7L, BigDecimal.TEN);
        assertEquals(PaymentStatus.REFUND_PENDING, payment.getStatus());
        assertEquals("refund-42", payment.getExternalRefundId());
        assertNotNull(payment.getNextRefundCheckAt());

        service.refundFunds(42L, 7L, BigDecimal.TEN);
        refundWorker.checkNext();

        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        assertNull(payment.getNextRefundCheckAt());
        server.verify();
    }

    @Test
    void stopsCheckingRefundsCanceledByYooKassa() {
        var payment = localPayment(PaymentStatus.CAPTURED);
        expectRefund("pending");
        expectRefundLookup().andRespond(refundResponse("canceled"));
        when(repository.findNextPendingRefund(any())).thenReturn(Optional.of(payment));

        service.refundFunds(42L, 7L, BigDecimal.TEN);
        refundWorker.checkNext();
        service.refundFunds(42L, 7L, BigDecimal.TEN);

        assertEquals(PaymentStatus.REFUND_FAILED, payment.getStatus());
        assertNull(payment.getNextRefundCheckAt());
        server.verify();
    }

    @Test
    void reschedulesTheCheckAfterATemporaryFailure() {
        var payment = localPayment(PaymentStatus.CAPTURED);
        expectRefund("pending");
        expectRefundLookup().andRespond(withServerError());
        when(repository.findNextPendingRefund(any())).thenReturn(Optional.of(payment));

        service.refundFunds(42L, 7L, BigDecimal.TEN);
        Instant before = Instant.now();
        refundWorker.checkNext();

        assertEquals(PaymentStatus.REFUND_PENDING, payment.getStatus());
        assertFalse(payment.getNextRefundCheckAt().isBefore(before.plusSeconds(30)));
        server.verify();
    }

    @Test
    void rejectsRefundForADifferentAmount() {
        var payment = localPayment(PaymentStatus.CAPTURED);

        assertThrows(IllegalArgumentException.class, () -> service.refundFunds(42L, 7L, BigDecimal.ONE));

        assertEquals(PaymentStatus.CAPTURED, payment.getStatus());
    }

    @Test
    void acceptsCancellationBeforePaymentCreation() {
        when(repository.insertIfMissing(any(), eq(42L),
                eq(7L), eq(BigDecimal.TEN),
                eq("CANCELLED"))).thenReturn(1);
        assertDoesNotThrow(() -> service.refundFunds(42L, 7L, BigDecimal.TEN));
    }

    private Payment localPayment(PaymentStatus status) {
        var payment = Payment.builder().deliveryId(42L).externalId("external-42")
                .amount(BigDecimal.TEN).status(status).build();
        when(repository.findByDeliveryIdForUpdate(42L)).thenReturn(Optional.of(payment));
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
                .andRespond(refundResponse(status));
    }

    private ResponseActions expectRefundLookup() {
        return server.expect(requestTo("https://api.yookassa.ru/v3/refunds/refund-42"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Basic c2hvcDpzZWNyZXQ="));
    }

    private static ResponseCreator refundResponse(String status) {
        return withSuccess("""
                {"id":"refund-42","payment_id":"external-42","status":"%s",
                 "amount":{"value":"10.00","currency":"RUB"}}
                """.formatted(status), MediaType.APPLICATION_JSON);
    }
}
