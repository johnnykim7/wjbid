package com.biddingagency.controller.admin;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.notice.NoticeNotReadyException;
import com.biddingagency.domain.notice.NoticeNotReadyExceptionHandler;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalAssembleService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.VerificationLogService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;

/** TC-DOC-606: 절 다시 쓰기와 절 다시 검증은 분석이 끝난 공고문이 있어야 시작한다 (CR-210, BIZ-162) */
@ExtendWith(MockitoExtension.class)
class ProposalAdminControllerNoticeTest {

    @Mock private ProposalService proposalService;
    @Mock private DocumentReadingService documentReadingService;
    @Mock private AIWorkflowService aiWorkflowService;
    @Mock private VerificationLogService verificationLogService;
    @Mock private ComplianceService complianceService;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private ProposalAssembleService proposalAssembleService;

    private ProposalAdminController controller;
    private BidDocument document;
    private ProposalSection section;

    @BeforeEach
    void setUp() {
        controller = new ProposalAdminController(proposalService, documentReadingService, aiWorkflowService,
                verificationLogService, complianceService, bidDocumentService, documentCompositionService,
                proposalAssembleService);
        BidRequest bid = TestHelper.withId(BidRequest.builder().state(BidRequestState.REVIEW).stateHistory(new ArrayList<>()).build());
        document = TestHelper.withId(BidDocument.builder().bidRequest(bid).documentType(DocumentType.TECHNICAL_PROPOSAL).build());
        ProposalChapter chapter = TestHelper.withId(ProposalChapter.builder().documentId(document.getId()).build());
        section = TestHelper.withId(ProposalSection.builder().chapterId(chapter.getId()).build());
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(chapter.getId())).willReturn(chapter);
        given(bidDocumentService.findById(document.getId())).willReturn(document);
        willThrow(new NoticeNotReadyException())
                .given(documentCompositionService).requireNoticeOfBidRequest(bid.getId());
    }

    /** 화면이 받는 응답은 이 예외를 처리하는 곳이 만든다 */
    private static void assertConflict(Throwable thrown) {
        assertThat(thrown).isInstanceOf(NoticeNotReadyException.class);
        ResponseEntity<Map<String, Object>> response = new NoticeNotReadyExceptionHandler().handle((NoticeNotReadyException) thrown);
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody()).containsEntry("error", "NOTICE_NOT_READY");
    }

    @Test
    @DisplayName("IT-10-156 1 TC-DOC-606 절다시쓰기_분석끝난공고문없음_409_절작성안부름")
    void 절다시쓰기_분석끝난공고문없음_409() {
        assertConflict(catchThrowable(() -> controller.regenerate(document.getId(), section.getId(), null)));

        then(aiWorkflowService).should(never()).writeSectionAsync(any(), any());
    }

    @Test
    @DisplayName("IT-10-156 2 TC-DOC-606 절다시검증_분석끝난공고문없음_409_절검증안부름")
    void 절다시검증_분석끝난공고문없음_409() {
        assertConflict(catchThrowable(() -> controller.reverify(document.getId(), section.getId(), null)));

        then(aiWorkflowService).should(never()).verifySectionAsync(any());
    }
}
