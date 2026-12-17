package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.domain.event.DocumentGeneratedEvent;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.ProposalService.ChapterWithSections;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 제안서 묶기 (CR-028 설계, CR-169 구현).
 *
 * 장, 절, 블록 순서로 본문을 이어 TipTap 문서 하나를 새 버전으로 저장한다. 본문은 고치지 않는다.
 * AI 가 묶으면 문서 전체를 한 번에 읽고 다시 써야 해 도구 결과 한도에 걸리고 본문을 줄여 쓸 수 있어 서버가 묶는다.
 * 문서 전체 문체 손질은 CR-173 에서 다룬다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProposalAssembleService {

    static final String CHANGE_SUMMARY = "Assembled from proposal sections";
    public static final String EVIDENCE_PAGES = "evidencePages";
    /** 맵 열쇠 차례를 보지 않고 글을 견주려고 열쇠를 정렬해 쓴다 */
    private static final ObjectMapper CONTENT_MAPPER = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private final ProposalService proposalService;
    private final DocumentVersionService documentVersionService;
    private final BidDocumentService bidDocumentService;
    private final FormFillService formFillService;
    private final ApplicationEventPublisher eventPublisher;

    /** 관리자 다시 묶기를 막는 사유 (BIZ-164) */
    public enum ReassembleBlocker {
        NOT_IN_REVIEW,
        DOCUMENT_LOCKED,
        SECTION_DRAFTING,
        DOCUMENT_EMPTY
    }

    /** 다시 묶은 결과. blocker 가 있으면 묶지 않았고, changed 가 false 면 마지막 버전과 같아 새 버전을 만들지 않았다 */
    public record Reassembly(ReassembleBlocker blocker, int versionNo, boolean changed) {
    }

    @Transactional
    public BidDocumentVersion assemble(UUID documentId, UUID editorId) {
        BidDocumentVersion version = documentVersionService.saveVersion(
                documentId, buildDocument(documentId), CHANGE_SUMMARY, editorId);
        BidDocument document = version.getDocument();
        eventPublisher.publishEvent(new DocumentGeneratedEvent(
                documentId, document.getBidRequest().getId(), document.getDocumentType().name(), version.getVersionNo()));
        log.info("[AI] 제안서 묶기 완료: documentId={}, version={}", documentId, version.getVersionNo());
        return version;
    }

    /**
     * AI 없이 지금 절 본문으로 다시 묶는다 (CR-210 13차, BIZ-164). 관리자의 다시 묶기와 고객의 정부 양식 저장이 부른다.
     * 묶은 글이 마지막 버전과 같으면 새 버전을 만들지 않는다. 누른 사람이 결과를 화면에서 보므로 문서 생성 완료 알림은 보내지 않는다.
     */
    @Transactional
    public Reassembly reassemble(UUID documentId, UUID editorId) {
        BidDocument document = bidDocumentService.findById(documentId);
        List<ChapterWithSections> tree = proposalService.getTree(documentId);
        Optional<BidDocumentVersion> latest = documentVersionService.findLatestVersion(documentId);
        int latestNo = latest.map(BidDocumentVersion::getVersionNo).orElse(0);
        ReassembleBlocker blocker = reassembleBlocker(document, tree);
        if (blocker != null) {
            return new Reassembly(blocker, latestNo, false);
        }
        // BIZ-177: 정부 양식 절은 고객의 답과 지금 규칙으로 본문을 다시 만든 뒤 묶는다
        formFillService.rebuildBodies(documentId, formFillService.answers(document.getBidRequest().getId()));
        Map<String, Object> built = buildDocument(tree);
        if (latest.isPresent() && sameContent(latest.get().getContentJson(), built)) {
            return new Reassembly(null, latestNo, false);
        }
        BidDocumentVersion version = documentVersionService.saveVersion(documentId, built, CHANGE_SUMMARY, editorId);
        log.info("[CR-210] 다시 묶기: documentId={}, version={}", documentId, version.getVersionNo());
        return new Reassembly(null, version.getVersionNo(), true);
    }

    private static ReassembleBlocker reassembleBlocker(BidDocument document, List<ChapterWithSections> tree) {
        if (document.getBidRequest().getState() != BidRequestState.REVIEW) return ReassembleBlocker.NOT_IN_REVIEW;
        if (document.isLocked()) return ReassembleBlocker.DOCUMENT_LOCKED;
        if (tree.isEmpty()) return ReassembleBlocker.DOCUMENT_EMPTY;
        boolean drafting = tree.stream().flatMap(t -> t.sections().stream())
                .anyMatch(s -> s.getStatus() == SectionStatus.DRAFTING);
        return drafting ? ReassembleBlocker.SECTION_DRAFTING : null;
    }

    /** 두 문서 글이 같은가. 맵 열쇠 차례는 보지 않는다. 최종 파일 검사의 FINAL_BEHIND 도 이것으로 본다 (BIZ-148, BIZ-164) */
    public static boolean sameContent(Map<String, Object> left, Map<String, Object> right) {
        try {
            return CONTENT_MAPPER.writeValueAsString(left).equals(CONTENT_MAPPER.writeValueAsString(right));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("문서 글을 읽지 못했습니다", e);
        }
    }

    /** 장 제목과 절 제목은 관리자 제안서 Section 관리 화면이 보이는 꼴과 같게 붙인다. */
    public Map<String, Object> buildDocument(UUID documentId) {
        return buildDocument(proposalService.getTree(documentId));
    }

    private Map<String, Object> buildDocument(List<ChapterWithSections> chapters) {
        List<Map<String, Object>> content = new ArrayList<>();
        for (ChapterWithSections tree : chapters) {
            ProposalChapter chapter = tree.chapter();
            content.add(heading(1, joinLabel(chapter.getFactorLabel(), ". ", chapter.getFactorTitle())));
            for (ProposalSection section : tree.sections()) {
                content.add(heading(2, joinLabel(section.getSubfactorLabel(), " ", section.getTitle())));
                List<Map<String, Object>> body = new ArrayList<>();
                for (ProposalBlock block : proposalService.getBlocks(section.getId())) {
                    appendBlock(body, block.getContentJson());
                    EvidenceAttachService.attachments(block).forEach(a -> body.add(evidencePages(a)));
                }
                content.addAll(belowSection(body));
            }
        }
        return Map.of("type", "doc", "content", content);
    }

    /**
     * 절 본문의 제목을 절 제목 아래 단계에 둔다. 절 작성이 블록 안 제목을 장, 절 제목과 같은 단계로 써도
     * 목차와 간지에는 장 제목과 절 제목만 오른다. 절 본문에서 가장 높은 제목을 3단계로 내리고 나머지 제목도
     * 같은 만큼 내려 블록 안 제목끼리의 높낮이를 살린다. 블록에 저장된 내용은 바꾸지 않는다 (BIZ-153, CR-210 12차)
     */
    static List<Map<String, Object>> belowSection(List<Map<String, Object>> body) {
        int top = body.stream().mapToInt(DocumentRenderModel::headingLevel).filter(level -> level > 0)
                .min().orElse(DocumentRenderModel.BLOCK_HEADING_LEVEL);
        int shift = DocumentRenderModel.BLOCK_HEADING_LEVEL - top;
        if (shift <= 0) return body;
        List<Map<String, Object>> out = new ArrayList<>(body.size());
        for (Map<String, Object> node : body) {
            int level = DocumentRenderModel.headingLevel(node);
            out.add(level == 0 ? node : withLevel(node, Math.min(level + shift, DocumentRenderModel.LOWEST_HEADING_LEVEL)));
        }
        return out;
    }

    private static Map<String, Object> withLevel(Map<String, Object> heading, int level) {
        Map<String, Object> attrs = new LinkedHashMap<>();
        if (heading.get("attrs") instanceof Map<?, ?> old) {
            old.forEach((k, v) -> attrs.put(String.valueOf(k), v));
        }
        attrs.put("level", level);
        Map<String, Object> out = new LinkedHashMap<>(heading);
        out.put("attrs", attrs);
        return out;
    }

    /** 블록은 TipTap 노드 하나지만 AI 가 doc 로 싸서 보내도 doc 안에 doc 가 생기지 않게 안의 내용만 붙인다. */
    @SuppressWarnings("unchecked")
    private void appendBlock(List<Map<String, Object>> content, Map<String, Object> node) {
        if (node == null) return;
        if ("doc".equals(node.get("type"))) {
            if (node.get("content") instanceof List<?> children) {
                children.forEach(c -> content.add((Map<String, Object>) c));
            }
            return;
        }
        content.add(node);
    }

    /** 증빙 블록 뒤의 붙임 노드. 문서 PDF 가 이 자리에 고객 서류의 쪽을 원본 그대로 잇는다 (CR-173 2회차, BIZ-137) */
    static Map<String, Object> evidencePages(EvidenceAttachService.Attachment a) {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("reqId", a.reqId());
        attrs.put("clientDocumentId", a.clientDocumentId().toString());
        attrs.put("fileName", a.fileName());
        attrs.put("pageFrom", a.pageFrom());
        attrs.put("pageTo", a.pageTo());
        return Map.of("type", EVIDENCE_PAGES, "attrs", attrs);
    }

    private static String joinLabel(String label, String separator, String title) {
        boolean hasLabel = label != null && !label.isBlank();
        boolean hasTitle = title != null && !title.isBlank();
        if (hasLabel && hasTitle) return label + separator + title;
        return hasLabel ? label : (hasTitle ? title : "");
    }

    /** TipTap 은 빈 글자 노드를 받지 않아 제목이 비면 내용 없는 제목으로 둔다. */
    private static Map<String, Object> heading(int level, String text) {
        if (text.isEmpty()) {
            return Map.of("type", "heading", "attrs", Map.of("level", level));
        }
        return Map.of("type", "heading", "attrs", Map.of("level", level),
                "content", List.of(Map.of("type", "text", "text", text)));
    }
}
