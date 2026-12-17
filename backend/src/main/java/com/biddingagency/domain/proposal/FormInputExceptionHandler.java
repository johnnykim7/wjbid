package com.biddingagency.domain.proposal;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class FormInputExceptionHandler {

    @ExceptionHandler(FormInputException.class)
    public ResponseEntity<Map<String, Object>> handle(FormInputException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", ex.getError().name());
        body.put("message", ex.getMessage());
        body.put("keys", ex.getKeys());
        return ResponseEntity.status(ex.getError().status()).body(body);
    }
}
