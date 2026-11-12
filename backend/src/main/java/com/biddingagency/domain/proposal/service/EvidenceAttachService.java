package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.planning.entity.AnswerForm;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.repository.ProposalBlockRepository;
import com.biddingagency.domain.proposal.service.ProposalService.BlockInput;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.reading.service.DocumentReadingService.EvidenceFile;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 증빙 블록의 붙임 (CR-173 2회차, BIZ-137).
 *
 * 붙일 서류와 쪽은 절 기획이 정하고 관리자가 기획 확정 때 본다. 작성이 서류를 고르면 사람이 보기 전에
 * 본문이 그 서류에 기대어 쓰이므로, 서버가 기획의 증빙 줄에서 블록 근거 칸으로 옮겨 싣고 AI 가 적은 파일과 쪽은 쓰지 않는다.
 */
@Service
@RequiredArgsConstructor
public class EvidenceAttachService {

    public static final String ATTACHMENTS = "attachments";
    public static final String EQUIVALENCE_REASON = "equivalenceReason";
    public static final String REQ_ID = "reqId";
    static final String EVIDENCE = "evidence";

    private final DocumentReadingService readingService;
    private final DocumentPagesService documentPagesService;
    private final ProposalBlockRepository blockRepository;

    /** 붙임을 실은 블록 또는 저장을 거부한 사유 */
    public record Result(List<BlockInput> blocks, List<String> reasons) {
    }

    /** 블록 근거 칸의 붙임 하나 */
    public record Attachment(String reqId, String readingId, UUID clientDocumentId, String fileName, int pageFrom,
                             int pageTo) {
    }

    public Result attach(UUID bidRequestId, ProposalSection section, List<BlockInput> blocks) {
        Map<String, Map<String, Object>> lines = evidenceLines(section.getPlanJson());
        if (lines == null) {
            return new Result(blocks, List.of());
        }
        List<String> reasons = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < blocks.size(); i++) {
            BlockInput block = blocks.get(i);
            if (block.blockType() != BlockType.EVIDENCE) {
                continue;
            }
            String reqId = text(block.sourceEvidence() == null ? null : block.sourceEvidence().get(REQ_ID));
            Map<String, Object> line = reqId == null ? null : lines.get(reqId);
            if (line == null || items(line).isEmpty()) {
                reasons.add("blocks[" + i + "].sourceEvidence.reqId: 기획에서 붙일 서류를 정한 증빙 줄이 아닙니다: " + reqId);
            } else if (!seen.add(reqId)) {
                reasons.add("blocks[" + i + "].sourceEvidence.reqId: 같은 증빙 줄의 증빙 블록이 두 번 있습니다: " + reqId);
            }
        }
        List<String> missing = lines.entrySet().stream()
                .filter(e -> !items(e.getValue()).isEmpty() && !seen.contains(e.getKey()))
                .map(Map.Entry::getKey).toList();
        if (!missing.isEmpty()) {
            reasons.add("blocks: 증빙 블록이 없는 증빙 줄이 있습니다. 줄마다 증빙 블록 하나를 쓰세요: " + String.join(", ", missing));
        }
        if (!reasons.isEmpty()) {
            return new Result(null, reasons);
        }

        Set<String> readingIds = new LinkedHashSet<>();
        lines.values().forEach(line -> items(line).forEach(item -> readingIds.add(String.valueOf(item.get("readingId")))));
        Map<String, EvidenceFile> files = readingService.evidenceFiles(bidRequestId, readingIds);

        List<BlockInput> out = new ArrayList<>();
        for (BlockInput block : blocks) {
            if (block.blockType() != BlockType.EVIDENCE) {
                out.add(block);
                continue;
            }
            String reqId = text(block.sourceEvidence().get(REQ_ID));
            Map<String, Object> line = lines.get(reqId);
            List<Map<String, Object>> attachments = new ArrayList<>();
            for (Map<String, Object> item : items(line)) {
                EvidenceFile file = files.get(String.valueOf(item.get("readingId")));
                if (file == null) {
                    reasons.add(reqId + ": 붙일 서류를 찾지 못했습니다: " + item.get("readingId") + ". 다시 기획하세요");
                    continue;
                }
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("readingId", file.readingId());
                a.put("clientDocumentId", file.documentId().toString());
                a.put("fileName", file.fileName());
                a.put("pageFrom", item.get("pageFrom"));
                a.put("pageTo", item.get("pageTo"));
                attachments.add(a);
            }
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put(REQ_ID, reqId);
            evidence.put(ATTACHMENTS, attachments);
            String equivalence = text(line.get(EQUIVALENCE_REASON));
            if (equivalence != null) {
                evidence.put(EQUIVALENCE_REASON, equivalence);
            }
            out.add(new BlockInput(block.blockType(), block.contentJson(), evidence));
        }
        return reasons.isEmpty() ? new Result(out, List.of()) : new Result(null, reasons);
    }

    /** 붙임 쪽 보기: 증빙 블록의 index 번째 붙임의 쪽만 담은 PDF. 블록이나 붙임이 없으면 404, 파일이나 쪽이 없으면 409 */
    @Transactional(readOnly = true)
    public byte[] attachmentPdf(UUID blockId, int index) {
        ProposalBlock block = blockRepository.findById(blockId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "블록이 없습니다: " + blockId));
        List<Attachment> attachments = attachments(block);
        if (index < 0 || index >= attachments.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "붙임이 없습니다: " + blockId + " " + index);
        }
        Attachment a = attachments.get(index);
        try {
            return documentPagesService.extract(a.clientDocumentId(), a.fileName(), a.pageFrom(), a.pageTo());
        } catch (DocumentPagesService.PagesUnavailableException e) {
            throw new DocumentExportException(List.of(e.getMessage()));
        }
    }

    /** 저장된 증빙 블록의 붙임. 붙임이 없는 블록이면 빈 목록 */
    public static List<Attachment> attachments(ProposalBlock block) {
        if (block.getBlockType() != BlockType.EVIDENCE || block.getSourceEvidence() == null
                || !(block.getSourceEvidence().get(ATTACHMENTS) instanceof List<?> raw)) {
            return List.of();
        }
        String reqId = text(block.getSourceEvidence().get(REQ_ID));
        List<Attachment> out = new ArrayList<>();
        for (Object o : raw) {
            if (!(o instanceof Map<?, ?> m)) {
                continue;
            }
            Integer from = number(m.get("pageFrom"));
            Integer to = number(m.get("pageTo"));
            UUID documentId = uuid(m.get("clientDocumentId"));
            if (from == null || to == null || documentId == null) {
                continue;
            }
            out.add(new Attachment(reqId, text(m.get("readingId")), documentId, text(m.get("fileName")), from, to));
        }
        return out;
    }

    /**
     * 기획의 증빙 줄(reqId 별). 기획이 없거나 증빙 지정(CR-173 2회차) 전에 저장된 기획이면 null 이고 지금과 같이 저장한다.
     * 증빙 지정 뒤의 저장 검사는 증빙 줄마다 evidence 칸을 요구하므로, evidence 칸이 없는 증빙 줄이 있으면 그 전 기획이다
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Map<String, Object>> evidenceLines(Map<String, Object> plan) {
        if (plan == null || !(plan.get("checklist") instanceof List<?> rows)) {
            return null;
        }
        Map<String, Map<String, Object>> lines = new LinkedHashMap<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> m) || AnswerForm.parse(m.get("answerForm")) != AnswerForm.EVIDENCE) {
                continue;
            }
            if (!(m.get(EVIDENCE) instanceof List<?>)) {
                return null;
            }
            String reqId = text(m.get(REQ_ID));
            if (reqId != null) {
                lines.put(reqId, (Map<String, Object>) m);
            }
        }
        return lines;
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> items(Map<String, Object> line) {
        if (line == null || !(line.get(EVIDENCE) instanceof List<?> raw)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : raw) {
            if (o instanceof Map<?, ?> m) {
                out.add((Map<String, Object>) m);
            }
        }
        return out;
    }

    private static Integer number(Object raw) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        try {
            return raw == null ? null : Integer.parseInt(raw.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static UUID uuid(Object raw) {
        try {
            return raw == null ? null : UUID.fromString(raw.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
