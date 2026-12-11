package com.globallogix.delivery.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.globallogix.delivery.aop.GeoAspect;
import com.globallogix.delivery.client.IpLocationLookup;
import com.globallogix.delivery.client.PickupPaymentClient;
import com.globallogix.delivery.config.GeoAuditConfig;
import com.globallogix.delivery.config.ObjectMapperConfiguration;
import com.globallogix.delivery.controller.DeliveryController;
import com.globallogix.delivery.controller.DeliveryHandoverQrController;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;
import com.globallogix.delivery.exceptions.GlobalExceptionHandler;
import com.globallogix.delivery.exceptions.custom_exceptions.DeliveryNotAvailableException;
import com.globallogix.delivery.kafka.DeliveryEventOutbox;
import com.globallogix.delivery.kafka.events.DeliveryEventDto;
import com.globallogix.delivery.repository.DeliveryOutboxRepository;
import com.globallogix.delivery.repository.DeliveryRepository;
import com.globallogix.delivery.qr.QrPngRenderer;
import com.globallogix.delivery.security.HandoverTokens;
import com.globallogix.delivery.service.DeliveryAssignmentService;
import com.globallogix.delivery.service.DeliveryCreator;
import com.globallogix.delivery.service.DeliveryHandoverService;
import com.globallogix.delivery.service.DeliveryLifecycle;
import com.globallogix.delivery.service.DeliveryQueries;
import com.globallogix.delivery.service.DeliveryQueryService;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.sun.net.httpserver.HttpServer;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.client.RestClient;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DataJpaTest(properties = {
        // Override with a disposable PostgreSQL database to exercise its locking behavior.
        "spring.datasource.url=${DELIVERY_TEST_JDBC_URL:jdbc:h2:mem:delivery_lifecycle;MODE=PostgreSQL;DB_CLOSE_DELAY=-1}",
        "spring.datasource.username=${DELIVERY_TEST_JDBC_USER:sa}",
        "spring.datasource.password=${DELIVERY_TEST_JDBC_PASSWORD:}",
        "spring.datasource.hikari.connection-init-sql=CREATE SCHEMA IF NOT EXISTS delivery_schema",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
}, showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import({DeliveryAssignmentService.class, DeliveryQueryService.class, DeliveryEventOutbox.class, ObjectMapperConfiguration.class,
        GeoAspect.class, GeoAuditConfig.class, DeliveryHandoverService.class, HandoverTokens.class,
        DeliveryLifecycleTest.TestConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DeliveryLifecycleTest {

    private static final long SENDER_ID = 101L;
    private static final long COURIER_ID = 201L;

    @Autowired private DeliveryLifecycle service;
    @Autowired private DeliveryQueries queries;
    @Autowired private DeliveryHandoverService handoverService;
    @Autowired private DeliveryRepository repository;
    @Autowired private DeliveryOutboxRepository outbox;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private DeliveryUpdates deliveryUpdates;

    @MockitoBean private IpLocationLookup ipApiClient;
    @MockitoBean private PickupPaymentClient pickupPaymentClient;

    @DynamicPropertySource
    static void configureDialect(DynamicPropertyRegistry properties) {
        String testUrl = System.getenv("DELIVERY_TEST_JDBC_URL");
        if (testUrl == null || testUrl.startsWith("jdbc:h2:")) {
            properties.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.H2Dialect");
        }
    }

    @AfterEach
    void cleanUp() {
        RequestContextHolder.resetRequestAttributes();
        outbox.deleteAll();
        repository.deleteAll();
    }

    @Test
    void deliveryDetailsRequireAUserWhoParticipatesInTheDelivery() throws Exception {
        Long id = createDelivery(DeliveryStatus.COURIER_FOUND, COURIER_ID).getId();
        var api = handoverApi();

        api.perform(get("/api/deliveries/{id}", id).header("X-User-Id", SENDER_ID))
                .andExpect(status().isOk());
        api.perform(get("/api/deliveries/{id}", id).header("X-User-Id", COURIER_ID))
                .andExpect(status().isOk());
        api.perform(get("/api/deliveries/{id}", id).header("X-User-Id", COURIER_ID + 1))
                .andExpect(status().isForbidden());
        api.perform(get("/api/deliveries/{id}", id))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/deliveries", "/api/deliveries/my"})
    void listsOnlyDeliveriesWhereTheUserIsASenderOrAssignedCourier(String path) throws Exception {
        Long assignedId = createDelivery(DeliveryStatus.COURIER_FOUND, COURIER_ID).getId();
        createDelivery(DeliveryStatus.SEARCHING, null);

        handoverApi().perform(get(path).header("X-User-Id", COURIER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(assignedId));
    }

    @Test
    void availableDeliveriesIncludeMatchingFieldsWithoutParticipantIds() throws Exception {
        createDelivery(DeliveryStatus.SEARCHING, null);

        handoverApi().perform(get("/api/deliveries/available"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].deliveryDeadline").exists())
                .andExpect(jsonPath("$[0].senderId").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].courierId").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].description").doesNotHaveJsonPath());
    }

    @Test
    void issuesTheSenderAPngAndStoresOnlyTheLatestTokenHash() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();
        requestHandoverQr(deliveryId, SENDER_ID).andExpect(status().isOk());
        String oldHash = repository.findById(deliveryId).orElseThrow().getHandoverTokenHash();
        Instant before = Instant.now();

        byte[] png = requestHandoverQr(deliveryId, SENDER_ID)
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();

        String token = readQrToken(png);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        var stored = repository.findById(deliveryId).orElseThrow();

        assertThat(stored.getHandoverTokenHash()).isEqualTo(HexFormat.of().formatHex(hash)).isNotEqualTo(oldHash);
        assertThat(stored.getHandoverTokenExpiresAt()).isBetween(before.plusSeconds(299), Instant.now().plusSeconds(301));
        assertThat(stored.getStatus()).isEqualTo(DeliveryStatus.PICKUP_PENDING);
    }

    @Test
    void rejectsQrIssuanceForSomeoneOtherThanTheSender() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();

        requestHandoverQr(deliveryId, COURIER_ID).andExpect(status().isForbidden());

        assertThat(repository.findById(deliveryId).orElseThrow().getHandoverTokenHash()).isNull();
    }

    @Test
    void rejectsQrIssuanceBeforeTheSenderConfirmsHandover() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.COURIER_FOUND, COURIER_ID).getId();

        requestHandoverQr(deliveryId, SENDER_ID).andExpect(status().isBadRequest());

        assertThat(repository.findById(deliveryId).orElseThrow().getHandoverTokenHash()).isNull();
    }

    @Test
    void acceptsOnlyTheCurrentQrAndConsumesItOnPickup() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();
        String replacedToken = readQrToken(requestHandoverQr(deliveryId, SENDER_ID)
                .andReturn().getResponse().getContentAsByteArray());
        String currentToken = readQrToken(requestHandoverQr(deliveryId, SENDER_ID)
                .andReturn().getResponse().getContentAsByteArray());
        when(pickupPaymentClient.captureForPickup(deliveryId, COURIER_ID)).thenReturn(PickupPaymentClient.Result.CAPTURED);

        scanHandoverQr(deliveryId, replacedToken).andExpect(status().isBadRequest());
        scanHandoverQr(deliveryId, currentToken).andExpect(status().isOk());
        var accepted = repository.findById(deliveryId).orElseThrow();
        assertThat(accepted.getStatus()).isEqualTo(DeliveryStatus.IN_PROGRESS);
        assertThat(accepted.getHandoverTokenHash()).isNull();
        assertThat(accepted.getHandoverTokenExpiresAt()).isNull();
        assertThat(accepted.getCourierAcceptedAt()).isNotNull();

        scanHandoverQr(deliveryId, currentToken).andExpect(status().isOk());
        assertThat(repository.findById(deliveryId).orElseThrow().getCourierAcceptedAt())
                .isEqualTo(accepted.getCourierAcceptedAt());
        verify(pickupPaymentClient).captureForPickup(deliveryId, COURIER_ID);
    }

    @Test
    void firstQrWaitsForCaptureOverThePaymentHttpContract() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();
        String token = readQrToken(requestHandoverQr(deliveryId, SENDER_ID)
                .andReturn().getResponse().getContentAsByteArray());

        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/payments/deliveries/" + deliveryId + "/pickup-capture", exchange -> {
            try (exchange) {
                boolean validRequest = "POST".equals(exchange.getRequestMethod())
                        && ("courierId=" + COURIER_ID).equals(exchange.getRequestURI().getQuery())
                        && "test-pickup-token".equals(exchange.getRequestHeaders().getFirst("X-Payment-Pickup-Token"));
                if (!validRequest) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }

                String result = calls.incrementAndGet() == 1 ? "NEW_LINK_REQUESTED" : "CAPTURED";
                byte[] body = ('"' + result + '"').getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();

        try {
            var client = new PickupPaymentClient(RestClient.builder(),
                    "http://127.0.0.1:" + server.getAddress().getPort(), "test-pickup-token");
            when(pickupPaymentClient.captureForPickup(deliveryId, COURIER_ID))
                    .thenAnswer(call -> client.captureForPickup(deliveryId, COURIER_ID));

            scanHandoverQr(deliveryId, token).andExpect(status().isBadRequest());
            var waiting = repository.findById(deliveryId).orElseThrow();
            assertThat(waiting.getStatus()).isEqualTo(DeliveryStatus.PICKUP_PENDING);
            assertThat(waiting.getHandoverTokenHash()).isNotNull();

            scanHandoverQr(deliveryId, token).andExpect(status().isOk());
            scanHandoverQr(deliveryId, token).andExpect(status().isOk());
            assertThat(repository.findById(deliveryId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.IN_PROGRESS);
            assertThat(calls.get()).isEqualTo(2);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void oldPickupRequestWithoutQrCannotStartDelivery() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();

        handoverApi().perform(post("/api/deliveries/{id}/confirm-pickup", deliveryId).header("X-User-Id", COURIER_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detailedMessage").value("Request body could not be read"));

        assertThat(repository.findById(deliveryId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.PICKUP_PENDING);
        verifyNoInteractions(pickupPaymentClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"token\":null}", "{\"token\":\"\"}", "{\"token\":\"   \"}"})
    void pickupRequestRequiresANonBlankToken(String body) throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();

        handoverApi().perform(post("/api/deliveries/{id}/confirm-pickup", deliveryId)
                        .header("X-User-Id", COURIER_ID).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detailedMessage").value("Validation failed for token"));

        assertThat(repository.findById(deliveryId).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.PICKUP_PENDING);
        verifyNoInteractions(pickupPaymentClient);
    }

    @Test
    void malformedPickupRequestIsRejectedWithoutEchoingTheBody() throws Exception {
        Long deliveryId = createDelivery(DeliveryStatus.PICKUP_PENDING, COURIER_ID).getId();
        String secret = "sample-secret-qr-token";

        var result = handoverApi().perform(post("/api/deliveries/{id}/confirm-pickup", deliveryId)
                        .header("X-User-Id", COURIER_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + secret + "\""))
                .andExpect(status().isBadRequest()).andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(secret);
        verifyNoInteractions(pickupPaymentClient);
    }

    private String readQrToken(byte[] png) throws Exception {
        var image = ImageIO.read(new ByteArrayInputStream(png));
        var bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        // Читаем PNG, сгенерированный тестом целиком, без поиска QR внутри фотографии.
        return new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.PURE_BARCODE, true)).getText();
    }

    private ResultActions requestHandoverQr(Long deliveryId, Long userId) throws Exception {
        return handoverApi().perform(post("/api/deliveries/{id}/handover-qr", deliveryId).header("X-User-Id", userId));
    }

    private ResultActions scanHandoverQr(Long deliveryId, String token) throws Exception {
        return handoverApi().perform(post("/api/deliveries/{id}/confirm-pickup", deliveryId)
                .header("X-User-Id", COURIER_ID).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("token", token))));
    }

    private MockMvc handoverApi() {
        return MockMvcBuilders.standaloneSetup(new DeliveryHandoverQrController(handoverService, new QrPngRenderer()),
                        new DeliveryController(mock(DeliveryCreator.class), queries, service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void concurrentAssignmentsPersistOneCourierAndQueueOneEvent() throws Exception {
        Long id = createDelivery(DeliveryStatus.SEARCHING, null).getId();
        var executor = Executors.newFixedThreadPool(2);
        var attempts = new ArrayList<Future<DeliveryResponse>>();
        var bothUpdating = new CountDownLatch(2);
        deliveryUpdates.watch(bothUpdating);

        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                // Queue both writes before releasing the row so the race is reproducible.
                jdbc.queryForObject("select id from delivery_schema.deliveries where id = ? for update", Long.class, id);
                attempts.add(executor.submit(() -> service.assignToDelivery(COURIER_ID, id)));
                attempts.add(executor.submit(() -> service.assignToDelivery(COURIER_ID + 1, id)));
                try {
                    assertThat(bothUpdating.await(10, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(exception);
                }
            });

            var successes = new ArrayList<DeliveryResponse>();
            var failures = new ArrayList<Throwable>();
            for (Future<DeliveryResponse> attempt : attempts) {
                try {
                    successes.add(attempt.get(10, TimeUnit.SECONDS));
                } catch (ExecutionException exception) {
                    failures.add(exception.getCause());
                }
            }

            assertThat(successes).hasSize(1);
            assertThat(failures).singleElement().isInstanceOf(DeliveryNotAvailableException.class);
            Delivery persisted = repository.findById(id).orElseThrow();
            assertThat(persisted.getStatus()).isEqualTo(DeliveryStatus.COURIER_FOUND);
            assertThat(persisted.getCourierId()).isEqualTo(successes.getFirst().courierId());
            var events = outbox.findAll();
            assertThat(events).singleElement().satisfies(event -> {
                assertThat(event.getDeliveryId()).isEqualTo(id);
                assertThat(event.getTopic()).isEqualTo("delivery.assigned");
            });
            var payload = objectMapper.readValue(events.getFirst().getPayload(), DeliveryEventDto.class);
            assertThat(payload.getCourierId()).isEqualTo(persisted.getCourierId());
        } finally {
            deliveryUpdates.watch(null);
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsDeliveryConfirmationBeforeTheCourierArrives() {
        setRequestHeaders();
        Long id = createDelivery(DeliveryStatus.IN_PROGRESS, COURIER_ID).getId();

        assertThatThrownBy(() -> service.confirmArriveDelivery(id, SENDER_ID))
                .isInstanceOf(DeliveryNotAvailableException.class);

        assertThat(repository.findById(id).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.IN_PROGRESS);
        assertThat(outbox.findAll()).isEmpty();
    }

    @Test
    void confirmsHandoverEvenWhenGeolocationFails() {
        setRequestHeaders();
        Long id = createDelivery(DeliveryStatus.COURIER_FOUND, COURIER_ID).getId();
        when(ipApiClient.getUserLocationByIp("192.0.2.1", Long.toString(SENDER_ID)))
                .thenThrow(new IllegalStateException("Geolocation unavailable"));

        DeliveryResponse result = service.confirmDeliveryBySender(id, SENDER_ID);

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo(id);
        assertThat(result.status()).isEqualTo(DeliveryStatus.PICKUP_PENDING);
        assertThat(repository.findById(id).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.PICKUP_PENDING);
        verify(ipApiClient, timeout(5000)).getUserLocationByIp("192.0.2.1", Long.toString(SENDER_ID));
    }

    @Test
    void rollsBackHandoverAndItsOutboxEventTogether() {
        Long id = createDelivery(DeliveryStatus.COURIER_FOUND, COURIER_ID).getId();

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            service.confirmDeliveryBySender(id, SENDER_ID);
            assertThat(outbox.findAll()).singleElement().satisfies(event -> {
                assertThat(event.getDeliveryId()).isEqualTo(id);
                assertThat(event.getTopic()).isEqualTo("delivery.handover.confirmed");
            });
            transaction.setRollbackOnly();
        });

        assertThat(repository.findById(id).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.COURIER_FOUND);
        assertThat(outbox.findAll()).isEmpty();
    }

    private void setRequestHeaders() {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Client-IP", "192.0.2.1");
        request.addHeader("X-User-Id", Long.toString(SENDER_ID));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private Delivery createDelivery(DeliveryStatus status, Long courierId) {
        LocalDate date = LocalDate.of(2026, 12, 3);
        return repository.saveAndFlush(Delivery.builder()
                .senderId(SENDER_ID)
                .courierId(courierId)
                .status(status)
                .fromAirport("SVO")
                .toAirport("JFK")
                .weight(1.0)
                .desiredDate(date)
                .deliveryDeadline(date.plusDays(2))
                .build());
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAspectJAutoProxy
    @ComponentScan(basePackageClasses = DeliveryEventOutbox.class, useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                    pattern = "com\\.globallogix\\.delivery\\.kafka\\.DeliveryOutboxTracing"))
    static class TestConfig {
        @Bean
        io.micrometer.tracing.Tracer tracer() {
            return io.micrometer.tracing.Tracer.NOOP;
        }

        @Bean
        DeliveryUpdates deliveryUpdates() {
            return new DeliveryUpdates();
        }

        @Bean
        HibernatePropertiesCustomizer registerUpdateInspector(DeliveryUpdates inspector) {
            return properties -> properties.put("hibernate.session_factory.statement_inspector", inspector);
        }
    }

    static class DeliveryUpdates implements StatementInspector {
        private volatile CountDownLatch pendingUpdates;

        void watch(CountDownLatch pendingUpdates) {
            this.pendingUpdates = pendingUpdates;
        }

        @Override
        public String inspect(String sql) {
            CountDownLatch updates = pendingUpdates;
            if (updates != null && sql.toLowerCase(Locale.ROOT).startsWith("update delivery_schema.deliveries ")) {
                updates.countDown();
            }
            return sql;
        }
    }
}
