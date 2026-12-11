package io.paysentinel.platform;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> api(ApiException ex) {
        return problem(ex.status, ex.code, ex.getMessage());
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        IllegalArgumentException.class
    })
    ResponseEntity<ProblemDetail> invalid(Exception ex) {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request fields are invalid");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> conflict(Exception ex) {
        return problem(
                HttpStatus.CONFLICT, "CONFLICT", "Operation conflicts with an existing record");
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String message) {
        var body = ProblemDetail.forStatusAndDetail(status, message);
        body.setProperty("code", code);
        body.setProperty("correlationId", CorrelationFilter.current());
        return ResponseEntity.status(status).body(body);
    }
}
