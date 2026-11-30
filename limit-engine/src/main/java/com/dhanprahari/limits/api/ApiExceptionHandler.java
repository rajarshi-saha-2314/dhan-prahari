package com.dhanprahari.limits.api;

import com.dhanprahari.limits.counters.CounterStoreBusyException;
import com.dhanprahari.limits.counters.CounterStoreUnavailableException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * RFC 7807 ProblemDetail for every error. Extending ResponseEntityExceptionHandler covers Spring MVC's own
 * errors (malformed JSON, unknown enum value, wrong media type) with ProblemDetail bodies too.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Adds {"errors": {field: message}} so callers see every invalid field at once. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        ProblemDetail body = ex.getBody();
        body.setDetail("Request validation failed");
        body.setProperty("errors", errors);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    /** Too many concurrent transactions on one account. Never applied, so retrying is safe. */
    @ExceptionHandler(CounterStoreBusyException.class)
    ProblemDetail counterStoreBusy(CounterStoreBusyException ex) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Too many concurrent transactions for this account; nothing was authorized or counted. Retry shortly.");
        body.setTitle("Counter store busy");
        return body;
    }

    /** Fail closed: no decision and nothing counted. 503 tells the caller it may retry. */
    @ExceptionHandler(CounterStoreUnavailableException.class)
    ProblemDetail counterStoreUnavailable(CounterStoreUnavailableException ex) {
        log.warn("Authorization failed closed: {}", ex.getMessage());
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Limits could not be checked; the transaction was not authorized.");
        body.setTitle("Counter store unavailable");
        return body;
    }
}
