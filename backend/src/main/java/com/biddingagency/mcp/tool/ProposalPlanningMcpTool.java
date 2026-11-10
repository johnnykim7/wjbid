package com.biddingagency.mcp.tool;

import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.planning.service.ProposalPlanningService;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * MCP 도구: 절 기획 (CR-172, BID-DOC-011).
 *
 * - get_section_plan_input : proposal-section-plan WF 가 절 세 개의 기획 입력을 받는다
 * - save_section_plans     : 같은 WF 가 섹션 기획서를 저장한다. 저장 검사를 통과한 절만 저장된다
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProposalPlanningMcpTool {

    private final BidDocumentService bidDocumentService;
    private final BidRequestService bidRequestService;
    private final ProposalService proposalService;
    private final ComplianceService complianceService;
    private final DocumentReadingService documentReadingService;
    private final DocumentCompositionService documentCompositionService;
    private final WinStrategyService winStrategyService;
    private final ProposalPlanningService planningService;
    private final ObjectMapper objectMapper;

    public static final List<Map<String, Object>> TOOL_DEFINITIONS = List.of(
        Map.of(
            "name", "get_section_plan_input",
            "description", "절 기획(섹션 기획서 작성)에 필요한 입력을 조회합니다 (CR-172). " +
                    "documentType, chapters(장 라벨과 제목, 절마다 sectionId, subfactorLabel, title, scope, minWords, outline(목차 전략표 줄)), " +
                    "targets(sectionIds 의 절마다 requirements(get_section_context 와 같은 꼴, 줄마다 answerFormDefault)와 sourceDocuments(근거 고객 서류)), " +
                    "winStrategy(승인된 수주 전략), priorPlans(같은 문서에서 앞서 저장한 섹션 기획서의 sectionStrategy 와 topic, 겹치지 않게 쓰세요), " +
                    "instruction(다시 기획 지시, 없으면 null), company(회원 회사 칸), noticeSummary(공고문 요약)를 줍니다. " +
                    "sectionIds 에 이 문서의 절이 아닌 id 가 있으면 거부합니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "documentId", Map.of("type", "string", "description", "BidDocument UUID"),
                    "sectionIds", Map.of("type", "array", "description", "기획할 ProposalSection UUID 배열 (장 순서, 절 순서로 세 개까지)")
                ),
                "required", List.of("documentId", "sectionIds")
            )
        ),
        Map.of(
            "name", "save_section_plans",
            "description", "절마다 섹션 기획서를 저장합니다 (CR-172). 절마다 저장 검사를 하고 통과한 절만 저장합니다. " +
                    "검사: checklist 의 reqId 가 그 절의 대응 REQ ID 와 빠짐도 더함도 없이 같다. answerForm 은 NARRATIVE, EVIDENCE, FORM, PRICE, NOT_ANSWERED 가운데 하나이고 " +
                    "answerFormDefault 와 다르면 reason 이 있으며, NOT_ANSWERED 면 reason 과 sourceRef(공고 원문 근거)가 있다. topic.sentence 가 있다. " +
                    "graphic.type 은 AS_IS_TO_BE, VERSUS, PROCESS, TIMELINE, STRUCTURE, PARALLEL, NONE 가운데 하나이고 NONE 이 아니면 title 과 caption(Action Caption)이 있다. " +
                    "mockup 은 1쪽 이상이고 outline.pages 이하다. execution.readingIds 는 그 절의 sourceDocuments 의 readingId 만 쓴다. " +
                    "입찰 건의 지금 기획 회차가 기획 중이 아니면 전부 거부합니다. " +
                    "응답은 saved(저장한 sectionId), rejected([{sectionId, reasons}], 사유대로 고쳐 다시 저장하세요), remaining(이 문서에서 아직 섹션 기획서가 없는 sectionId)입니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "documentId", Map.of("type", "string", "description", "BidDocument UUID"),
                    "plans", Map.ofEntries(
                        Map.entry("type", "array"),
                        Map.entry("description", "절마다 {sectionId, plan}. plan 은 {checklist[{reqId, original, verb, answerForm, reason, sourceRef}], " +
                                "sectionStrategy{what, how}, solution{definition, benefit, differentiator}, execution{methods[], materials[], readingIds[]}, " +
                                "topic{sentence, subHeadings[]}, graphic{type, title, content, caption}, mockup[{page, heading, topicSentence, graphicPosition, bodyPoints[]}]}")
                    )
                ),
                "required", List.of("documentId", "plans")
            )
        )
    );

    /** proposal-section-plan WF: 절 세 개의 기획 입력 */
    @Transactional(readOnly = true)
    public String getSectionPlanInput(Map<String, Object> args) {
        UUID documentId = uuid(args.get("documentId"));
        BidDocument document = bidDocumentService.findById(documentId);
        BidRequest bidRequest = bidRequestService.findByIdWithDetails(document.getBidRequest().getId());
        List<String> sectionIds = strings(args.get("sectionIds"));
        if (sectionIds.isEmpty()) {
            throw new IllegalArgumentException("sectionIds 가 비어 있습니다");
        }

        List<ProposalSection> sections = planningService.orderedSections(documentId);
        Map<String, ProposalSection> byId = new LinkedHashMap<>();
        sections.forEach(s -> byId.put(s.getId().toString(), s));
        List<String> others = sectionIds.stream().filter(id -> !byId.containsKey(id)).distinct().toList();
        if (!others.isEmpty()) {
            throw new IllegalArgumentException("이 문서의 절이 아닌 sectionId: " + String.join(", ", others));
        }
        Set<String> targetIds = new LinkedHashSet<>(sectionIds);

        List<Map<String, Object>> chapters = new ArrayList<>();
        for (ProposalChapter chapter : proposalService.getChapters(documentId)) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (ProposalSection s : proposalService.getSections(chapter.getId())) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sectionId", s.getId().toString());
                row.put("subfactorLabel", s.getSubfactorLabel());
                row.put("title", s.getTitle());
                row.put("scope", s.getScope());
                row.put("minWords", s.getMinWords());
                row.put("outline", s.getOutlineJson());
                rows.add(row);
            }
            Map<String, Object> ch = new LinkedHashMap<>();
            ch.put("chapterId", chapter.getId().toString());
            ch.put("factorLabel", chapter.getFactorLabel());
            ch.put("factorTitle", chapter.getFactorTitle());
            ch.put("sections", rows);
            chapters.add(ch);
        }

        List<Map<String, Object>> targets = new ArrayList<>();
        List<Map<String, Object>> priorPlans = new ArrayList<>();
        for (ProposalSection s : sections) {
            String id = s.getId().toString();
            if (targetIds.contains(id)) {
                Map<String, Object> target = new LinkedHashMap<>();
                target.put("sectionId", id);
                target.put("title", s.getTitle());
                target.put("requirementRefs", s.getRequirementRefs());
                target.put("requirements", complianceService.sectionRequirements(documentId, s));
                target.put("sourceDocuments", documentReadingService.sourceDocuments(bidRequest.getId(), s.getSourceReadingIds()));
                targets.add(target);
            } else if (s.hasPlan()) {
                Map<String, Object> prior = new LinkedHashMap<>();
                prior.put("sectionId", id);
                prior.put("title", s.getTitle());
                prior.put("sectionStrategy", s.getPlanJson().get("sectionStrategy"));
                prior.put("topic", s.getPlanJson().get("topic"));
                priorPlans.add(prior);
            }
        }

        Notice notice = documentCompositionService.designNotice(bidRequest.getOpportunity().getId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", documentId.toString());
        result.put("bidRequestId", bidRequest.getId().toString());
        result.put("documentType", document.getDocumentType().name());
        result.put("chapters", chapters);
        result.put("targets", targets);
        result.put("winStrategy", winStrategyService.approvedForDesign(bidRequest.getId()));
        result.put("priorPlans", priorPlans);
        result.put("instruction", planningService.currentInstruction(bidRequest.getId()));
        result.put("company", ProposalMcpTool.company(bidRequest.getMember()));
        result.put("noticeSummary", notice != null && notice.getSummaryJson() != null ? notice.getSummaryJson() : Map.of());
        return toJson(result);
    }

    /** proposal-section-plan WF 콜백: 섹션 기획서 저장 */
    public String saveSectionPlans(Map<String, Object> args) {
        UUID documentId = uuid(args.get("documentId"));
        List<Map<String, Object>> plans = maps(args.get("plans"));
        if (plans.isEmpty()) {
            throw new IllegalArgumentException("plans 가 비어 있습니다");
        }
        return toJson(planningService.saveSectionPlans(documentId, plans));
    }

    private UUID uuid(Object raw) {
        if (raw == null) throw new IllegalArgumentException("documentId 가 필요합니다");
        try {
            return UUID.fromString(raw.toString());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("UUID 형식이 아닙니다: " + raw);
        }
    }

    private static List<String> strings(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().filter(Objects::nonNull).map(Object::toString).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map) rows.add((Map<String, Object>) item);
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
