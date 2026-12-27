package edu.devops.warehouse.common;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;

@RestControllerAdvice
public class ApiErrors {
    public record ErrorBody(Instant timestamp, int status, String error, String message, String correlationId) {}

    public static class Conflict extends RuntimeException {
        public Conflict(String message) { super(message); }
    }

    @ExceptionHandler(Conflict.class)
    public ResponseEntity<ErrorBody> conflict(Conflict ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler({IllegalArgumentException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<ErrorBody> badRequest(Exception ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ErrorBody> notFound(NoSuchElementException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler({ResourceAccessException.class, HttpClientErrorException.class})
    public ResponseEntity<ErrorBody> upstream(Exception ex) {
        return build(HttpStatus.BAD_GATEWAY, "Upstream service unavailable: " + ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorBody> other(Exception ex) {
        return build(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
    }

    private ResponseEntity<ErrorBody> build(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ErrorBody(
                Instant.now(), status.value(), status.getReasonPhrase(), message,
                MDC.get(CorrelationFilter.MDC_KEY)));
    }
}
