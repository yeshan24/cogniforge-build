package com.cogniforge.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gives the browser the reason of a 4xx thrown on purpose (for example "User already exists"),
 * so screens can show it. 5xx answers carry no message. Every other error goes to Spring Boot's
 * /error handler, which is set never to include stack traces, exception names or messages.
 */
@RestControllerAdvice
public class ApiErrorHandler {

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> handle(ResponseStatusException e, HttpServletRequest request) {
        HttpStatusCode status = e.getStatusCode();
        HttpStatus known = HttpStatus.resolve(status.value());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status.value());
        body.put("error", known != null ? known.getReasonPhrase() : "Error");
        body.put("message", status.is4xxClientError() && e.getReason() != null ? e.getReason() : "");
        body.put("path", request.getRequestURI());
        return ResponseEntity.status(status).headers(e.getHeaders()).body(body);
    }
}
