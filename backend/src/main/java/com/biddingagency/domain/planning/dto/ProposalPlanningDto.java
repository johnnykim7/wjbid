package com.biddingagency.domain.planning.dto;

import com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.planning.ProposalPlanningException.BlockerReason;
import com.biddingagency.domain.planning.ProposalPlanningException.Reason;
import com.biddingagency.domain.planning.entity.PlanningStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 목차와 절 기획 관리자 응답 (CR-172, T3-2) */
public final class ProposalPlanningDto {

    private ProposalPlanningDto() {
    }

    /** planning 은 회차가 없으면 비어 있다. documents 는 문서 구성의 문서, 만드는 순서 */
    public record Overview(Planning planning, List<Document> documents, boolean confirmable,
                           List<ConfirmBlocker> confirmBlockers, boolean canRerun, List<Reason> rerunBlockers) {
    }

    public record Planning(
            UUID planningId,
            PlanningStatus status,
            String instruction,
            Person startedBy,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            String failureReason,
            Person confirmedBy,
            LocalDateTime confirmedAt,
            String confirmNote
    ) {
    }

    /** documentId 는 아직 문서를 만들지 않았으면 비어 있다 */
    public record Document(UUID documentId, DocumentType documentType, boolean evaluated, List<Chapter> chapters) {
    }

    public record Chapter(UUID chapterId, String factorLabel, String factorTitle, List<Section> sections) {
    }

    public record Section(UUID sectionId, String subfactorLabel, String title, List<String> requirementRefs,
                          Map<String, Object> outline, Map<String, Object> plan, LocalDateTime plannedAt) {
    }

    /** 막는 사유. documentType 은 문서에 걸린 사유만, targets 는 REQ ID, Hot Button id, 절 제목 */
    public record ConfirmBlocker(BlockerReason reason, DocumentType documentType, List<String> targets) {
    }
}
