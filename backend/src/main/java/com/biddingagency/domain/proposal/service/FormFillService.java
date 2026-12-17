package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.bid.entity.BidFormInput;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.repository.BidFormInputRepository;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.FormFillKind;
import com.biddingagency.domain.proposal.entity.FormFillSource;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.entity.VerificationTargetType;
import com.biddingagency.domain.proposal.service.ProposalService.BlockInput;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;

/**
 * 정부 양식 절의 양식 채움 검사와 본문 (CR-173, BIZ-134, BIZ-135).
 * 채움은 출처 값을 옮기는 일이라 글자 대조가 AI 검증보다 확실해서 서버가 검사하고 본문도 서버가 만든다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormFillService {

    public static final String STATUS_SAVED = "SAVED";
    public static final String STATUS_REJECTED = "REJECTED";

    private static final String CHECK_MARK = FormInputLayout.CHOSEN + " ";
    private static final int LABEL_KO_LENGTH = 100;

    private final ProposalService proposalService;
    private final BidDocumentService bidDocumentService;
    private final BidRequestService bidRequestService;
    private final DocumentReadingService documentReadingService;
    private final DocumentCompositionService documentCompositionService;
    private final VerificationLogService verificationLogService;
    private final BidFormInputRepository formInputRepository;

    public record Result(String status, List<String> reasons, int filled, int clientRequired) {
    }

    /** 채움 한 줄을 검사한 꼴. 자리 계산까지 끝난 것만 본문에 들어간다 */
    private record Fill(String anchor, FormFillKind kind, String value, FormFillSource source,
                        String sourceKey, String readingId, String reason, String labelKo,
                        int anchorStart, int anchorEnd, int start, int end, boolean afterAnchor) {

        boolean client() {
            return source == FormFillSource.CLIENT;
        }

        /** 고객이 정할 칸이 아닌 채움을 넣은 글. 고객이 정할 칸은 FormInputLayout 이 답에 따라 정한다 */
        String rendered() {
            if (kind == FormFillKind.CHECK) {
                return CHECK_MARK;
            }
            return afterAnchor ? " " + value : value;
        }

        FormInputLayout.Mark mark() {
            return new FormInputLayout.Mark(anchor, anchorStart, anchorEnd, client(), reason, labelKo, start, end);
        }

        Map<String, Object> stored() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("anchor", anchor);
            m.put("kind", kind.name());
            m.put("value", value);
            m.put("source", source.name());
            m.put("sourceKey", sourceKey);
            m.put("readingId", readingId);
            m.put("reason", reason);
            if (labelKo != null) {
                m.put("labelKo", labelKo);
            }
            return m;
        }
    }

    /** 근거로 대조할 값들. 한 번 저장할 때 한 번만 읽는다 */
    private record Grounds(Map<String, Object> company, UUID bidRequestId, List<Map<String, Object>> noticeFacts) {
    }

    @Transactional
    public Result save(UUID sectionId, List<Map<String, Object>> rawFills) {
        ProposalSection section = proposalService.getSection(sectionId);
        if (!section.hasFormSource()) {
            throw new IllegalArgumentException("양식 원문이 없는 절입니다. save_section_blocks 로 본문을 저장하세요: " + sectionId);
        }
        if (section.isLocked()) {
            throw new IllegalStateException("잠긴 절은 양식 채움을 저장할 수 없습니다: " + sectionId);
        }
        String text = section.formSourceText();
        List<String> reasons = new ArrayList<>();
        Grounds grounds = grounds(section);
        List<Fill> fills = check(text, rawFills == null ? List.of() : rawFills, grounds, reasons);
        int attempt = verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId);
        if (!reasons.isEmpty()) {
            verificationLogService.recordRule(VerificationTargetType.PROPOSAL_SECTION, sectionId, reasons, null, attempt);
            log.warn("[CR-173] 양식 채움 탈락: sectionId={}, reasons={}", sectionId, reasons);
            return new Result(STATUS_REJECTED, reasons, 0, 0);
        }
        List<FormInputLayout.Edit> edits = edits(text, fills, section, answers(grounds.bidRequestId()));
        List<BlockInput> blocks = render(text, edits, section);
        proposalService.saveFormFill(sectionId, fills.stream().map(Fill::stored).toList(), blocks);
        verificationLogService.recordRule(VerificationTargetType.PROPOSAL_SECTION, sectionId, List.of(),
                wordCount(text, edits), attempt);
        int client = (int) fills.stream().filter(Fill::client).count();
        log.info("[CR-173] 양식 채움 저장: sectionId={}, fills={}, client={}", sectionId, fills.size(), client);
        return new Result(STATUS_SAVED, List.of(), fills.size() - client, client);
    }

    /**
     * 저장된 채움을 지금 양식 원문과 출처 값으로 다시 검사한다.
     * 회원 정보나 고객 서류가 바뀌면 앞에서 통과한 채움도 떨어질 수 있어 절 검증 자리에서 부른다
     */
    @Transactional
    public Result recheck(UUID sectionId) {
        ProposalSection section = proposalService.getSection(sectionId);
        if (!section.hasFormSource()) {
            throw new IllegalArgumentException("양식 원문이 없는 절입니다: " + sectionId);
        }
        List<Map<String, Object>> stored = section.getFormFillsJson() == null ? List.of() : section.getFormFillsJson();
        List<String> reasons = new ArrayList<>();
        Grounds grounds = grounds(section);
        List<Fill> fills = check(section.formSourceText(), stored, grounds, reasons);
        int attempt = verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId);
        verificationLogService.recordRule(VerificationTargetType.PROPOSAL_SECTION, sectionId, reasons,
                reasons.isEmpty() ? wordCount(section.formSourceText(),
                        edits(section.formSourceText(), fills, section, answers(grounds.bidRequestId()))) : null, attempt);
        if (!reasons.isEmpty()) {
            if (!section.isLocked()) {
                section.markNeedsRegen();
            }
            return new Result(STATUS_REJECTED, reasons, 0, 0);
        }
        int client = (int) fills.stream().filter(Fill::client).count();
        return new Result(STATUS_SAVED, List.of(), fills.size() - client, client);
    }

    /**
     * BIZ-132 (CR-210 5차): 제출 검사가 채움 뒤 출처 값이 바뀌었는지 보는 다시 검사.
     * 조회 자리라 검증 기록을 남기지 않고 절을 다시 작성 대상으로 바꾸지 않는다
     */
    @Transactional(readOnly = true)
    public List<String> currentReasons(ProposalSection section) {
        if (!section.hasFormSource()) {
            return List.of();
        }
        List<Map<String, Object>> stored = section.getFormFillsJson() == null ? List.of() : section.getFormFillsJson();
        List<String> reasons = new ArrayList<>();
        check(section.formSourceText(), stored, grounds(section), reasons);
        return reasons;
    }

    // ─── 고객이 정할 칸의 답 (CR-229, BIZ-177) ─────────────────────────

    /** 입찰 건의 답. 열쇠는 칸의 열쇠다 */
    @Transactional(readOnly = true)
    public Map<String, BidFormInput> answers(UUID bidRequestId) {
        Map<String, BidFormInput> answers = new HashMap<>();
        for (BidFormInput input : formInputRepository.findByBidRequestId(bidRequestId)) {
            answers.put(input.getFieldKey(), input);
        }
        return answers;
    }

    /** 저장한 채움 가운데 고객이 정할 칸. 양식 원문이나 채움이 없으면 비어 있다 */
    static List<FormInputLayout.Field> fields(ProposalSection section) {
        if (!section.hasFormSource() || section.getFormFillsJson() == null) {
            return List.of();
        }
        return fields(section.formSourceText(), stored(section), section);
    }

    /** 고객이 정할 칸 가운데 답하지 않은 칸 수. 서명 자리는 출력한 뒤 적으므로 세지 않는다 */
    public static int unansweredCount(ProposalSection section, Map<String, BidFormInput> answers) {
        return FormInputLayout.unanswered(fields(section), answers);
    }

    /**
     * 문서의 정부 양식 절 본문을 저장한 채움과 고객의 답으로 다시 만든다.
     * 채움을 다시 검사하지 않는다. 회원 정보가 그 사이 바뀌었으면 검사에 떨어져 고객의 저장이 실패하기 때문이다.
     * 잠긴 절과 작성 중인 절은 그대로 두고, 글이 같으면 블록을 바꾸지 않는다
     */
    @Transactional
    public void rebuildBodies(UUID documentId, Map<String, BidFormInput> answers) {
        for (ProposalService.ChapterWithSections chapter : proposalService.getTree(documentId)) {
            for (ProposalSection section : chapter.sections()) {
                if (!section.hasFormSource() || section.getFormFillsJson() == null
                        || section.isLocked() || section.getStatus() == SectionStatus.DRAFTING) {
                    continue;
                }
                String text = section.formSourceText();
                List<BlockInput> blocks = render(text, edits(text, stored(section), section, answers), section);
                if (proposalService.replaceFormBody(section.getId(), blocks)) {
                    log.info("[CR-229] 정부 양식 본문 다시 만듦: sectionId={}", section.getId());
                }
            }
        }
    }

    /** 검사를 통과해 저장한 채움의 자리. 저장할 때와 같은 양식 원문이라 자리가 하나씩 있다 */
    private static List<Fill> stored(ProposalSection section) {
        String text = section.formSourceText();
        List<Fill> fills = new ArrayList<>();
        for (Map<String, Object> raw : section.getFormFillsJson()) {
            String anchor = trimmed(raw.get("anchor"));
            List<String> reasons = new ArrayList<>();
            int[] found = locate(text, anchor, reasons);
            if (found == null) {
                throw new IllegalStateException(
                        "저장한 양식 채움의 자리를 찾지 못했습니다: sectionId=" + section.getId() + ", " + reasons);
            }
            fills.add(place(text, found, raw, anchor, FormFillKind.parse(raw.get("kind")), FormFillSource.parse(raw.get("source"))));
        }
        return fills;
    }

    private static List<FormInputLayout.Field> fields(String text, List<Fill> fills, ProposalSection section) {
        Map<String, Object> formSource = section.getFormSourceJson();
        return FormInputLayout.fields(text, trimmed(formSource.get("sourceFile")), firstPage(formSource),
                fills.stream().map(Fill::mark).toList());
    }

    private static int firstPage(Map<String, Object> formSource) {
        return formSource.get("pageFrom") instanceof Number n ? n.intValue() : 1;
    }

    private Grounds grounds(ProposalSection section) {
        ProposalChapter chapter = proposalService.getChapter(section.getChapterId());
        BidDocument document = bidDocumentService.findById(chapter.getDocumentId());
        BidRequest bidRequest = bidRequestService.findByIdWithDetails(document.getBidRequest().getId());
        List<Map<String, Object>> noticeFacts = documentCompositionService
                .designNotice(bidRequest.getOpportunity().getId())
                .map(Notice::getExtractedFactsJson)
                .orElse(null);
        return new Grounds(CompanyFields.of(bidRequest.getMember()), bidRequest.getId(),
                noticeFacts == null ? List.of() : noticeFacts);
    }

    // ─── 채움 검사 (BIZ-135) ──────────────────────────────────────────

    private List<Fill> check(String text, List<Map<String, Object>> rawFills, Grounds grounds, List<String> reasons) {
        if (rawFills.isEmpty()) {
            reasons.add("채움이 하나도 없습니다. 양식 원문의 채울 자리마다 채움 줄을 보내세요");
            return List.of();
        }
        List<Fill> fills = new ArrayList<>();
        for (Map<String, Object> raw : rawFills) {
            Fill fill = checkOne(text, raw, grounds, reasons);
            if (fill != null) fills.add(fill);
        }
        fills.sort(Comparator.comparingInt(Fill::start));
        for (int i = 1; i < fills.size(); i++) {
            Fill before = fills.get(i - 1);
            Fill after = fills.get(i);
            if (after.start() < before.end() || after.start() == before.start()) {
                reasons.add("두 채움의 자리가 겹칩니다: \"" + before.anchor() + "\", \"" + after.anchor() + "\"");
            }
        }
        return fills;
    }

    private Fill checkOne(String text, Map<String, Object> raw, Grounds grounds, List<String> reasons) {
        String anchor = trimmed(raw.get("anchor"));
        FormFillKind kind = FormFillKind.parse(raw.get("kind"));
        FormFillSource source = FormFillSource.parse(raw.get("source"));
        String value = trimmed(raw.get("value"));
        String sourceKey = trimmed(raw.get("sourceKey"));
        String readingId = trimmed(raw.get("readingId"));
        String reason = trimmed(raw.get("reason"));
        int before = reasons.size();

        if (anchor.isEmpty()) {
            reasons.add("anchor 가 비어 있습니다");
            return null;
        }
        if (kind == null) {
            reasons.add("\"" + anchor + "\" 의 kind 는 TEXT 또는 CHECK 입니다: " + raw.get("kind"));
        }
        if (source == null) {
            reasons.add("\"" + anchor + "\" 의 source 는 COMPANY, FACT, NOTICE, CLIENT 가운데 하나입니다: " + raw.get("source"));
        }
        int[] found = locate(text, anchor, reasons);
        if (kind == null || source == null || found == null) {
            return null;
        }

        if (source == FormFillSource.CLIENT) {
            if (reason.isEmpty()) {
                reasons.add("\"" + anchor + "\" 는 고객이 정할 칸인데 reason 이 없습니다");
            }
        } else {
            if (kind == FormFillKind.TEXT && value.isEmpty()) {
                reasons.add("\"" + anchor + "\" 의 value 가 비어 있습니다. 값이 없으면 source 를 CLIENT 로 두세요");
            }
            if (FormText.signaturePlace(text, found[0], found[1])) {
                reasons.add("\"" + anchor + "\" 는 서명 자리라 source 가 CLIENT 여야 합니다");
            }
            checkSourceValue(anchor, kind, value, source, sourceKey, readingId, grounds, reasons);
        }
        if (hasHangul(value) || hasHangul(reason)) {
            reasons.add("\"" + anchor + "\" 의 value 나 reason 에 한글이 있습니다. 영문 양식이라 영문 값만 쓰고, 영문 값이 없으면 source 를 CLIENT 로 두세요");
        }
        if (reasons.size() > before) {
            return null;
        }

        return place(text, found, raw, anchor, kind, source);
    }

    /** 채움 값이 들어갈 자리를 정한다. 선으로 그린 칸은 글로 뽑히지 않아 밑줄이 없고, 그때는 anchor 바로 뒤에 둔다 */
    private static Fill place(String text, int[] found, Map<String, Object> raw, String anchor,
                              FormFillKind kind, FormFillSource source) {
        boolean client = source == FormFillSource.CLIENT;
        int[] at = {found[0], found[0]};
        boolean afterAnchor = false;
        if (kind != FormFillKind.CHECK) {
            int[] blank = blankAfter(text, found[1]);
            afterAnchor = blank == null;
            at = blank == null ? new int[]{found[1], found[1]} : blank;
        }
        return new Fill(anchor, kind, client ? "" : trimmed(raw.get("value")), source,
                emptyToNull(trimmed(raw.get("sourceKey"))), emptyToNull(trimmed(raw.get("readingId"))),
                emptyToNull(trimmed(raw.get("reason"))), client ? labelKo(raw) : null,
                found[0], found[1], at[0], at[1], afterAnchor);
    }

    /** 화면에 보일 한글 이름. 길면 뒤를 자르고, 이것 때문에 채움을 되돌리지 않는다 */
    private static String labelKo(Map<String, Object> raw) {
        String label = trimmed(raw.get("labelKo"));
        return emptyToNull(label.length() > LABEL_KO_LENGTH ? label.substring(0, LABEL_KO_LENGTH) : label);
    }

    /** 영문 양식에 한글이 들어가면 그대로 파일에 남는다 */
    static boolean hasHangul(String value) {
        return FormText.HANGUL.matcher(value).find();
    }

    /** anchor 가 양식 원문에 한 번만 나오면 그 자리. 줄바꿈과 공백 차이는 같은 글로 본다 */
    private static int[] locate(String text, String anchor, List<String> reasons) {
        Matcher m = FormText.anchorPattern(anchor).matcher(text);
        if (!m.find()) {
            reasons.add("양식 원문에 없는 anchor 입니다: \"" + anchor + "\"");
            return null;
        }
        int[] found = {m.start(), m.end()};
        if (m.find()) {
            reasons.add("양식 원문에 두 번 이상 나오는 anchor 입니다. 앞뒤 글을 더 붙여 한 곳만 가리키세요: \"" + anchor + "\"");
            return null;
        }
        return found;
    }

    /** anchor 뒤 첫 밑줄 빈칸. 다음 줄 끝을 넘어가면 그 anchor 의 빈칸이 아니다 */
    private static int[] blankAfter(String text, int from) {
        int limit = FormText.lineEnd(text, FormText.lineEnd(text, from) + 1);
        Matcher m = FormText.BLANK.matcher(text);
        m.region(from, limit);
        return m.find() ? new int[]{m.start(), m.end()} : null;
    }

    private void checkSourceValue(String anchor, FormFillKind kind, String value, FormFillSource source,
                                  String sourceKey, String readingId, Grounds grounds, List<String> reasons) {
        if (sourceKey.isEmpty()) {
            reasons.add("\"" + anchor + "\" 의 sourceKey 가 비어 있습니다");
            return;
        }
        List<String> candidates = switch (source) {
            case COMPANY -> grounds.company().containsKey(sourceKey)
                    ? listOf(grounds.company().get(sourceKey)) : null;
            case FACT -> factValues(readingId, sourceKey, grounds, anchor, reasons);
            case NOTICE -> valuesOfKey(grounds.noticeFacts(), sourceKey);
            case CLIENT -> List.of();
        };
        if (candidates == null) {
            if (source == FormFillSource.COMPANY) {
                reasons.add("\"" + anchor + "\" 의 sourceKey 는 회원 회사 칸 이름이어야 합니다: " + sourceKey);
            }
            return;
        }
        List<String> present = candidates.stream().filter(v -> !v.isBlank()).toList();
        if (present.isEmpty()) {
            reasons.add("\"" + anchor + "\" 의 출처 " + source.name() + " " + sourceKey + " 에 값이 없습니다. source 를 CLIENT 로 두세요");
            return;
        }
        if (kind == FormFillKind.CHECK && value.isEmpty()) {
            return;
        }
        String wanted = normalize(value);
        if (present.stream().noneMatch(v -> normalize(v).contains(wanted))) {
            reasons.add("\"" + anchor + "\" 의 value 가 출처 " + source.name() + " " + sourceKey + " 의 값에 글자 그대로 없습니다: " + value);
        }
    }

    private List<String> factValues(String readingId, String sourceKey, Grounds grounds, String anchor, List<String> reasons) {
        if (readingId.isEmpty()) {
            reasons.add("\"" + anchor + "\" 는 FACT 라 readingId 가 필요합니다");
            return null;
        }
        List<Map<String, Object>> documents = documentReadingService.sourceDocuments(grounds.bidRequestId(), List.of(readingId));
        if (documents.isEmpty()) {
            reasons.add("\"" + anchor + "\" 의 readingId 가 이 입찰 건의 읽음 서류가 아닙니다: " + readingId);
            return null;
        }
        List<Map<String, Object>> facts = new ArrayList<>();
        for (Map<String, Object> document : documents) {
            if (document.get("facts") instanceof List<?> list) {
                for (Object f : list) {
                    if (f instanceof Map<?, ?> m) {
                        Map<String, Object> fact = new LinkedHashMap<>();
                        m.forEach((k, v) -> fact.put(String.valueOf(k), v));
                        facts.add(fact);
                    }
                }
            }
        }
        return valuesOfKey(facts, sourceKey);
    }

    private static List<String> valuesOfKey(List<Map<String, Object>> facts, String key) {
        List<String> values = new ArrayList<>();
        for (Map<String, Object> fact : facts) {
            if (key.equals(trimmed(fact.get("key"))) && fact.get("value") != null) {
                values.add(fact.get("value").toString());
            }
        }
        return values;
    }

    // ─── 본문 (BIZ-134) ──────────────────────────────────────────────

    /** 양식 원문에서 바꿔 넣을 자리와 글. 고객이 정할 칸은 답이 있으면 답, 없으면 자리표시다 */
    private static List<FormInputLayout.Edit> edits(String text, List<Fill> fills, ProposalSection section,
                                                    Map<String, BidFormInput> answers) {
        List<FormInputLayout.Edit> edits = new ArrayList<>();
        for (Fill fill : fills) {
            if (!fill.client()) {
                edits.add(new FormInputLayout.Edit(fill.start(), fill.end(), fill.rendered()));
            }
        }
        for (FormInputLayout.Field field : fields(text, fills, section)) {
            edits.addAll(FormInputLayout.edits(field, answers.get(field.key()),
                    "[Client data required: " + field.reason() + "]"));
        }
        edits.sort(Comparator.comparingInt(FormInputLayout.Edit::start));
        return edits;
    }

    /** 쪽마다 문단 블록 하나. 채운 자리는 굵게, 나머지는 양식 원문 그대로 */
    private static List<BlockInput> render(String text, List<FormInputLayout.Edit> edits, ProposalSection section) {
        List<BlockInput> blocks = new ArrayList<>();
        List<Map<String, Object>> nodes = new ArrayList<>();
        Map<String, Object> formSource = section.getFormSourceJson();
        int page = firstPage(formSource);
        int cursor = 0;
        int next = 0;
        while (cursor <= text.length()) {
            int pageEnd = text.indexOf(FormSourceService.PAGE_BREAK, cursor);
            if (pageEnd < 0) pageEnd = text.length();
            while (next < edits.size() && edits.get(next).start() <= pageEnd) {
                FormInputLayout.Edit edit = edits.get(next++);
                plain(nodes, text.substring(cursor, edit.start()));
                nodes.add(bold(edit.text()));
                cursor = edit.end();
            }
            plain(nodes, text.substring(cursor, pageEnd));
            if (!nodes.isEmpty()) {
                blocks.add(pageBlock(nodes, formSource.get("sourceFile"), page));
            }
            page++;
            nodes = new ArrayList<>();
            cursor = pageEnd + FormSourceService.PAGE_BREAK.length();
            if (pageEnd == text.length()) break;
        }
        return blocks;
    }

    private static BlockInput pageBlock(List<Map<String, Object>> nodes, Object sourceFile, int page) {
        Map<String, Object> paragraph = new LinkedHashMap<>();
        paragraph.put("type", "paragraph");
        paragraph.put("content", nodes);
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("formSourceFile", sourceFile);
        evidence.put("page", page);
        return new BlockInput(BlockType.PARAGRAPH, paragraph, evidence);
    }

    private static void plain(List<Map<String, Object>> nodes, String text) {
        if (text.isEmpty()) return;
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("type", "text");
        node.put("text", text);
        nodes.add(node);
    }

    private static Map<String, Object> bold(String text) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("type", "text");
        node.put("text", text);
        node.put("marks", List.of(Map.of("type", "bold")));
        return node;
    }

    private static int wordCount(String text, List<FormInputLayout.Edit> edits) {
        StringBuilder all = new StringBuilder(text);
        for (FormInputLayout.Edit edit : edits) all.append(' ').append(edit.text());
        String s = all.toString().replace(FormSourceService.PAGE_BREAK, " ").strip();
        return s.isEmpty() ? 0 : FormText.SPACES.split(s).length;
    }

    // ─── 유틸 ────────────────────────────────────────────────────────

    private static String trimmed(Object raw) {
        return raw == null ? "" : raw.toString().strip();
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static String normalize(String s) {
        return FormText.SPACES.matcher(s.strip()).replaceAll(" ");
    }

    private static List<String> listOf(Object value) {
        return value == null ? List.of() : List.of(value.toString());
    }
}
