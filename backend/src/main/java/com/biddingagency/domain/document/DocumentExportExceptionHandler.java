package com.biddingagency.domain.document;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class DocumentExportExceptionHandler {

    @ExceptionHandler(DocumentExportException.class)
    public ResponseEntity<Map<String, Object>> handle(DocumentExportException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "error", DocumentExportException.CODE,
                "message", ex.getMessage(),
                "attachments", ex.getAttachments()));
    }
}
