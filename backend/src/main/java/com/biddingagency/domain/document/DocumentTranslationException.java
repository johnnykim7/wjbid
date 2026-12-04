package com.biddingagency.domain.document;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 한글 번역 시작과 조회가 요청을 받지 못할 때 (CR-215). 화면은 code 로 갈라 안내한다.
 */
@Getter
public class DocumentTranslationException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    private DocumentTranslationException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static DocumentTranslationException notFound() {
        return new DocumentTranslationException(HttpStatus.NOT_FOUND, "DOCUMENT_VERSION_NOT_FOUND",
                "문서나 버전을 찾지 못했습니다.");
    }

    public static DocumentTranslationException alreadyDone() {
        return new DocumentTranslationException(HttpStatus.CONFLICT, "TRANSLATION_ALREADY_DONE",
                "이 버전은 이미 번역했습니다.");
    }

    public static DocumentTranslationException nothingToTranslate() {
        return new DocumentTranslationException(HttpStatus.CONFLICT, "NOTHING_TO_TRANSLATE",
                "번역할 글이 없습니다.");
    }
}
