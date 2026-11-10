package com.biddingagency.domain.planning.entity;

import com.biddingagency.domain.compliance.entity.FulfillmentParty;
import com.biddingagency.domain.document.entity.DocumentType;

/**
 * 섹션 기획서 충실도 체크리스트 줄의 답의 형태 (CR-172, BIZ-127).
 * 본문이 그 요구에 무엇으로 답하는지를 정한다. 화면 이름은 서술, 증빙, 양식, 가격, 답하지 않음이다.
 */
public enum AnswerForm {
    NARRATIVE,
    EVIDENCE,
    FORM,
    PRICE,
    NOT_ANSWERED;

    /**
     * 서버가 계산하는 기본값. 가격 요약 문서가 담는 줄은 가격이고, 나머지는 이행 주체로 정한다.
     * 이행 주체를 모르면 고객 제출로 본다(FulfillmentParty.fromAnalysis 와 같은 기준).
     */
    public static AnswerForm defaultFor(String fulfillmentParty, DocumentType documentType) {
        if (documentType == DocumentType.PRICING_SUMMARY) {
            return PRICE;
        }
        return switch (FulfillmentParty.fromAnalysis(fulfillmentParty)) {
            case PLATFORM_GENERATED -> NARRATIVE;
            case SYSTEM_FORM -> FORM;
            case CLIENT_UPLOAD -> EVIDENCE;
        };
    }

    /** 모르는 값이면 null */
    public static AnswerForm parse(Object raw) {
        if (raw == null) {
            return null;
        }
        for (AnswerForm form : values()) {
            if (form.name().equalsIgnoreCase(raw.toString().trim())) {
                return form;
            }
        }
        return null;
    }
}
