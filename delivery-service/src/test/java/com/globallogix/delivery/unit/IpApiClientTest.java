package com.globallogix.delivery.unit;

import com.globallogix.delivery.client.IpApiClient;
import com.globallogix.delivery.client.IpApiResponse;
import com.globallogix.delivery.client.IpLocationLookup;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IpApiClientTest {

    private final RestTemplate http = mock(RestTemplate.class);
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(IpApiClient.class)
            .withBean(RestTemplate.class, () -> http);

    @Test
    void makesNoExternalRequestByDefault() {
        context.run(app -> {
            assertThat(app.getBean(IpLocationLookup.class).getUserLocationByIp("192.0.2.1", "42")).isEmpty();
            verifyNoInteractions(http);
        });
    }

    @Test
    void skipsMissingAndUnknownIpWhenEnabled() {
        context.withPropertyValues("delivery.ip-api.enabled=true").run(app -> {
            IpLocationLookup lookup = app.getBean(IpLocationLookup.class);
            assertThat(lookup.getUserLocationByIp(null, "42")).isEmpty();
            assertThat(lookup.getUserLocationByIp("UNKNOWN", "42")).isEmpty();
            verifyNoInteractions(http);
        });
    }

    @Test
    void looksUpAnIpWhenEnabled() {
        IpApiResponse response = new IpApiResponse();
        response.setStatus("success");
        when(http.getForObject(anyString(), eq(IpApiResponse.class))).thenReturn(response);

        context.withPropertyValues("delivery.ip-api.enabled=true").run(app -> {
            assertThat(app.getBean(IpLocationLookup.class).getUserLocationByIp("192.0.2.1", "42"))
                    .contains(response);
            verify(http).getForObject(anyString(), eq(IpApiResponse.class));
        });
    }
}
