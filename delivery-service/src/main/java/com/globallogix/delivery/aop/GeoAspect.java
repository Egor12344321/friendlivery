package com.globallogix.delivery.aop;


import com.globallogix.delivery.client.IpLocationLookup;
import com.globallogix.delivery.client.IpApiResponse;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.repository.UserLocationsRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1)
@Slf4j
public class GeoAspect {

    private final IpLocationLookup client;
    private final UserLocationsRepository userLocationsRepository;
    private final Executor geoAuditExecutor;

    public GeoAspect(IpLocationLookup client, UserLocationsRepository userLocationsRepository,
                     @Qualifier("geoAuditExecutor") Executor geoAuditExecutor) {
        this.client = client;
        this.userLocationsRepository = userLocationsRepository;
        this.geoAuditExecutor = geoAuditExecutor;
    }

    @AfterReturning(pointcut = "@annotation(com.globallogix.delivery.annotations.GeoAudit)", returning = "delivery")
    public void auditConfirmation(JoinPoint action, DeliveryResponse delivery) {
        log.info("Delivery action={} deliveryId={} status={}",
                action.getSignature().getName(), delivery.id(), delivery.status());

        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return;
        }
        HttpServletRequest request = attributes.getRequest();
        String ip = request.getHeader("X-Client-IP");
        String userId = request.getHeader("X-User-Id");
        if (!StringUtils.hasText(ip) || !StringUtils.hasText(userId)) {
            return;
        }

        try {
            geoAuditExecutor.execute(() -> recordLocation(delivery.id(), ip, userId));
        } catch (RejectedExecutionException error) {
            log.warn("Geolocation scheduling failed for deliveryId={}", delivery.id(), error);
        }
    }

    private void recordLocation(Long deliveryId, String ip, String userId) {
        try {
            client.getUserLocationByIp(ip, userId)
                    .map(IpApiResponse::mapFromResponseToEntity)
                    .ifPresent(userLocationsRepository::save);
        } catch (RuntimeException error) {
            log.warn("Geolocation failed for deliveryId={}", deliveryId, error);
        }
    }
}
