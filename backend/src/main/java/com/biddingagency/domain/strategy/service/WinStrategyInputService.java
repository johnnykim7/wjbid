package com.biddingagency.domain.strategy.service;

import com.biddingagency.domain.analysis.entity.BidAnalysis;
import com.biddingagency.domain.analysis.service.BidAnalysisInputService;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.entity.OpportunityVisibility;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.strategy.entity.WinStrategy;
import com.biddingagency.domain.strategy.service.WinStrategyBodyValidator.Part;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * get_win_strategy_input (CR-171, T3-2). 단계마다 필요한 것만 싣는다.
 *
 * EVALUATION 은 평가 방식 판정에 쓰는 공고 쪽 근거만, STRATEGY 는 판정 결과와 입찰 분석 산출물, 고객 회사 사실을 싣는다.
 * 고객 회사 사실은 회원 칸, 고객 서류 사실, 참가 자격 답에서만 온다(BIZ-093).
 */
@Service
@RequiredArgsConstructor
public class WinStrategyInputService {

    /** 평가 방식 판정이 읽는 공고 사실. 사실 이름에 이 말이 들어간 것만 싣는다(보완 회차는 전부) */
    static final List<String> EVALUATION_FACT_WORDS = List.of("평가", "낙찰", "evaluation", "award", "basis");
    /** 매트릭스 줄 요약에서 요구 문장을 자르는 길이. 앱 도구 응답 한도(CR-169 2.11) 안에 두려는 것이다 */
    static final int MATRIX_TEXT_LIMIT = 200;

    private final WinStrategyService strategyService;
    private final BidAnalysisService analysisService;
    private final BidAnalysisInputService analysisInputService;
    private final BidRequestRepository bidRequestRepository;
    private final NoticeRepository noticeRepository;
    private final ComplianceService complianceService;
    private final DocumentReadingService documentReadingService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Map<String, Object> input(UUID bidRequestId, UUID strategyId, Part step) {
        WinStrategy strategy = strategyService.strategyOf(bidRequestId, strategyId);
        BidRequest bidRequest = bidRequestRepository.findByIdWithDetails(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
        Opportunity opp = bidRequest.getOpportunity();
        Notice notice = noticeRepository
                .findFirstByOpportunityIdAndVisibilityOrderByAnalyzedAtDesc(opp.getId(), OpportunityVisibility.VISIBLE)
                .filter(Notice::isGenerationCompleted)
                .orElse(null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bidRequestId", bidRequestId.toString());
        result.put("strategyId", strategyId.toString());
        result.put("step", step.name());
        result.put("supplement", strategy.isSupplement());
        result.put("opportunity", BidAnalysisInputService.meta(opp));
        switch (step) {
            case EVALUATION -> {
                result.put("factorTree", notice != null ? notice.getFactorTreeJson() : null);
                result.put("noticeSummary", notice != null ? notice.getSummaryJson() : null);
                result.put("noticeFacts", noticeFacts(notice, strategy.isSupplement()));
                result.put("complianceMatrix", matrixSummary(opp.getId()));
                if (strategy.isSupplement()) {
                    result.put("opportunityText", BidAnalysisInputService.opportunityText(opp));
                }
            }
            case STRATEGY -> {
                BidAnalysis analysis = analysisService.analysisOf(bidRequestId, strategy.getBidAnalysisId());
                result.put("evaluation", evaluation(strategy));
                result.put("report", parse(analysis.getReportJson()));
                result.put("capturePlan", parse(analysis.getCapturePlanJson()));
                result.put("decision", decision(strategy, analysis));
                result.put("goConditions", strategyService.goConditions(strategy));
                result.put("company", BidAnalysisInputService.company(bidRequest.getMember()));
                result.put("clientDocuments", documentReadingService.designInputDocuments(bidRequestId));
                result.put("eligibilityAnswers", analysisInputService.eligibilityAnswers(bidRequest.getMember(), notice));
                result.put("complianceMatrix", matrixSummary(opp.getId()));
                result.put("instruction", strategy.getInstruction());
                result.put("conditionConfirmations", strategyService.conditionConfirmations(strategy));
                result.put("priorQuestions", priorQuestions(strategy, step));
            }
        }
        return result;
    }

    private static List<Map<String, Object>> noticeFacts(Notice notice, boolean all) {
        if (notice == null || notice.getExtractedFactsJson() == null) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> fact : notice.getExtractedFactsJson()) {
            if (all || aboutEvaluation(fact.get("key"))) {
                out.add(fact);
            }
        }
        return out;
    }

    private static boolean aboutEvaluation(Object key) {
        if (key == null) return false;
        String k = key.toString().toLowerCase(Locale.ROOT);
        return EVALUATION_FACT_WORDS.stream().anyMatch(w -> k.contains(w.toLowerCase(Locale.ROOT)));
    }

    /** 요구 번호, 수준, 요구 문장(잘라서), 평가 항목, 이행 주체 */
    private List<Map<String, Object>> matrixSummary(UUID opportunityId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> line : complianceService.designInputLines(opportunityId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reqId", line.get("reqId"));
            m.put("level", line.get("level"));
            m.put("text", cut(line.get("text")));
            m.put("factorTitle", line.get("factorTitle"));
            m.put("fulfillmentParty", line.get("fulfillmentParty"));
            out.add(m);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> evaluation(WinStrategy strategy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("method", strategy.getEvaluationMethod() != null ? strategy.getEvaluationMethod().name() : null);
        m.put("choice", strategy.getMethodChoice() != null ? strategy.getMethodChoice().name() : null);
        m.put("effective", strategy.effectiveMethod() != null ? strategy.effectiveMethod().name() : null);
        Object body = parse(strategy.getEvaluationJson());
        Map<String, Object> saved = body instanceof Map ? (Map<String, Object>) body : Map.of();
        m.put("factors", saved.get("factors"));
        m.put("conflicts", saved.get("conflicts"));
        return m;
    }

    /** AI 가 낸 결정 본문과 관리자가 내린 결정. 전략은 관리자 결정을 따른다 */
    private Map<String, Object> decision(WinStrategy strategy, BidAnalysis analysis) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("adminDecision", strategy.getInputDecision() != null ? strategy.getInputDecision().name() : null);
        m.put("adminNote", analysis.getAdminNote());
        m.put("analysisDecision", parse(analysis.getDecisionJson()));
        return m;
    }

    /** 앞 단계가 올린 확인 필요. 뒤 단계가 보고 새 것만 올린다 */
    private List<Map<String, Object>> priorQuestions(WinStrategy strategy, Part step) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!(parse(strategy.getQuestionsJson()) instanceof List<?> saved)) return out;
        for (Object o : saved) {
            if (o instanceof Map<?, ?> q && !step.name().equals(q.get(WinStrategyService.QUESTION_PART))) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("target", q.get("target"));
                m.put("question", q.get("question"));
                out.add(m);
            }
        }
        return out;
    }

    private static Object cut(Object text) {
        if (text == null) return null;
        String s = text.toString();
        return s.length() <= MATRIX_TEXT_LIMIT ? s : s.substring(0, MATRIX_TEXT_LIMIT);
    }

    private Object parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception e) {
            return null;
        }
    }
}
