package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.bid.entity.BidFormInput;
import com.biddingagency.domain.proposal.entity.FormInputType;
import com.biddingagency.domain.proposal.service.FormInputLayout.Edit;
import com.biddingagency.domain.proposal.service.FormInputLayout.Field;
import com.biddingagency.domain.proposal.service.FormInputLayout.Mark;
import com.biddingagency.domain.proposal.service.FormInputLayout.Slot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TC-DOC-767 ~ 774: 양식 원문에서 고객이 정할 칸의 종류와 자리 (CR-229, BIZ-177).
 * 글은 양식의 꼴만 본떠 지은 것이다
 */
class FormInputLayoutTest {

    private static final String PLACEHOLDER = "[?]";

    private static Mark client(String text, String anchor, String reason) {
        int start = text.indexOf(anchor);
        assertThat(start).as(anchor).isNotNegative();
        int end = start + anchor.length();
        return new Mark(anchor, start, end, true, reason, null, end, end);
    }

    private static List<Field> fields(String text, String... anchors) {
        return FormInputLayout.fields(text, "RFP.pdf", 1,
                Arrays.stream(anchors).map(a -> client(text, a, "The offeror decides this")).toList());
    }

    private static BidFormInput choice(Field field, int index) {
        return BidFormInput.builder().inputType(field.type()).slotCount(field.slots().size()).choiceIndex(index).build();
    }

    /** 첫 칸만 골랐을 때의 본문. 나머지 칸은 자리표시가 들어간다 */
    private static String body(String text, List<Field> fields, int choiceOfFirst) {
        List<Edit> edits = new ArrayList<>();
        for (Field field : fields) {
            edits.addAll(FormInputLayout.edits(field, field == fields.get(0) ? choice(field, choiceOfFirst) : null, PLACEHOLDER));
        }
        StringBuilder out = new StringBuilder();
        int cursor = 0;
        for (Edit edit : edits) {
            out.append(text, cursor, edit.start()).append(edit.text());
            cursor = edit.end();
        }
        return out.append(text.substring(cursor)).toString();
    }

    private static List<String> labels(Field field) {
        return field.slots().stream().map(Slot::label).toList();
    }

    @Test
    @DisplayName("TC-DOC-767 괄호안이빈칸하나인상자_선택")
    void 괄호안이빈칸하나인상자_선택() {
        String text = "(b) The offeror ( ) has ( ) does not have an owner.";

        for (String anchor : List.of("The offeror", "The offeror (")) {
            List<Field> fields = fields(text, anchor);

            assertThat(fields).extracting(Field::type).containsExactly(FormInputType.CHOICE);
            assertThat(labels(fields.get(0))).containsExactly("has", "does not have an owner");
            assertThat(body(text, fields, 1)).isEqualTo("(b) The offeror ( ) has [X] does not have an owner.");
        }
    }

    @Test
    @DisplayName("TC-DOC-768 채울자리바로뒤상자하나_보기하나")
    void 채울자리바로뒤상자하나_보기하나() {
        String text = "[Offeror shall check either (1) or (2).]\n[ ] (1) The Offeror certifies that-\n"
                + "(i) it has not engaged in any listed activity;\n(ii) it will not engage in any listed activity; or\n"
                + "[ ] (2) The Offeror is sending separate information with its offer.";

        List<Field> fields = fields(text, "either (1) or (2).]", "any listed activity; or");

        assertThat(fields).extracting(Field::type).containsExactly(FormInputType.CHOICE, FormInputType.CHOICE);
        assertThat(labels(fields.get(0))).containsExactly("(1) The Offeror certifies that");
        assertThat(body(text, fields, 0)).isEqualTo(text.replace("[ ] (1)", "[X] (1)").replace("[ ] (2)", "[?] [ ] (2)"));
    }

    @Test
    @DisplayName("TC-DOC-769 채울자리앞에상자_그상자를선택")
    void 채울자리앞에상자_그상자를선택() {
        String text = "(1) The Offeror represents that it [ ___ ] does, [ ___ ] does not provide covered equipment.\n\n"
                + "(2) After inquiry the Offeror represents that it [ ___ ] does, [ ___ ] does not use covered services.";

        List<Field> fields = fields(text, "does not provide", "does not use");

        assertThat(fields).extracting(Field::type).containsExactly(FormInputType.CHOICE, FormInputType.CHOICE);
        assertThat(labels(fields.get(0))).containsExactly("does", "does not provide covered equipment");
        assertThat(labels(fields.get(1))).containsExactly("does", "does not use covered services");
        assertThat(fields.get(0).slots().get(1).end()).isLessThan(text.indexOf("(2)"));
        assertThat(fields.get(1).slots().get(0).start()).isGreaterThan(text.indexOf("(2)"));
    }

    @Test
    @DisplayName("TC-DOC-770 밑줄없는YesNo_낱말앞에X")
    void 밑줄없는YesNo_낱말앞에X() {
        String text = "Will this item be imported? Yes   No\nNext line";

        List<Field> fields = fields(text, "imported?");

        assertThat(fields).extracting(Field::type).containsExactly(FormInputType.CHOICE);
        assertThat(labels(fields.get(0))).containsExactly("Yes", "No");
        assertThat(body(text, fields, 0)).isEqualTo("Will this item be imported? [X] Yes   No\nNext line");
    }

    @Test
    @DisplayName("TC-DOC-771 다른줄이름이붙은밑줄과서명란밑줄_쓰지않음")
    void 다른줄이름이붙은밑줄과서명란밑줄_쓰지않음() {
        String otherItem = "Input VAT on materials purchased.\nInput VAT on services purchased. ________";
        String signatureLine = "Name of item manufacturer\n____________________\nContractor's Signature";

        List<Field> other = fields(otherItem, "Input VAT on materials purchased.");
        List<Field> signature = fields(signatureLine, "Name of item manufacturer");

        assertThat(other).extracting(Field::type).containsExactly(FormInputType.AFTER);
        assertThat(signature).extracting(Field::type).containsExactly(FormInputType.AFTER);
        assertThat(FormInputLayout.edits(other.get(0), null, PLACEHOLDER))
                .containsExactly(new Edit(33, 33, " [?]"));
        assertThat(FormInputLayout.edits(signature.get(0), null, PLACEHOLDER))
                .containsExactly(new Edit(25, 25, " [?]"));
    }

    @Test
    @DisplayName("TC-DOC-772 표줄의마지막밑줄이다음줄로넘어감_함께셈")
    void 표줄의마지막밑줄이다음줄로넘어감_함께셈() {
        String row = "Name Number Cost Rate Tax\nTotal\n______ ______ ______ ______ ______\n";
        String wrapped = row + " ______\nThis item will be imported";
        String nextItem = row + "____________________\nDescription of the item";

        assertThat(fields(wrapped, "Total").get(0).slots()).hasSize(6);
        assertThat(fields(nextItem, "Total").get(0).slots()).hasSize(5);
    }

    @Test
    @DisplayName("TC-DOC-773 이유가서명으로시작_서명칸")
    void 이유가서명으로시작_서명칸() {
        String text = "15B. CONTRACTOR/OFFEROR\n15C. DATE";

        List<Field> fields = FormInputLayout.fields(text, "SF30.pdf", 1, List.of(
                client(text, "15B. CONTRACTOR/OFFEROR", "Signature of the person authorized to sign"),
                client(text, "15C. DATE", "The signing date is entered by the signer")));

        assertThat(fields).extracting(Field::type).containsExactly(FormInputType.SIGNATURE, FormInputType.SIGNATURE);
        assertThat(fields).allSatisfy(f -> assertThat(FormInputLayout.edits(f, null, PLACEHOLDER)).isEmpty());
    }

    @Test
    @DisplayName("TC-DOC-774 보기목록이쪽을넘어감_모두보기")
    void 보기목록이쪽을넘어감_모두보기() {
        String text = "(4) Type of organization.\n[ ] Sole proprietorship;\n[ ] Partnership;\n"
                + "[ ] Corporate entity (not tax-exempt);\n[ ] Corporate entity (tax-exempt);\n"
                + "[ ] Government entity (Federal, State, or local);\fW00000-00-R-0000\n \nPage 61 of 75\n \n"
                + "[ ] Foreign government;\n[ ] International organization;\n[ ] Other ____.";

        List<Field> fields = fields(text, "Type of organization.");

        assertThat(labels(fields.get(0))).containsExactly("Sole proprietorship", "Partnership",
                "Corporate entity (not tax-exempt)", "Corporate entity (tax-exempt)",
                "Government entity (Federal, State, or local)", "Foreign government", "International organization", "Other");
    }

    @Test
    @DisplayName("화면에보일원문_표의한줄이면윗줄을싣고쪽머리글은뺌")
    void 화면에보일원문_표의한줄이면윗줄을싣고쪽머리글은뺌() {
        String text = "First page\fW00000-00-R-0000\nPage 63 of 69\nPetroleum Tax:\nLiters Price Tax\nRegular ____ (L) ____ ____\n"
                + "Customs Tax:\nItem Units Cost\n____ ____ ____";

        List<Field> fields = fields(text, "Regular", "Customs Tax:");

        assertThat(shown(text, fields.get(0))).isEqualTo("Petroleum Tax:\nLiters Price Tax\nRegular <1> (L) <2> <3>");
        assertThat(shown(text, fields.get(1))).isEqualTo("Customs Tax:\nItem Units Cost\n<1> <2> <3>");
    }

    private static String shown(String text, Field field) {
        StringBuilder out = new StringBuilder();
        FormInputLayout.excerpt(text, field).forEach(e -> out.append(e.slot() == null ? e.text() : "<" + (e.slot() + 1) + ">"));
        return out.toString().strip();
    }
}
