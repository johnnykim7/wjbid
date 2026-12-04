package com.biddingagency.domain.review;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ProposalReviewExceptionHandler {

    @ExceptionHandler(ProposalReviewException.class)
    public ResponseEntity<Map<String, Object>> handle(ProposalReviewException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", ex.getCode());
        body.put("message", ex.getMessage());
        if (ex.getReason() != null) {
            body.put("reason", ex.getReason().name());
        } else if (ex.getResumeBlocker() != null) {
            body.put("reason", ex.getResumeBlocker());
        }
        if (ex.getRejected() != null) {
            body.put("rejected", ex.getRejected());
        }
        return ResponseEntity.status(ex.getStatus()).body(body);
    }
}
