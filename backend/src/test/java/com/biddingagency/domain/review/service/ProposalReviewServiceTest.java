package com.biddingagency.domain.review.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.service.AIWorkflowService.SectionRewrite;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.review.ProposalReviewException;
import com.biddingagency.domain.review.ProposalReviewException.StartBlocker;
import com.biddingagency.domain.review.dto.ProposalReviewDto.ApplyResult;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Issue;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Overview;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Rejection;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Summary;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ReviewFindingStatus;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewIssueKind;
import com.biddingagency.domain.review.entity.ReviewPhase;
import com.biddingagency.domain.review.entity.ReviewRunFailure;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewRunStatus;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.entity.ReviewerSide;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.biddingagency.domain.review.service.ReviewFixture.NOW;
import static com.biddingagency.domain.review.service.ReviewFixture.finding;
import static com.biddingagency.domain.review.service.ReviewFixture.location;
import static com.biddingagency.domain.review.service.ReviewFixture.reasonsOf;
import static com.biddingagency.domain.review.service.ReviewFixture.rejected;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/**
 * TC-DOC-503 ~ 535, 681 ~ 689: 전체 리뷰 회차, 리뷰 지적 저장, 조회, 반영, 받지 않음
 * (CR-174, CR-212, BIZ-144 ~ 147, BIZ-165). 반영과 받지 않음은 판정할 지적 단위다
 */
class ProposalReviewServiceTest {

    private final ReviewFixture f = new ReviewFixture();
    private final ProposalReviewService service = f.service;

    private ProposalSection section(List<ProposalSection> into, String title, SectionStatus status) {
        return f.section(into, title, status);
    }

    private ProposalBlock block(ProposalSection section, String text) {
        return f.block(section, text);
    }

    private Map<String, Object> save(ProposalReview review, List<Map<String, Object>> raw) {
        return service.saveFindings(review.getId(), ReviewerSide.CLAUDE, raw);
    }

    private void arbitrate(ProposalReviewIssue issue, ReviewVerdict verdict, boolean critical) {
        issue.arbitrate(verdict, verdict == ReviewVerdict.NOT_VALID ? null : ReviewFindingType.PROOF,
                verdict == ReviewVerdict.NOT_VALID ? null : critical, "판정관 사유", List.of());
    }

    // 리뷰 회차 (BIZ-147)

    @Test
    @DisplayName("TC-DOC-503 리뷰시작_관리자검토아님_거부")
    void 리뷰시작_관리자검토아님_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ReflectionTestUtils.setField(f.bid, "state", BidRequestState.GENERATING);

        assertThatThrownBy(() -> service.start(f.bid.getId(), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(List.of(e.getReason(), f.reviews.size()))
                                .containsExactly(StartBlocker.REVIEW_NOT_IN_REVIEW, 0));
    }

    @Test
    @DisplayName("TC-DOC-504 리뷰시작_작성중절_거부")
    void 리뷰시작_작성중절_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        section(f.pastSections, "Contract 1", SectionStatus.DRAFTING);

        assertThatThrownBy(() -> service.start(f.bid.getId(), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_SECTION_DRAFTING));
    }

    @Test
    @DisplayName("TC-DOC-505 리뷰시작_안쓴절_거부")
    void 리뷰시작_안쓴절_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        section(f.technicalSections, "Management Plan", SectionStatus.PENDING);

        assertThatThrownBy(() -> service.start(f.bid.getId(), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_SECTION_DRAFTING));
    }

    @Test
    @DisplayName("TC-DOC-506 리뷰시작_돌고있는회차_거부")
    void 리뷰시작_돌고있는회차_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        f.started();

        assertThatThrownBy(() -> service.start(f.bid.getId(), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_RUNNING));
    }

    @Test
    @DisplayName("TC-DOC-507 리뷰시작_절없음_거부")
    void 리뷰시작_절없음_거부() {
        assertThatThrownBy(() -> service.start(f.bid.getId(), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class,
                        e -> assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_NO_SECTION));
    }

    @Test
    @DisplayName("IT-10-157 1 TC-DOC-607 리뷰시작_분석끝난공고문없음_거부_회차없음")
    void 리뷰시작_분석끝난공고문없음_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        given(f.documentCompositionService.noticeReady(f.bid.getOpportunity().getId())).willReturn(false);

        assertThatThrownBy(() -> service.start(f.bid.getId(), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("REVIEW_NOT_STARTABLE");
                    assertThat(e.getReason()).isEqualTo(StartBlocker.REVIEW_NOTICE_NOT_READY);
                });
        assertThat(f.reviews).isEmpty();
        assertThat(f.runs).isEmpty();
        assertThat(service.overview(f.bid.getId()).notStartableReason()).isEqualTo("REVIEW_NOTICE_NOT_READY");
        then(f.runnerCalled).should(never()).runAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-508 리뷰시작_조건맞음_회차생성")
    void 리뷰시작_조건맞음_회차생성() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection b = section(f.technicalSections, "Management Plan", SectionStatus.VERIFIED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        block(a, "We provide grounds maintenance.");
        block(b, "Our manager reports weekly.");
        block(c, "Contract TEST-24-C-0001.");

        ProposalReview review = f.started();

        assertThat(review.getStatus()).isEqualTo(ReviewStatus.RUNNING);
        assertThat(review.getSectionsJson()).extracting(r -> r.get("sectionId"), r -> r.get("hash")).containsExactly(
                tuple(a.getId().toString(), service.bodyHash(f.blocks.get(a.getId()))),
                tuple(b.getId().toString(), service.bodyHash(f.blocks.get(b.getId()))),
                tuple(c.getId().toString(), service.bodyHash(f.blocks.get(c.getId()))));
        then(f.runnerCalled).should(times(1)).runAsync(f.bid.getId(), review.getId());
    }

    @Test
    @DisplayName("TC-DOC-509 본문지문_블록순서바뀜_다른값")
    void 본문지문_블록순서바뀜_다른값() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock first = block(a, "First paragraph.");
        ProposalBlock second = block(a, "Second paragraph.");

        assertThat(service.bodyHash(List.of(first, second))).isNotEqualTo(service.bodyHash(List.of(second, first)));
    }

    @Test
    @DisplayName("TC-DOC-510 리뷰끝_지적저장안함_실패")
    void 리뷰끝_지적저장안함_실패() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = f.started();

        f.runService.finishRun(f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getId());

        assertThat(List.of(review.getStatus(), review.getFailureReason(),
                f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getFailureCode())).containsExactly(ReviewStatus.FAILED,
                "Claude 검토관: " + ProposalReviewRunService.NOT_SAVED_REASON, ReviewRunFailure.NOT_SAVED);
    }

    @Test
    @DisplayName("TC-DOC-511 리뷰끝_빈목록저장_끝")
    void 리뷰끝_빈목록저장_끝() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = f.started();
        save(review, List.of());

        boolean done = f.runService.finishRun(f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getId());

        assertThat(List.of(done, f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getStatus(), review.getFindingCount()))
                .containsExactly(true, ReviewRunStatus.DONE, 0);
    }

    @Test
    @DisplayName("TC-DOC-513 서버기동_리뷰중회차_실패")
    void 서버기동_리뷰중회차_실패() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = f.started();

        f.runService.failInterrupted();

        assertThat(List.of(review.getStatus(), review.getFailureReason()))
                .containsExactly(ReviewStatus.FAILED, ProposalReviewRunService.RESTART_REASON);
    }

    // 리뷰 지적 저장 (BIZ-144, BIZ-145)

    @Test
    @DisplayName("TC-DOC-514 지적저장_인용그대로_저장")
    void 지적저장_인용그대로_저장() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "ACME Co., Ltd. provides grounds maintenance at Camp Humphreys.");
        ProposalReview review = f.started();

        Map<String, Object> result = save(review, List.of(finding("CONSISTENCY", true, a, b, "ACME Co., Ltd. provides")));

        assertThat(List.of(result.get("saved"), f.findings.get(0).getReviewer(), f.findings.get(0).isCritical()))
                .containsExactly(1, ReviewerSide.CLAUDE, true);
    }

    @Test
    @DisplayName("TC-DOC-515 지적저장_공백차이인용_저장")
    void 지적저장_공백차이인용_저장() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within  30 days of award.");
        ProposalReview review = f.started();

        Map<String, Object> result = save(review, List.of(finding("PROOF", false, a, b, "We deliver within 30 days\nof award")));

        assertThat(result.get("saved")).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-DOC-516 지적저장_지어낸인용_거부")
    void 지적저장_지어낸인용_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = f.started();

        Map<String, Object> result = save(review, List.of(finding("PROOF", false, a, b, "We deliver within 10 days of award")));

        assertThat(List.of(result.get("saved"), rejected(result).get(0).get("index"), reasonsOf(result).contains("quote")))
                .containsExactly(0, 0, true);
    }

    @Test
    @DisplayName("TC-DOC-517 지적저장_다른건절_거부")
    void 지적저장_다른건절_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = f.started();
        ProposalSection other = TestHelper.withId(ProposalSection.builder().title("Other bid").build());

        Map<String, Object> result = save(review, List.of(finding("PROOF", false, other, b, "We deliver")));

        assertThat(reasonsOf(result)).contains("sectionId");
    }

    @Test
    @DisplayName("TC-DOC-518 지적저장_다른절블록_거부")
    void 지적저장_다른절블록_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        block(a, "We deliver within 30 days of award.");
        ProposalBlock otherBlock = block(c, "Contract TEST-24-C-0001.");
        ProposalReview review = f.started();

        Map<String, Object> result = save(review, List.of(finding("PROOF", false, a, otherBlock, "Contract")));

        assertThat(reasonsOf(result)).contains("blockId");
    }

    @Test
    @DisplayName("TC-DOC-519 지적저장_유형밖_거부")
    void 지적저장_유형밖_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = f.started();

        Map<String, Object> result = save(review, List.of(finding("RESPONSIVENESS", false, a, b, "We deliver")));

        assertThat(reasonsOf(result)).contains("type");
    }

    @Test
    @DisplayName("TC-DOC-520 지적저장_고칠방향빔_거부")
    void 지적저장_고칠방향빔_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = f.started();
        Map<String, Object> raw = finding("PROOF", false, a, b, "We deliver");
        raw.put("fixDirection", "");

        Map<String, Object> result = save(review, List.of(raw));

        assertThat(reasonsOf(result)).contains("fixDirection");
    }

    @Test
    @DisplayName("TC-DOC-521 지적저장_두번호출_쌓임")
    void 지적저장_두번호출_쌓임() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = f.started();

        save(review, List.of(finding("PROOF", false, a, b, "We deliver"), finding("EXPRESSION", false, a, b, "30 days")));
        save(review, List.of(finding("READABILITY", false, a, b, "of award")));

        assertThat(f.findings).extracting(ProposalReviewFinding::getOrderNo).containsExactly(1, 2, 3);
        assertThat(review.getFindingCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("TC-DOC-522 지적저장_리뷰중아님_전부거부")
    void 지적저장_리뷰중아님_전부거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReview review = f.started();
        f.reviewed(review, List.of(), List.of());
        f.runService.finishReview(review.getId());

        Map<String, Object> result = save(review,
                List.of(finding("PROOF", false, a, b, "We deliver"), finding("PROOF", false, a, b, "of award")));

        assertThat(List.of(result.get("saved"), rejected(result).size(), f.findings.size(), reasonsOf(result)))
                .containsExactly(0, 2, 0, ProposalReviewService.NOT_RUNNING);
    }

    @Test
    @DisplayName("TC-DOC-523 리뷰절읽기_다른건절_거부")
    void 리뷰절읽기_다른건절_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalReview review = f.started();

        assertThatThrownBy(() -> service.reviewSection(review.getId(), UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("TC-DOC-524 리뷰입력_리뷰중아님_거부")
    void 리뷰입력_리뷰중아님_거부() {
        section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        f.finishedWith(List.of());
        ProposalReview review = f.reviews.get(0);

        assertThatThrownBy(() -> service.runningReview(review.getId())).isInstanceOf(IllegalArgumentException.class);
    }

    // 순위와 지남 (BIZ-145, BIZ-165)

    /** CR-212 전 회차. 단계와 실행 줄이 없고 판정할 지적마다 리뷰 지적 하나다 */
    private ProposalReview legacy(List<ProposalReviewFinding> members, List<ReviewFindingStatus> statuses) {
        ProposalReview review = f.reviewRepository.save(ProposalReview.builder()
                .bidRequestId(f.bid.getId())
                .status(ReviewStatus.DONE)
                .evaluationMethod(ProposalReviewService.UNKNOWN_METHOD)
                .sectionsJson(hashes())
                .startedBy(f.adminId)
                .startedAt(NOW.minusDays(1))
                .finishedAt(NOW.minusDays(1))
                .findingCount(members.size())
                .build());
        for (int i = 0; i < members.size(); i++) {
            ProposalReviewFinding finding = members.get(i);
            ProposalReviewIssue issue = f.issueRepository.save(TestHelper.withId(ProposalReviewIssue.builder()
                    .reviewId(review.getId()).orderNo(finding.getOrderNo()).kind(ReviewIssueKind.LEGACY)
                    .status(statuses.get(i)).build(), finding.getId()));
            ReflectionTestUtils.setField(finding, "reviewId", review.getId());
            finding.assignTo(issue.getId());
            f.findingRepository.save(finding);
        }
        return review;
    }

    private List<Map<String, Object>> hashes() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ProposalSection s : f.technicalSections) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("sectionId", s.getId().toString());
            row.put("hash", service.bodyHash(f.blocks.get(s.getId())));
            rows.add(row);
        }
        return rows;
    }

    private ProposalReviewFinding legacyFinding(int orderNo, boolean critical, ProposalSection section, ProposalBlock block,
                                                String quote) {
        return ProposalReviewFinding.builder().orderNo(orderNo).reviewer(ReviewerSide.CLAUDE)
                .findingType(ReviewFindingType.PROOF).critical(critical)
                .locationsJson(List.of(location(section, block, quote)))
                .problem("문제").fixDirection("고칠 방향").build();
    }

    @Test
    @DisplayName("TC-DOC-525 지적순위_치명먼저")
    void 지적순위_치명먼저() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding plain = legacyFinding(1, false, a, b, "We deliver");
        ProposalReviewFinding critical = legacyFinding(2, true, a, b, "30 days");
        legacy(List.of(plain, critical), List.of(ReviewFindingStatus.OPEN, ReviewFindingStatus.OPEN));

        Overview overview = service.overview(f.bid.getId());

        assertThat(overview.issues().get(0).findings().get(0).findingId()).isEqualTo(critical.getId());
    }

    @Test
    @DisplayName("TC-DOC-544 지적자리_문서번호_실림")
    void 지적자리_문서번호_실림() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")));

        Overview overview = service.overview(f.bid.getId());

        assertThat(overview.issues().get(0).findings().get(0).locations().get(0).documentId()).isEqualTo(f.technical.getId());
    }

    @Test
    @DisplayName("TC-DOC-545 지적자리_절차례_문서순서절순서")
    void 지적자리_절차례_문서순서절순서() {
        ProposalSection approach = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection staffing = section(f.technicalSections, "Staffing Plan", SectionStatus.DRAFTED);
        ProposalSection contract = section(f.pastSections, "Contract One", SectionStatus.DRAFTED);
        f.finishedWith(List.of(
                finding("PROOF", false, contract, block(contract, "Grounds maintenance contract."), "Grounds"),
                finding("PROOF", false, staffing, block(staffing, "Two foremen lead the crews."), "Two foremen"),
                finding("PROOF", false, approach, block(approach, "We deliver within 30 days."), "We deliver")));

        Overview overview = service.overview(f.bid.getId());

        assertThat(overview.issues().stream().map(i -> i.findings().get(0).locations().get(0).sectionOrder()).toList())
                .containsExactly(2, 1, 0);
    }

    @Test
    @DisplayName("TC-DOC-526 지남_자리절바뀜_지남")
    void 지남_자리절바뀜_지남() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")));
        f.rewriteBlock(a, 0, "We deliver within 20 days of award.");

        Overview overview = service.overview(f.bid.getId());

        assertThat(List.of(overview.issues().get(0).stale(), overview.summary().stale())).containsExactly(true, 1L);
    }

    @Test
    @DisplayName("TC-DOC-527 지남_다른절만바뀜_지남아님")
    void 지남_다른절만바뀜_지남아님() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        block(c, "Contract TEST-24-C-0001.");
        f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")));
        block(c, "Contract TEST-24-C-0002.");

        Overview overview = service.overview(f.bid.getId());

        assertThat(overview.issues().get(0).stale()).isFalse();
    }

    // 반영과 받지 않음 (BIZ-145, BIZ-146)

    @Test
    @DisplayName("TC-DOC-528 반영_지남지적_전부거부")
    void 반영_지남지적_전부거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalBlock d = block(c, "Contract TEST-24-C-0001.");
        List<ProposalReviewIssue> saved = f.finishedWith(List.of(
                finding("PROOF", false, a, b, "We deliver"),
                finding("CONSISTENCY", true, c, d, "Contract")));
        block(c, "Contract TEST-24-C-0002.");

        assertThatThrownBy(() -> service.apply(f.bid.getId(), List.of(saved.get(0).getId(), saved.get(1).getId()), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(saved.get(1).getId(), "STALE")));
        assertThat(saved).extracting(ProposalReviewIssue::getStatus)
                .containsExactly(ReviewFindingStatus.OPEN, ReviewFindingStatus.OPEN);
        then(f.aiWorkflowService).should(never()).rewriteSectionsAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-529 반영_처리전아님_거부")
    void 반영_처리전아님_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);
        service.decline(f.bid.getId(), issue.getId(), "근거 서류에 이미 있습니다", f.adminId);

        assertThatThrownBy(() -> service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(issue.getId(), "NOT_OPEN")));
    }

    @Test
    @DisplayName("TC-DOC-530 반영_잠긴절_거부")
    void 반영_잠긴절_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);
        ReflectionTestUtils.setField(a, "status", SectionStatus.LOCKED);

        assertThatThrownBy(() -> service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(issue.getId(), "SECTION_LOCKED")));
    }

    @Test
    @DisplayName("TC-DOC-531 반영_작성중절_거부")
    void 반영_작성중절_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);
        ReflectionTestUtils.setField(c, "status", SectionStatus.DRAFTING);

        assertThatThrownBy(() -> service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(issue.getId(), "SECTION_DRAFTING")));
    }

    @Test
    @DisplayName("IT-10-157 2 TC-DOC-607 반영_분석끝난공고문없음_지적모두거부_그대로")
    void 반영_분석끝난공고문없음_지적모두거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalBlock d = block(c, "Contract TEST-24-C-0001.");
        List<ProposalReviewIssue> saved = f.finishedWith(List.of(
                finding("PROOF", false, a, b, "We deliver"),
                finding("CONSISTENCY", true, c, d, "Contract")));
        given(f.documentCompositionService.noticeReady(f.bid.getOpportunity().getId())).willReturn(false);

        assertThatThrownBy(() -> service.apply(f.bid.getId(), List.of(saved.get(0).getId(), saved.get(1).getId()), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected()).containsExactly(
                        new Rejection(saved.get(0).getId(), "NOTICE_NOT_READY"),
                        new Rejection(saved.get(1).getId(), "NOTICE_NOT_READY")));
        assertThat(saved).extracting(ProposalReviewIssue::getStatus)
                .containsExactly(ReviewFindingStatus.OPEN, ReviewFindingStatus.OPEN);
        assertThat(List.of(a.getStatus(), c.getStatus())).containsExactly(SectionStatus.DRAFTED, SectionStatus.DRAFTED);
        then(f.aiWorkflowService).should(never()).rewriteSectionsAsync(any(), any());
    }

    @SuppressWarnings("unchecked")
    private List<SectionRewrite> rewrites() {
        ArgumentCaptor<List<SectionRewrite>> rewrites = ArgumentCaptor.forClass(List.class);
        then(f.aiWorkflowService).should(times(1)).rewriteSectionsAsync(rewrites.capture(), eq(f.adminId));
        return rewrites.getValue();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(SectionRewrite rewrite) {
        return (List<Map<String, Object>>) rewrite.fixNotes().get("items");
    }

    @Test
    @DisplayName("TC-DOC-532 반영_정상_차례다시쓰기")
    void 반영_정상_차례다시쓰기() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection b = section(f.technicalSections, "Management Plan", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock ab = block(a, "We deliver within 30 days of award.");
        ProposalBlock bb = block(b, "Our manager reports weekly.");
        ProposalBlock cb = block(c, "Contract TEST-24-C-0001.");
        List<ProposalReviewIssue> saved = f.finishedWith(List.of(
                finding("CONSISTENCY", true, c, cb, "Contract"),
                finding("PROOF", false, a, ab, "We deliver"),
                finding("READABILITY", false, b, bb, "reports weekly")));

        ApplyResult result = service.apply(f.bid.getId(), saved.stream().map(ProposalReviewIssue::getId).toList(), f.adminId);

        assertThat(saved).extracting(ProposalReviewIssue::getStatus, ProposalReviewIssue::getDecidedBy,
                ProposalReviewIssue::getDecidedAt).containsOnly(tuple(ReviewFindingStatus.APPLIED, f.adminId, NOW));
        assertThat(rewrites()).extracting(SectionRewrite::documentId, SectionRewrite::sectionId).containsExactly(
                tuple(f.technical.getId(), a.getId()), tuple(f.technical.getId(), b.getId()),
                tuple(f.pastPerformance.getId(), c.getId()));
        assertThat(result.sections()).hasSize(3);
    }

    @Test
    @DisplayName("TC-DOC-533 반영_한절지적둘_한번에")
    void 반영_한절지적둘_한번에() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock ab = block(a, "We deliver within 30 days of award.");
        List<ProposalReviewIssue> saved = f.finishedWith(List.of(
                finding("PROOF", false, a, ab, "We deliver"),
                finding("EXPRESSION", false, a, ab, "of award")));

        service.apply(f.bid.getId(), saved.stream().map(ProposalReviewIssue::getId).toList(), f.adminId);

        List<SectionRewrite> rewrites = rewrites();
        assertThat(rewrites).hasSize(1);
        assertThat(items(rewrites.get(0))).hasSize(2);
    }

    @Test
    @DisplayName("TC-DOC-534 받지않음_이유없음_거부")
    void 받지않음_이유없음_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);

        assertThatThrownBy(() -> service.decline(f.bid.getId(), issue.getId(), "", f.adminId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(List.of(e.getStatusCode().value(), issue.getStatus()))
                                .containsExactly(400, ReviewFindingStatus.OPEN));
    }

    @Test
    @DisplayName("TC-DOC-535 받지않음_정상_기록")
    void 받지않음_정상_기록() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver"))).get(0);

        service.decline(f.bid.getId(), issue.getId(), "근거 서류에 이미 있습니다", f.adminId);

        assertThat(List.of(issue.getStatus(), issue.getDeclineReason(), issue.getDecidedBy(), issue.getDecidedAt()))
                .containsExactly(ReviewFindingStatus.DECLINED, "근거 서류에 이미 있습니다", f.adminId, NOW);
    }

    // 조회 (CR-212, BIZ-165)

    /** 절 하나에 블록을 count 개 두고 Claude 검토관 지적을 블록마다 하나씩 저장한 뒤 완료한다. 판정할 지적은 블록마다 하나다 */
    private List<ProposalReviewIssue> oneSide(int count) {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        List<Map<String, Object>> raw = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ProposalBlock b = block(a, "Paragraph number " + i + " of the approach.");
            raw.add(finding("PROOF", false, a, b, "Paragraph number " + i));
        }
        return f.finishedWith(raw);
    }

    @Test
    @DisplayName("TC-DOC-681 리뷰조회_목록순서")
    void 리뷰조회_목록순서() {
        List<ProposalReviewIssue> saved = oneSide(4);
        arbitrate(saved.get(0), ReviewVerdict.VALID, false);
        arbitrate(saved.get(1), ReviewVerdict.NOT_VALID, false);
        arbitrate(saved.get(2), ReviewVerdict.VALID, true);
        arbitrate(saved.get(3), ReviewVerdict.NEEDS_DECISION, false);

        Overview overview = service.overview(f.bid.getId());

        assertThat(overview.issues()).extracting(Issue::issueId, Issue::rank).containsExactly(
                tuple(saved.get(2).getId(), 1), tuple(saved.get(3).getId(), 2),
                tuple(saved.get(0).getId(), 3), tuple(saved.get(1).getId(), 4));
    }

    @Test
    @DisplayName("TC-DOC-682 리뷰조회_찾은쪽")
    void 리뷰조회_찾은쪽() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b1 = block(a, "We deliver within 30 days of award.");
        ProposalBlock b2 = block(a, "Our manager reports weekly.");
        ProposalBlock b3 = block(a, "Crews work five days a week.");

        f.finishedWith(
                List.of(finding("PROOF", false, a, b1, "We deliver"), finding("PROOF", false, a, b2, "reports weekly")),
                List.of(finding("PROOF", false, a, b1, "30 days"), finding("EXPRESSION", false, a, b3, "five days")));

        Overview overview = service.overview(f.bid.getId());

        assertThat(overview.issues()).extracting(Issue::kind, Issue::foundBy).containsExactly(
                tuple(ReviewIssueKind.AGREED, "BOTH"), tuple(ReviewIssueKind.ONE_SIDE, "CLAUDE"),
                tuple(ReviewIssueKind.ONE_SIDE, "GPT"));
    }

    @Test
    @DisplayName("TC-DOC-683 리뷰조회_요약")
    void 리뷰조회_요약() {
        List<ProposalReviewIssue> saved = oneSide(5);
        arbitrate(saved.get(0), ReviewVerdict.VALID, true);
        arbitrate(saved.get(1), ReviewVerdict.VALID, false);
        saved.get(1).apply(f.adminId, NOW);
        arbitrate(saved.get(2), ReviewVerdict.NEEDS_DECISION, false);
        arbitrate(saved.get(3), ReviewVerdict.NOT_VALID, false);
        arbitrate(saved.get(4), ReviewVerdict.VALID, false);
        saved.get(4).decline("근거 서류에 이미 있습니다", f.adminId, NOW);

        Summary summary = service.overview(f.bid.getId()).summary();

        assertThat(List.of(summary.valid(), summary.critical(), summary.needsDecision(), summary.notValid(),
                summary.open(), summary.applied(), summary.declined()))
                .containsExactly(3L, 1L, 1L, 1L, 2L, 1L, 1L);
    }

    @Test
    @DisplayName("TC-DOC-684 리뷰조회_예전회차")
    void 리뷰조회_예전회차() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewFinding open = legacyFinding(1, false, a, b, "We deliver");
        ProposalReviewFinding applied = legacyFinding(2, false, a, b, "30 days");
        legacy(List.of(open, applied), List.of(ReviewFindingStatus.OPEN, ReviewFindingStatus.APPLIED));

        Overview overview = service.overview(f.bid.getId());

        assertThat(List.of(overview.review().legacy(), overview.review().runs().size())).containsExactly(true, 0);
        assertThat(overview.issues()).extracting(Issue::kind, Issue::verdict, i -> i.findings().size(), Issue::status)
                .containsExactly(tuple(ReviewIssueKind.LEGACY, null, 1, ReviewFindingStatus.OPEN),
                        tuple(ReviewIssueKind.LEGACY, null, 1, ReviewFindingStatus.APPLIED));
    }

    // 반영 (CR-212, BIZ-146)

    @Test
    @DisplayName("TC-DOC-685 반영_선택한리뷰지적만실음")
    void 반영_선택한리뷰지적만실음() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        List<ProposalReviewIssue> saved = f.finishedWith(List.of(finding("CONSISTENCY", false, a, b, "We deliver")),
                List.of(finding("PROOF", false, a, b, "30 days")));
        ProposalReviewIssue issue = saved.get(0);
        List<ProposalReviewFinding> members = f.findingsOf(issue);
        ProposalReviewFinding gpt = members.stream().filter(m -> m.getReviewer() == ReviewerSide.GPT).findFirst().orElseThrow();
        arbitrate(issue, ReviewVerdict.VALID, false);
        members.forEach(m -> m.select(m == gpt));

        service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId);

        assertThat(issue.getKind()).isEqualTo(ReviewIssueKind.DIFFERENT);
        assertThat(items(rewrites().get(0))).extracting(i -> i.get("issueId"), i -> i.get("findingId"))
                .containsExactly(tuple(issue.getId().toString(), gpt.getId().toString()));
    }

    @Test
    @DisplayName("IT-10-174 4 TC-DOC-686 반영_선택없음_전부실음")
    void 반영_선택없음_전부실음() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "We deliver")),
                List.of(finding("CONSISTENCY", false, a, b, "30 days"))).get(0);
        issue.needsDecision(ReviewVerdictSource.NOT_JUDGED, ReviewFindingType.PROOF, false);

        service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId);

        assertThat(issue.getVerdict()).isEqualTo(ReviewVerdict.NEEDS_DECISION);
        assertThat(f.findingsOf(issue)).hasSize(2).noneMatch(ProposalReviewFinding::isSelected);
        assertThat(items(rewrites().get(0))).extracting(i -> i.get("findingId"))
                .containsExactlyElementsOf(f.findingsOf(issue).stream().map(m -> m.getId().toString()).toList());
    }

    @Test
    @DisplayName("TC-DOC-687 반영_지남_거부")
    void 반영_지남_거부() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalSection c = section(f.pastSections, "Contract 1", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        ProposalBlock d = block(c, "Contract TEST-24-C-0001.");
        Map<String, Object> twoPlaces = finding("CONSISTENCY", false, a, b, "We deliver");
        twoPlaces.put("locations", List.of(location(a, b, "We deliver"), location(c, d, "Contract")));
        ProposalReviewIssue issue = f.finishedWith(List.of(finding("PROOF", false, a, b, "30 days")),
                List.of(twoPlaces)).get(0);
        arbitrate(issue, ReviewVerdict.VALID, false);
        f.findingsOf(issue).forEach(m -> m.select(m.getReviewer() == ReviewerSide.CLAUDE));
        f.rewriteBlock(c, 0, "Contract TEST-24-C-0002.");

        assertThatThrownBy(() -> service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId))
                .isInstanceOfSatisfying(ProposalReviewException.class, e -> assertThat(e.getRejected())
                        .containsExactly(new Rejection(issue.getId(), "STALE")));
        assertThat(issue.getStatus()).isEqualTo(ReviewFindingStatus.OPEN);
        then(f.aiWorkflowService).should(never()).rewriteSectionsAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-688 반영_문제아님_받음")
    void 반영_문제아님_받음() {
        ProposalReviewIssue issue = oneSide(1).get(0);
        arbitrate(issue, ReviewVerdict.NOT_VALID, false);

        ApplyResult result = service.apply(f.bid.getId(), List.of(issue.getId()), f.adminId);

        assertThat(List.of(issue.getStatus(), result.sections().size())).containsExactly(ReviewFindingStatus.APPLIED, 1);
    }

    @Test
    @DisplayName("TC-DOC-689 받지않음_판정할지적단위")
    void 받지않음_판정할지적단위() {
        List<ProposalReviewIssue> saved = oneSide(2);

        Overview overview = service.decline(f.bid.getId(), saved.get(1).getId(), "발주처 양식이 정한 문구입니다", f.adminId);

        Issue declined = overview.issues().stream().filter(i -> i.issueId().equals(saved.get(1).getId())).findFirst().orElseThrow();
        assertThat(List.of(declined.status(), declined.declineReason(), declined.decidedAt()))
                .containsExactly(ReviewFindingStatus.DECLINED, "발주처 양식이 정한 문구입니다", NOW);
        assertThat(List.of(saved.get(1).getDecidedBy(), saved.get(0).getStatus()))
                .containsExactly(f.adminId, ReviewFindingStatus.OPEN);
    }

    // 제출 검사 리뷰 알림 (CR-212, BID-COMP-004). 제출 검사는 이 값을 그대로 싣는다

    @Test
    @DisplayName("TC-COMP-089 리뷰알림_판정할지적단위")
    void 리뷰알림_판정할지적단위() {
        List<ProposalReviewIssue> saved = oneSide(4);
        arbitrate(saved.get(0), ReviewVerdict.VALID, false);
        arbitrate(saved.get(1), ReviewVerdict.NEEDS_DECISION, false);
        arbitrate(saved.get(2), ReviewVerdict.NOT_VALID, false);
        arbitrate(saved.get(3), ReviewVerdict.VALID, false);
        saved.get(3).apply(f.adminId, NOW);

        assertThat(service.submissionNotice(f.bid.getId()).get("open")).isEqualTo(2L);
    }

    @Test
    @DisplayName("TC-COMP-090 리뷰알림_예전회차")
    void 리뷰알림_예전회차() {
        ProposalSection a = section(f.technicalSections, "Technical Approach", SectionStatus.DRAFTED);
        ProposalBlock b = block(a, "We deliver within 30 days of award.");
        legacy(List.of(legacyFinding(1, false, a, b, "We deliver"), legacyFinding(2, true, a, b, "30 days")),
                List.of(ReviewFindingStatus.OPEN, ReviewFindingStatus.OPEN));

        assertThat(service.submissionNotice(f.bid.getId()).get("open")).isEqualTo(2L);
    }
}
