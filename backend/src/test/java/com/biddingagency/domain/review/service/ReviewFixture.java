package com.biddingagency.domain.review.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewJudgment;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.domain.review.repository.ProposalReviewFindingRepository;
import com.biddingagency.domain.review.repository.ProposalReviewIssueRepository;
import com.biddingagency.domain.review.repository.ProposalReviewJudgmentRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRunRepository;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.common.BaseEntity;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 전체 리뷰 시험이 함께 쓰는 틀 (CR-212). 리뷰 저장소 다섯을 메모리 목록으로 흉내 내고
 * 실행 줄, 대조, 심사, 조회 서비스를 실제 객체로 잇는다. 실행 순서 시험만 실제 {@link ProposalReviewRunner} 를 쓰고
 * 나머지는 시작이 실행 순서를 부르는지만 본다.
 */
final class ReviewFixture {

    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 30, 12, 0);

    final ProposalReviewRepository reviewRepository = mock(ProposalReviewRepository.class);
    final ProposalReviewFindingRepository findingRepository = mock(ProposalReviewFindingRepository.class);
    final ProposalReviewIssueRepository issueRepository = mock(ProposalReviewIssueRepository.class);
    final ProposalReviewRunRepository runRepository = mock(ProposalReviewRunRepository.class);
    final ProposalReviewJudgmentRepository judgmentRepository = mock(ProposalReviewJudgmentRepository.class);
    final BidRequestRepository bidRequestRepository = mock(BidRequestRepository.class);
    final BidDocumentService bidDocumentService = mock(BidDocumentService.class);
    final ProposalService proposalService = mock(ProposalService.class);
    final ComplianceService complianceService = mock(ComplianceService.class);
    final DocumentCompositionService documentCompositionService = mock(DocumentCompositionService.class);
    final WinStrategyService winStrategyService = mock(WinStrategyService.class);
    final BidAnalysisService analysisService = mock(BidAnalysisService.class);
    final AIWorkflowService aiWorkflowService = mock(AIWorkflowService.class);
    final ProposalReviewRunner runnerCalled = mock(ProposalReviewRunner.class);
    final LLMPlatformClient llm = mock(LLMPlatformClient.class);

    final List<ProposalReview> reviews = new ArrayList<>();
    final List<ProposalReviewFinding> findings = new ArrayList<>();
    final List<ProposalReviewIssue> issues = new ArrayList<>();
    final List<ProposalReviewRun> runs = new ArrayList<>();
    final List<ProposalReviewJudgment> judgments = new ArrayList<>();
    final Map<UUID, List<ProposalBlock>> blocks = new HashMap<>();
    final List<ProposalSection> technicalSections = new ArrayList<>();
    final List<ProposalSection> pastSections = new ArrayList<>();
    final UUID adminId = UUID.randomUUID();

    final BidRequest bid;
    final BidDocument technical;
    final BidDocument pastPerformance;

    final ProposalReviewRunService runService;
    final ProposalReviewService service;
    final ProposalReviewJudgeService judgeService;
    final ProposalReviewRunner runner;

    ReviewFixture() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        runService = new ProposalReviewRunService(reviewRepository, runRepository, issueRepository, findingRepository,
                judgmentRepository, clock);
        service = new ProposalReviewService(reviewRepository, findingRepository, issueRepository, runRepository,
                judgmentRepository, runService, bidRequestRepository, bidDocumentService, proposalService,
                complianceService, documentCompositionService, winStrategyService, analysisService, aiWorkflowService,
                runnerCalled, new ObjectMapper(), clock);
        judgeService = new ProposalReviewJudgeService(reviewRepository, runRepository, issueRepository, findingRepository,
                judgmentRepository, service, proposalService, complianceService, clock);
        runner = new ProposalReviewRunner(runService, judgeService, llm);

        Opportunity opportunity = TestHelper.withId(Opportunity.builder().build());
        bid = TestHelper.withId(BidRequest.builder().opportunity(opportunity).state(BidRequestState.REVIEW)
                .stateHistory(new ArrayList<>()).build());
        when(bidRequestRepository.findByIdForUpdate(bid.getId())).thenReturn(Optional.of(bid));
        when(bidRequestRepository.findByIdWithDetails(bid.getId())).thenReturn(Optional.of(bid));
        when(documentCompositionService.compose(opportunity.getId())).thenReturn(new DocumentComposition(
                List.of(DocumentType.TECHNICAL_PROPOSAL, DocumentType.PAST_PERFORMANCE),
                DocumentType.TECHNICAL_PROPOSAL, Map.of()));
        when(documentCompositionService.noticeReady(any())).thenReturn(true);

        technical = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(DocumentType.TECHNICAL_PROPOSAL).build());
        pastPerformance = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(DocumentType.PAST_PERFORMANCE).build());
        document(technical, technicalSections);
        document(pastPerformance, pastSections);

        when(proposalService.getBlocks(any())).thenAnswer(inv -> blocks.getOrDefault(inv.<UUID>getArgument(0), List.of()));
        when(complianceService.sectionRequirements(any(), any())).thenReturn(List.of());

        stubReviews();
        stubFindings();
        stubIssues();
        stubRuns();
        stubJudgments();
    }

    private void document(BidDocument document, List<ProposalSection> sections) {
        ProposalChapter chapter = TestHelper.withId(ProposalChapter.builder().documentId(document.getId()).build());
        when(bidDocumentService.findOptionalByBidRequestAndType(bid.getId(), document.getDocumentType()))
                .thenReturn(Optional.of(document));
        when(proposalService.getChapters(document.getId())).thenReturn(List.of(chapter));
        when(proposalService.getSections(chapter.getId())).thenReturn(sections);
    }

    private void stubReviews() {
        when(reviewRepository.save(any())).thenAnswer(inv -> keep(reviews, inv.<ProposalReview>getArgument(0)));
        when(reviewRepository.findById(any())).thenAnswer(inv -> byId(reviews, inv.getArgument(0)));
        when(reviewRepository.findFirstByBidRequestIdOrderByStartedAtDesc(any())).thenAnswer(inv ->
                reviews.stream().filter(r -> r.getBidRequestId().equals(inv.getArgument(0)))
                        .reduce((a, b) -> b.getStartedAt().isBefore(a.getStartedAt()) ? a : b));
        when(reviewRepository.findByStatus(any())).thenAnswer(inv ->
                reviews.stream().filter(r -> r.getStatus() == inv.getArgument(0)).toList());
    }

    private void stubFindings() {
        when(findingRepository.save(any())).thenAnswer(inv -> keep(findings, inv.<ProposalReviewFinding>getArgument(0)));
        when(findingRepository.findById(any())).thenAnswer(inv -> byId(findings, inv.getArgument(0)));
        when(findingRepository.findByReviewIdOrderByOrderNoAsc(any())).thenAnswer(inv ->
                findings.stream().filter(f -> f.getReviewId().equals(inv.getArgument(0)))
                        .sorted(Comparator.comparingInt(ProposalReviewFinding::getOrderNo)).toList());
        when(findingRepository.countByReviewId(any())).thenAnswer(inv ->
                (int) findings.stream().filter(f -> f.getReviewId().equals(inv.getArgument(0))).count());
        doAnswer(inv -> {
            List<ProposalReviewFinding> gone = new ArrayList<>();
            inv.<Iterable<ProposalReviewFinding>>getArgument(0).forEach(gone::add);
            findings.removeAll(gone);
            return null;
        }).when(findingRepository).deleteAll(anyIterable());
    }

    private void stubIssues() {
        when(issueRepository.save(any())).thenAnswer(inv -> keep(issues, inv.<ProposalReviewIssue>getArgument(0)));
        when(issueRepository.findById(any())).thenAnswer(inv -> byId(issues, inv.getArgument(0)));
        when(issueRepository.findByReviewIdOrderByOrderNoAsc(any())).thenAnswer(inv ->
                issues.stream().filter(i -> i.getReviewId().equals(inv.getArgument(0)))
                        .sorted(Comparator.comparingInt(ProposalReviewIssue::getOrderNo)).toList());
    }

    private void stubRuns() {
        when(runRepository.save(any())).thenAnswer(inv -> keep(runs, inv.<ProposalReviewRun>getArgument(0)));
        when(runRepository.findById(any())).thenAnswer(inv -> byId(runs, inv.getArgument(0)));
        when(runRepository.findByReviewIdOrderBySeqNoAsc(any())).thenAnswer(inv ->
                runs.stream().filter(r -> r.getReviewId().equals(inv.getArgument(0)))
                        .sorted(Comparator.comparingInt(ProposalReviewRun::getSeqNo)).toList());
        when(runRepository.findByReviewIdAndRoleAndRoundNo(any(), any(), anyInt())).thenAnswer(inv ->
                runs.stream().filter(r -> r.getReviewId().equals(inv.getArgument(0))
                        && r.getRole() == inv.getArgument(1) && r.getRoundNo() == inv.<Integer>getArgument(2)).findFirst());
        when(runRepository.findByStatus(any())).thenAnswer(inv ->
                runs.stream().filter(r -> r.getStatus() == inv.getArgument(0)).toList());
        when(runRepository.countByReviewId(any())).thenAnswer(inv ->
                (int) runs.stream().filter(r -> r.getReviewId().equals(inv.getArgument(0))).count());
    }

    private void stubJudgments() {
        when(judgmentRepository.save(any())).thenAnswer(inv -> keep(judgments, inv.<ProposalReviewJudgment>getArgument(0)));
        when(judgmentRepository.findByIssueIdIn(any())).thenAnswer(inv -> {
            Collection<UUID> ids = inv.getArgument(0);
            return judgments.stream().filter(j -> ids.contains(j.getIssueId())).toList();
        });
        doAnswer(inv -> {
            List<ProposalReviewJudgment> gone = new ArrayList<>();
            inv.<Iterable<ProposalReviewJudgment>>getArgument(0).forEach(gone::add);
            judgments.removeAll(gone);
            return null;
        }).when(judgmentRepository).deleteAll(anyIterable());
        when(judgmentRepository.findByIssueIdAndJudgeAndRoundNo(any(), any(), anyInt())).thenAnswer(inv ->
                judgments.stream().filter(j -> j.getIssueId().equals(inv.getArgument(0))
                        && j.getJudge() == inv.getArgument(1) && j.getRoundNo() == inv.<Integer>getArgument(2)).findFirst());
    }

    private static <T extends BaseEntity> T keep(List<T> into, T entity) {
        if (entity.getId() == null) {
            TestHelper.withId(entity);
        }
        if (!into.contains(entity)) {
            into.add(entity);
        }
        return entity;
    }

    private static <T extends BaseEntity> Optional<T> byId(List<T> from, Object id) {
        return from.stream().filter(e -> e.getId().equals(id)).findFirst();
    }

    // 문서와 절

    ProposalSection section(List<ProposalSection> into, String title, SectionStatus status) {
        ProposalSection section = TestHelper.withId(ProposalSection.builder().title(title).status(status).build());
        into.add(section);
        blocks.put(section.getId(), new ArrayList<>());
        return section;
    }

    ProposalSection section(String title) {
        return section(technicalSections, title, SectionStatus.DRAFTED);
    }

    ProposalBlock block(ProposalSection section, String text) {
        ProposalBlock block = TestHelper.withId(ProposalBlock.builder().sectionId(section.getId())
                .blockType(BlockType.PARAGRAPH).contentJson(paragraph(text)).build());
        blocks.get(section.getId()).add(block);
        return block;
    }

    void rewriteBlock(ProposalSection section, int index, String text) {
        blocks.get(section.getId()).set(index, TestHelper.withId(ProposalBlock.builder().sectionId(section.getId())
                .blockType(BlockType.PARAGRAPH).contentJson(paragraph(text)).build()));
    }

    static Map<String, Object> paragraph(String text) {
        return Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text)));
    }

    // 도구가 받는 값

    static Map<String, Object> finding(String type, boolean critical, ProposalSection section, ProposalBlock block,
                                       String quote) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("type", type);
        f.put("critical", critical);
        f.put("locations", List.of(location(section, block, quote)));
        f.put("problem", "업체 이름 표기가 문서마다 다릅니다");
        f.put("fixDirection", "company 의 이름으로 맞춥니다");
        f.put("basis", "company.companyName");
        return f;
    }

    static Map<String, Object> location(ProposalSection section, ProposalBlock block, String quote) {
        Map<String, Object> loc = new LinkedHashMap<>();
        loc.put("sectionId", section.getId().toString());
        loc.put("blockId", block.getId().toString());
        loc.put("quote", quote);
        return loc;
    }

    static Map<String, Object> judgment(ProposalReviewIssue issue, String verdict, List<Map<String, Object>> quotes) {
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("issueId", issue.getId().toString());
        if (verdict != null) {
            j.put("verdict", verdict);
        }
        j.put("reason", "블록 글과 공고 조항을 대어 본 결과입니다");
        j.put("quotes", quotes);
        return j;
    }

    static Map<String, Object> debate(ProposalReviewIssue issue, boolean willChange) {
        Map<String, Object> j = new LinkedHashMap<>();
        j.put("issueId", issue.getId().toString());
        j.put("reason", "다른 심사위원의 인용을 다시 읽었습니다");
        j.put("willChange", willChange);
        return j;
    }

    static List<Map<String, Object>> criteria(int count) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int no = 1; no <= count; no++) {
            rows.add(new LinkedHashMap<>(Map.of("no", no, "passed", true, "note", "기준 " + no + " 통과")));
        }
        return rows;
    }

    static Map<String, Object> arbitration(ProposalReviewIssue issue, String verdict, String type, Boolean critical,
                                           List<UUID> selected) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("issueId", issue.getId().toString());
        v.put("verdict", verdict);
        v.put("criteria", criteria(6));
        v.put("reason", "여섯 기준을 모두 보았습니다");
        if (type != null) {
            v.put("type", type);
        }
        if (critical != null) {
            v.put("critical", critical);
        }
        if (selected != null) {
            v.put("selectedFindingIds", selected.stream().map(UUID::toString).toList());
        }
        return v;
    }

    // 회차 진행

    ProposalReview started() {
        service.start(bid.getId(), adminId);
        return reviews.get(reviews.size() - 1);
    }

    ProposalReviewRun run(ProposalReview review, ReviewRunRole role, int roundNo) {
        return runs.stream().filter(r -> r.getReviewId().equals(review.getId()) && r.getRole() == role
                && r.getRoundNo() == roundNo).findFirst().orElseThrow();
    }

    /** 두 검토관이 차례로 저장하고 서버가 대조한다. 심사할 판정할 지적 수를 돌려준다 */
    int reviewed(ProposalReview review, List<Map<String, Object>> claude, List<Map<String, Object>> gpt) {
        service.saveFindings(review.getId(), ReviewerSide.CLAUDE, claude);
        runService.finishRun(run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getId());
        runService.openRun(review.getId(), ReviewRunRole.REVIEWER_GPT, 1);
        service.saveFindings(review.getId(), ReviewerSide.GPT, gpt);
        runService.finishRun(run(review, ReviewRunRole.REVIEWER_GPT, 1).getId());
        return runService.match(review.getId());
    }

    /** 리뷰를 시작해 Claude 검토관 지적만 저장하고 대조한 뒤 회차를 완료로 둔다. 반영과 받지 않음은 완료된 회차에서만 된다 */
    List<ProposalReviewIssue> finishedWith(List<Map<String, Object>> claude) {
        return finishedWith(claude, List.of());
    }

    List<ProposalReviewIssue> finishedWith(List<Map<String, Object>> claude, List<Map<String, Object>> gpt) {
        ProposalReview review = started();
        reviewed(review, claude, gpt);
        runService.finishReview(review.getId());
        return issuesOf(review);
    }

    List<ProposalReviewIssue> issuesOf(ProposalReview review) {
        return issues.stream().filter(i -> i.getReviewId().equals(review.getId()))
                .sorted(Comparator.comparingInt(ProposalReviewIssue::getOrderNo)).toList();
    }

    List<ProposalReviewFinding> findingsOf(ProposalReviewIssue issue) {
        return findings.stream().filter(f -> issue.getId().equals(f.getIssueId()))
                .sorted(Comparator.comparingInt(ProposalReviewFinding::getOrderNo)).toList();
    }

    List<ProposalReviewJudgment> judgmentsOf(ProposalReviewIssue issue) {
        return judgments.stream().filter(j -> j.getIssueId().equals(issue.getId())).toList();
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> rejected(Map<String, Object> result) {
        return (List<Map<String, Object>>) result.get("rejected");
    }

    @SuppressWarnings("unchecked")
    static String reasonsOf(Map<String, Object> result) {
        return String.join(" | ", (List<String>) rejected(result).get(0).get("reasons"));
    }
}
