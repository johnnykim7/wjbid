package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.notice.NoticeNotReadyException;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * BIZ-096 문서 작성 시작, 제안서 설계 입력, 목차 저장, 커버리지가 같은 공고문으로 같은 문서 구성을 보게 한다.
 */
@Service
public class DocumentCompositionService {

    private final NoticeRepository noticeRepository;
    private final BidRequestRepository bidRequestRepository;
    private final List<DocumentType> fallbackDocumentTypes;

    public DocumentCompositionService(NoticeRepository noticeRepository,
                                      BidRequestRepository bidRequestRepository,
                                      @Value("${app.ai.auto-generate-document-types:COVER_LETTER,TECHNICAL_PROPOSAL}") String fallbackDocumentTypes) {
        this.noticeRepository = noticeRepository;
        this.bidRequestRepository = bidRequestRepository;
        this.fallbackDocumentTypes = parseDocumentTypes(fallbackDocumentTypes);
    }

    /** 제안서 설계가 보는 공고문. 입찰 건이 쓰는 공고문(BIZ-162)과 같다 */
    public Optional<Notice> designNotice(UUID opportunityId) {
        return noticeRepository.findBidNotice(opportunityId);
    }

    /** BIZ-162: 분석이 끝난 공고문이 있어야 입찰 건의 AI 작업을 시작한다 */
    public boolean noticeReady(UUID opportunityId) {
        return designNotice(opportunityId).isPresent();
    }

    /** BIZ-162: 분석이 끝난 공고문이 없으면 409 NOTICE_NOT_READY */
    public void requireNotice(UUID opportunityId) {
        if (!noticeReady(opportunityId)) {
            throw new NoticeNotReadyException();
        }
    }

    /** BIZ-162: 입찰 건 번호로 본다. 절과 문서 단위 요청이 쓴다 */
    @Transactional(readOnly = true)
    public void requireNoticeOfBidRequest(UUID bidRequestId) {
        UUID opportunityId = bidRequestRepository.findByIdWithDetails(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId))
                .getOpportunity().getId();
        requireNotice(opportunityId);
    }

    public DocumentComposition compose(UUID opportunityId) {
        return compose(designNotice(opportunityId).orElse(null));
    }

    public DocumentComposition compose(Notice notice) {
        if (notice == null) return DocumentComposition.of(null, fallbackDocumentTypes, false);
        return DocumentComposition.of(notice.getFactorTreeJson(), fallbackDocumentTypes,
                DocumentComposition.requiresForms(notice.getRequiredDocumentsJson(), notice.getComplianceMatrixJson()));
    }

    private static List<DocumentType> parseDocumentTypes(String typesConfig) {
        return Arrays.stream(typesConfig.split(","))
                .map(String::trim)
                .map(s -> {
                    try { return DocumentType.valueOf(s.toUpperCase()); }
                    catch (Exception e) { return null; }
                })
                .filter(Objects::nonNull)
                .toList();
    }
}
