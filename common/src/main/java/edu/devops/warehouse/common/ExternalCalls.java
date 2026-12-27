package edu.devops.warehouse.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.function.Supplier;

/** Synchronous cross-service calls with bounded connect/read timeouts and bounded retries. */
@Component
public class ExternalCalls {
    private static final Logger log = LoggerFactory.getLogger(ExternalCalls.class);
    private final RestClient client;

    public ExternalCalls(RestClient.Builder builder) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(2).toMillis());
        factory.setReadTimeout((int) Duration.ofSeconds(5).toMillis());
        this.client = builder.requestFactory(factory).build();
    }

    public <T> T get(String url, Class<T> responseType) {
        return withRetry("GET " + url, () -> client.get().uri(url)
                .header(CorrelationFilter.HEADER, correlation())
                .retrieve().body(responseType));
    }

    public <T> T post(String url, Object body, Class<T> responseType) {
        return withRetry("POST " + url, () -> client.post().uri(url)
                .header(CorrelationFilter.HEADER, correlation())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().body(responseType));
    }

    private static String correlation() {
        String id = MDC.get(CorrelationFilter.MDC_KEY);
        return id != null ? id : java.util.UUID.randomUUID().toString();
    }

    private <T> T withRetry(String label, Supplier<T> call) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return call.get();
            } catch (ResourceAccessException | HttpServerErrorException ex) {
                last = ex;
                log.warn("Upstream call failed (attempt {}/2): {} -> {}", attempt, label, ex.getMessage());
                if (attempt < 2) {
                    try { Thread.sleep(150L); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        throw last;
    }
}
