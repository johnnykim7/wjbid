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
import com.biddingagency.domain.proposal.service.SectionBodyCheck;
import com.biddingagency.domain.review.ProposalReviewException;
import com.biddingagency.domain.review.ProposalReviewException.ApplyBlocker;
import com.biddingagency.domain.review.ProposalReviewException.StartBlocker;
import com.biddingagency.domain.review.dto.ProposalReviewDto.ApplyResult;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Finding;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Location;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Overview;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Rejection;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Review;
import com.biddingagency.domain.review.dto.ProposalReviewDto.RewriteSection;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Summary;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ReviewFindingStatus;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.repository.ProposalReviewFindingRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRepository;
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

/**
 * 전체 리뷰 (CR-174, BID-DOC-012, BIZ-144~147).
 *
 * 관리자 검토인 입찰 건의 문서와 절을 워크플로우가 한 번에 읽고 리뷰 지적을 저장한다. 리뷰는 본문을 고치지 않는다.
 * 관리자가 지적을 반영하면 지적이 걸린 절을 고칠 것을 실어 다시 쓰고, 받지 않으면 이유를 남긴다.
 * Aimbase 호출과 기다림은 {@link AIWorkflowService} 가 맡는다.
 */
@Slf4j
@Service
public class ProposalReviewService {

    public static final String RESTART_REASON = "서버가 다시 시작되어 리뷰가 멈췄습니다";
    public static final String NOT_SAVED_REASON = "리뷰가 지적을 저장하지 않았습니다";
    public static final String UNKNOWN_METHOD = "UNKNOWN";
    static final String NOT_RUNNING = "리뷰 회차가 리뷰 중이 아닙니다. 저장하지 않았습니다";
    static final int PROBLEM_MAX = 2000;
    static final int BASIS_MAX = 1000;

    private final ProposalReviewRepository reviewRepository;
    private final ProposalReviewFindingRepository findingRepository;
    private final BidRequestRepository bidRequestRepository;
    private final BidDocumentService bidDocumentService;
    private final ProposalService proposalService;
    private final ComplianceService complianceService;
    private final DocumentCompositionService documentCompositionService;
    private final WinStrategyService winStrategyService;
    private final BidAnalysisService analysisService;
    private final AIWorkflowService aiWorkflowService;
    private final ObjectMapper hashMapper;
    private final Clock clock;

    public ProposalReviewService(ProposalReviewRepository reviewRepository,
                                 ProposalReviewFindingRepository findingRepository,
                                 BidRequestRepository bidRequestRepository,
                                 BidDocumentService bidDocumentService,
                                 ProposalService proposalService,
                                 ComplianceService complianceService,
                                 DocumentCompositionService documentCompositionService,
                                 WinStrategyService winStrategyService,
                                 BidAnalysisService analysisService,
                                 @Lazy AIWorkflowService aiWorkflowService,
                                 ObjectMapper objectMapper,
                                 Clock clock) {
        this.reviewRepository = reviewRepository;
        this.findingRepository = findingRepository;
        this.bidRequestRepository = bidRequestRepository;
        this.bidDocumentService = bidDocumentService;
        this.proposalService = proposalService;
        this.complianceService = complianceService;
        this.documentCompositionService = documentCompositionService;
        this.winStrategyService = winStrategyService;
        this.analysisService = analysisService;
        this.aiWorkflowService = aiWorkflowService;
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

    /** BIZ-147: 시작 조건이 맞으면 절마다 본문 지문을 남기고 커밋 뒤에 워크플로우를 부른다 */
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
        afterCommit(() -> aiWorkflowService.runReviewAsync(bidRequestId, reviewId));
        log.info("[CR-174] 전체 리뷰 시작: bidRequest={}, review={}, sections={}", bidRequestId, reviewId, hashes.size());
        return overviewOf(bidRequest);
    }

    /**
     * BIZ-146: 거부 사유가 하나라도 있으면 아무것도 바꾸지 않는다. 받으면 지적을 반영으로 바꾸고
     * 걸린 절을 작성 중으로 둔 뒤 커밋 뒤에 문서 순서, 절 순서로 다시 쓴다.
     * 절을 미리 작성 중으로 두어 다시 쓰기가 끝나기 전의 시작과 반영을 막는다.
     */
    @Transactional
    public ApplyResult apply(UUID bidRequestId, List<UUID> findingIds, UUID adminId) {
        if (findingIds == null || findingIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "반영할 지적을 하나 이상 선택하세요");
        }
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        ProposalReview review = current(bidRequestId);
        List<DocumentSections> tree = tree(bidRequest);
        Map<UUID, ProposalSection> sections = sectionsById(tree);
        Map<UUID, ProposalReviewFinding> findings = new LinkedHashMap<>();
        if (review != null) {
            findingRepository.findByReviewIdOrderByOrderNoAsc(review.getId()).forEach(f -> findings.put(f.getId(), f));
        }

        ApplyBlocker common = bidRequest.getState() != BidRequestState.REVIEW ? ApplyBlocker.NOT_IN_REVIEW
                : review != null && review.isRunning() ? ApplyBlocker.REVIEW_RUNNING
                : sections.values().stream().anyMatch(s -> s.getStatus() == SectionStatus.DRAFTING)
                ? ApplyBlocker.SECTION_DRAFTING
                : !noticeReady(bidRequest) ? ApplyBlocker.NOTICE_NOT_READY : null;
        Map<UUID, String> currentHashes = common != null ? Map.of() : currentHashes(sections.values());
        List<Rejection> rejected = new ArrayList<>();
        List<ProposalReviewFinding> chosen = new ArrayList<>();
        for (UUID findingId : new LinkedHashSet<>(findingIds)) {
            ProposalReviewFinding finding = findings.get(findingId);
            ApplyBlocker reason = common != null ? common
                    : finding == null || !finding.isOpen() ? ApplyBlocker.NOT_OPEN
                    : stale(finding, review, currentHashes) ? ApplyBlocker.STALE
                    : finding.sectionIds().stream().anyMatch(id -> sections.get(id).isLocked())
                    ? ApplyBlocker.SECTION_LOCKED : null;
            if (reason != null) {
                rejected.add(new Rejection(findingId, reason.name()));
            } else {
                chosen.add(finding);
            }
        }
        if (!rejected.isEmpty()) {
            throw ProposalReviewException.notApplicable(rejected);
        }

        LocalDateTime now = now();
        chosen.forEach(f -> f.apply(adminId, now));
        List<SectionRewrite> rewrites = new ArrayList<>();
        List<RewriteSection> targets = new ArrayList<>();
        for (DocumentSections doc : tree) {
            for (ProposalSection section : doc.sections()) {
                List<Map<String, Object>> items = fixItems(section.getId(), chosen);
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
        log.info("[CR-174] 리뷰 지적 반영: bidRequest={}, review={}, findings={}, sections={}",
                bidRequestId, review.getId(), chosen.size(), rewrites.size());
        return new ApplyResult(targets);
    }

    /** BIZ-145: 받지 않음은 이유가 있어야 하고 처리 전 지적만 받는다 */
    @Transactional
    public Overview decline(UUID bidRequestId, UUID findingId, String reason, UUID adminId) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "받지 않는 이유를 적으세요");
        }
        if (reason.length() > BASIS_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "이유는 " + BASIS_MAX + "자 이하로 적으세요");
        }
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        ProposalReview review = current(bidRequestId);
        ProposalReviewFinding finding = findingRepository.findById(findingId)
                .filter(f -> review != null && review.getId().equals(f.getReviewId()))
                .orElseThrow(ProposalReviewException::notOpen);
        if (!finding.isOpen()) {
            throw ProposalReviewException.notOpen();
        }
        finding.decline(reason.trim(), adminId, now());
        log.info("[CR-174] 리뷰 지적 받지 않음: bidRequest={}, finding={}", bidRequestId, findingId);
        return overviewOf(bidRequest);
    }

    /** BIZ-147: 워크플로우가 끝났을 때 지적 저장이 한 번도 없었으면 실패다 */
    @Transactional
    public void finishRun(UUID reviewId) {
        reviewRepository.findById(reviewId).filter(ProposalReview::isRunning).ifPresent(review -> {
            if (review.getFindingsSavedAt() != null) {
                review.markDone(now());
                log.info("[CR-174] 전체 리뷰 끝: review={}, findings={}", reviewId, review.getFindingCount());
            } else {
                review.markFailed(NOT_SAVED_REASON, now());
                log.warn("[CR-174] 전체 리뷰 실패, 지적 저장 없음: review={}", reviewId);
            }
        });
    }

    @Transactional
    public void markFailed(UUID reviewId, String reason) {
        reviewRepository.findById(reviewId).filter(ProposalReview::isRunning)
                .ifPresent(review -> review.markFailed(reason, now()));
    }

    /** BIZ-147: 서버가 뜰 때 리뷰 중인 회차는 이어 갈 작업이 없으므로 실패로 둔다 */
    @Transactional
    public int failInterrupted() {
        List<ProposalReview> running = reviewRepository.findByStatus(ReviewStatus.RUNNING);
        running.forEach(r -> r.markFailed(RESTART_REASON, now()));
        return running.size();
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
            row.put("text", blockText(block));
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
     * BIZ-145: 지적마다 저장 대조를 하고 통과한 것만 받은 차례로 쌓는다. 리뷰 중이 아니면 전부 거부한다.
     * 빈 목록이거나 하나라도 저장하면 지적 저장을 한 것으로 남긴다. 전부 걸리면 고쳐 다시 저장해야 한다.
     *
     * @return saved(수), rejected[{index, reasons[]}]
     */
    @Transactional
    public Map<String, Object> saveFindings(UUID reviewId, List<Map<String, Object>> findings) {
        ProposalReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("리뷰 회차가 없습니다: " + reviewId));
        List<Map<String, Object>> rejected = new ArrayList<>();
        int saved = 0;
        if (!review.isRunning()) {
            for (int i = 0; i < findings.size(); i++) {
                rejected.add(rejection(i, List.of(NOT_RUNNING)));
            }
        } else {
            Map<UUID, ProposalSection> sections = sectionsById(documents(review.getBidRequestId()));
            Map<UUID, Map<UUID, String>> blockTexts = new HashMap<>();
            int orderNo = (int) findingRepository.countByReviewId(reviewId);
            for (int i = 0; i < findings.size(); i++) {
                Map<String, Object> raw = findings.get(i);
                List<String> reasons = new ArrayList<>();
                ReviewFindingType type = findingType(raw.get("type"));
                if (type == null) {
                    reasons.add("type 이 CONSISTENCY, COMPLIANCE, READABILITY, PROOF, EXPRESSION 가운데 하나가 아닙니다");
                }
                Boolean critical = bool(raw.get("critical"));
                if (critical == null) {
                    reasons.add("critical 이 true 나 false 가 아닙니다");
                }
                List<Map<String, Object>> locations = locations(raw.get("locations"), sections, blockTexts, reasons);
                String problem = text(raw.get("problem"));
                String fixDirection = text(raw.get("fixDirection"));
                String basis = text(raw.get("basis"));
                checkText("problem", problem, PROBLEM_MAX, true, reasons);
                checkText("fixDirection", fixDirection, PROBLEM_MAX, true, reasons);
                checkText("basis", basis, BASIS_MAX, false, reasons);
                if (!reasons.isEmpty()) {
                    rejected.add(rejection(i, reasons));
                    continue;
                }
                findingRepository.save(ProposalReviewFinding.builder()
                        .reviewId(reviewId)
                        .orderNo(++orderNo)
                        .findingType(type)
                        .critical(critical)
                        .locationsJson(locations)
                        .problem(problem)
                        .fixDirection(fixDirection)
                        .basis(basis)
                        .status(ReviewFindingStatus.OPEN)
                        .build());
                saved++;
            }
            if (findings.isEmpty() || saved > 0) {
                review.recordFindings(saved, now());
            }
        }
        log.info("[CR-174] 리뷰 지적 저장: review={}, saved={}, rejected={}", reviewId, saved, rejected.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("saved", saved);
        result.put("rejected", rejected);
        return result;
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

    /** BIZ-145: 처리 전 지적의 자리 가운데 한 절이라도 시작 때 지문과 지금 지문이 다르면 지남이다 */
    static boolean stale(ProposalReviewFinding finding, ProposalReview review, Map<UUID, String> currentHashes) {
        if (!finding.isOpen()) {
            return false;
        }
        for (UUID sectionId : finding.sectionIds()) {
            String then = review.sectionHash(sectionId);
            if (then == null || !then.equals(currentHashes.get(sectionId))) {
                return true;
            }
        }
        return false;
    }

    private Map<UUID, String> currentHashes(Collection<ProposalSection> sections) {
        Map<UUID, String> hashes = new HashMap<>();
        for (ProposalSection section : sections) {
            hashes.put(section.getId(), bodyHash(proposalService.getBlocks(section.getId())));
        }
        return hashes;
    }

    /** 처리 전이 아닌 지적이나 지금 회차가 없는 건은 지문을 다시 셀 일이 없다 */
    private Map<UUID, String> currentHashesFor(List<ProposalReviewFinding> findings, Map<UUID, ProposalSection> sections) {
        Set<UUID> ids = new HashSet<>();
        findings.stream().filter(ProposalReviewFinding::isOpen).forEach(f -> ids.addAll(f.sectionIds()));
        ids.retainAll(sections.keySet());
        return currentHashes(ids.stream().map(sections::get).toList());
    }

    private Overview overviewOf(BidRequest bidRequest) {
        UUID bidRequestId = bidRequest.getId();
        ProposalReview review = current(bidRequestId);
        List<DocumentSections> tree = tree(bidRequest);
        StartBlocker blocker = startBlocker(bidRequest, tree, review);
        if (review == null) {
            return new Overview(null, blocker == null, blocker == null ? null : blocker.name(),
                    new Summary(0, 0, 0, 0, 0), List.of());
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
        List<ProposalReviewFinding> findings = new ArrayList<>(findingRepository.findByReviewIdOrderByOrderNoAsc(review.getId()));
        findings.sort(Comparator.comparing((ProposalReviewFinding f) -> !f.isCritical())
                .thenComparing(ProposalReviewFinding::getOrderNo));
        Map<UUID, String> currentHashes = currentHashesFor(findings, sections);

        List<Finding> views = new ArrayList<>();
        long critical = 0, open = 0, applied = 0, declined = 0, staleCount = 0;
        for (ProposalReviewFinding f : findings) {
            boolean stale = stale(f, review, currentHashes);
            critical += f.isCritical() ? 1 : 0;
            open += f.getStatus() == ReviewFindingStatus.OPEN ? 1 : 0;
            applied += f.getStatus() == ReviewFindingStatus.APPLIED ? 1 : 0;
            declined += f.getStatus() == ReviewFindingStatus.DECLINED ? 1 : 0;
            staleCount += stale ? 1 : 0;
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
            views.add(new Finding(f.getId(), views.size() + 1, f.getFindingType(), f.isCritical(), locations,
                    f.getProblem(), f.getFixDirection(), f.getBasis(), f.getStatus(), stale, f.getDeclineReason(),
                    analysisService.person(f.getDecidedBy()), f.getDecidedAt()));
        }
        Review head = new Review(review.getId(), review.getStatus(), review.getEvaluationMethod(),
                analysisService.person(review.getStartedBy()), review.getStartedAt(), review.getFinishedAt(),
                review.getFailureReason(), review.getFindingCount());
        return new Overview(head, blocker == null, blocker == null ? null : blocker.name(),
                new Summary(critical, open, applied, declined, staleCount), views);
    }

    /** 제출 검사 알림 줄 (BID-COMP-004): 끝난 회차가 있는지, 처리 전 수, 지남 수 */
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

    /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 있는지. 공개 여부는 보지 않는다 */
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

    /** 반영할 지적 가운데 그 절에 걸린 것. 인용은 그 절의 자리만 싣는다 */
    private static List<Map<String, Object>> fixItems(UUID sectionId, List<ProposalReviewFinding> chosen) {
        List<Map<String, Object>> items = new ArrayList<>();
        String id = sectionId.toString();
        for (ProposalReviewFinding f : chosen) {
            List<String> quotes = f.getLocationsJson().stream()
                    .filter(l -> id.equals(String.valueOf(l.get("sectionId"))))
                    .map(l -> String.valueOf(l.get("quote")))
                    .toList();
            if (quotes.isEmpty()) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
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

    private List<Map<String, Object>> locations(Object raw, Map<UUID, ProposalSection> sections,
                                                Map<UUID, Map<UUID, String>> blockTexts, List<String> reasons) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            reasons.add("locations 가 없습니다");
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> loc = list.get(i) instanceof Map<?, ?> m ? castMap(m) : Map.of();
            String at = "locations[" + i + "] ";
            UUID sectionId = parseUuid(loc.get("sectionId"));
            UUID blockId = parseUuid(loc.get("blockId"));
            String quote = text(loc.get("quote"));
            if (sectionId == null || !sections.containsKey(sectionId)) {
                reasons.add(at + "sectionId 가 이 입찰 건의 절이 아닙니다");
                continue;
            }
            Map<UUID, String> texts = blockTexts.computeIfAbsent(sectionId, id -> {
                Map<UUID, String> byBlock = new HashMap<>();
                proposalService.getBlocks(id).forEach(b -> byBlock.put(b.getId(), blockText(b)));
                return byBlock;
            });
            if (blockId == null || !texts.containsKey(blockId)) {
                reasons.add(at + "blockId 가 그 절의 블록이 아닙니다");
                continue;
            }
            if (quote == null) {
                reasons.add(at + "quote 가 비었습니다");
                continue;
            }
            if (!normalize(texts.get(blockId)).contains(normalize(quote))) {
                reasons.add(at + "quote 가 그 블록 글에 그대로 없습니다");
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sectionId", sectionId.toString());
            row.put("blockId", blockId.toString());
            row.put("quote", quote);
            out.add(row);
        }
        return out;
    }

    static String blockText(ProposalBlock block) {
        return String.join("\n", SectionBodyCheck.lines(block.getContentJson()));
    }

    static String normalize(String s) {
        return s.replaceAll("[\\s\\u00A0]+", " ").trim();
    }

    private static void checkText(String field, String value, int max, boolean required, List<String> reasons) {
        if (value == null) {
            if (required) {
                reasons.add(field + " 가 비었습니다");
            }
        } else if (value.length() > max) {
            reasons.add(field + " 가 " + max + "자를 넘습니다");
        }
    }

    private static ReviewFindingType findingType(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return ReviewFindingType.valueOf(raw.toString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Boolean bool(Object raw) {
        if (raw instanceof Boolean b) {
            return b;
        }
        if (raw != null && ("true".equalsIgnoreCase(raw.toString()) || "false".equalsIgnoreCase(raw.toString()))) {
            return Boolean.parseBoolean(raw.toString());
        }
        return null;
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static UUID parseUuid(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw.toString().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }

    private static Map<String, Object> rejection(int index, List<String> reasons) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("index", index);
        r.put("reasons", reasons);
        return r;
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
