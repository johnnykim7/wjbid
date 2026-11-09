package com.biddingagency.domain.strategy;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class WinStrategyExceptionHandler {

    @ExceptionHandler(WinStrategyException.class)
    public ResponseEntity<Map<String, Object>> handle(WinStrategyException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", ex.getCode());
        body.put("message", ex.getMessage());
        if (ex.getReason() != null) {
            body.put("reason", ex.getReason().name());
        }
        if (ex.getApproveBlockers() != null) {
            body.put("approveBlockers", ex.getApproveBlockers().stream().map(Enum::name).toList());
        }
        return ResponseEntity.status(ex.getStatus()).body(body);
    }
}
