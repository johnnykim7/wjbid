package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.bid.entity.BidFormInput;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidFormInputRepository;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.proposal.FormInputError;
import com.biddingagency.domain.proposal.FormInputException;
import com.biddingagency.domain.proposal.entity.FormInputType;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 정부 양식에서 고객이 정할 칸의 조회와 저장 (CR-229, BIZ-177).
 * 저장하면 양식 절 본문을 다시 만들고, 관리자 검토인 건은 문서의 다음 판까지 만든다. AI 를 부르지 않는다.
 */
@Service
@RequiredArgsConstructor
public class FormInputService {

    public static final String NOT_READY = "NOT_READY";
    public static final String NOT_APPLICABLE = "NOT_APPLICABLE";
    public static final String INCOMPLETE = "INCOMPLETE";
    public static final String COMPLETE = "COMPLETE";

    private static final int DEFAULT_MAX_LENGTH = 500;

    private final BidRequestRepository bidRequestRepository;
    private final BidRequestService bidRequestService;
    private final BidDocumentService bidDocumentService;
    private final ProposalService proposalService;
    private final FormFillService formFillService;
    private final ProposalAssembleService proposalAssembleService;
    private final BidFormInputRepository inputRepository;
    private final SystemSettingService systemSettingService;
    private final Clock clock;

    /** 양식 원문이 있는 절 하나와 그 절에서 고객이 정할 칸 */
    private record FormSection(UUID documentId, ProposalSection section, List<FormInputLayout.Field> fields) {

        boolean busy() {
            return section.isLocked() || section.getStatus() == SectionStatus.DRAFTING;
        }

        boolean unwritten() {
            return section.getFormFillsJson() == null;
        }
    }

    @Transactional(readOnly = true)
    public FormInputs customerInputs(UUID bidRequestId, Member viewer) {
        BidRequest bidRequest = bidRequestService.findAccessible(bidRequestId, viewer);
        return build(bidRequest, sections(bidRequestId));
    }

    @Transactional
    public FormInputs save(UUID bidRequestId, Member viewer, String updatedBy, List<Answer> answers) {
        // 두 기기가 같이 저장하면 나중 저장이 앞 저장의 답까지 읽고 본문을 만들어야 해서 읽기 전에 잠근다
        bidRequestRepository.findByIdForUpdate(bidRequestId);
        BidRequest bidRequest = bidRequestService.findAccessible(bidRequestId, viewer);
        if (bidRequest.getState().isConfirmedOrLater()) {
            throw new FormInputException(FormInputError.FORM_INPUT_LOCKED, List.of());
        }
        List<FormSection> sections = sections(bidRequestId);
        Map<String, FormInputLayout.Field> fields = new HashMap<>();
        sections.forEach(s -> s.fields().forEach(f -> fields.putIfAbsent(f.key(), f)));
        requireStorable(answers, fields, sections);

        Map<String, BidFormInput> stored = formFillService.answers(bidRequestId);
        LocalDateTime now = LocalDateTime.now(clock);
        for (Answer answer : answers) {
            store(bidRequestId, sections, fields.get(answer.key()), answer, updatedBy, now, stored);
        }
        inputRepository.flush();
        rewriteDocuments(bidRequest, sections, stored, viewer.getId());
        return build(bidRequest, sections);
    }

    private void store(UUID bidRequestId, List<FormSection> sections, FormInputLayout.Field field, Answer answer,
                       String updatedBy, LocalDateTime now, Map<String, BidFormInput> stored) {
        BidFormInput current = stored.get(field.key());
        if (answer.cleared()) {
            if (current != null) {
                inputRepository.delete(current);
                stored.remove(field.key());
            }
            return;
        }
        boolean choice = field.type() == FormInputType.CHOICE;
        BidFormInput next = BidFormInput.builder()
                .bidRequestId(bidRequestId)
                .fieldKey(field.key())
                .sourceFile(sourceFile(sections, field))
                .pageNo(field.page())
                .anchor(field.anchor())
                .inputType(field.type())
                .slotCount(field.slots().size())
                .leftBlank(answer.leftBlank())
                .choiceIndex(!answer.leftBlank() && choice ? answer.choice() : null)
                .valuesJson(answer.leftBlank() || choice ? null : answer.cleanValues())
                .updatedBy(updatedBy)
                .updatedAt(now)
                .build();
        if (current != null) {
            current.change(next);
        } else {
            stored.put(field.key(), inputRepository.save(next));
        }
    }

    private static String sourceFile(List<FormSection> sections, FormInputLayout.Field field) {
        return sections.stream().filter(s -> s.fields().stream().anyMatch(f -> f.key().equals(field.key())))
                .map(s -> String.valueOf(s.section().getFormSourceJson().get("sourceFile")))
                .findFirst().orElseThrow();
    }

    /** 작성 중인 절이 있어 묶지 못해도 본문은 다시 만들어 두면 그 절이 끝나고 묶을 때 답이 들어간다 */
    private void rewriteDocuments(BidRequest bidRequest, List<FormSection> sections, Map<String, BidFormInput> stored, UUID editorId) {
        Set<UUID> documentIds = new LinkedHashSet<>();
        sections.forEach(s -> documentIds.add(s.documentId()));
        for (UUID documentId : documentIds) {
            formFillService.rebuildBodies(documentId, stored);
            if (bidRequest.getState() == BidRequestState.REVIEW && !bidDocumentService.findById(documentId).isLocked()) {
                proposalAssembleService.reassemble(documentId, editorId);
            }
        }
    }

    // ─── 값 검사 ─────────────────────────────────────────────────────

    /** 하나라도 걸리면 아무것도 저장하지 않는다 */
    private void requireStorable(List<Answer> answers, Map<String, FormInputLayout.Field> fields, List<FormSection> sections) {
        reject(FormInputError.FORM_INPUT_INVALID, answers, a -> !fits(fields.get(a.key()), a));
        Set<String> busy = new HashSet<>();
        sections.stream().filter(FormSection::busy).forEach(s -> s.fields().forEach(f -> busy.add(f.key())));
        reject(FormInputError.FORM_INPUT_SECTION_BUSY, answers, a -> busy.contains(a.key()));
        reject(FormInputError.FORM_INPUT_HANGUL, answers, a -> a.cleanValues().stream().anyMatch(FormFillService::hasHangul));
        int max = maxLength();
        reject(FormInputError.FORM_INPUT_TOO_LONG, answers, a -> a.cleanValues().stream().anyMatch(v -> v.length() > max));
    }

    private static void reject(FormInputError error, List<Answer> answers, Predicate<Answer> wrong) {
        List<String> keys = answers.stream().filter(wrong).map(a -> String.valueOf(a.key())).toList();
        if (!keys.isEmpty()) {
            throw new FormInputException(error, keys);
        }
    }

    private static boolean fits(FormInputLayout.Field field, Answer answer) {
        if (field == null || !field.answerable()) {
            return false;
        }
        if (answer.leftBlank() || answer.cleared()) {
            return true;
        }
        int slots = field.slots().size();
        if (field.type() == FormInputType.CHOICE) {
            return answer.choice() != null && answer.choice() >= 0 && answer.choice() < slots && answer.cleanValues().isEmpty();
        }
        return answer.choice() == null && answer.cleanValues().size() == slots;
    }

    private int maxLength() {
        return systemSettingService.findLong(SettingKey.FORM_INPUT_MAX_LENGTH)
                .filter(v -> v >= 1 && v <= Integer.MAX_VALUE)
                .map(Long::intValue)
                .orElse(DEFAULT_MAX_LENGTH);
    }

    // ─── 조회 ────────────────────────────────────────────────────────

    private List<FormSection> sections(UUID bidRequestId) {
        List<FormSection> out = new ArrayList<>();
        for (BidDocument document : bidDocumentService.findByBidRequest(bidRequestId)) {
            for (ProposalService.ChapterWithSections chapter : proposalService.getTree(document.getId())) {
                for (ProposalSection section : chapter.sections()) {
                    if (section.hasFormSource()) {
                        out.add(new FormSection(document.getId(), section, FormFillService.fields(section)));
                    }
                }
            }
        }
        return out;
    }

    private FormInputs build(BidRequest bidRequest, List<FormSection> sections) {
        Map<String, BidFormInput> answers = formFillService.answers(bidRequest.getId());
        Set<String> seen = new HashSet<>();
        List<Form> forms = new ArrayList<>();
        for (FormSection s : sections) {
            // 같은 칸이 두 절에 있으면 처음 절에만 보인다. 답은 두 절에 모두 들어간다
            List<FieldView> fields = s.fields().stream().filter(f -> seen.add(f.key()))
                    .map(f -> view(s.section().formSourceText(), f, answers.get(f.key()))).toList();
            if (!fields.isEmpty()) {
                forms.add(form(s, fields));
            }
        }
        int total = forms.stream().mapToInt(Form::totalCount).sum();
        int answered = forms.stream().mapToInt(Form::answeredCount).sum();
        boolean unwritten = sections.stream().anyMatch(FormSection::unwritten);
        return new FormInputs(status(bidRequest.getState(), total, answered, unwritten),
                !bidRequest.getState().isConfirmedOrLater(), maxLength(), answered, total, forms);
    }

    private static String status(BidRequestState state, int total, int answered, boolean unwritten) {
        if (total == 0) {
            boolean written = state == BidRequestState.REVIEW || state.isConfirmedOrLater();
            return written && !unwritten ? NOT_APPLICABLE : NOT_READY;
        }
        return answered == total && !unwritten ? COMPLETE : INCOMPLETE;
    }

    private static Form form(FormSection s, List<FieldView> fields) {
        Map<String, Object> source = s.section().getFormSourceJson();
        int total = (int) fields.stream().filter(f -> f.type() != FormInputType.SIGNATURE).count();
        int answered = (int) fields.stream().filter(f -> f.answer() != null).count();
        return new Form(s.section().getId(), s.section().getTitle(), String.valueOf(source.get("sourceFile")),
                number(source.get("pageFrom")), number(source.get("pageTo")), s.busy(), answered, total, fields);
    }

    private static FieldView view(String text, FormInputLayout.Field field, BidFormInput answer) {
        List<String> labels = field.slots().stream().map(FormInputLayout.Slot::label).toList();
        return new FieldView(field.key(), field.type(), field.labelKo(), field.anchor(),
                FormInputLayout.excerpt(text, field).stream().map(e -> new ExcerptPart(e.text(), e.slot())).toList(),
                field.reason(), field.page(),
                field.type() == FormInputType.CHOICE ? labels : List.of(),
                field.type() == FormInputType.BLANKS ? labels : List.of(),
                field.accepts(answer) ? AnswerView.of(answer) : null);
    }

    private static Integer number(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    // ─── 주고받는 꼴 ─────────────────────────────────────────────────

    /** 고객이 보낸 답. leftBlank 가 아니고 choice 와 values 가 모두 비면 그 칸의 답을 지운다 */
    public record Answer(String key, boolean leftBlank, Integer choice, List<String> values) {

        boolean cleared() {
            return !leftBlank && choice == null && cleanValues().stream().allMatch(String::isEmpty);
        }

        /** 한 줄 값이라 줄바꿈과 이어진 공백은 빈칸 하나로 본다 */
        List<String> cleanValues() {
            return values == null ? List.of()
                    : values.stream().map(v -> v == null ? "" : FormText.SPACES.matcher(v.strip()).replaceAll(" ")).toList();
        }
    }

    public record FormInputs(String status, boolean editable, int maxLength, int answeredCount, int totalCount,
                             List<Form> forms) {
    }

    public record Form(UUID sectionId, String title, String sourceFile, Integer pageFrom, Integer pageTo, boolean busy,
                       int answeredCount, int totalCount, List<FieldView> fields) {
    }

    public record FieldView(String key, FormInputType type, String label, String anchor, List<ExcerptPart> excerpt,
                            String reason, int page, List<String> options, List<String> slots, AnswerView answer) {
    }

    public record ExcerptPart(String text, Integer slot) {
    }

    public record AnswerView(boolean leftBlank, Integer choice, List<String> values) {

        static AnswerView of(BidFormInput input) {
            return new AnswerView(input.isLeftBlank(), input.getChoiceIndex(),
                    input.getValuesJson() == null ? List.of() : input.getValuesJson());
        }
    }
}
