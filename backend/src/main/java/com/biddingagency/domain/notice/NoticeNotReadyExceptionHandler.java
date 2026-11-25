package com.biddingagency.domain.notice;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class NoticeNotReadyExceptionHandler {

    @ExceptionHandler(NoticeNotReadyException.class)
    public ResponseEntity<Map<String, Object>> handle(NoticeNotReadyException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", NoticeNotReadyException.CODE);
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
