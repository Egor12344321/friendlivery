package com.globallogix.payment;

import com.globallogix.entity.Payment;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.PaymentService;
import com.globallogix.service.PaymentOutboxTracing;
import com.globallogix.service.PaymentTransactions;
import com.globallogix.service.YokassaClient;
import com.globallogix.service.YooKassaPaymentApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class YokassaCaptureTest {
    private static final String PAYMENT_URL = "https://api.yookassa.ru/v3/payments/external-42";
    private static final String OPERATION_KEY = "payment:capture:42";

    private MockRestServiceServer server;
    private YokassaClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var api = new YooKassaPaymentApi(builder, "shop", "secret", "https://api.yookassa.ru");
        client = new YokassaClient(api, "https://example.test/return");
    }

    @Test
    void capturesAuthorizedPaymentWithStableOperationKey() {
        expectStatus("waiting_for_capture", "10.00");
        expectCapture("succeeded");

        capture();
        server.verify();
    }

    @Test
    void retriesAfterLocalCommitFailsWithoutCapturingAgain() {
        var repository = mock(PaymentRepository.class);
        var manager = mock(PlatformTransactionManager.class);
        var firstAttempt = pendingPayment();
        var retry = pendingPayment();
        when(repository.findByDeliveryIdForUpdate(42L)).thenReturn(Optional.of(firstAttempt)).thenReturn(Optional.of(retry));
        when(manager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        doThrow(new TransactionSystemException("Commit failed")).doNothing().when(manager).commit(any());
        var provider = spy(client);
        doNothing().when(provider).payoutToCourier("payment:payout:42", 15L, new BigDecimal("8.0"));
        var target = new PaymentTransactions(provider, repository, mock(PaymentNotificationOutboxRepository.class),
                mock(PaymentOutboxTracing.class));
        var proxy = new ProxyFactory(target);
        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(interceptor);
        var service = new PaymentService(provider, repository, (PaymentTransactions) proxy.getProxy());

        expectStatus("waiting_for_capture", "10.00");
        expectCapture("succeeded");
        expectStatus("succeeded", "10.00");

        assertThrows(TransactionSystemException.class, () -> service.captureFunds(42L, 15L, BigDecimal.TEN));
        assertEquals(PaymentStatus.PENDING, retry.getStatus());
        service.captureFunds(42L, 15L, BigDecimal.TEN);

        assertEquals(PaymentStatus.CAPTURED, retry.getStatus());
        server.verify();
    }

    @Test
    void rejectsAlreadyCapturedPaymentWithDifferentAmount() {
        expectStatus("succeeded", "9.00");

        assertThrows(IllegalStateException.class, this::capture);
        server.verify();
    }

    @Test
    void waitsForAuthorizationWithoutSendingCapture() {
        expectStatus("pending", "10.00");

        assertThrows(IllegalStateException.class, this::capture);
        server.verify();
    }

    @Test
    void rejectsCanceledPaymentWithoutSendingCapture() {
        expectStatus("canceled", "10.00");

        assertThrows(IllegalArgumentException.class, this::capture);
        server.verify();
    }

    @Test
    void requiresConfirmationOfCapture() {
        expectStatus("waiting_for_capture", "10.00");
        expectCapture("waiting_for_capture");

        assertThrows(IllegalStateException.class, this::capture);
        server.verify();
    }

    private void capture() {
        client.capturePayment(OPERATION_KEY, "external-42", BigDecimal.TEN);
    }

    private static Payment pendingPayment() {
        return Payment.builder().deliveryId(42L).externalId("external-42")
                .amount(BigDecimal.TEN).status(PaymentStatus.PENDING).build();
    }

    private void expectStatus(String status, String amount) {
        server.expect(requestTo(PAYMENT_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(paymentResponse(status, amount), MediaType.APPLICATION_JSON));
    }

    private void expectCapture(String status) {
        server.expect(requestTo(PAYMENT_URL + "/capture"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic c2hvcDpzZWNyZXQ="))
                .andExpect(header("Idempotence-Key", OPERATION_KEY))
                .andExpect(content().json("""
                        {"amount":{"value":"10.00","currency":"RUB"}}
                        """))
                .andRespond(withSuccess(paymentResponse(status, "10.00"), MediaType.APPLICATION_JSON));
    }

    private static String paymentResponse(String status, String amount) {
        return """
                {"id":"external-42","status":"%s","amount":{"value":"%s","currency":"RUB"}}
                """.formatted(status, amount);
    }
}
