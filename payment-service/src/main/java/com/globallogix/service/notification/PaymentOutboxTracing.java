package com.globallogix.service.notification;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class PaymentOutboxTracing {
    private static final String TRACEPARENT = "traceparent";
    private static final String PUBLISH_SPAN_NAME = "payment.outbox.publish";

    private final Tracer tracer;
    private final ObjectProvider<Propagator> propagators;

    public String captureTraceparent() {
        Span current = tracer.currentSpan();
        Propagator propagator = propagators.getIfAvailable();
        if (current == null || propagator == null) {
            return null;
        }

        Map<String, String> headers = new HashMap<>();
        propagator.inject(current.context(), headers, Map::put);
        return headers.get(TRACEPARENT);
    }

    Span startPublishSpan(String traceparent) {
        Propagator propagator = propagators.getIfAvailable();
        if (traceparent == null || propagator == null) {
            return tracer.spanBuilder().name(PUBLISH_SPAN_NAME).start();
        }

        return propagator.extract(traceparent, (value, key) -> TRACEPARENT.equals(key) ? value : null)
                .name(PUBLISH_SPAN_NAME)
                .start();
    }
}
