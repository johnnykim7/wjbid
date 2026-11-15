package com.biddingagency.domain.document.service;

import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.format.EffectiveFormat;
import com.biddingagency.domain.document.format.SubmissionFormatService;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.render.DocumentRenderModel.Attachment;
import com.biddingagency.domain.document.render.DocumentRenderModel.Block;
import com.biddingagency.domain.document.render.RenderStyle;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 문서 PDF 와 Word 가 같이 쓰는 재료 (CR-173 4회차, BIZ-153). 최신 버전 내용의 해석, 문서 서식, 표지 값을 한 번에 모은다.
 * 붙일 고객 서류의 파일이나 쪽이 없으면 빈자리를 남긴 파일을 내지 않고 거부한다(BIZ-137).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentExportSource {

    private final BidDocumentService bidDocumentService;
    private final DocumentVersionService documentVersionService;
    private final DocumentPagesService documentPagesService;
    private final SubmissionFormatService submissionFormatService;
    private final Clock clock;

    /** 표지에 쓰는 값. 회원 정보와 공고 값이고 AI 가 쓴 글이 아니다 */
    public record TitlePage(String documentName, String solicitationNumber, String title, String companyName,
                            String date) {
    }

    /** baseName 은 확장자 없는 파일 이름 */
    public record Source(BidDocument document, BidDocumentVersion version, List<Block> blocks, EffectiveFormat format,
                         TitlePage titlePage, String baseName) {
    }

    /** 호출하는 쪽의 읽기 트랜잭션 안에서 부른다(입찰 건의 공고와 회원을 읽는다) */
    public Source load(UUID documentId) {
        BidDocument doc = bidDocumentService.findById(documentId);
        BidDocumentVersion version = documentVersionService.getLatestVersion(documentId);
        List<Block> blocks = DocumentRenderModel.parse(version.getContentJson());

        List<String> unavailable = DocumentRenderModel.attachments(blocks).stream()
                .map(a -> unavailable(a))
                .filter(Objects::nonNull)
                .toList();
        if (!unavailable.isEmpty()) {
            log.warn("[CR-173] 붙임을 잇지 못해 문서 파일을 내지 않음: document={}, attachments={}", documentId, unavailable);
            throw new DocumentExportException(unavailable);
        }
        EffectiveFormat format = submissionFormatService.effective(doc);
        TitlePage titlePage = format.titlePageRequired() ? titlePage(doc) : null;
        String baseName = doc.getDocumentType().name().toLowerCase() + "_v" + version.getVersionNo();
        return new Source(doc, version, blocks, format, titlePage, baseName);
    }

    private String unavailable(Attachment a) {
        return documentPagesService.unavailable(a.documentId(), a.fileName(), a.pageFrom(), a.pageTo());
    }

    private TitlePage titlePage(BidDocument doc) {
        BidRequest bid = doc.getBidRequest();
        Opportunity opportunity = bid == null ? null : bid.getOpportunity();
        Member member = bid == null ? null : bid.getMember();
        return new TitlePage(doc.getDocumentType().getDisplayName(),
                opportunity == null ? null : opportunity.getSolicitationNumber(),
                opportunity == null ? null : opportunity.getTitle(),
                member == null ? null : member.getCompanyName(),
                RenderStyle.titleDate(LocalDate.now(clock)));
    }
}
