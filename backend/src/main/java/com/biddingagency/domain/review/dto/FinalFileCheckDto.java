package com.biddingagency.domain.review.dto;

import com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person;
import com.biddingagency.domain.review.entity.FinalCheckStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 최종 파일 검사 응답 (CR-174, BIZ-148) */
public final class FinalFileCheckDto {

    private FinalFileCheckDto() {
    }

    /** stale 은 마지막 검사의 입력 지문과 지금 지문이 다를 때 참이다. files 는 result_json 의 files 그대로다 */
    public record View(UUID finalCheckId, FinalCheckStatus status, Person checkedBy, LocalDateTime checkedAt,
                       boolean stale, String failureReason, List<Map<String, Object>> files) {
    }
}
