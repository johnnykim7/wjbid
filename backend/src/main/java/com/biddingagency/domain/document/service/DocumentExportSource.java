package com.biddingagency.domain.document.service;

import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.format.EffectiveFormat;
import com.biddingagency.domain.document.format.FormatOptions.PageLimitExclude;
import com.biddingagency.domain.document.format.SubmissionFormatService;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.render.DocumentRenderModel.Attachment;
import com.biddingagency.domain.document.render.DocumentRenderModel.Block;
import com.biddingagency.domain.document.render.DocumentRenderModel.Heading;
import com.biddingagency.domain.document.render.RenderStyle;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 문서 PDF 와 Word 가 같이 쓰는 재료 (CR-173 4회차, BIZ-153). 최신 버전 내용의 해석, 문서 서식, 표지 값을 한 번에 모은다.
 * 붙일 고객 서류의 파일이나 쪽이 없으면 빈자리를 남긴 파일을 내지 않고 거부한다(BIZ-137).
 * CR-210 8차: 공고가 제출하라고 한 고객 서류는 처음 붙임 자리에 전체를 붙인다. 낙찰 제안서도 제출 서류는 전체를 싣는다
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentExportSource {

    private final BidDocumentService bidDocumentService;
    private final DocumentVersionService documentVersionService;
    private final DocumentPagesService documentPagesService;
    private final SubmissionFormatService submissionFormatService;
    private final RequiredClientDocuments requiredClientDocuments;
    private final Clock clock;

    /** 표지에 쓰는 값. 회원 정보와 공고 값이고 AI 가 쓴 글이 아니다 */
    public record TitlePage(String documentName, String solicitationNumber, String title, String companyName,
                            String date) {
    }

    /**
     * 표지 다음의 목차 쪽과 장 앞 간지를 그릴지 (CR-210 11차, BIZ-153). 표지는 titlePage 가 있으면 그린다
     */
    public record Layout(boolean tableOfContents, boolean dividers) {
        static final Layout NONE = new Layout(false, false);
    }

    /** baseName 은 확장자 없는 파일 이름 */
    public record Source(BidDocument document, BidDocumentVersion version, List<Block> blocks, EffectiveFormat format,
                         TitlePage titlePage, Layout layout, String baseName) {
    }

    /** 호출하는 쪽의 읽기 트랜잭션 안에서 부른다(입찰 건의 공고와 회원을 읽는다) */
    public Source load(UUID documentId) {
        BidDocument doc = bidDocumentService.findById(documentId);
        BidDocumentVersion version = documentVersionService.getLatestVersion(documentId);
        List<Block> blocks = attachRequiredWhole(doc, DocumentRenderModel.parse(version.getContentJson()));

        List<String> unavailable = DocumentRenderModel.attachments(blocks).stream()
                .map(a -> unavailable(a))
                .filter(Objects::nonNull)
                .toList();
        if (!unavailable.isEmpty()) {
            log.warn("[CR-173] 붙임을 잇지 못해 문서 파일을 내지 않음: document={}, attachments={}", documentId, unavailable);
            throw new DocumentExportException(unavailable);
        }
        EffectiveFormat format = submissionFormatService.effective(doc);
        boolean evaluated = doc.getDocumentType().isEvaluated();
        TitlePage titlePage = evaluated || format.titlePageRequired() ? titlePage(doc) : null;
        Layout layout = evaluated ? layout(blocks, format) : Layout.NONE;
        String baseName = doc.getDocumentType().name().toLowerCase() + "_v" + version.getVersionNo();
        return new Source(doc, version, blocks, format, titlePage, layout, baseName);
    }

    /**
     * 평가받는 문서의 짜임은 제안 스킬 06 본문 작성의 표지, 목차, 장마다 간지다. 장 제목이나 절 제목이 있으면 목차 쪽,
     * 장이 둘 이상이면 간지를 둔다. 쪽수 제한이 있으면 공고가 쪽수에서 빼 준 쪽만 둔다. 빼 주지 않은 쪽을 그리면
     * 본문이 들어갈 쪽이 그만큼 줄기 때문이다
     */
    static Layout layout(List<Block> blocks, EffectiveFormat format) {
        long chapters = blocks.stream().filter(b -> b instanceof Heading h && h.level() == 1).count();
        boolean outline = blocks.stream().anyMatch(b -> b instanceof Heading h && h.level() <= 2);
        boolean limited = format.pageLimit() != null;
        return new Layout(outline && (!limited || format.excludes(PageLimitExclude.TABLE_OF_CONTENTS)),
                chapters >= 2 && (!limited || format.excludes(PageLimitExclude.DIVIDERS)));
    }

    /**
     * 맨 위 붙임의 서류를 내용마다 처음 나온 서류 id 하나로 모아 같은 내용의 다른 올림도 한 번만 잇게 하고,
     * 필수 서류는 처음 자리를 1쪽부터 끝쪽까지로 넓힌다. 뒤 자리는 앞에 이은 쪽을 가리키는 줄이 된다(BIZ-137 7차).
     * 쪽 수를 모르는 필수 서류와 그 밖의 근거 서류는 인용한 쪽 그대로다
     */
    private List<Block> attachRequiredWhole(BidDocument doc, List<Block> blocks) {
        List<Attachment> placed = RequiredClientDocuments.placedAttachments(blocks);
        if (placed.isEmpty() || doc.getBidRequest() == null) {
            return blocks;
        }
        Map<String, RequiredClientDocuments.Required> required = new HashMap<>();
        requiredClientDocuments.of(doc.getBidRequest().getId()).forEach(r -> required.put(r.contentKey(), r));
        Map<UUID, String> keys = requiredClientDocuments.contentKeys(placed.stream().map(Attachment::documentId).toList());
        Map<String, UUID> firstId = new HashMap<>();
        Set<String> whole = new HashSet<>();
        List<Block> out = new ArrayList<>(blocks.size());
        for (Block block : blocks) {
            if (!(block instanceof Attachment a) || a.documentId() == null) {
                out.add(block);
                continue;
            }
            String key = keys.get(a.documentId());
            UUID id = firstId.computeIfAbsent(key, k -> a.documentId());
            RequiredClientDocuments.Required r = required.get(key);
            if (r != null && r.pageCount() != null && r.pageCount() >= 1 && whole.add(key)) {
                out.add(new Attachment(id, a.fileName(), 1, r.pageCount()));
            } else {
                out.add(new Attachment(id, a.fileName(), a.pageFrom(), a.pageTo()));
            }
        }
        return out;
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
