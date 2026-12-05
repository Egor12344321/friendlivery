package com.globallogix.gateway.config;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.handler.TracingObservationHandler.TracingContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.actuate.autoconfigure.observation.ObservationRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;

@Configuration(proxyBeanMethods = false)
@Slf4j
public class RequestTraceLoggingConfig {
    @Bean
    ObservationRegistryCustomizer<ObservationRegistry> logIncomingRequestTrace() {
        // The customizer registers this handler after Spring Boot's tracing handlers.
        return registry -> registry.observationConfig().observationHandler(new RequestTraceLogger());
    }

    private static class RequestTraceLogger implements ObservationHandler<ServerRequestObservationContext> {
        @Override
        public boolean supportsContext(Observation.Context context) {
            return context instanceof ServerRequestObservationContext;
        }

        @Override
        public void onStart(ServerRequestObservationContext context) {
            TracingContext tracing = context.get(TracingContext.class);
            if (tracing != null && tracing.getSpan() != null) {
                TraceContext trace = tracing.getSpan().context();
                log.info("Gateway request received: method={}, traceId={}, spanId={}",
                        context.getCarrier().getMethod(), trace.traceId(), trace.spanId());
            }
        }
    }
}
