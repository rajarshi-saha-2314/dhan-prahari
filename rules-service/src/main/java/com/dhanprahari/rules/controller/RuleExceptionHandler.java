package com.dhanprahari.rules.controller;

import com.dhanprahari.rules.service.RuleConflictException;
import com.dhanprahari.rules.service.RuleNotFoundException;
import com.dhanprahari.rules.service.RuleValidationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** RFC 7807 ProblemDetail for every error. */
@RestControllerAdvice
public class RuleExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(RuleValidationException.class)
    ProblemDetail invalid(RuleValidationException ex) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Rule failed schema validation");
        body.setTitle("Invalid rule");
        body.setProperty("errors", ex.errors());
        return body;
    }

    @ExceptionHandler(RuleNotFoundException.class)
    ProblemDetail notFound(RuleNotFoundException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(RuleConflictException.class)
    ProblemDetail conflict(RuleConflictException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }
}
