package com.biddingagency.domain.document;

import lombok.Getter;

import java.util.List;

/**
 * 붙임을 잇지 못해 문서 파일을 내지 않을 때 (CR-173 2회차, BIZ-137).
 * 빈자리를 남긴 파일을 내지 않고 어느 붙임인지(파일 이름과 쪽, 사유) 돌려준다.
 */
@Getter
public class DocumentExportException extends RuntimeException {

    public static final String CODE = "EVIDENCE_PAGES_UNAVAILABLE";

    private final List<String> attachments;

    public DocumentExportException(List<String> attachments) {
        super("붙일 고객 서류의 파일이나 쪽을 찾지 못했습니다");
        this.attachments = List.copyOf(attachments);
    }
}
