package com.biddingagency.domain.samkey;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class SamKeyExceptionHandler {

    @ExceptionHandler(SamKeyException.class)
    public ResponseEntity<Map<String, Object>> handle(SamKeyException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", ex.getError().name());
        body.put("message", ex.getMessage());
        return ResponseEntity.status(ex.getError().status()).body(body);
    }
}
