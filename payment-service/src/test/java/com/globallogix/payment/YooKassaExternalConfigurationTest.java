package com.globallogix.payment;

import com.globallogix.service.yookassa.YokassaClient;
import com.globallogix.service.yookassa.YooKassaPaymentApi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class YooKassaExternalConfigurationTest {
    @Test
    void createsPaymentUsingSettingsFromAnExternalPropertiesFile(@TempDir Path tempDir) throws IOException {
        var properties = Files.writeString(tempDir.resolve("payments.properties"), """
                yookassa.base-url=https://payments.example.test
                yookassa.shop-id=shop
                yookassa.secret-key=secret
                yookassa.return-url=https://friendlivery.example.test/return
                """);
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://payments.example.test/v3/payments"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic c2hvcDpzZWNyZXQ="))
                .andExpect(jsonPath("$.confirmation.return_url").value("https://friendlivery.example.test/return"))
                .andRespond(withSuccess("""
                        {"id":"external-42","status":"pending",
                         "confirmation":{"confirmation_url":"https://payments.example.test/confirm"}}
                        """, MediaType.APPLICATION_JSON));

        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.additional-location=" + properties.toUri())
                .withBean(RestClient.Builder.class, () -> builder)
                .withUserConfiguration(YooKassaPaymentApi.class, YokassaClient.class)
                .run(context -> {
                    var client = context.getBean(YokassaClient.class);
                    var payment = client.createPayment("payment:create:42", BigDecimal.TEN, "Delivery", Map.of());
                    assertEquals("external-42", payment.id());
                    server.verify();
                });
    }
}
