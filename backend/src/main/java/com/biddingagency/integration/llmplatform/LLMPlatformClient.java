package com.biddingagency.integration.llmplatform;

import com.biddingagency.integration.ai.client.dto.*;
import com.biddingagency.integration.llmplatform.dto.AimbaseApiResponse;
import com.biddingagency.integration.llmplatform.dto.WorkflowRunResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aimbase Workflow 기반 클라이언트 (CR-002)
 *
 * 흐름:
 *   1. POST /api/v1/workflows/{workflowId}/run → 비동기 실행 시작, runId 반환
 *   2. GET  /api/v1/workflows/{workflowId}/runs/{runId} → 완료될 때까지 폴링
 *   3. Aimbase가 워크플로우 실행 중 MCP 도구를 콜백하여 데이터 저장
 *   4. 플랫폼은 상태 확인만 (데이터는 MCP 콜백으로 이미 저장됨)
 *
 * Aimbase 응답 형식: { success: true, data: { id, status, stepResults, ... } }
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LLMPlatformClient {

    private final RestTemplate llmPlatformRestTemplate;

    @Value("${app.aimbase.base-url}")
    private String baseUrl;

    @Value("${app.aimbase.workflows.document-generation:bid-document-generation}")
    private String documentGenerationWorkflowId;

    @Value("${app.aimbase.workflows.opportunity-analysis:opportunity-analysis}")
    private String opportunityAnalysisWorkflowId;

    @Value("${app.aimbase.workflows.type-pattern-extraction:type-pattern-extraction}")
    private String typePatternExtractionWorkflowId;

    // CR-028: 제안서 파이프라인 3단계
    @Value("${app.aimbase.workflows.proposal-design:proposal-design}")
    private String proposalDesignWorkflowId;

    @Value("${app.aimbase.workflows.proposal-write-section:proposal-write-section}")
    private String proposalWriteSectionWorkflowId;

    // CR-172: 절 기획. 섹션 기획서는 Aimbase 가 MCP save_section_plans 로 저장한다.
    @Value("${app.aimbase.workflows.proposal-section-plan:proposal-section-plan}")
    private String proposalSectionPlanWorkflowId;

    // CR-174: 전체 리뷰. 리뷰 지적은 Aimbase 가 MCP save_review_findings 로 저장한다.
    @Value("${app.aimbase.workflows.proposal-review:proposal-review}")
    private String proposalReviewWorkflowId;

    // CR-212: GPT 검토관, 심사위원(Claude, GPT), 판정관. 결과는 MCP save_review_findings, save_judgments, save_arbitration 로 저장한다.
    @Value("${app.aimbase.workflows.proposal-review-gpt:proposal-review-gpt}")
    private String proposalReviewGptWorkflowId;

    @Value("${app.aimbase.workflows.proposal-review-judge:proposal-review-judge}")
    private String proposalReviewJudgeWorkflowId;

    @Value("${app.aimbase.workflows.proposal-review-judge-gpt:proposal-review-judge-gpt}")
    private String proposalReviewJudgeGptWorkflowId;

    @Value("${app.aimbase.workflows.proposal-review-arbiter:proposal-review-arbiter}")
    private String proposalReviewArbiterWorkflowId;

    // CR-031: 충실성 검증 (Haiku)
    @Value("${app.aimbase.workflows.proposal-verify-fidelity:proposal-verify-fidelity}")
    private String proposalVerifyFidelityWorkflowId;

    // CR-169: 고객 서류 읽기. 결과는 Aimbase 가 MCP save_client_document_facts 로 저장한다.
    @Value("${app.aimbase.workflows.client-document-read:client-document-read}")
    private String clientDocumentReadWorkflowId;

    // CR-170: 입찰 분석. 산출물은 Aimbase 가 MCP save_bid_analysis 로 저장한다.
    @Value("${app.aimbase.workflows.bid-analysis:bid-analysis}")
    private String bidAnalysisWorkflowId;

    // CR-171: 수주 전략. 판정과 전략서는 Aimbase 가 MCP save_win_strategy 로 저장한다.
    @Value("${app.aimbase.workflows.win-strategy:win-strategy}")
    private String winStrategyWorkflowId;

    // CR-022 (재구현): 공고 본문 영→한 번역. 결과는 MCP 콜백 없이 stepResults에서 직접 추출.
    @Value("${app.aimbase.workflows.opportunity-description-translation:translate-opportunity-description}")
    private String opportunityDescriptionTranslationWorkflowId;

    // CR-022 (재구현): 공고 제목 영→한 번역. 어제부터 Aimbase에 등록되어있던 워크플로우.
    @Value("${app.aimbase.workflows.opportunity-title-translation:translate-opportunity-title}")
    private String opportunityTitleTranslationWorkflowId;

    // CR-215: 문서 판 한글 번역(관리자 검토용). 칸 id 와 영문을 보내고 칸 id 와 한글을 받는다.
    @Value("${app.aimbase.workflows.document-translation:translate-bid-document}")
    private String documentTranslationWorkflowId;

    // CR-228: 가입 때 올린 사업자등록증 읽기. 결과는 stepResults 에서 직접 꺼낸다.
    @Value("${app.aimbase.workflows.business-registration-read:business-registration-read}")
    private String businessRegistrationReadWorkflowId;

    @Value("${app.aimbase.business-registration-read.poll-interval-ms:2000}")
    private long businessRegistrationPollIntervalMs;

    @Value("${app.aimbase.business-registration-read.poll-max-attempts:150}")
    private int businessRegistrationPollMaxAttempts;

    private static final String ATTACHMENTS_PATH = "/api/v1/chat/attachments";

    @Value("${app.aimbase.polling.interval-ms:3000}")
    private long pollingIntervalMs;

    @Value("${app.aimbase.polling.max-attempts:60}")
    private int maxPollingAttempts;

    private static final ParameterizedTypeReference<AimbaseApiResponse<WorkflowRunResponse>> WORKFLOW_RESPONSE_TYPE =
        new ParameterizedTypeReference<>() {};

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * 문서 생성 — bid-document-generation 워크플로우 실행.
     * Aimbase가 MCP save_document_version 도구를 콜백하여 결과를 직접 저장.
     */
    public DocumentGenerationResponse generateDocument(DocumentGenerationRequest request) {
        log.info("Aimbase: 문서 생성 시작 bidRequestId={}, documentType={}",
            request.getBidRequestId(), request.getDocumentType());

        Map<String, Object> input = new HashMap<>();
        input.put("bidRequestId", request.getBidRequestId() != null ? request.getBidRequestId().toString() : null);
        input.put("documentType", request.getDocumentType());
        input.put("opportunityText", request.getOpportunityText());
        input.put("requirements", request.getRequirements());
        input.put("context", request.getContext());

        runWorkflowAndWait(documentGenerationWorkflowId, input);

        // Aimbase 워크플로우가 MCP save_document_version을 직접 호출하므로
        // 여기서는 성공 상태만 반환
        return DocumentGenerationResponse.builder()
            .status("success")
            .build();
    }

    /**
     * 공고 사전 분석 — opportunity-analysis 워크플로우 실행 (CR-003).
     * Aimbase가 MCP save_opportunity_analysis 도구를 콜백하여 결과를 직접 저장.
     */
    public WorkflowRunResponse analyzeOpportunity(Map<String, Object> input) {
        return analyzeOpportunity(input, null);
    }

    /**
     * 공고 사전 분석 — run 시작 직후 runId 를 콜백으로 전달(진행 STEP 표시용, CR-115).
     * onRunStarted 는 폴링 시작 전(run POST 성공·runId 확보 직후) 1회 호출 → 호출자가 Notice.workflowRunId 저장.
     */
    public WorkflowRunResponse analyzeOpportunity(Map<String, Object> input, java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 공고 사전 분석 시작 opportunityId={}", input.get("opportunityId"));
        return runWorkflowAndWait(opportunityAnalysisWorkflowId, input, onRunStarted);
    }

    /**
     * 성공 제안서 공고유형 패턴 추출 — type-pattern-extraction 워크플로우 실행 (CR-013 재설계).
     * Aimbase가 MCP get_reference_samples로 원본 파일을 직접 파싱하고, save_pattern_guide로 결과를 콜백 저장.
     */
    public WorkflowRunResponse extractTypePattern(Map<String, Object> input) {
        log.info("Aimbase: 유형 패턴 추출 시작 industryType={}", input.get("industryType"));
        return runWorkflowAndWait(typePatternExtractionWorkflowId, input);
    }

    /**
     * 공고 제목 영→한 번역 (CR-022 재구현).
     * 워크플로우 입력: { title, organizationName? }
     * 워크플로우 출력: stepResults.{step}.structured_data.titleKo
     */
    public String translateOpportunityTitle(String title, String organizationName) {
        if (title == null || title.isBlank()) return null;
        Map<String, Object> input = new HashMap<>();
        input.put("title", title);
        if (organizationName != null && !organizationName.isBlank()) {
            input.put("organizationName", organizationName);
        }
        WorkflowRunResponse response = runWorkflowAndWait(opportunityTitleTranslationWorkflowId, input);
        String translated = extractKoreanText(response);
        if (translated == null || translated.isBlank()) {
            throw new LLMPlatformException("제목 번역 결과가 비어있음: runId=" + response.getId());
        }
        return translated.trim();
    }

    /**
     * 공고 본문 영→한 번역 (CR-022 재구현).
     * 워크플로우 입력: { title, body, connection_id? }
     * 워크플로우 출력: stepResults.{step}.structured_data.descriptionKo 등에서 추출.
     * 빈 본문 입력이면 그대로 null 반환(예외 없음).
     */
    public String translateOpportunityDescription(String title, String body) {
        if (body == null || body.isBlank()) return null;
        Map<String, Object> input = new HashMap<>();
        input.put("title", title);
        input.put("body", body);

        WorkflowRunResponse response = runWorkflowAndWait(opportunityDescriptionTranslationWorkflowId, input);
        String translated = extractKoreanText(response);
        if (translated == null || translated.isBlank()) {
            throw new LLMPlatformException("본문 번역 결과가 비어있음: runId=" + response.getId());
        }
        return translated.trim();
    }

    /**
     * 문서 판 글 칸 한글 번역 (CR-215, BIZ-169).
     * 워크플로우 입력: { documentType, segments[{id, text}] }
     * 워크플로우 출력: stepResults.{step}.structured_data.segments[{id, ko}] (response_schema 고정)
     */
    public List<Map<String, Object>> translateDocumentSegments(String documentType, List<Map<String, Object>> segments) {
        Map<String, Object> input = new HashMap<>();
        input.put("documentType", documentType);
        input.put("segments", segments);
        WorkflowRunResponse response = runWorkflowAndWait(documentTranslationWorkflowId, input);
        List<Map<String, Object>> translated = extractSegments(response);
        if (translated == null) {
            throw new LLMPlatformException("문서 번역 응답에 segments 가 없음: runId=" + response.getId());
        }
        return translated;
    }

    private List<Map<String, Object>> extractSegments(WorkflowRunResponse response) {
        if (response == null) return null;
        List<Map<String, Object>> hit = segmentsOf(response.getOutput());
        if (hit != null) return hit;
        if (response.getStepResults() != null && !response.getStepResults().isEmpty()) {
            Object lastValue = null;
            for (Object v : response.getStepResults().values()) lastValue = v;
            if (lastValue instanceof Map<?, ?> stepMap) {
                hit = segmentsOf(stepMap.get("structured_data"));
                if (hit != null) return hit;
                return segmentsOf(stepMap);
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> segmentsOf(Object holder) {
        if (!(holder instanceof Map<?, ?> map) || !(map.get("segments") instanceof List<?> list)) return null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        }
        return out;
    }

    /**
     * WorkflowRunResponse에서 한글 텍스트 추출.
     * Aimbase LLM_CALL은 response_schema 적용 시 stepResults.{step}.structured_data.{key}에 결과를 담음.
     * 우선순위: output > stepResults 마지막 step의 structured_data > stepResults 평면.
     */
    private static final List<String> KO_TEXT_KEYS = List.of(
            "descriptionKo", "description_ko", "summaryKo", "summary_ko", "summary",
            "titleKo", "title_ko", "translated", "text", "result", "output", "answer", "content");

    private String extractKoreanText(WorkflowRunResponse response) {
        if (response == null) return null;
        if (response.getOutput() != null) {
            String hit = pickFromMap(response.getOutput());
            if (hit != null) return hit;
        }
        if (response.getStepResults() != null && !response.getStepResults().isEmpty()) {
            Object lastValue = null;
            for (Object v : response.getStepResults().values()) lastValue = v;
            if (lastValue instanceof Map<?, ?> stepMap) {
                Object sd = stepMap.get("structured_data");
                if (sd instanceof Map<?, ?> sdMap) {
                    String hit = pickFromMap(sdMap);
                    if (hit != null) return hit;
                }
                String hit = pickFromMap(stepMap);
                if (hit != null) return hit;
            }
            if (lastValue instanceof String s && !s.isBlank()) return s;
        }
        return null;
    }

    private String pickFromMap(Map<?, ?> map) {
        for (String key : KO_TEXT_KEYS) {
            Object v = map.get(key);
            if (v instanceof String s && !s.isBlank()) return s;
        }
        return null;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CR-028: 제안서 파이프라인 3단계
    // design, write-section 은 MCP 콜백으로 결과를 저장한다 (BE 는 실행/폴링만):
    //   design        : save_proposal_structure (chapter/section 트리)
    //   write-section : save_section_blocks      (해당 section block)
    // assemble 은 서버가 한다 (CR-169, ProposalAssembleService)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * 1단계 design — proposal-design 워크플로우 실행.
     * 입력: documentId, bidRequestId, factorTree/priceItems (NULL 가능 → WF 가 본문 발췌), 공고 텍스트.
     * Aimbase 가 MCP save_proposal_structure 로 chapter/section 트리를 직접 저장.
     */
    public WorkflowRunResponse runProposalDesign(Map<String, Object> input) {
        log.info("Aimbase: 제안서 design 시작 documentId={}", input.get("documentId"));
        return runWorkflowAndWait(proposalDesignWorkflowId, input);
    }

    /**
     * CR-172 절 기획: proposal-section-plan 워크플로우 실행 (절 세 개 = 1회).
     * 입력: documentId, bidRequestId, sectionIds. Aimbase 가 MCP save_section_plans 로 섹션 기획서를 저장한다.
     */
    public WorkflowRunResponse runProposalSectionPlan(Map<String, Object> input) {
        log.info("Aimbase: 절 기획 시작 documentId={}, sectionIds={}", input.get("documentId"), input.get("sectionIds"));
        return runWorkflowAndWait(proposalSectionPlanWorkflowId, input);
    }

    /**
     * 2단계 write-section — proposal-write-section 워크플로우 실행 (section 1개 = 1회).
     * 입력: sectionId (그 section 만). WF 는 get_section_context 로 scope/요구사항/샘플 조회 후 본문 작성.
     * Aimbase 가 MCP save_section_blocks 로 block 을 직접 저장.
     */
    public WorkflowRunResponse runWriteSection(Map<String, Object> input) {
        log.info("Aimbase: 제안서 write-section 시작 sectionId={}", input.get("sectionId"));
        return runWorkflowAndWait(proposalWriteSectionWorkflowId, input);
    }

    /**
     * CR-031 충실성 검증 — proposal-verify-fidelity 워크플로우 실행 (Haiku).
     * 입력: targetType(NOTICE/PROPOSAL_SECTION), targetId, attempt, (선택)hallucinations(이전 회차 negative example).
     * WF 는 get_section_verify_input 으로 원문/첨부/결과물을 조회하고 문장 단위 환각·누락을 추출,
     * Aimbase 가 MCP save_verification_result 로 verification_log 에 직접 저장한다.
     */
    public WorkflowRunResponse runVerifyFidelity(Map<String, Object> input) {
        log.info("Aimbase: 충실성 검증 시작 target={}/{}, attempt={}",
                input.get("targetType"), input.get("targetId"), input.get("attempt"));
        return runWorkflowAndWait(proposalVerifyFidelityWorkflowId, input);
    }

    /**
     * CR-169 고객 서류 읽기: client-document-read 워크플로우 실행.
     * 입력: bidRequestId, files, hwpFiles, targets. onRunStarted 로 runId 를 읽기 줄에 남긴다.
     */
    public WorkflowRunResponse runClientDocumentRead(Map<String, Object> input,
                                                     java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 고객 서류 읽기 시작 bidRequestId={}", input.get("bidRequestId"));
        return runWorkflowAndWait(clientDocumentReadWorkflowId, input, onRunStarted);
    }

    /**
     * CR-228 사업자등록증 읽기: business-registration-read 워크플로우 실행.
     * 첨부는 올린 세션 번호로 실행해야 읽힌다. 고객이 가입 화면에서 기다리므로 완료 확인 간격을 따로 둔다.
     */
    public WorkflowRunResponse runBusinessRegistrationRead(String sessionId, List<String> attachmentIds,
                                                           java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 사업자등록증 읽기 시작 session={}", sessionId);
        return runWorkflowAndWait(businessRegistrationReadWorkflowId, sessionId, Map.of("files", attachmentIds),
                onRunStarted, businessRegistrationPollIntervalMs, businessRegistrationPollMaxAttempts);
    }

    /** 워크플로우가 읽을 첨부 올리기 (CR-228). 돌려준 번호는 같은 세션 번호로만 쓸 수 있다 */
    public String uploadAttachment(String sessionId, String fileName, String contentType, byte[] content) {
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.parseMediaType(contentType));
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("session_id", sessionId);
        form.add("file", new HttpEntity<>(new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return fileName;
            }
        }, fileHeaders));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        try {
            AimbaseApiResponse<Map<String, Object>> body = llmPlatformRestTemplate.exchange(
                    baseUrl + ATTACHMENTS_PATH, HttpMethod.POST, new HttpEntity<>(form, headers), MAP_RESPONSE_TYPE).getBody();
            Object id = body == null || body.getData() == null ? null : body.getData().get("attachment_id");
            if (id == null) {
                throw new LLMPlatformException("Aimbase 첨부 번호가 없음: session=" + sessionId);
            }
            return id.toString();
        } catch (RestClientException e) {
            throw new LLMPlatformException("Aimbase 첨부 올리기 실패: " + e.getMessage(), e);
        }
    }

    public void deleteAttachment(String sessionId, String attachmentId) {
        try {
            llmPlatformRestTemplate.exchange(baseUrl + ATTACHMENTS_PATH + "/" + attachmentId + "?session_id=" + sessionId,
                    HttpMethod.DELETE, null, Void.class);
        } catch (RestClientException e) {
            throw new LLMPlatformException("Aimbase 첨부 삭제 실패: " + e.getMessage(), e);
        }
    }

    /**
     * CR-170 입찰 분석: bid-analysis 워크플로우 실행.
     * 입력: bidRequestId, analysisId. onRunStarted 로 runId 를 회차에 남긴다.
     */
    public WorkflowRunResponse runBidAnalysis(Map<String, Object> input,
                                              java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 입찰 분석 시작 bidRequestId={}, analysisId={}", input.get("bidRequestId"), input.get("analysisId"));
        return runWorkflowAndWait(bidAnalysisWorkflowId, input, onRunStarted);
    }

    /**
     * CR-171 수주 전략: win-strategy 워크플로우 실행.
     * 입력: bidRequestId, strategyId. onRunStarted 로 runId 를 회차에 남긴다.
     */
    public WorkflowRunResponse runWinStrategy(Map<String, Object> input,
                                              java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 수주 전략 시작 bidRequestId={}, strategyId={}", input.get("bidRequestId"), input.get("strategyId"));
        return runWorkflowAndWait(winStrategyWorkflowId, input, onRunStarted);
    }

    /**
     * CR-174 전체 리뷰, CR-212 Claude 검토관: proposal-review 워크플로우 실행.
     * 입력: reviewId, bidRequestId, reviewer. 리뷰는 본문을 고치지 않고 MCP save_review_findings 로 리뷰 지적만 저장한다.
     * onRunStarted 로 runId 를 실행 줄에 남긴다.
     */
    public WorkflowRunResponse runProposalReview(Map<String, Object> input, java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 전체 리뷰 Claude 검토관 시작 reviewId={}", input.get("reviewId"));
        return runWorkflowAndWait(proposalReviewWorkflowId, input, onRunStarted);
    }

    /** CR-212 GPT 검토관: 입력과 지시문은 proposal-review 와 같고 연결만 Codex 다 */
    public WorkflowRunResponse runProposalReviewGpt(Map<String, Object> input, java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 전체 리뷰 GPT 검토관 시작 reviewId={}", input.get("reviewId"));
        return runWorkflowAndWait(proposalReviewGptWorkflowId, input, onRunStarted);
    }

    /** CR-212 심사위원 C1, C2: 입력 reviewId, judge, roundNo. MCP save_judgments 로 판정을 저장한다 */
    public WorkflowRunResponse runProposalReviewJudge(Map<String, Object> input, java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 전체 리뷰 심사 시작 reviewId={}, judge={}, roundNo={}", input.get("reviewId"), input.get("judge"), input.get("roundNo"));
        return runWorkflowAndWait(proposalReviewJudgeWorkflowId, input, onRunStarted);
    }

    /** CR-212 심사위원 G1, G2: 입력과 지시문은 proposal-review-judge 와 같고 연결만 Codex 다 */
    public WorkflowRunResponse runProposalReviewJudgeGpt(Map<String, Object> input, java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 전체 리뷰 심사 시작 reviewId={}, judge={}, roundNo={}", input.get("reviewId"), input.get("judge"), input.get("roundNo"));
        return runWorkflowAndWait(proposalReviewJudgeGptWorkflowId, input, onRunStarted);
    }

    /** CR-212 판정관: 입력 reviewId. MCP save_arbitration 으로 판정을 저장한다 */
    public WorkflowRunResponse runProposalReviewArbiter(Map<String, Object> input, java.util.function.Consumer<String> onRunStarted) {
        log.info("Aimbase: 전체 리뷰 판정관 시작 reviewId={}", input.get("reviewId"));
        return runWorkflowAndWait(proposalReviewArbiterWorkflowId, input, onRunStarted);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CR-029: 워크플로우 실측 모델 해석 (워크플로우 → step connection_id → connection.config.model)
    //   stepResults·agents API 둘 다 model 을 노출하지 않으므로 connection 에서 실측한다.
    //   워크플로우별 모델은 고정이므로 1회 조회 후 캐싱.
    // ─────────────────────────────────────────────────────────────────────────

    private final Map<String, String> workflowModelCache = new ConcurrentHashMap<>();

    private static final ParameterizedTypeReference<AimbaseApiResponse<Map<String, Object>>> MAP_RESPONSE_TYPE =
        new ParameterizedTypeReference<>() {};

    public String resolveDesignModel()       { return resolveWorkflowModel(proposalDesignWorkflowId); }
    public String resolveWriteSectionModel() { return resolveWorkflowModel(proposalWriteSectionWorkflowId); }
    public String resolveVerifyModel()       { return resolveWorkflowModel(proposalVerifyFidelityWorkflowId); }

    /**
     * 워크플로우의 첫 AGENT_CALL/LLM_CALL step 이 쓰는 connection 의 모델명을 반환.
     * 조회 실패 시 null (호출부는 null 이면 단가 폴백·model NULL 기록).
     */
    public String resolveWorkflowModel(String workflowId) {
        return workflowModelCache.computeIfAbsent(workflowId, this::fetchWorkflowModel);
    }

    @SuppressWarnings("unchecked")
    private String fetchWorkflowModel(String workflowId) {
        try {
            Map<String, Object> wf = getMap(baseUrl + "/api/v1/workflows/" + workflowId);
            if (wf == null) return null;

            List<Map<String, Object>> steps = (List<Map<String, Object>>) wf.get("steps");
            if (steps == null || steps.isEmpty()) return null;

            // 첫 step 의 config.connection_id (3개 워크플로우 모두 단일 step)
            String connectionId = null;
            for (Map<String, Object> step : steps) {
                Map<String, Object> config = (Map<String, Object>) step.get("config");
                if (config != null && config.get("connection_id") != null) {
                    connectionId = String.valueOf(config.get("connection_id"));
                    break;
                }
            }
            if (connectionId == null) return null;

            Map<String, Object> conn = getMap(baseUrl + "/api/v1/connections/" + connectionId);
            if (conn == null) return null;
            Map<String, Object> connConfig = (Map<String, Object>) conn.get("config");
            String model = connConfig != null ? (String) connConfig.get("model") : null;
            log.info("[CR-029] 워크플로우 모델 해석: workflowId={} → connection={} → model={}",
                    workflowId, connectionId, model);
            return model;
        } catch (Exception e) {
            log.warn("[CR-029] 워크플로우 모델 해석 실패 workflowId={}: {}", workflowId, e.getMessage());
            return null;
        }
    }

    private Map<String, Object> getMap(String url) {
        ResponseEntity<AimbaseApiResponse<Map<String, Object>>> resp =
                llmPlatformRestTemplate.exchange(url, HttpMethod.GET, null, MAP_RESPONSE_TYPE);
        AimbaseApiResponse<Map<String, Object>> body = resp.getBody();
        return (body != null && body.getData() != null) ? body.getData() : null;
    }

    /**
     * Aimbase 헬스체크
     */
    public boolean isHealthy() {
        try {
            llmPlatformRestTemplate.getForEntity(baseUrl + "/api/v1/connections", String.class);
            return true;
        } catch (Exception e) {
            log.warn("Aimbase health check failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 워크플로우 run 단건 조회 (진행 STEP 표시용 — 폴링 아님, 단발 GET).
     *
     * Aimbase `GET /api/v1/workflows/runs/{runId}` (횡단 조회)를 1회 호출해 현재 상태를 반환한다.
     * 합의(2026-06-18): Aimbase 가 응답에 currentStep / currentStepName / steps[] 를 함께 내려준다.
     * 화면(공고분석 진행바)이 ANALYZING 동안 주기 폴링으로 호출 → 가벼운 단발 조회라야 함.
     *
     * @param runId Notice.workflowRunId
     * @return run 상태(없거나 조회 실패면 null — 호출자가 graceful 처리)
     */
    public WorkflowRunResponse getRun(String runId) {
        if (runId == null || runId.isBlank()) {
            return null;
        }
        String url = baseUrl + "/api/v1/workflows/runs/" + runId;
        try {
            ResponseEntity<AimbaseApiResponse<WorkflowRunResponse>> resp =
                llmPlatformRestTemplate.exchange(url, HttpMethod.GET, null, WORKFLOW_RESPONSE_TYPE);
            return resp.getBody() != null ? resp.getBody().getData() : null;
        } catch (RestClientException e) {
            // 진행 조회는 부가 정보 — 실패해도 화면은 ANALYZING 스피너로 폴백, 흐름 무해
            log.warn("Aimbase: run 진행 조회 실패(무시) runId={}, reason={}", runId, e.getMessage());
            return null;
        }
    }

    /**
     * CR-039 / CR-105: 실행 중인 워크플로우 run 협조적 중지 — best-effort, 비동기.
     *
     * Aimbase `POST /api/v1/workflows/runs/{runId}/cancel` (CR-105, v3.10.0 신설)을 호출한다.
     * 협조적 중지라 즉시 멈추지 않는다(가이드 §4-7):
     *   - 응답 status=cancelled (pending_approval/이미 종료) → 즉시 확정.
     *   - 응답 status=running → 중지 표식만 섰고 현재 스텝은 끝까지 수행. GET /runs/{runId} 를 2.5초 간격
     *     폴링해 terminal(cancelled/completed/failed) 확정까지 백그라운드에서 기다린다.
     *     (경계 케이스: 중지보다 완료가 빨라 completed 로 끝날 수 있음 — terminal 자체를 받아 로깅)
     *
     * @Async: 화면 잠금 즉시 해제(우리 generationStatus FAILED 전환)를 막지 않도록 별도 스레드에서 종료 확인.
     * 404/실패/타임아웃은 전부 삼키고 로그만 남긴다 — 호출자(공고문 강제 중단) 흐름과 무관(best-effort).
     *
     * @param runId Notice.workflowRunId
     */
    @Async("llmTaskExecutor")
    public void cancelWorkflowRun(String runId) {
        if (runId == null || runId.isBlank()) {
            log.info("Aimbase: 취소할 runId 없음 — Aimbase 취소 호출 생략");
            return;
        }
        String cancelUrl = baseUrl + "/api/v1/workflows/runs/" + runId + "/cancel";
        try {
            ResponseEntity<AimbaseApiResponse<WorkflowRunResponse>> resp =
                llmPlatformRestTemplate.exchange(cancelUrl, HttpMethod.POST,
                    new HttpEntity<>(Map.of()), WORKFLOW_RESPONSE_TYPE);

            WorkflowRunResponse run = resp.getBody() != null ? resp.getBody().getData() : null;
            String status = run != null ? run.getStatus() : null;
            log.info("Aimbase: run 중지 요청 접수 runId={}, status={}", runId, status);

            // cancelled(즉시 확정) 또는 이미 terminal 이면 폴링 불필요
            if (run == null || run.isTerminal()) {
                return;
            }
            // running → 다음 스텝 경계에서 종료될 때까지 폴링으로 terminal 확정 (가이드 §4-7)
            pollUntilTerminalAfterCancel(runId);
        } catch (RestClientException e) {
            // best-effort: 404(미존재)·연결 실패 등은 우리 쪽 흐름과 무관하게 삼킴
            log.warn("Aimbase: run 중지 요청 실패(무시, best-effort) runId={}, reason={}", runId, e.getMessage());
        }
    }

    /** 협조적 중지(가이드 §4-7) 폴링 간격(ms). */
    private static final long CANCEL_POLL_INTERVAL_MS = 2500L;
    /** 협조적 중지 폴링 상한(횟수). 한 스텝이 길 수 있어(parse_document 직렬) 넉넉히 — 120*2.5초=5분. */
    private static final int CANCEL_POLL_MAX_ATTEMPTS = 120;

    /**
     * CR-039/CR-105: cancel 표식 후 run 이 terminal 될 때까지 폴링 (best-effort).
     * GET /api/v1/workflows/runs/{runId} (횡단 조회) 를 2.5초 간격으로 확인.
     * 상한 초과(스텝이 비정상적으로 김)면 로그만 남기고 포기 — 우리 generationStatus 는 이미 FAILED 라 무해.
     */
    private void pollUntilTerminalAfterCancel(String runId) {
        String pollUrl = baseUrl + "/api/v1/workflows/runs/" + runId;
        for (int attempt = 1; attempt <= CANCEL_POLL_MAX_ATTEMPTS; attempt++) {
            sleep(CANCEL_POLL_INTERVAL_MS);
            try {
                ResponseEntity<AimbaseApiResponse<WorkflowRunResponse>> resp =
                    llmPlatformRestTemplate.exchange(pollUrl, HttpMethod.GET, null, WORKFLOW_RESPONSE_TYPE);
                WorkflowRunResponse run = resp.getBody() != null ? resp.getBody().getData() : null;
                if (run == null) {
                    continue;
                }
                if (run.isTerminal()) {
                    // 경계 케이스: 중지보다 완료가 빨라 completed 로 끝났을 수도 있음 — terminal 자체를 로깅
                    log.info("Aimbase: run 중지 확정 runId={}, finalStatus={} (attempt {}/{})",
                            runId, run.getStatus(), attempt, CANCEL_POLL_MAX_ATTEMPTS);
                    return;
                }
            } catch (RestClientException e) {
                log.warn("Aimbase: 중지 폴링 실패(무시) runId={}, attempt={}, reason={}", runId, attempt, e.getMessage());
            }
        }
        log.warn("Aimbase: run 중지 폴링 상한 초과 — terminal 미확정 runId={} (우리 generationStatus 는 이미 FAILED, 무해)", runId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 워크플로우 실행 + 폴링 (Aimbase API 규격)
    // ─────────────────────────────────────────────────────────────────────────

    private WorkflowRunResponse runWorkflowAndWait(String workflowId, Map<String, Object> input) {
        return runWorkflowAndWait(workflowId, input, null);
    }

    /**
     * @param onRunStarted run 시작 직후(runId 확보, 폴링 전) 1회 호출되는 콜백. null 가능.
     */
    private WorkflowRunResponse runWorkflowAndWait(String workflowId, Map<String, Object> input,
                                                   java.util.function.Consumer<String> onRunStarted) {
        return runWorkflowAndWait(workflowId, null, input, onRunStarted, pollingIntervalMs, maxPollingAttempts);
    }

    /**
     * @param sessionId 첨부를 올린 세션 번호. 첨부가 없으면 null
     */
    private WorkflowRunResponse runWorkflowAndWait(String workflowId, String sessionId, Map<String, Object> input,
                                                   java.util.function.Consumer<String> onRunStarted,
                                                   long intervalMs, int maxAttempts) {
        String runUrl = baseUrl + "/api/v1/workflows/" + workflowId + "/run"
                + (sessionId == null ? "" : "?session_id=" + sessionId);
        String pollUrlTemplate = baseUrl + "/api/v1/workflows/" + workflowId + "/runs/";

        // 1단계: 워크플로우 실행 시작
        // Aimbase WorkflowController.run()은 Map<String,Object>를 직접 받음 (래핑 없음)
        WorkflowRunResponse runResponse;
        try {
            ResponseEntity<AimbaseApiResponse<WorkflowRunResponse>> responseEntity =
                llmPlatformRestTemplate.exchange(runUrl, HttpMethod.POST,
                    new HttpEntity<>(input), WORKFLOW_RESPONSE_TYPE);

            AimbaseApiResponse<WorkflowRunResponse> apiResponse = responseEntity.getBody();
            if (apiResponse == null || !apiResponse.isSuccess() || apiResponse.getData() == null) {
                String error = apiResponse != null ? apiResponse.getError() : "null response";
                throw new LLMPlatformException("Aimbase 워크플로우 실행 실패: " + error);
            }
            runResponse = apiResponse.getData();
        } catch (RestClientException e) {
            log.error("Aimbase workflow 실행 요청 실패: workflowId={}", workflowId, e);
            throw new LLMPlatformException("Aimbase 연결 실패: " + e.getMessage(), e);
        }

        if (runResponse.getId() == null) {
            throw new LLMPlatformException("Aimbase에서 runId를 반환하지 않았습니다: workflowId=" + workflowId);
        }

        String runId = runResponse.getId();
        log.info("Aimbase: 워크플로우 실행 시작됨 workflowId={}, runId={}", workflowId, runId);

        // CR-115: run 시작 직후 runId 콜백 — 호출자가 Notice.workflowRunId 저장(진행 STEP 조회용).
        // 콜백 예외는 본 흐름과 무관하게 삼킴(저장 실패해도 분석 자체는 계속).
        if (onRunStarted != null) {
            try {
                onRunStarted.accept(runId);
            } catch (Exception e) {
                log.warn("Aimbase: onRunStarted 콜백 실패(무시) runId={}, reason={}", runId, e.getMessage());
            }
        }

        if (runResponse.isCompleted()) {
            log.info("Aimbase: 워크플로우 즉시 완료 runId={}", runId);
            return runResponse;
        }

        // 2단계: 완료될 때까지 폴링
        String pollUrl = pollUrlTemplate + runId;
        long startTime = System.currentTimeMillis();

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            sleep(intervalMs);

            WorkflowRunResponse pollResponse;
            try {
                ResponseEntity<AimbaseApiResponse<WorkflowRunResponse>> responseEntity =
                    llmPlatformRestTemplate.exchange(pollUrl, HttpMethod.GET,
                        null, WORKFLOW_RESPONSE_TYPE);

                AimbaseApiResponse<WorkflowRunResponse> apiResponse = responseEntity.getBody();
                if (apiResponse == null || apiResponse.getData() == null) {
                    log.warn("Aimbase 폴링 null 응답 (attempt={}/{}): runId={}", attempt, maxAttempts, runId);
                    continue;
                }
                pollResponse = apiResponse.getData();
            } catch (RestClientException e) {
                log.warn("Aimbase 폴링 실패 (attempt={}/{}): runId={}", attempt, maxAttempts, runId, e);
                continue;
            }

            log.debug("Aimbase 폴링 attempt={}, status={}, runId={}", attempt, pollResponse.getStatus(), runId);

            if (pollResponse.isCompleted()) {
                long elapsed = System.currentTimeMillis() - startTime;
                log.info("Aimbase: 워크플로우 완료 runId={}, 소요={}ms", runId, elapsed);
                return pollResponse;
            }

            if (pollResponse.isFailed()) {
                throw new LLMPlatformException("워크플로우 실행 실패: runId=" + runId + ", error=" + pollResponse.getErrorAsString(),
                        pollResponse.errorKind(), pollResponse.errorResetsAt());
            }

            // run 이 취소(cancelled)되면 completed/failed 가 아니므로 종료 조건에 명시적으로 포함한다.
            // 누락 시 폴링 루프가 maxAttempts 까지 llm-async 스레드를 점유 → 풀 고갈 →
            // 후속 분석 트리거가 새 run POST 를 못 해 runId 가 저장되지 않는 좀비화가 발생한다.
            if (pollResponse.isCancelled()) {
                log.info("Aimbase: 워크플로우 취소됨 — 폴링 종료 runId={}", runId);
                throw new LLMPlatformException("워크플로우 취소됨: runId=" + runId);
            }
        }

        throw new LLMPlatformException("워크플로우 타임아웃: runId=" + runId + " (" + maxAttempts + "회 폴링 초과)",
                WorkflowErrorKind.TIMEOUT);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 유틸
    // ─────────────────────────────────────────────────────────────────────────

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LLMPlatformException("폴링 대기 중 인터럽트 발생");
        }
    }
}
