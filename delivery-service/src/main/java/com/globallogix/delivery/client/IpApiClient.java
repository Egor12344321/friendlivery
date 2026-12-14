package com.globallogix.delivery.client;


import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;

@Component
@Slf4j
public class IpApiClient implements IpLocationLookup {
    private final RestTemplate restTemplate;
    private final boolean enabled;

    public IpApiClient(RestTemplate restTemplate, @Value("${delivery.ip-api.enabled:false}") boolean enabled) {
        this.restTemplate = restTemplate;
        this.enabled = enabled;
    }

    @Override
    public Optional<IpApiResponse> getUserLocationByIp(String ip, String userId){
        // Gateway присылает UNKNOWN, если адрес клиента определить не удалось.
        if (!enabled || !StringUtils.hasText(ip) || "UNKNOWN".equalsIgnoreCase(ip)) {
            return Optional.empty();
        }

        String url = "http://ip-api.com/json/" + ip + "?fields=17035263";
        log.info("Trying to get location by ip with url: {}", url);
        try {
            log.info("Starting request to ip-api");
            IpApiResponse response = restTemplate.getForObject(url, IpApiResponse.class);
            log.info("Got response from ip-api");
            if (response != null && "success".equals(response.getStatus())) {
                log.info("Got success response from ip-api for user: {}", userId);
                return Optional.of(response);
            } else if (response != null && "fail".equals(response.getStatus())){
                log.info("Got fail response from ip-api for user: {}", userId);
                return Optional.of(response);
            }
        } catch (Exception e){
            log.error("Failed to load geodata for the user with id: {}", userId);
        }
        log.info("Response from ip-api is empty");
        return Optional.empty();
    }
}
