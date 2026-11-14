package com.biddingagency.mcp.tool;

import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.service.SubmissionCheckService;
import com.biddingagency.domain.compliance.service.SubmissionCheckService.LineRow;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.SectionBodyCheck;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.service.ProposalReviewService;
import com.biddingagency.domain.review.service.ProposalReviewService.DocumentSections;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * MCP 도구: 전체 리뷰 (CR-174, BID-DOC-012).
 *
 * - get_review_context   : proposal-review WF 가 건의 문서와 절 목록, 근거, 요구 줄 상태를 받는다
 * - get_review_section   : 같은 WF 가 절 하나의 블록 글과 요구 줄을 읽는다
 * - save_review_findings : 같은 WF 가 리뷰 지적을 저장한다. 저장 대조를 통과한 지적만 쌓인다
 */
@Component
@RequiredArgsConstructor
public class ProposalReviewMcpTool {

    private final ProposalReviewService reviewService;
    private final BidRequestService bidRequestService;
    private final SubmissionCheckService submissionCheckService;
    private final DocumentCompositionService documentCompositionService;
    private final ProposalService proposalService;
    private final ObjectMapper objectMapper;

    public static final List<Map<String, Object>> TOOL_DEFINITIONS = List.of(
        Map.of(
            "name", "get_review_context",
            "description", "전체 리뷰 입력을 조회합니다 (CR-174). 회차가 리뷰 중일 때만 줍니다. " +
                    "evaluationMethod(LPTA, TRADEOFF, UNKNOWN, 리뷰 유형은 같습니다), company(회원 회사 칸), " +
                    "noticeFacts(공고 분석 사실 [{key, value, sourceFile, anchor, page, confidence}]), " +
                    "documents([{documentId, documentType, sections[{sectionId, label, title, formSection, status, blockCount, charCount}]}], 문서 구성 순서, 장 순서, 절 순서), " +
                    "lines([{reqId, text, sectionIds, status}], SHALL 요구 줄마다 그 요구를 맡은 절과 제출 검사 줄 상태)를 줍니다. " +
                    "절 본문은 get_review_section 으로 하나씩 읽으세요. formSection 이 true 인 절은 문서 사이 일치만 보세요. 읽기만 합니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "reviewId", Map.of("type", "string", "description", "리뷰 회차 UUID")
                ),
                "required", List.of("reviewId")
            )
        ),
        Map.of(
            "name", "get_review_section",
            "description", "전체 리뷰에서 절 하나를 읽습니다 (CR-174). " +
                    "sectionId, documentType, title, formSection, blocks([{blockId, blockType, text}], 블록 차례), " +
                    "requirements([{reqId, text, verb, answerForm}], 그 절이 맡은 요구 줄)를 줍니다. " +
                    "지적의 quote 는 여기 text 의 글 그대로 옮기세요. 회차가 리뷰 중이 아니거나 절이 그 회차 입찰 건의 것이 아니면 오류입니다. 읽기만 합니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "reviewId", Map.of("type", "string", "description", "리뷰 회차 UUID"),
                    "sectionId", Map.of("type", "string", "description", "ProposalSection UUID")
                ),
                "required", List.of("reviewId", "sectionId")
            )
        ),
        Map.of(
            "name", "save_review_findings",
            "description", "리뷰 지적을 저장합니다 (CR-174). 여러 번 부를 수 있고 받은 지적을 쌓습니다. 지적이 없으면 빈 목록으로 한 번 부르세요. " +
                    "지적마다 대조합니다: type 은 CONSISTENCY(문서 사이 일치), COMPLIANCE(충실도), READABILITY(헤드라인 구조와 가독성), PROOF(신뢰성), EXPRESSION(읽기를 막는 표현) 가운데 하나, " +
                    "critical 은 true 나 false(요구 누락, 자격에 걸리는 답, 문서 사이에 사실이 갈린 불일치만 true), " +
                    "locations 는 하나 이상이고 자리마다 sectionId(이 입찰 건의 절), blockId(그 절의 블록), quote(그 블록 text 에 그대로 있는 글, 공백 차이는 봐줍니다), " +
                    "problem(문제)과 fixDirection(고칠 방향)은 비지 않고 2000자 이하, basis(근거, 공고 조항이나 사실 key)는 1000자 이하입니다. " +
                    "고칠 방향은 근거 자료 안에서만 내고, 자리표시([Client data required: ...])는 지적하지 마세요. " +
                    "회차가 리뷰 중이 아니면 전부 거부합니다. 응답은 saved(저장한 수), rejected([{index, reasons}], 사유대로 고쳐 그 지적만 다시 저장하세요)입니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "reviewId", Map.of("type", "string", "description", "리뷰 회차 UUID"),
                    "findings", Map.of(
                        "type", "array",
                        "description", "지적 목록. 지적마다 {type, critical, locations[{sectionId, blockId, quote}], problem, fixDirection, basis}"
                    )
                ),
                "required", List.of("reviewId", "findings")
            )
        )
    );

    /** proposal-review WF: 건의 문서와 절 목록, 근거, 요구 줄 상태 */
    @Transactional(readOnly = true)
    public String getReviewContext(Map<String, Object> args) {
        ProposalReview review = reviewService.runningReview(uuid(args.get("reviewId"), "reviewId"));
        BidRequest bidRequest = bidRequestService.findByIdWithDetails(review.getBidRequestId());
        List<DocumentSections> tree = reviewService.documents(bidRequest.getId());

        List<Map<String, Object>> documents = new ArrayList<>();
        Map<String, List<String>> sectionsByRef = new LinkedHashMap<>();
        for (DocumentSections doc : tree) {
            List<Map<String, Object>> sections = new ArrayList<>();
            for (ProposalSection s : doc.sections()) {
                List<String> texts = proposalService.getBlocks(s.getId()).stream()
                        .map(b -> String.join("\n", SectionBodyCheck.lines(b.getContentJson())))
                        .toList();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sectionId", s.getId().toString());
                row.put("label", s.getSubfactorLabel());
                row.put("title", s.getTitle());
                row.put("formSection", s.hasFormSource());
                row.put("status", s.getStatus().name());
                row.put("blockCount", texts.size());
                row.put("charCount", texts.stream().mapToInt(String::length).sum());
                sections.add(row);
                if (s.getRequirementRefs() != null) {
                    s.getRequirementRefs().forEach(ref ->
                            sectionsByRef.computeIfAbsent(ref, r -> new ArrayList<>()).add(s.getId().toString()));
                }
            }
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("documentId", doc.document().getId().toString());
            d.put("documentType", doc.document().getDocumentType().name());
            d.put("sections", sections);
            documents.add(d);
        }

        List<Map<String, Object>> lines = new ArrayList<>();
        for (LineRow line : submissionCheckService.check(bidRequest.getId()).lines()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reqId", line.reqId());
            row.put("text", line.text());
            row.put("sectionIds", sectionsByRef.getOrDefault(line.reqId(), List.of()));
            row.put("status", line.status());
            lines.add(row);
        }

        Notice notice = documentCompositionService.designNotice(bidRequest.getOpportunity().getId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reviewId", review.getId().toString());
        result.put("bidRequestId", bidRequest.getId().toString());
        result.put("evaluationMethod", review.getEvaluationMethod());
        result.put("company", ProposalMcpTool.company(bidRequest.getMember()));
        result.put("noticeFacts", notice != null && notice.getExtractedFactsJson() != null
                ? notice.getExtractedFactsJson() : List.of());
        result.put("documents", documents);
        result.put("lines", lines);
        return toJson(result);
    }

    /** proposal-review WF: 절 하나의 블록 글과 요구 줄 */
    @Transactional(readOnly = true)
    public String getReviewSection(Map<String, Object> args) {
        return toJson(reviewService.reviewSection(uuid(args.get("reviewId"), "reviewId"),
                uuid(args.get("sectionId"), "sectionId")));
    }

    /** proposal-review WF: 리뷰 지적 저장 */
    public String saveReviewFindings(Map<String, Object> args) {
        if (!(args.get("findings") instanceof List<?> list)) {
            throw new IllegalArgumentException("findings 가 배열이 아닙니다");
        }
        return toJson(reviewService.saveFindings(uuid(args.get("reviewId"), "reviewId"), maps(list)));
    }

    private static UUID uuid(Object raw, String name) {
        if (raw == null) throw new IllegalArgumentException(name + " 가 필요합니다");
        try {
            return UUID.fromString(raw.toString());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("UUID 형식이 아닙니다: " + raw);
        }
    }

    /** 객체가 아닌 지적은 빈 객체로 두어 차례를 지키고 대조에서 거부한다 */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(List<?> list) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            rows.add(item instanceof Map ? (Map<String, Object>) item : Map.of());
        }
        return rows;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new RuntimeException("JSON 직렬화 실패: " + e.getMessage(), e);
        }
    }
}
