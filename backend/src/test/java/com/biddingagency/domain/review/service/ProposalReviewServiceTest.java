package com.biddingagency.domain.review.service;

import com.biddingagency.TestHelper;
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
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.review.ProposalReviewException;
import com.biddingagency.domain.review.ProposalReviewException.StartBlocker;
import com.biddingagency.domain.review.dto.ProposalReviewDto.ApplyResult;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Overview;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Rejection;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ReviewFindingStatus;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.repository.ProposalReviewFindingRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRepository;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/** TC-DOC-503 ~ 535: 전체 리뷰 회차, 리뷰 지적 저장, 반영, 받지 않음 (CR-174, BIZ-144 ~ 147) */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProposalReviewServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 14, 12, 0);

    @Mock private ProposalReviewRepository reviewRepository;
    @Mock private ProposalReviewFindingRepository findingRepository;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private ProposalService proposalService;
    @Mock private ComplianceService complianceService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private WinStrategyService winStrategyService;
    @Mock private BidAnalysisService analysisService;
    @Mock private AIWorkflowService aiWorkflowService;

    private ProposalReviewService service;
    private BidRequest bid;
    private BidDocument technical;
    private BidDocument pastPerformance;
    private final UUID adminId = UUID.randomUUID();
    private final List<ProposalSection> technicalSections = new ArrayList<>();
    private final List<ProposalSection> pastSections = new ArrayList<>();
    private final Map<UUID, List<ProposalBlock>> blocks = new HashMap<>();
    private final List<ProposalReview> reviews = new ArrayList<>();
    private final List<ProposalReviewFinding> findings = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        service = new ProposalReviewService(reviewRepository, findingRepository, bidRequestRepository,
                bidDocumentService, proposalService, complianceService, documentCompositionService,
                winStrategyService, analysisService, aiWorkflowService, new ObjectMapper(), clock);

        Opportunity opportunity = TestHelper.withId(Opportunity.builder().build());
        bid = TestHelper.withId(BidRequest.builder().opportunity(opportunity).state(BidRequestState.REVIEW)
                .stateHistory(new ArrayList<>()).build());
        given(bidRequestRepository.findByIdForUpdate(bid.getId())).willReturn(Optional.of(bid));
        given(bidRequestRepository.findByIdWithDetails(bid.getId())).willReturn(Optional.of(bid));
        given(documentCompositionService.compose(opportunity.getId())).willReturn(new DocumentComposition(
                List.of(DocumentType.TECHNICAL_PROPOSAL, DocumentType.PAST_PERFORMANCE),
                DocumentType.TECHNICAL_PROPOSAL, Map.of()));
        lenient().when(documentCompositionService.noticeReady(any())).thenReturn(true);

        technical = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(DocumentType.TECHNICAL_PROPOSAL).build());
        pastPerformance = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(DocumentType.PAST_PERFORMANCE).build());
        givenDocument(technical, technicalSections);
        givenDocument(pastPerformance, pastSections);

        given(proposalService.getBlocks(any())).willAnswer(inv -> blocks.getOrDefault(inv.<UUID>getArgument(0), List.of()));
        given(complianceService.sectionRequirements(any(), any())).willReturn(List.of());

        given(reviewRepository.save(any())).willAnswer(inv -> {
            ProposalReview review = inv.getArgument(0);
            if (review.getId() == null) {
                TestHelper.withId(review);
            }
            reviews.add(review);
            return review;
        });
        given(reviewRepository.findFirstByBidRequestIdOrderByStartedAtDesc(any())).willAnswer(inv ->
                reviews.stream().filter(r -> r.getBidRequestId().equals(inv.getArgument(0)))
                        .max(Comparator.comparing(ProposalReview::getStartedAt)));
        given(reviewRepository.findById(any())).willAnswer(inv ->
                reviews.stream().filter(r -> r.getId().equals(inv.getArgument(0))).findFirst());
        given(reviewRepository.findByStatus(any())).willAnswer(inv ->
                reviews.stream().filter(r -> r.getStatus() == inv.getArgument(0)).toList());

        given(findingRepository.save(any())).willAnswer(inv -> {
            ProposalReviewFinding finding = TestHelper.withId(inv.<ProposalReviewFinding>getArgument(0));
            findings.add(finding);
            return finding;
        });
        given(findingRepository.findByReviewIdOrderByOrderNoAsc(any())).willAnswer(inv ->
                findings.stream().filter(f -> f.getReviewId().equals(inv.getArgument(0)))
                        .sorted(Comparator.comparingInt(ProposalReviewFinding::getOrderNo)).toList());
        given(findingRepository.countByReviewId(any())).willAnswer(inv ->
                (int) findings.stream().filter(f -> f.getReviewId().equals(inv.getArgument(0))).count());
        given(findingRepository.findById(any())).willAnswer(inv ->
                findings.stream().filter(f -> f.getId().equals(inv.getArgument(0))).findFirst());
    }

    private void givenDocument(BidDocument document, List<ProposalSection> sections) {
        ProposalChapter chapter = TestHelper.withId(ProposalChapter.builder().documentId(document.getId()).build());
        given(bidDocumentService.findOptionalByBidRequestAndType(bid.getId(), document.getDocumentType()))
                .willReturn(Optional.of(document));
        given(proposalService.getChapters(document.getId())).willReturn(List.of(chapter));
        given(proposalService.getSections(chapter.getId())).willReturn(sections);
    }

    private ProposalSection section(List<ProposalSection> into, String title, SectionStatus status) {
        ProposalSection section = TestHelper.withId(ProposalSection.builder().title(title).status(status).build());
        into.add(section);
        blocks.put(section.getId(), new ArrayList<>());
        return section;
    }

    private ProposalBlock block(ProposalSection section, String text) {
        ProposalBlock block = TestHelper.withId(ProposalBlock.builder().sectionId(section.getId())
                .blockType(BlockType.PARAGRAPH).contentJson(paragraph(text)).build());
        blocks.get(section.getId()).add(block);
        return block;
    }

    private static Map<String, Object> paragraph(String text) {
        return Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text)));
    }

    private static Map<String, Object> finding(String type, boolean critical, ProposalSection section,
                                               ProposalBlock block, String quote) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("type", type);
        f.put("critical", critical);
        f.put("locations", List.of(location(section, block, quote)));
        f.put("problem", "업체 이름 표기가 문서마다 다릅니다");
        f.put("fixDirection", "company 의 이름으로 맞춥니다");
        f.put("basis", "company.companyName");
        return f;
    }

    private static Map<String, Object> location(ProposalSection section, ProposalBlock block, String quote) {
        Map<String, Object> loc = new LinkedHashMap<>();
        loc.put("sectionId", section.getId().toString());
        loc.put("blockId", block.getId().toString());
        loc.put("quote", quote);
        return loc;
    }

    private ProposalReview started() {
        service.start(bid.getId(), adminId);
        return reviews.get(reviews.size() - 1);
    }

    /** 리뷰를 시작하고 지적을 저장한 뒤 끝낸다. 반영과 받지 않음은 끝난 회차에서만 된다 */
    private List<ProposalReviewFinding> finishedWith(List<Map<String, Object>> raw) {
        ProposalReview review = started();
        service.saveFindings(review.getId(), raw);
        service.finishRun(review.getId());
        return findings.stream().filter(f -> f.getReviewId().equals(review.getId())).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rejected(Map<String, Object> result) {
        return (List<Map<String, Object>>) result.get("rejected");
    }

    @SuppressWarnings("unchecked")
    private static String reasonsOf(Map<String, Object> result) {
        return String.join(" | ", (List<String>) rejected(result).get(0).get("reasons"));
    }

    // 리뷰 회차 (BIZ-147)

    @Test
    @DisplayName("TC-DOC-503 리뷰시작_관리자검토아님_거부")
    void 리뷰시작_관리자검토아님_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ReflectionTestUtils.setField(bid, "state", BidRequestState.GENERATING);

        assertThatThrownBy(() -> service.start(bid.getId(), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(List.of(e.getReason(), reviews.size()))
                                .containsExactly(StartBlocker.REVIEW_NOT_IN_REVIEW, 0));
    }

    @Test
    @DisplayName("TC-DOC-504 리뷰시작_작성중절_거부")
    void 리뷰시작_작성중절_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        section(pastSections, "Contract 1", SectionStatus.DRAFTING);

        assertThatThrownBy(() -> service.start(bid.getId(), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_SECTION_DRAFTING));
    }

    @Test
    @DisplayName("TC-DOC-505 리뷰시작_안쓴절_거부")
    void 리뷰시작_안쓴절_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        section(technicalSections, "Management Plan", SectionStatus.PENDING);

        assertThatThrownBy(() -> service.start(bid.getId(), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_SECTION_DRAFTING));
    }

    @Test
    @DisplayName("TC-DOC-506 리뷰시작_돌고있는회차_거부")
    void 리뷰시작_돌고있는회차_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        started();

        assertThatThrownBy(() -> service.start(bid.getId(), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_RUNNING));
    }

    @Test
    @DisplayName("TC-DOC-507 리뷰시작_절없음_거부")
    void 리뷰시작_절없음_거부() {
        assertThatThrownBy(() -> service.start(bid.getId(), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_NO_SECTION));
    }

    @Test
    @DisplayName("IT-10-157 1 TC-DOC-607 리뷰시작_분석끝난공고문없음_거부_회차없음")
    void 리뷰시작_분석끝난공고문없음_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        given(documentCompositionService.noticeReady(bid.getOpportunity().getId())).willReturn(false);

        assertThatThrownBy(() -> service.start(bid.getId(), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("REVIEW_NOT_STARTABLE");
                    assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_NOTICE_NOT_READY);
                });
        assertThat(reviews).isEmpty();
        assertThat(service.overview(bid.getId()).notStartableReason()).isEqualTo("REVIEW_NOTICE_NOT_READY");
        then(aiWorkflowService).should(never()).runReviewAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-508 리뷰시작_조건맞음_회차생성")
    void 리뷰시작_조건맞음_회차생성() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection b = section(technicalSections, "Management Plan", SectionStatus.VERIFIED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        block(a, "We provide grounds maintenance.");
        block(b, "Our manager reports weekly.");
        block(c, "Contract TEST-24-C-0001.");

        ProposalReview review = started();

        assertThat(review.getStatus()).isEqualTo(ReviewStatus.RUNNING);
        assertThat(review.getSectionsJson()).extracting(r -> r.get("sectionId"), r -> r.get("hash")).containsExactly(
                tuple(a.getId().toString(), service.bodyHash(blocks.get(a.getId()))),
                tuple(b.getId().toString(), service.bodyHash(blocks.get(b.getId()))),
                tuple(c.getId().toString(), service.bodyHash(blocks.get(c.getId()))));
        then(aiWorkflowService).should(times(1)).runReviewAsync(bid.getId(), review.getId());
    }

    @Test
    @DisplayName("TC-DOC-509 본문지문_블록순서바뀜_다른값")
    void 본문지문_블록순서바뀜_다른값() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock first = block(a, "First paragraph.");
        ProposalBlock second = block(a, "Second paragraph.");

        assertThat(service.bodyHash(List.of(first, second))).isNotEqualTo(service.bodyHash(List.of(second, first)));
    }

    @Test
    @DisplayName("TC-DOC-510 리뷰끝_지적저장안함_실패")
    void 리뷰끝_지적저장안함_실패() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = started();

        service.finishRun(review.getId());

        assertThat(List.of(review.getStatus(), review.getFailureReason()))
                .containsExactly(ReviewStatus.FAILED, ProposalReviewService.NOT_SAVED_REASON);
    }

    @Test
    @DisplayName("TC-DOC-511 리뷰끝_빈목록저장_끝")
    void 리뷰끝_빈목록저장_끝() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = started();
        service.saveFindings(review.getId(), List.of());

        service.finishRun(review.getId());

        assertThat(List.of(review.getStatus(), review.getFindingCount())).containsExactly(ReviewStatus.DONE, 0);
    }

    @Test
    @DisplayName("TC-DOC-513 서버기동_리뷰중회차_실패")
    void 서버기동_리뷰중회차_실패() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = started();

        service.failInterrupted();

        assertThat(List.of(review.getStatus(), review.getFailureReason()))
                .containsExactly(ReviewStatus.FAILED, ProposalReviewService.RESTART_REASON);
    }

    // 리뷰 지적 저장 (BIZ-144, BIZ-145)

    @Test
    @DisplayName("TC-DOC-514 지적저장_인용그대로_저장")
    void 지적저장_인용그대로_저장() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "ACME Co., Ltd. provides grounds maintenance at Camp Humphreys.");
        ProposalReview review = started();

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("CONSISTENCY", true, a, b, "ACME Co., Ltd. provides")));

        assertThat(List.of(result.get("saved"), findings.get(0).getStatus())).containsExactly(1, ReviewFindingStatus.OPEN);
    }

    @Test
    @DisplayName("TC-DOC-515 지적저장_공백차이인용_저장")
    void 지적저장_공백차이인용_저장() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within  30 days of award.");
        ProposalReview review = started();

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("PROOF", false, a, b, "We deliver within 30 days\nof award")));

        assertThat(result.get("saved")).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-DOC-516 지적저장_지어낸인용_거부")
    void 지적저장_지어낸인용_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = started();

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("PROOF", false, a, b, "We deliver within 10 days of award")));

        assertThat(List.of(result.get("saved"), rejected(result).get(0).get("index"), reasonsOf(result).contains("quote")))
                .containsExactly(0, 0, true);
    }

    @Test
    @DisplayName("TC-DOC-517 지적저장_다른건절_거부")
    void 지적저장_다른건절_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = started();
        ProposalSection other = TestHelper.withId(ProposalSection.builder().title("Other bid").build());

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("PROOF", false, other, b, "We deliver")));

        assertThat(reasonsOf(result)).contains("sectionId");
    }

    @Test
    @DisplayName("TC-DOC-518 지적저장_다른절블록_거부")
    void 지적저장_다른절블록_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        block(a, "We deliver within 30 days of award.");
        ProposalBlock otherBlock = block(c, "Contract TEST-24-C-0001.");
        ProposalReview review = started();

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("PROOF", false, a, otherBlock, "Contract")));

        assertThat(reasonsOf(result)).contains("blockId");
    }

    @Test
    @DisplayName("TC-DOC-519 지적저장_유형밖_거부")
    void 지적저장_유형밖_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = started();

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("RESPONSIVENESS", false, a, b, "We deliver")));

        assertThat(reasonsOf(result)).contains("type");
    }

    @Test
    @DisplayName("TC-DOC-520 지적저장_고칠방향빔_거부")
    void 지적저장_고칠방향빔_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = started();
        Map<String, Object> raw = finding("PROOF", false, a, b, "We deliver");
        raw.put("fixDirection", "");

        Map<String, Object> result = service.saveFindings(review.getId(), List.of(raw));

        assertThat(reasonsOf(result)).contains("fixDirection");
    }

    @Test
    @DisplayName("TC-DOC-521 지적저장_두번호출_쌓임")
    void 지적저장_두번호출_쌓임() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = started();

        service.saveFindings(review.getId(), List.of(finding("PROOF", false, a, b, "We deliver"),
                finding("EXPRESSION", false, a, b, "30 days")));
        service.saveFindings(review.getId(), List.of(finding("READABILITY", false, a, b, "of award")));

        assertThat(findings).extracting(ProposalReviewFinding::getOrderNo).containsExactly(1, 2, 3);
        assertThat(review.getFindingCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("TC-DOC-522 지적저장_리뷰중아님_전부거부")
    void 지적저장_리뷰중아님_전부거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = started();
        service.saveFindings(review.getId(), List.of());
        service.finishRun(review.getId());

        Map<String, Object> result = service.saveFindings(review.getId(),
                List.of(finding("PROOF", false, a, b, "We deliver"), finding("PROOF", false, a, b, "of award")));

        assertThat(List.of(result.get("saved"), rejected(result).size(), findings.size())).containsExactly(0, 2, 0);
    }

    @Test
    @DisplayName("TC-DOC-523 리뷰절읽기_다른건절_거부")
    void 리뷰절읽기_다른건절_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = started();

        assertThatThrownBy(() -> service.reviewSection(review.getId(), UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("TC-DOC-524 리뷰입력_리뷰중아님_거부")
    void 리뷰입력_리뷰중아님_거부() {
        section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = started();
        service.finishRun(review.getId());

        assertThatThrownBy(() -> service.runningReview(review.getId())).isInstanceOf(IllegalArgumentException.class);
    }

    // 순위와 지남 (BIZ-145)

    @Test
    @DisplayName("TC-DOC-525 지적순위_치명먼저")
    void 지적순위_치명먼저() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        List<ProposalReviewFinding> saved = finishedWith(List.of(
                finding("EXPRESSION", false, a, b, "We deliver"),
                finding("CONSISTENCY", true, a, b, "30 days")));

        Overview overview = service.overview(bid.getId());

        assertThat(overview.findings().get(0).findingId()).isEqualTo(saved.get(1).getId());
    }

    @Test
    @DisplayName("TC-DOC-544 지적자리_문서번호_실림")
    void 지적자리_문서번호_실림() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")));

        Overview overview = service.overview(bid.getId());

        assertThat(overview.findings().get(0).locations().get(0).documentId()).isEqualTo(technical.getId());
    }

    @Test
    @DisplayName("TC-DOC-545 지적자리_절차례_문서순서절순서")
    void 지적자리_절차례_문서순서절순서() {
        ProposalSection approach = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection staffing = section(technicalSections, "Staffing Plan", SectionStatus.DRAFTED);
        ProposalSection contract = section(pastSections, "Contract One", SectionStatus.DRAFTED);
        finishedWith(List.of(
                finding("PROOF", false, contract, block(contract, "Grounds maintenance contract."), "Grounds"),
                finding("PROOF", false, staffing, block(staffing, "Two foremen lead the crews."), "Two foremen"),
                finding("PROOF", false, approach, block(approach, "We deliver within 30 days."), "We deliver")));

        Overview overview = service.overview(bid.getId());

        assertThat(overview.findings().stream().map(f -> f.locations().get(0).sectionOrder()).toList())
                .containsExactly(2, 1, 0);
    }

    @Test
    @DisplayName("TC-DOC-526 지남_자리절바뀜_지남")
    void 지남_자리절바뀜_지남() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")));
        blocks.get(a.getId()).set(0, TestHelper.withId(ProposalBlock.builder().sectionId(a.getId())
                .blockType(BlockType.PARAGRAPH).contentJson(paragraph("We deliver within 20 days of award.")).build()));

        Overview overview = service.overview(bid.getId());

        assertThat(List.of(overview.findings().get(0).stale(), overview.summary().stale())).containsExactly(true, 1L);
    }

    @Test
    @DisplayName("TC-DOC-527 지남_다른절만바뀜_지남아님")
    void 지남_다른절만바뀜_지남아님() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        block(c, "Contract TEST-24-C-0001.");
        finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")));
        block(c, "Contract TEST-24-C-0002.");

        Overview overview = service.overview(bid.getId());

        assertThat(overview.findings().get(0).stale()).isFalse();
    }

    // 반영과 받지 않음 (BIZ-145, BIZ-146)

    @Test
    @DisplayName("TC-DOC-528 반영_지남지적_전부거부")
    void 반영_지남지적_전부거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalBlock d = block(c, "Contract TEST-24-C-0001.");
        List<ProposalReviewFinding> saved = finishedWith(List.of(
                finding("PROOF", false, a, b, "We deliver"),
                finding("CONSISTENCY", true, c, d, "Contract")));
        block(c, "Contract TEST-24-C-0002.");

        assertThatThrownBy(() -> service.apply(bid.getId(), List.of(saved.get(0).getId(), saved.get(1).getId()), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(saved.get(1).getId(), "STALE")));
        assertThat(saved).extracting(ProposalReviewFinding::getStatus)
                .containsExactly(ReviewFindingStatus.OPEN, ReviewFindingStatus.OPEN);
        then(aiWorkflowService).should(never()).rewriteSectionsAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-529 반영_처리전아님_거부")
    void 반영_처리전아님_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding f = finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);
        service.decline(bid.getId(), f.getId(), "근거 서류에 이미 있습니다", adminId);

        assertThatThrownBy(() -> service.apply(bid.getId(), List.of(f.getId()), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(f.getId(), "NOT_OPEN")));
    }

    @Test
    @DisplayName("TC-DOC-530 반영_잠긴절_거부")
    void 반영_잠긴절_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding f = finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);
        ReflectionTestUtils.setField(a, "status", SectionStatus.LOCKED);

        assertThatThrownBy(() -> service.apply(bid.getId(), List.of(f.getId()), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(f.getId(), "SECTION_LOCKED")));
    }

    @Test
    @DisplayName("TC-DOC-531 반영_작성중절_거부")
    void 반영_작성중절_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding f = finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);
        ReflectionTestUtils.setField(c, "status", SectionStatus.DRAFTING);

        assertThatThrownBy(() -> service.apply(bid.getId(), List.of(f.getId()), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(f.getId(), "SECTION_DRAFTING")));
    }

    @Test
    @DisplayName("IT-10-157 2 TC-DOC-607 반영_분석끝난공고문없음_지적모두거부_그대로")
    void 반영_분석끝난공고문없음_지적모두거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalBlock d = block(c, "Contract TEST-24-C-0001.");
        List<ProposalReviewFinding> saved = finishedWith(List.of(
                finding("PROOF", false, a, b, "We deliver"),
                finding("CONSISTENCY", true, c, d, "Contract")));
        given(documentCompositionService.noticeReady(bid.getOpportunity().getId())).willReturn(false);

        assertThatThrownBy(() -> service.apply(bid.getId(), List.of(saved.get(0).getId(), saved.get(1).getId()), adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected()).containsExactly(
                        new Rejection(saved.get(0).getId(), "NOTICE_NOT_READY"),
                        new Rejection(saved.get(1).getId(), "NOTICE_NOT_READY")));
        assertThat(saved).extracting(ProposalReviewFinding::getStatus)
                .containsExactly(ReviewFindingStatus.OPEN, ReviewFindingStatus.OPEN);
        assertThat(List.of(a.getStatus(), c.getStatus())).containsExactly(SectionStatus.DRAFTED, SectionStatus.DRAFTED);
        then(aiWorkflowService).should(never()).rewriteSectionsAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-532 반영_정상_차례다시쓰기")
    @SuppressWarnings("unchecked")
    void 반영_정상_차례다시쓰기() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection b = section(technicalSections, "Management Plan", SectionStatus.DRAFTED);
        ProposalSection c = section(pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock ab = block(a, "We deliver within 30 days of award.");
        ProposalBlock bb = block(b, "Our manager reports weekly.");
        ProposalBlock cb = block(c, "Contract TEST-24-C-0001.");
        List<ProposalReviewFinding> saved = finishedWith(List.of(
                finding("CONSISTENCY", true, c, cb, "Contract"),
                finding("PROOF", false, a, ab, "We deliver"),
                finding("READABILITY", false, b, bb, "reports weekly")));

        ApplyResult result = service.apply(bid.getId(),
                saved.stream().map(ProposalReviewFinding::getId).toList(), adminId);

        assertThat(saved).extracting(ProposalReviewFinding::getStatus, ProposalReviewFinding::getDecidedBy,
                ProposalReviewFinding::getDecidedAt).containsOnly(tuple(ReviewFindingStatus.APPLIED, adminId, NOW));
        ArgumentCaptor<List<SectionRewrite>> rewrites = ArgumentCaptor.forClass(List.class);
        then(aiWorkflowService).should(times(1)).rewriteSectionsAsync(rewrites.capture(), eq(adminId));
        assertThat(rewrites.getValue()).extracting(SectionRewrite::documentId, SectionRewrite::sectionId).containsExactly(
                tuple(technical.getId(), a.getId()), tuple(technical.getId(), b.getId()),
                tuple(pastPerformance.getId(), c.getId()));
        assertThat(result.sections()).hasSize(3);
    }

    @Test
    @DisplayName("TC-DOC-533 반영_한절지적둘_한번에")
    @SuppressWarnings("unchecked")
    void 반영_한절지적둘_한번에() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock ab = block(a, "We deliver within 30 days of award.");
        List<ProposalReviewFinding> saved = finishedWith(List.of(
                finding("PROOF", false, a, ab, "We deliver"),
                finding("EXPRESSION", false, a, ab, "of award")));

        service.apply(bid.getId(), saved.stream().map(ProposalReviewFinding::getId).toList(), adminId);

        ArgumentCaptor<List<SectionRewrite>> rewrites = ArgumentCaptor.forClass(List.class);
        then(aiWorkflowService).should().rewriteSectionsAsync(rewrites.capture(), eq(adminId));
        assertThat(rewrites.getValue()).hasSize(1);
        assertThat((List<Map<String, Object>>) rewrites.getValue().get(0).fixNotes().get("items")).hasSize(2);
    }

    @Test
    @DisplayName("TC-DOC-534 받지않음_이유없음_거부")
    void 받지않음_이유없음_거부() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding f = finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);

        assertThatThrownBy(() -> service.decline(bid.getId(), f.getId(), "", adminId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(List.of(e.getStatusCode().value(), f.getStatus()))
                                .containsExactly(400, ReviewFindingStatus.OPEN));
    }

    @Test
    @DisplayName("TC-DOC-535 받지않음_정상_기록")
    void 받지않음_정상_기록() {
        ProposalSection a = section(technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding f = finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);

        service.decline(bid.getId(), f.getId(), "근거 서류에 이미 있습니다", adminId);

        assertThat(List.of(f.getStatus(), f.getDeclineReason(), f.getDecidedBy(), f.getDecidedAt()))
                .containsExactly(ReviewFindingStatus.DECLINED, "근거 서류에 이미 있습니다", adminId, NOW);
    }
}
