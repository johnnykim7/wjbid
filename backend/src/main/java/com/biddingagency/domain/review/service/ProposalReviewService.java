package com.biddingagency.domain.review.service;

import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.bid.service.AIWorkflowService.SectionRewrite;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.review.ProposalReviewException;
import com.biddingagency.domain.review.ProposalReviewException.ApplyBlocker;
import com.biddingagency.domain.review.ProposalReviewException.StartBlocker;
import com.biddingagency.domain.review.dto.ProposalReviewDto.ApplyResult;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Criterion;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Finding;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Issue;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Judgment;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Location;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Overview;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Rejection;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Review;
import com.biddingagency.domain.review.dto.ProposalReviewDto.RewriteSection;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Run;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Summary;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewJudgment;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewFindingStatus;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.domain.review.repository.ProposalReviewFindingRepository;
import com.biddingagency.domain.review.repository.ProposalReviewIssueRepository;
import com.biddingagency.domain.review.repository.ProposalReviewJudgmentRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRunRepository;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 전체 리뷰 (CR-174, CR-212, BID-DOC-012, BIZ-144~147, BIZ-165).
 *
 * 관리자 검토인 입찰 건의 문서와 절을 두 검토관이 따로 읽고 리뷰 지적을 저장한다. 리뷰는 본문을 고치지 않는다.
 * 서버가 두 검토관의 지적을 판정할 지적으로 묶고 심사위원과 판정관이 판정한다. 관리자는 판정할 지적마다
 * 반영해 그 지적이 걸린 절을 고칠 것을 실어 다시 쓰거나, 받지 않고 이유를 남긴다.
 * 실행 순서는 {@link ProposalReviewRunner} 가 맡는다.
 */
@Slf4j
@Service
public class ProposalReviewService {

    public static final String UNKNOWN_METHOD = "UNKNOWN";
    static final String NOT_RUNNING = "그 검토관이 실행 중이 아닙니다. 저장하지 않았습니다";
    static final String NO_REVIEWER = "reviewer 가 CLAUDE 나 GPT 가 아닙니다";
    static final int PROBLEM_MAX = 2000;
    static final int BASIS_MAX = 1000;
    static final String BOTH = "BOTH";
    static final String RESUME_NO_REVIEW = "RESUME_NO_REVIEW";
    static final String RESUME_NOT_FAILED = "RESUME_NOT_FAILED";
    static final String RESUME_LEGACY = "RESUME_LEGACY";
    static final String RESUME_BODY_CHANGED = "RESUME_BODY_CHANGED";

    private final ProposalReviewRepository reviewRepository;
    private final ProposalReviewFindingRepository findingRepository;
    private final ProposalReviewIssueRepository issueRepository;
    private final ProposalReviewRunRepository runRepository;
    private final ProposalReviewJudgmentRepository judgmentRepository;
    private final ProposalReviewRunService runService;
    private final BidRequestRepository bidRequestRepository;
    private final BidDocumentService bidDocumentService;
    private final ProposalService proposalService;
    private final ComplianceService complianceService;
    private final DocumentCompositionService documentCompositionService;
    private final WinStrategyService winStrategyService;
    private final BidAnalysisService analysisService;
    private final AIWorkflowService aiWorkflowService;
    private final ProposalReviewRunner runner;
    private final ObjectMapper hashMapper;
    private final Clock clock;

    public ProposalReviewService(ProposalReviewRepository reviewRepository,
                                 ProposalReviewFindingRepository findingRepository,
                                 ProposalReviewIssueRepository issueRepository,
                                 ProposalReviewRunRepository runRepository,
                                 ProposalReviewJudgmentRepository judgmentRepository,
                                 ProposalReviewRunService runService,
                                 BidRequestRepository bidRequestRepository,
                                 BidDocumentService bidDocumentService,
                                 ProposalService proposalService,
                                 ComplianceService complianceService,
                                 DocumentCompositionService documentCompositionService,
                                 WinStrategyService winStrategyService,
                                 BidAnalysisService analysisService,
                                 @Lazy AIWorkflowService aiWorkflowService,
                                 @Lazy ProposalReviewRunner runner,
                                 ObjectMapper objectMapper,
                                 Clock clock) {
        this.reviewRepository = reviewRepository;
        this.findingRepository = findingRepository;
        this.issueRepository = issueRepository;
        this.runRepository = runRepository;
        this.judgmentRepository = judgmentRepository;
        this.runService = runService;
        this.bidRequestRepository = bidRequestRepository;
        this.bidDocumentService = bidDocumentService;
        this.proposalService = proposalService;
        this.complianceService = complianceService;
        this.documentCompositionService = documentCompositionService;
        this.winStrategyService = winStrategyService;
        this.analysisService = analysisService;
        this.aiWorkflowService = aiWorkflowService;
        this.runner = runner;
        // 지문은 저장된 JSON 의 키 차례와 상관없이 같은 내용이면 같아야 한다
        this.hashMapper = objectMapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.clock = clock;
    }

    /** 입찰 건 문서 하나와 그 문서의 절 (문서 구성 순서, 장 순서, 절 순서) */
    public record DocumentSections(BidDocument document, List<ProposalSection> sections) {
    }

    @Transactional(readOnly = true)
    public Overview overview(UUID bidRequestId) {
        return overviewOf(bidRequest(bidRequestId));
    }

    /** BIZ-147: 시작 조건이 맞으면 절마다 본문 지문을 남기고 첫 실행 줄을 만든 뒤 커밋 뒤에 실행을 순서대로 부른다 */
    @Transactional
    public Overview start(UUID bidRequestId, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        List<DocumentSections> tree = tree(bidRequest);
        StartBlocker blocker = startBlocker(bidRequest, tree, current(bidRequestId));
        if (blocker != null) {
            throw ProposalReviewException.notStartable(blocker);
        }
        List<Map<String, Object>> hashes = new ArrayList<>();
        for (DocumentSections doc : tree) {
            for (ProposalSection section : doc.sections()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("sectionId", section.getId().toString());
                row.put("hash", bodyHash(proposalService.getBlocks(section.getId())));
                hashes.add(row);
            }
        }
        ProposalReview review = reviewRepository.save(ProposalReview.builder()
                .bidRequestId(bidRequestId)
                .status(ReviewStatus.RUNNING)
                .evaluationMethod(evaluationMethod(bidRequestId))
                .sectionsJson(hashes)
                .startedBy(adminId)
                .startedAt(now())
                .build());
        UUID reviewId = review.getId();
        runService.openRun(reviewId, ReviewRunRole.REVIEWER_CLAUDE, 1);
        afterCommit(() -> runner.runAsync(bidRequestId, reviewId));
        log.info("[CR-212] 전체 리뷰 시작: bidRequest={}, review={}, sections={}", bidRequestId, reviewId, hashes.size());
        return overviewOf(bidRequest);
    }

    /**
     * BIZ-147 CR-220: 실패한 지금 회차를 실패한 단계부터 이어 한다. 조건이 맞지 않으면 바꾸는 것 없이 409 다.
     * 같은 회차와 실패한 실행 줄을 되돌리고 커밋 뒤에 실행 순서를 다시 부른다.
     */
    @Transactional
    public Overview resume(UUID bidRequestId, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        ProposalReview review = current(bidRequestId);
        String blocker = resumeBlocker(bidRequest, tree(bidRequest), review);
        if (blocker != null) {
            throw ProposalReviewException.notResumable(blocker);
        }
        UUID reviewId = review.getId();
        List<String> stale = runService.reopen(reviewId, adminId);
        afterCommit(() -> runner.resumeAsync(bidRequestId, reviewId, stale));
        log.info("[CR-220] 전체 리뷰 이어 하기: bidRequest={}, review={}, staleRuns={}", bidRequestId, reviewId, stale);
        return overviewOf(bidRequest);
    }

    /**
     * BIZ-146: 거부 사유가 하나라도 있으면 아무것도 바꾸지 않는다. 받으면 판정할 지적을 반영으로 바꾸고
     * 고칠 것으로 쓸 리뷰 지적이 걸린 절을 작성 중으로 둔 뒤 커밋 뒤에 문서 순서, 절 순서로 다시 쓴다.
     * 절을 미리 작성 중으로 두어 다시 쓰기가 완료되기 전의 시작과 반영을 막는다.
     */
    @Transactional
    public ApplyResult apply(UUID bidRequestId, List<UUID> issueIds, UUID adminId) {
        if (issueIds == null || issueIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "반영할 지적을 하나 이상 선택하세요");
        }
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        ProposalReview review = current(bidRequestId);
        List<DocumentSections> tree = tree(bidRequest);
        Map<UUID, ProposalSection> sections = sectionsById(tree);
        Map<UUID, ProposalReviewIssue> issues = new LinkedHashMap<>();
        Map<UUID, List<ProposalReviewFinding>> members = Map.of();
        if (review != null) {
            issueRepository.findByReviewIdOrderByOrderNoAsc(review.getId()).forEach(i -> issues.put(i.getId(), i));
            members = findingsByIssue(review.getId());
        }

        ApplyBlocker common = bidRequest.getState() != BidRequestState.REVIEW ? ApplyBlocker.NOT_IN_REVIEW
                : review != null && review.isRunning() ? ApplyBlocker.REVIEW_RUNNING
                : sections.values().stream().anyMatch(s -> s.getStatus() == SectionStatus.DRAFTING)
                ? ApplyBlocker.SECTION_DRAFTING
                : !noticeReady(bidRequest) ? ApplyBlocker.NOTICE_NOT_READY : null;
        Map<UUID, String> currentHashes = common != null ? Map.of() : currentHashes(sections.values());
        List<Rejection> rejected = new ArrayList<>();
        List<ProposalReviewIssue> chosen = new ArrayList<>();
        List<ProposalReviewFinding> fixes = new ArrayList<>();
        Map<UUID, UUID> issueOf = new HashMap<>();
        for (UUID issueId : new LinkedHashSet<>(issueIds)) {
            ProposalReviewIssue issue = issues.get(issueId);
            List<ProposalReviewFinding> inIssue = members.getOrDefault(issueId, List.of());
            List<ProposalReviewFinding> fix = fixFindings(inIssue);
            ApplyBlocker reason = common != null ? common
                    : issue == null || !issue.isOpen() ? ApplyBlocker.NOT_OPEN
                    : stale(issue, inIssue, review, currentHashes) ? ApplyBlocker.STALE
                    : fix.stream().flatMap(f -> f.sectionIds().stream()).anyMatch(id -> sections.get(id).isLocked())
                    ? ApplyBlocker.SECTION_LOCKED : null;
            if (reason != null) {
                rejected.add(new Rejection(issueId, reason.name()));
            } else {
                chosen.add(issue);
                fixes.addAll(fix);
                fix.forEach(f -> issueOf.put(f.getId(), issueId));
            }
        }
        if (!rejected.isEmpty()) {
            throw ProposalReviewException.notApplicable(rejected);
        }

        LocalDateTime now = now();
        chosen.forEach(i -> i.apply(adminId, now));
        List<SectionRewrite> rewrites = new ArrayList<>();
        List<RewriteSection> targets = new ArrayList<>();
        for (DocumentSections doc : tree) {
            for (ProposalSection section : doc.sections()) {
                List<Map<String, Object>> items = fixItems(section.getId(), fixes, issueOf);
                if (items.isEmpty()) {
                    continue;
                }
                Map<String, Object> fixNotes = new LinkedHashMap<>();
                fixNotes.put("source", "REVIEW");
                fixNotes.put("reviewId", review.getId().toString());
                fixNotes.put("items", items);
                proposalService.markDrafting(section.getId());
                rewrites.add(new SectionRewrite(doc.document().getId(), section.getId(), fixNotes));
                targets.add(new RewriteSection(doc.document().getDocumentType().name(), section.getId(), section.getTitle()));
            }
        }
        afterCommit(() -> aiWorkflowService.rewriteSectionsAsync(rewrites, adminId));
        log.info("[CR-212] 리뷰 지적 반영: bidRequest={}, review={}, issues={}, findings={}, sections={}",
                bidRequestId, review.getId(), chosen.size(), fixes.size(), rewrites.size());
        return new ApplyResult(targets);
    }

    /** BIZ-145: 받지 않음은 이유가 있어야 하고 처리 전 판정할 지적만 받는다 */
    @Transactional
    public Overview decline(UUID bidRequestId, UUID issueId, String reason, UUID adminId) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "받지 않는 이유를 적으세요");
        }
        if (reason.length() > BASIS_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이유는 " + BASIS_MAX + "자 이하로 적으세요");
        }
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        ProposalReview review = current(bidRequestId);
        ProposalReviewIssue issue = issueRepository.findById(issueId)
                .filter(i -> review != null && review.getId().equals(i.getReviewId()))
                .orElseThrow(ProposalReviewException::notOpen);
        if (!issue.isOpen()) {
            throw ProposalReviewException.notOpen();
        }
        issue.decline(reason.trim(), adminId, now());
        log.info("[CR-212] 리뷰 지적 받지 않음: bidRequest={}, issue={}", bidRequestId, issueId);
        return overviewOf(bidRequest);
    }

    /** 리뷰 중인 회차. 아니면 도구가 오류로 거부한다 */
    @Transactional(readOnly = true)
    public ProposalReview runningReview(UUID reviewId) {
        ProposalReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("리뷰 회차가 없습니다: " + reviewId));
        if (!review.isRunning()) {
            throw new IllegalArgumentException("리뷰 회차가 리뷰 중이 아닙니다: " + reviewId);
        }
        return review;
    }

    /** 입찰 건의 문서와 절. 문서 구성 순서, 장 순서, 절 순서다 */
    @Transactional(readOnly = true)
    public List<DocumentSections> documents(UUID bidRequestId) {
        return tree(bidRequest(bidRequestId));
    }

    /** get_review_section: 회차 입찰 건의 절이 아니면 거부한다 */
    @Transactional(readOnly = true)
    public Map<String, Object> reviewSection(UUID reviewId, UUID sectionId) {
        ProposalReview review = runningReview(reviewId);
        DocumentSections owner = null;
        ProposalSection section = null;
        for (DocumentSections doc : documents(review.getBidRequestId())) {
            for (ProposalSection s : doc.sections()) {
                if (s.getId().equals(sectionId)) {
                    owner = doc;
                    section = s;
                }
            }
        }
        if (section == null) {
            throw new IllegalArgumentException("이 회차 입찰 건의 절이 아닙니다: " + sectionId);
        }
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (ProposalBlock block : proposalService.getBlocks(sectionId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("blockId", block.getId().toString());
            row.put("blockType", block.getBlockType().name());
            row.put("text", ReviewPlaces.blockText(block));
            blocks.add(row);
        }
        List<Map<String, Object>> requirements = new ArrayList<>();
        for (Map<String, Object> req : complianceService.sectionRequirements(owner.document().getId(), section)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reqId", req.get("reqId"));
            row.put("text", req.get("text"));
            row.put("verb", req.get("verb"));
            row.put("answerForm", req.get("answerForm"));
            requirements.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sectionId", sectionId.toString());
        result.put("documentType", owner.document().getDocumentType().name());
        result.put("title", section.getTitle());
        result.put("formSection", section.hasFormSource());
        result.put("blocks", blocks);
        result.put("requirements", requirements);
        return result;
    }

    /**
     * BIZ-145: 그 검토관이 실행 중일 때만 받는다. 지적마다 저장 대조를 하고 통과한 것만 받은 차례로 쌓는다.
     * 빈 목록이거나 하나라도 저장하면 그 실행이 저장한 것으로 남긴다. 전부 걸리면 고쳐 다시 저장해야 한다.
     *
     * @return saved(수), rejected[{index, reasons[]}]
     */
    @Transactional
    public Map<String, Object> saveFindings(UUID reviewId, ReviewerSide reviewer, List<Map<String, Object>> findings) {
        ProposalReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("리뷰 회차가 없습니다: " + reviewId));
        if (reviewer == null) {
            return ReviewArgs.rejectAll(findings.size(), NO_REVIEWER);
        }
        ProposalReviewRun run = runRepository.findByReviewIdAndRoleAndRoundNo(reviewId, ReviewRunRole.of(reviewer), 1)
                .filter(ProposalReviewRun::isRunning).orElse(null);
        if (run == null || !review.isRunning()) {
            return ReviewArgs.rejectAll(findings.size(), NOT_RUNNING);
        }
        Set<UUID> sectionIds = sectionsById(documents(review.getBidRequestId())).keySet();
        ReviewPlaces places = new ReviewPlaces(proposalService, sectionIds);
        List<Map<String, Object>> rejected = new ArrayList<>();
        int saved = 0;
        int orderNo = (int) findingRepository.countByReviewId(reviewId);
        for (int i = 0; i < findings.size(); i++) {
            Map<String, Object> raw = findings.get(i);
            List<String> reasons = new ArrayList<>();
            ReviewFindingType type = ReviewArgs.findingType(raw.get("type"));
            if (type == null) {
                reasons.add(ReviewArgs.TYPE_REASON);
            }
            Boolean critical = ReviewArgs.bool(raw.get("critical"));
            if (critical == null) {
                reasons.add(ReviewArgs.CRITICAL_REASON);
            }
            List<Map<String, Object>> locations = List.of();
            if (raw.get("locations") instanceof List<?> list && !list.isEmpty()) {
                locations = places.check("locations", list, reasons);
            } else {
                reasons.add("locations 가 없습니다");
            }
            String problem = ReviewArgs.text(raw.get("problem"));
            String fixDirection = ReviewArgs.text(raw.get("fixDirection"));
            String basis = ReviewArgs.text(raw.get("basis"));
            ReviewArgs.checkText("problem", problem, PROBLEM_MAX, true, reasons);
            ReviewArgs.checkText("fixDirection", fixDirection, PROBLEM_MAX, true, reasons);
            ReviewArgs.checkText("basis", basis, BASIS_MAX, false, reasons);
            if (!reasons.isEmpty()) {
                rejected.add(ReviewArgs.rejection(i, reasons));
                continue;
            }
            findingRepository.save(ProposalReviewFinding.builder()
                    .reviewId(reviewId)
                    .orderNo(++orderNo)
                    .reviewer(reviewer)
                    .findingType(type)
                    .critical(critical)
                    .locationsJson(locations)
                    .problem(problem)
                    .fixDirection(fixDirection)
                    .basis(basis)
                    .build());
            saved++;
        }
        if (findings.isEmpty() || saved > 0) {
            LocalDateTime now = now();
            review.recordFindings(saved, now);
            run.recordSaved(now);
        }
        log.info("[CR-212] 리뷰 지적 저장: review={}, reviewer={}, saved={}, rejected={}", reviewId, reviewer, saved, rejected.size());
        return ReviewArgs.result(saved, rejected);
    }

    /** BIZ-147: 블록 차례, 블록 꼴, 내용으로 만든 SHA-256 */
    String bodyHash(List<ProposalBlock> blocks) {
        StringBuilder sb = new StringBuilder();
        for (ProposalBlock block : blocks) {
            sb.append(block.getBlockType().name()).append('\u0001');
            try {
                sb.append(hashMapper.writeValueAsString(block.getContentJson()));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("블록 내용을 읽지 못했습니다: " + block.getId(), e);
            }
            sb.append('\u0002');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** BIZ-145: 처리 전 판정할 지적에 들어 있는 리뷰 지적의 자리 가운데 한 절이라도 시작 때 지문과 지금 지문이 다르면 지남이다 */
    static boolean stale(ProposalReviewIssue issue, List<ProposalReviewFinding> members, ProposalReview review,
                         Map<UUID, String> currentHashes) {
        if (!issue.isOpen()) {
            return false;
        }
        for (ProposalReviewFinding finding : members) {
            for (UUID sectionId : finding.sectionIds()) {
                String then = review.sectionHash(sectionId);
                if (then == null || !then.equals(currentHashes.get(sectionId))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** BIZ-146: 판정관이 선택한 리뷰 지적이 고칠 것이다. 선택이 없으면(두 검토관 일치, 예전 회차) 들어 있는 지적 전부다 */
    static List<ProposalReviewFinding> fixFindings(List<ProposalReviewFinding> members) {
        List<ProposalReviewFinding> selected = members.stream().filter(ProposalReviewFinding::isSelected).toList();
        return selected.isEmpty() ? members : selected;
    }

    /**
     * 목록 순서 (T3-1 proposal_review_issues). 치명인 문제 맞음, 판단 필요, 문제 맞음, 판정 전, 문제 아님 순이고
     * 같은 칸 안은 order_no 순이다. 예전 회차는 치명 먼저, order_no 순이다
     */
    static Comparator<ProposalReviewIssue> listOrder(boolean legacy, Map<UUID, List<ProposalReviewFinding>> members) {
        if (legacy) {
            return Comparator.comparing((ProposalReviewIssue i) -> !critical(i, members.getOrDefault(i.getId(), List.of())))
                    .thenComparingInt(ProposalReviewIssue::getOrderNo);
        }
        return Comparator.comparingInt((ProposalReviewIssue i) -> bucket(i, members.getOrDefault(i.getId(), List.of())))
                .thenComparingInt(ProposalReviewIssue::getOrderNo);
    }

    private static int bucket(ProposalReviewIssue issue, List<ProposalReviewFinding> members) {
        ReviewVerdict verdict = issue.getVerdict();
        if (verdict == null) {
            return 3;
        }
        return switch (verdict) {
            case VALID -> critical(issue, members) ? 0 : 2;
            case NEEDS_DECISION -> 1;
            case NOT_VALID -> 4;
        };
    }

    /** 판정한 값이 있으면 그것이고 판정 전이면 들어 있는 지적 가운데 하나라도 치명이면 치명이다 */
    static boolean critical(ProposalReviewIssue issue, List<ProposalReviewFinding> members) {
        if (issue.getCritical() != null) {
            return issue.getCritical();
        }
        return members.stream().anyMatch(ProposalReviewFinding::isCritical);
    }

    static ReviewFindingType type(ProposalReviewIssue issue, List<ProposalReviewFinding> members) {
        if (issue.getFindingType() != null) {
            return issue.getFindingType();
        }
        return members.isEmpty() ? null : members.get(0).getFindingType();
    }

    static String foundBy(List<ProposalReviewFinding> members) {
        Set<ReviewerSide> sides = members.stream().map(ProposalReviewFinding::getReviewer).collect(Collectors.toSet());
        if (sides.size() > 1) {
            return BOTH;
        }
        return sides.isEmpty() ? null : sides.iterator().next().name();
    }

    private Map<UUID, String> currentHashes(Collection<ProposalSection> sections) {
        Map<UUID, String> hashes = new HashMap<>();
        for (ProposalSection section : sections) {
            hashes.put(section.getId(), bodyHash(proposalService.getBlocks(section.getId())));
        }
        return hashes;
    }

    /** 처리 전이 아닌 지적은 지문을 다시 셀 일이 없다 */
    private Map<UUID, String> currentHashesFor(List<ProposalReviewIssue> issues, Map<UUID, List<ProposalReviewFinding>> members,
                                               Map<UUID, ProposalSection> sections) {
        Set<UUID> ids = new HashSet<>();
        issues.stream().filter(ProposalReviewIssue::isOpen)
                .forEach(i -> members.getOrDefault(i.getId(), List.of()).forEach(f -> ids.addAll(f.sectionIds())));
        ids.retainAll(sections.keySet());
        return currentHashes(ids.stream().map(sections::get).toList());
    }

    private Overview overviewOf(BidRequest bidRequest) {
        UUID bidRequestId = bidRequest.getId();
        ProposalReview review = current(bidRequestId);
        List<DocumentSections> tree = tree(bidRequest);
        StartBlocker blocker = startBlocker(bidRequest, tree, review);
        String resumeBlocker = resumeBlocker(bidRequest, tree, review);
        if (review == null) {
            return new Overview(null, blocker == null, blocker == null ? null : blocker.name(), false, resumeBlocker,
                    Summary.EMPTY, List.of());
        }
        Map<UUID, ProposalSection> sections = sectionsById(tree);
        Map<UUID, BidDocument> sectionDocument = new HashMap<>();
        Map<UUID, Integer> sectionOrder = new HashMap<>();
        for (DocumentSections d : tree) {
            for (ProposalSection s : d.sections()) {
                sectionDocument.put(s.getId(), d.document());
                sectionOrder.put(s.getId(), sectionOrder.size());
            }
        }
        Map<UUID, List<ProposalReviewFinding>> members = findingsByIssue(review.getId());
        List<ProposalReviewIssue> issues = new ArrayList<>(issueRepository.findByReviewIdOrderByOrderNoAsc(review.getId()));
        issues.sort(listOrder(review.isLegacy(), members));
        Map<UUID, List<ProposalReviewJudgment>> judgments = issues.isEmpty() ? Map.of()
                : judgmentRepository.findByIssueIdIn(issues.stream().map(ProposalReviewIssue::getId).toList()).stream()
                .collect(Collectors.groupingBy(ProposalReviewJudgment::getIssueId));
        Map<UUID, String> currentHashes = currentHashesFor(issues, members, sections);

        List<Issue> views = new ArrayList<>();
        long valid = 0, critical = 0, needsDecision = 0, notValid = 0, open = 0, applied = 0, declined = 0, staleCount = 0;
        for (ProposalReviewIssue issue : issues) {
            List<ProposalReviewFinding> inIssue = members.getOrDefault(issue.getId(), List.of());
            ReviewVerdict verdict = issue.getVerdict();
            boolean counted = verdict != ReviewVerdict.NOT_VALID;
            boolean isCritical = critical(issue, inIssue);
            boolean stale = stale(issue, inIssue, review, currentHashes);
            valid += verdict == ReviewVerdict.VALID ? 1 : 0;
            needsDecision += verdict == ReviewVerdict.NEEDS_DECISION ? 1 : 0;
            notValid += verdict == ReviewVerdict.NOT_VALID ? 1 : 0;
            critical += counted && isCritical ? 1 : 0;
            open += counted && issue.isOpen() ? 1 : 0;
            applied += issue.getStatus() == ReviewFindingStatus.APPLIED ? 1 : 0;
            declined += issue.getStatus() == ReviewFindingStatus.DECLINED ? 1 : 0;
            staleCount += counted && stale ? 1 : 0;

            List<Finding> findingViews = new ArrayList<>();
            for (ProposalReviewFinding f : inIssue) {
                findingViews.add(new Finding(f.getId(), f.getReviewer(), f.getFindingType(), f.isCritical(),
                        locations(f, sections, sectionDocument, sectionOrder), f.getProblem(), f.getFixDirection(),
                        f.getBasis(), f.isSelected()));
            }
            List<Judgment> judgmentViews = judgments.getOrDefault(issue.getId(), List.of()).stream()
                    .sorted(Comparator.comparingInt(ProposalReviewJudgment::getRoundNo)
                            .thenComparingInt(j -> ReviewRunRole.JUDGES.indexOf(ReviewRunRole.of(j.getJudge()))))
                    .map(j -> new Judgment(j.getJudge(), j.getRoundNo(), j.getVerdict(), j.getReason(),
                            j.getQuotesJson() == null ? List.of() : j.getQuotesJson(), j.getWillChange(), j.getChanged()))
                    .toList();
            List<Criterion> criteria = issue.getCriteriaJson() == null ? List.of() : issue.getCriteriaJson().stream()
                    .map(c -> new Criterion(ReviewArgs.integer(c.get("no")), ReviewArgs.bool(c.get("passed")),
                            ReviewArgs.text(c.get("note"))))
                    .toList();
            views.add(new Issue(issue.getId(), views.size() + 1, issue.getKind(), verdict, issue.getVerdictSource(),
                    foundBy(inIssue), type(issue, inIssue), isCritical, issue.getStatus(), stale, issue.getDeclineReason(),
                    analysisService.person(issue.getDecidedBy()), issue.getDecidedAt(), issue.getArbiterReason(),
                    criteria, findingViews, judgmentViews));
        }
        List<Run> runs = runRepository.findByReviewIdOrderBySeqNoAsc(review.getId()).stream()
                .map(r -> new Run(r.getRole(), r.getRoundNo(), r.getSeqNo(), r.getStatus(), r.getStartedAt(),
                        r.getFinishedAt(), r.getFailureCode(), r.getFailureReason(), r.getResetsAt()))
                .toList();
        Review head = new Review(review.getId(), review.getStatus(), review.getPhase(), review.isLegacy(),
                review.getEvaluationMethod(), analysisService.person(review.getStartedBy()), review.getStartedAt(),
                review.getFinishedAt(), review.getFailureReason(), review.getFindingCount(), runs,
                review.getResumedBy() == null ? null : analysisService.person(review.getResumedBy()), review.getResumedAt());
        return new Overview(head, blocker == null, blocker == null ? null : blocker.name(), resumeBlocker == null,
                resumeBlocker, new Summary(valid, critical, needsDecision, notValid, open, applied, declined, staleCount), views);
    }

    private static List<Location> locations(ProposalReviewFinding f, Map<UUID, ProposalSection> sections,
                                            Map<UUID, BidDocument> sectionDocument, Map<UUID, Integer> sectionOrder) {
        List<Location> locations = new ArrayList<>();
        for (Map<String, Object> loc : f.getLocationsJson()) {
            UUID sectionId = UUID.fromString(String.valueOf(loc.get("sectionId")));
            ProposalSection section = sections.get(sectionId);
            BidDocument document = sectionDocument.get(sectionId);
            locations.add(new Location(document == null ? null : document.getDocumentType().name(),
                    document == null ? null : document.getId(), sectionId,
                    section == null ? null : section.getSubfactorLabel(),
                    section == null ? null : section.getTitle(), sectionOrder.get(sectionId),
                    UUID.fromString(String.valueOf(loc.get("blockId"))), String.valueOf(loc.get("quote"))));
        }
        return locations;
    }

    /** 제출 검사 알림 줄 (BID-COMP-004): 완료된 회차가 있는지, 처리 전 수, 지남 수. 판정할 지적 단위다 */
    @Transactional(readOnly = true)
    public Map<String, Object> submissionNotice(UUID bidRequestId) {
        Overview overview = overview(bidRequestId);
        Map<String, Object> notice = new LinkedHashMap<>();
        boolean done = overview.review() != null && overview.review().status() == ReviewStatus.DONE;
        notice.put("done", done);
        notice.put("finishedAt", done ? overview.review().finishedAt() : null);
        notice.put("open", done ? overview.summary().open() : 0);
        notice.put("stale", done ? overview.summary().stale() : 0);
        return notice;
    }

    /**
     * BIZ-147 CR-220: 이어 하기를 막는 사유 하나. 회차 없음, 실패가 아님, 예전 회차, 시작 조건, 본문이나 절 구성이 바뀜 차례로 본다.
     * 본문 지문은 실패 회차에서만 센다.
     */
    private String resumeBlocker(BidRequest bidRequest, List<DocumentSections> tree, ProposalReview review) {
        if (review == null) {
            return RESUME_NO_REVIEW;
        }
        if (!review.isFailed()) {
            return RESUME_NOT_FAILED;
        }
        if (review.isLegacy()) {
            return RESUME_LEGACY;
        }
        StartBlocker start = startBlocker(bidRequest, tree, review);
        if (start != null) {
            return start.name();
        }
        return bodyChanged(review, tree) ? RESUME_BODY_CHANGED : null;
    }

    /** 시작 때 남긴 절 지문과 지금 절 구성, 절마다 본문 지문이 하나라도 다르면 true */
    private boolean bodyChanged(ProposalReview review, List<DocumentSections> tree) {
        List<ProposalSection> sections = tree.stream().flatMap(d -> d.sections().stream()).toList();
        if (review.getSectionsJson() == null || review.getSectionsJson().size() != sections.size()) {
            return true;
        }
        Map<UUID, String> now = currentHashes(sections);
        return sections.stream().anyMatch(s -> !Objects.equals(review.sectionHash(s.getId()), now.get(s.getId())));
    }

    /** BIZ-147. 상태가 맞지 않으면 그 사유 하나를 낸다 */
    private StartBlocker startBlocker(BidRequest bidRequest, List<DocumentSections> tree, ProposalReview current) {
        if (bidRequest.getState() != BidRequestState.REVIEW) {
            return StartBlocker.REVIEW_NOT_IN_REVIEW;
        }
        List<ProposalSection> sections = tree.stream().flatMap(d -> d.sections().stream()).toList();
        if (sections.isEmpty()) {
            return StartBlocker.REVIEW_NO_SECTION;
        }
        if (sections.stream().anyMatch(s -> s.getStatus() == SectionStatus.DRAFTING || s.getStatus() == SectionStatus.PENDING)) {
            return StartBlocker.REVIEW_SECTION_DRAFTING;
        }
        if (current != null && current.isRunning()) {
            return StartBlocker.REVIEW_RUNNING;
        }
        if (!noticeReady(bidRequest)) {
            return StartBlocker.REVIEW_NOTICE_NOT_READY;
        }
        return null;
    }

    /** BIZ-162: 입찰 건이 쓸 분석이 완료된 공고문이 있는지. 공개 여부는 보지 않는다 */
    private boolean noticeReady(BidRequest bidRequest) {
        return documentCompositionService.noticeReady(bidRequest.getOpportunity().getId());
    }

    private List<DocumentSections> tree(BidRequest bidRequest) {
        List<DocumentSections> tree = new ArrayList<>();
        for (DocumentType type : documentCompositionService.compose(bidRequest.getOpportunity().getId()).documents()) {
            bidDocumentService.findOptionalByBidRequestAndType(bidRequest.getId(), type).ifPresent(document -> {
                List<ProposalSection> sections = new ArrayList<>();
                for (ProposalChapter chapter : proposalService.getChapters(document.getId())) {
                    sections.addAll(proposalService.getSections(chapter.getId()));
                }
                tree.add(new DocumentSections(document, sections));
            });
        }
        return tree;
    }

    private static Map<UUID, ProposalSection> sectionsById(List<DocumentSections> tree) {
        Map<UUID, ProposalSection> byId = new LinkedHashMap<>();
        tree.forEach(d -> d.sections().forEach(s -> byId.put(s.getId(), s)));
        return byId;
    }

    /** 판정할 지적마다 들어 있는 리뷰 지적. order_no 순이다 */
    private Map<UUID, List<ProposalReviewFinding>> findingsByIssue(UUID reviewId) {
        Map<UUID, List<ProposalReviewFinding>> byIssue = new LinkedHashMap<>();
        for (ProposalReviewFinding f : findingRepository.findByReviewIdOrderByOrderNoAsc(reviewId)) {
            if (f.getIssueId() != null) {
                byIssue.computeIfAbsent(f.getIssueId(), k -> new ArrayList<>()).add(f);
            }
        }
        return byIssue;
    }

    /** 고칠 것 가운데 그 절에 걸린 것. 인용은 그 절의 자리만 싣는다 */
    private static List<Map<String, Object>> fixItems(UUID sectionId, List<ProposalReviewFinding> fixes, Map<UUID, UUID> issueOf) {
        List<Map<String, Object>> items = new ArrayList<>();
        String id = sectionId.toString();
        for (ProposalReviewFinding f : fixes) {
            List<String> quotes = f.getLocationsJson().stream()
                    .filter(l -> id.equals(String.valueOf(l.get("sectionId"))))
                    .map(l -> String.valueOf(l.get("quote")))
                    .toList();
            if (quotes.isEmpty()) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("issueId", issueOf.get(f.getId()).toString());
            item.put("findingId", f.getId().toString());
            item.put("type", f.getFindingType().name());
            item.put("quotes", quotes);
            item.put("problem", f.getProblem());
            item.put("fixDirection", f.getFixDirection());
            item.put("basis", f.getBasis());
            items.add(item);
        }
        return items;
    }

    private String evaluationMethod(UUID bidRequestId) {
        Map<String, Object> design = winStrategyService.approvedForDesign(bidRequestId);
        Object method = design == null ? null : design.get("method");
        return method == null ? UNKNOWN_METHOD : method.toString();
    }

    private ProposalReview current(UUID bidRequestId) {
        return reviewRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId).orElse(null);
    }

    private BidRequest bidRequest(UUID bidRequestId) {
        return bidRequestRepository.findByIdWithDetails(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private BidRequest lockedBidRequest(UUID bidRequestId) {
        return bidRequestRepository.findByIdForUpdate(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
