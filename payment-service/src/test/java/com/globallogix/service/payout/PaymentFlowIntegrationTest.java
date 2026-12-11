package com.globallogix.service.payout;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.entity.CourierPayout;
import com.globallogix.entity.PaymentStatus;
import com.globallogix.kafka.DeliveryEventDto;
import com.globallogix.kafka.KafkaConsumerConfig;
import com.globallogix.kafka.PaymentKafkaListener;
import com.globallogix.repository.CourierPayoutRepository;
import com.globallogix.repository.PaymentNotificationOutboxRepository;
import com.globallogix.repository.PaymentRepository;
import com.globallogix.service.notification.PaymentNotificationOutboxWorker;
import com.globallogix.service.notification.PaymentNotificationPublisher;
import com.globallogix.service.notification.PaymentOutboxTracing;
import com.globallogix.service.payment.PaymentCancellationWorker;
import com.globallogix.service.payment.PaymentOperations;
import com.globallogix.service.payment.PaymentOperations.PickupPaymentStatus;
import com.globallogix.service.payment.PaymentRefundWorker;
import com.globallogix.service.payment.PaymentService;
import com.globallogix.service.payment.PaymentTransactions;
import com.globallogix.service.yookassa.YokassaClient;
import com.globallogix.service.yookassa.YooKassaPaymentApi;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@EnabledIfSystemProperty(named = "payment.test.jdbc-url", matches = "jdbc:postgresql:.*")
@DataJpaTest(properties = {
        "spring.datasource.url=${payment.test.jdbc-url}",
        "spring.jpa.show-sql=false",
        "payment.outbox.poll-interval-ms=3600000",
        "payment.cancellation.poll-interval-ms=3600000",
        "payment.refund.poll-interval-ms=3600000",
        "payment.payout.poll-interval-ms=3600000",
        "payment.payout.enabled=true",
        "yookassa.base-url=https://example.test",
        "yookassa.shop-id=shop-test",
        "yookassa.secret-key=shop-key-test",
        "yookassa.return-url=https://example.test/return",
        "yookassa.payout.agent-id=gateway-test",
        "yookassa.payout.secret-key=gateway-key-test"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import({PaymentKafkaListener.class, PaymentService.class, PaymentTransactions.class, PaymentOutboxTracing.class,
        PaymentNotificationOutboxWorker.class, PaymentCancellationWorker.class, PaymentRefundWorker.class,
        YokassaClient.class, YooKassaPaymentApi.class, CourierPayoutWorker.class, CourierPayoutTransactions.class,
        YooKassaPayoutApi.class, PaymentFlowIntegrationTest.HttpConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PaymentFlowIntegrationTest {
    private static final String API = "https://example.test/v3";
    private static final String LINK = "https://example.test/confirm";
    private static final BigDecimal AMOUNT = new BigDecimal("100.00");
    private static final long SENDER_ID = 7L;

    @Autowired private PaymentKafkaListener listener;
    @Autowired private PaymentOperations paymentService;
    @Autowired private PaymentRepository payments;
    @Autowired private CourierPayoutRepository payouts;
    @Autowired private PaymentNotificationOutboxRepository outbox;
    @Autowired private PaymentNotificationOutboxWorker notificationsWorker;
    @Autowired private PaymentCancellationWorker cancellationWorker;
    @Autowired private CourierPayoutWorker payoutWorker;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private HttpStub http;
    @MockitoBean private PaymentNotificationPublisher notifications;

    private long deliveryId;
    private long courierId;

    @BeforeEach
    void setUp() {
        deliveryId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        courierId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    }

    @AfterEach
    void cleanUp() {
        http.server().reset();
        payouts.deleteById(deliveryId);
        outbox.findByDeliveryId(deliveryId).ifPresent(outbox::delete);
        payments.findByDeliveryId(deliveryId).ifPresent(payments::delete);
        jdbc.update("DELETE FROM courier_payout_destinations WHERE courier_id = ?", courierId);
    }

    @Test
    void createsPaymentOnceAndPublishesItsLinkFromTheOutbox() {
        expectPaymentCreation();

        listener.handleHandoverConfirmed(event("delivery.handover.confirmed"));
        listener.handleHandoverConfirmed(event("delivery.handover.confirmed"));

        assertThat(payments.findByDeliveryId(deliveryId).orElseThrow().getExternalId()).isEqualTo("pay-test");
        assertThat(outbox.findByDeliveryId(deliveryId).orElseThrow().getPublishedAt()).isNull();

        notificationsWorker.publishNext();
        notificationsWorker.publishNext();

        verify(notifications).publishPaymentLink(SENDER_ID, LINK, deliveryId);
        assertThat(outbox.findByDeliveryId(deliveryId).orElseThrow().getPublishedAt()).isNotNull();
        http.server().verify();
    }

    @Test
    void cancelsLateAuthorizationAndDoesNotSendAnUnpublishedPaymentLink() {
        expectPaymentCreation();
        expectPaymentStatus("pending");
        expectPaymentStatus("waiting_for_capture");
        http.server().expect(requestTo(API + "/payments/pay-test/cancel"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotence-Key", "payment:cancel:" + deliveryId))
                .andRespond(withSuccess(paymentResponse("canceled"), MediaType.APPLICATION_JSON));

        listener.handleHandoverConfirmed(event("delivery.handover.confirmed"));
        listener.handleDeliveryCancelled(event("delivery.cancelled"));

        assertThat(payments.findByDeliveryId(deliveryId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.CANCELLATION_PENDING);
        notificationsWorker.publishNext();
        verifyNoInteractions(notifications);

        cancellationWorker.checkNext();
        listener.handleDeliveryCancelled(event("delivery.cancelled"));

        var payment = payments.findByDeliveryId(deliveryId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(payment.getNextCancellationCheckAt()).isNull();
        assertThat(payouts.findById(deliveryId)).isEmpty();
        http.server().verify();
    }

    @Test
    void replacesAnExpiredHoldAndPublishesTheNewLinkOnce() {
        String newLink = "https://example.test/confirm-new";
        expectPaymentCreation();
        expectPaymentStatus("canceled");
        http.server().expect(requestTo(API + "/payments"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(paymentResponse("pay-renewed", "pending", newLink), MediaType.APPLICATION_JSON));
        http.server().expect(requestTo(API + "/payments/pay-renewed"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(paymentResponse("pay-renewed", "pending", newLink), MediaType.APPLICATION_JSON));

        listener.handleHandoverConfirmed(event("delivery.handover.confirmed"));
        notificationsWorker.publishNext();

        assertThat(paymentService.captureForPickup(deliveryId, courierId)).isEqualTo(PickupPaymentStatus.NEW_LINK_REQUESTED);
        assertThat(paymentService.captureForPickup(deliveryId, courierId)).isEqualTo(PickupPaymentStatus.PAYMENT_REQUIRED);
        assertThat(payments.findByDeliveryId(deliveryId).orElseThrow().getExternalId()).isEqualTo("pay-renewed");
        assertThat(payouts.findById(deliveryId)).isEmpty();

        notificationsWorker.publishNext();
        notificationsWorker.publishNext();
        verify(notifications).publishPaymentLink(SENDER_ID, newLink, deliveryId);
        http.server().verify();
    }

    @Test
    void capturesOnceAndRetriesPayoutWithOriginalCardBeforeCheckingItsStatus() {
        expectPaymentCreation();
        expectPaymentStatus("waiting_for_capture");
        http.server().expect(requestTo(API + "/payments/pay-test/capture"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(paymentResponse("succeeded"), MediaType.APPLICATION_JSON));
        expectPayoutCreation().andRespond(withServiceUnavailable());
        expectPayoutCreation().andRespond(withSuccess(payoutResponse("pending"), MediaType.APPLICATION_JSON));
        http.server().expect(requestTo(API + "/payouts/po-test"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(payoutResponse("succeeded"), MediaType.APPLICATION_JSON));

        listener.handleHandoverConfirmed(event("delivery.handover.confirmed"));
        assertThat(paymentService.captureForPickup(deliveryId, courierId)).isEqualTo(PickupPaymentStatus.CAPTURED);
        assertThat(paymentService.captureForPickup(deliveryId, courierId)).isEqualTo(PickupPaymentStatus.CAPTURED);
        assertThat(payments.findByDeliveryId(deliveryId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.CAPTURED_AT_PICKUP);
        assertThat(payouts.findById(deliveryId)).isEmpty();

        listener.handleDeliveryCompleted(event("delivery.completed"));
        listener.handleDeliveryCompleted(event("delivery.completed"));

        payoutWorker.checkNext();
        assertThat(payouts.findById(deliveryId).orElseThrow().getStatus()).isEqualTo(CourierPayout.Status.READY);

        jdbc.update("INSERT INTO courier_payout_destinations (courier_id, payout_token, last4) VALUES (?, ?, ?)",
                courierId, "original-token", "4477");
        payoutWorker.checkNext();
        assertThat(payouts.findById(deliveryId).orElseThrow().getStatus()).isEqualTo(CourierPayout.Status.SUBMITTING);

        jdbc.update("UPDATE courier_payout_destinations SET payout_token = ? WHERE courier_id = ?", "new-token", courierId);
        makePayoutDue();
        payoutWorker.checkNext();
        assertThat(payouts.findById(deliveryId).orElseThrow().getStatus()).isEqualTo(CourierPayout.Status.PENDING);

        makePayoutDue();
        payoutWorker.checkNext();
        payoutWorker.checkNext();

        var payout = payouts.findById(deliveryId).orElseThrow();
        assertThat(payout.getStatus()).isEqualTo(CourierPayout.Status.SUCCEEDED);
        assertThat(payout.getExternalId()).isEqualTo("po-test");
        assertThat(payout.getPayoutToken()).isNull();
        http.server().verify();
    }

    private ConsumerRecord<String, DeliveryEventDto> event(String topic) {
        String type = switch (topic) {
            case "delivery.handover.confirmed" -> "HANDOVER_CONFIRMED";
            case "delivery.cancelled" -> "DELIVERY_CANCELLED";
            case "delivery.completed" -> "DELIVERY_COMPLETED";
            default -> throw new IllegalArgumentException(topic);
        };

        // Такой JSON публикует delivery-service. Поле deliveryDeadline нужно только другим получателям.
        byte[] body = """
                {"eventType":"%s","deliveryId":%d,"timestamp":"2026-01-02T09:30:00",
                 "senderId":%d,"courierId":%d,"price":%s,"fromAirport":"SVO","toAirport":"LED",
                 "deliveryDeadline":"2026-01-04"}
                """.formatted(type, deliveryId, SENDER_ID, courierId, AMOUNT).getBytes(StandardCharsets.UTF_8);
        var headers = new RecordHeaders().add("__TypeId__",
                "com.globallogix.delivery.kafka.events.DeliveryEventDto".getBytes(StandardCharsets.UTF_8));
        var consumer = (DefaultKafkaConsumerFactory<String, DeliveryEventDto>) new KafkaConsumerConfig()
                .consumerFactory(objectMapper, new KafkaProperties());
        var event = consumer.getValueDeserializer().deserialize(topic, headers, body);
        assertThat(event).isNotNull();
        assertThat(event.getTimestamp()).hasToString("2026-01-02T09:30");
        return new ConsumerRecord<>(topic, 0, 0, Long.toString(deliveryId), event);
    }

    private void expectPaymentCreation() {
        http.server().expect(requestTo(API + "/payments"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotence-Key", "payment:create:" + deliveryId))
                .andRespond(withSuccess(paymentResponse("pending"), MediaType.APPLICATION_JSON));
    }

    private void expectPaymentStatus(String status) {
        http.server().expect(requestTo(API + "/payments/pay-test"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(paymentResponse(status), MediaType.APPLICATION_JSON));
    }

    private org.springframework.test.web.client.ResponseActions expectPayoutCreation() {
        return http.server().expect(requestTo(API + "/payouts"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotence-Key", "payment:payout:" + deliveryId))
                .andExpect(jsonPath("$.payout_token").value("original-token"))
                .andExpect(jsonPath("$.amount.value").value("80.00"));
    }

    private void makePayoutDue() {
        // Переводим часы только для записи теста, чтобы не ждать окончания задержки.
        jdbc.update("UPDATE courier_payouts SET next_attempt_at = now() WHERE delivery_id = ?", deliveryId);
    }

    private static String paymentResponse(String status) {
        return paymentResponse("pay-test", status, LINK);
    }

    private static String paymentResponse(String id, String status, String link) {
        return """
                {"id":"%s","status":"%s","amount":{"value":"100.00","currency":"RUB"},
                 "confirmation":{"confirmation_url":"%s"}}
                """.formatted(id, status, link);
    }

    private static String payoutResponse(String status) {
        return """
                {"id":"po-test","status":"%s","amount":{"value":"80.00","currency":"RUB"}}
                """.formatted(status);
    }

    record HttpStub(RestClient.Builder builder, MockRestServiceServer server) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class HttpConfig {
        @Bean
        HttpStub httpStub() {
            var builder = RestClient.builder();
            return new HttpStub(builder, MockRestServiceServer.bindTo(builder).build());
        }

        @Bean
        RestClient.Builder restClientBuilder(HttpStub http) {
            return http.builder().clone();
        }

        @Bean
        Tracer tracer() {
            return Tracer.NOOP;
        }
    }
}
