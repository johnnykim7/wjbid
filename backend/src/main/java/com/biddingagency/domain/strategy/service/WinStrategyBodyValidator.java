package com.biddingagency.domain.strategy.service;

import com.biddingagency.domain.strategy.entity.ConfirmationResult;
import com.biddingagency.domain.strategy.entity.EvaluationMethod;
import com.biddingagency.domain.strategy.entity.EvaluationRating;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * save_win_strategy 본문의 꼴 검사 (CR-171, CR-171 문서 2.4).
 *
 * 틀린 곳을 경로(예: hotButtons[0].reqIds[1])와 함께 IllegalArgumentException 으로 알린다.
 * 워크플로우가 그 경로를 보고 고쳐 같은 part 로 다시 저장한다. 전략서는 따르는 평가 방식마다 필수 칸이 다르다.
 */
public final class WinStrategyBodyValidator {

    public enum Part {
        EVALUATION,
        STRATEGY
    }

    public enum DeliveryElement {
        METHOD,
        TEAM,
        PARTNER,
        SCHEDULE,
        QUALITY_RISK,
        EFFICIENCY
    }

    private static final Set<String> RATINGS = names(EvaluationRating.values());
    private static final Set<String> CONFIDENCES = Set.of("CONFIRMED", "ESTIMATED", "UNKNOWN");
    private static final Set<String> AUDIENCES = Set.of("EB", "TB", "USER");
    private static final Set<String> AXES = Set.of("STRENGTH", "WEAKNESS", "GHOST", "COMPETITOR_WEAKNESS");
    private static final Set<String> POSITIONS = Set.of("LEADER", "CHALLENGER", "DARK_HORSE");
    private static final Set<String> RESOLUTION_STATUSES = Set.of("RESOLVED", "OPEN");
    private static final Set<String> BLUE_TEAM_RESULTS = Set.of("PASS", "FAIL", "NA");
    private static final Set<String> DELIVERY_ELEMENTS = names(DeliveryElement.values());
    /** 스킬 03 STEP 2. Tradeoff 는 3~5개, 그 밖은 1~5개 */
    private static final int HOT_BUTTON_MAX = 5;
    private static final int HOT_BUTTON_TRADEOFF_MIN = 3;
    /** 스킬 03 STEP 4-A. Tradeoff 의 Discriminator 수 */
    private static final int DISCRIMINATOR_MIN = 1;
    private static final int DISCRIMINATOR_MAX = 3;
    /** 스킬 03 STEP 5 */
    private static final int WHY_US_MAX = 5;
    /** 스킬 03 STEP 6 의 여섯 점검 */
    private static final int BLUE_TEAM_CHECKS = 6;

    private WinStrategyBodyValidator() {
    }

    /** 평가 방식 판정. 요소별 판정 목록을 돌려 서버가 평가 방식을 계산하게 한다 */
    public static List<EvaluationRating> evaluation(Map<String, Object> body) {
        List<Object> factors = array(body.get("factors"), "factors");
        if (factors.isEmpty()) {
            throw invalid("factors", "평가 요소가 한 줄 이상 있어야 합니다");
        }
        List<EvaluationRating> ratings = new ArrayList<>();
        for (int i = 0; i < factors.size(); i++) {
            String p = "factors[" + i + "]";
            Map<String, Object> f = object(factors.get(i), p);
            text(f.get("factor"), p + ".factor");
            ratings.add(EvaluationRating.valueOf(oneOf(f.get("rating"), RATINGS, p + ".rating")));
            text(f.get("basis"), p + ".basis");
            text(f.get("source"), p + ".source");
        }
        List<Object> conflicts = array(body.get("conflicts"), "conflicts");
        for (int i = 0; i < conflicts.size(); i++) {
            String p = "conflicts[" + i + "]";
            Map<String, Object> c = object(conflicts.get(i), p);
            text(c.get("text"), p + ".text");
            text(c.get("basis"), p + ".basis");
        }
        text(body.get("summary"), "summary");
        return ratings;
    }

    /**
     * 수주 전략서. method 는 따르는 평가 방식과 같아야 하고, 조건 해소는 회차 입력 조건마다 글자 그대로 한 줄이며,
     * Hot Button 과 적합 증빙의 REQ ID 는 매트릭스에 있어야 한다
     */
    public static void strategy(Map<String, Object> body, EvaluationMethod effective, List<String> goConditions,
                                Set<String> matrixReqIds) {
        strategy(body, effective, goConditions, matrixReqIds, Map.of());
    }

    /**
     * confirmations 는 그 회차가 받은 고객 확인의 조건과 결과다. 충족 조건의 줄은 해소로 쓰고, 미충족 조건은 고객 충족으로
     * 해소하지 않으며 지시에 다른 해소 방법이 있을 때만 해소로 쓴다. 둘 다 고객에게 다시 묻지 않는다(BIZ-124 CR-221)
     */
    public static void strategy(Map<String, Object> body, EvaluationMethod effective, List<String> goConditions,
                                Set<String> matrixReqIds, Map<String, ConfirmationResult> confirmations) {
        if (!effective.name().equals(body.get("method"))) {
            throw invalid("method", "이 회차가 따르는 평가 방식 " + effective.name() + " 여야 합니다");
        }
        boolean tradeoff = effective == EvaluationMethod.TRADEOFF;

        decisionStructure(body.get("decisionStructure"));
        Set<String> hotButtonIds = hotButtons(body.get("hotButtons"), tradeoff, matrixReqIds);

        if (tradeoff) {
            competition(object(body.get("competition"), "competition"));
            positioning(array(body.get("positioning"), "positioning"), hotButtonIds);
        } else {
            if (body.get("competition") != null) {
                throw invalid("competition", "평가 방식 " + effective.name() + " 에서는 null 이어야 합니다");
            }
            if (body.get("positioning") != null && !array(body.get("positioning"), "positioning").isEmpty()) {
                throw invalid("positioning", "평가 방식 " + effective.name() + " 에서는 빈 배열이어야 합니다");
            }
        }

        if (!tradeoff || body.get("gateEvidence") != null) {
            gateEvidence(array(body.get("gateEvidence"), "gateEvidence"), !tradeoff, matrixReqIds);
        }
        delivery(array(body.get("delivery"), "delivery"));
        conditionResolutions(array(body.get("conditionResolutions"), "conditionResolutions"), goConditions,
                confirmations);

        if (tradeoff || body.get("winningTheme") != null) {
            winningTheme(object(body.get("winningTheme"), "winningTheme"), tradeoff);
        }
        whyUs(array(body.get("whyUs"), "whyUs"));
        blueTeam(array(body.get("blueTeam"), "blueTeam"));
    }

    // ─── 전략서 칸 ───────────────────────────────────────────────────────

    private static void decisionStructure(Object raw) {
        List<Object> rows = array(raw, "decisionStructure");
        if (rows.isEmpty()) {
            throw invalid("decisionStructure", "한 줄 이상 있어야 합니다");
        }
        for (int i = 0; i < rows.size(); i++) {
            String p = "decisionStructure[" + i + "]";
            Map<String, Object> r = object(rows.get(i), p);
            oneOf(r.get("type"), AUDIENCES, p + ".type");
            text(r.get("who"), p + ".who");
        }
    }

    private static Set<String> hotButtons(Object raw, boolean tradeoff, Set<String> matrixReqIds) {
        List<Object> rows = array(raw, "hotButtons");
        int min = tradeoff ? HOT_BUTTON_TRADEOFF_MIN : 1;
        if (rows.size() < min || rows.size() > HOT_BUTTON_MAX) {
            throw invalid("hotButtons", min + "~" + HOT_BUTTON_MAX + "개여야 합니다");
        }
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            String p = "hotButtons[" + i + "]";
            Map<String, Object> h = object(rows.get(i), p);
            if (!ids.add(text(h.get("id"), p + ".id"))) {
                throw invalid(p + ".id", "id 가 겹칩니다");
            }
            text(h.get("title"), p + ".title");
            text(h.get("basis"), p + ".basis");
            oneOf(h.get("audience"), AUDIENCES, p + ".audience");
            reqIds(h.get("reqIds"), p + ".reqIds", matrixReqIds);
        }
        return ids;
    }

    private static void competition(Map<String, Object> c) {
        array(c.get("expected"), "competition.expected");
        array(c.get("ghosts"), "competition.ghosts");
        array(c.get("counterGhosts"), "competition.counterGhosts");
        array(c.get("battlegrounds"), "competition.battlegrounds");
    }

    /** Hot Button 마다 네 축이 한 줄씩. 쓸 것이 없는 축은 emptyReason 을 단다 */
    private static void positioning(List<Object> rows, Set<String> hotButtonIds) {
        Map<String, Set<String>> axesByHotButton = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            String p = "positioning[" + i + "]";
            Map<String, Object> r = object(rows.get(i), p);
            String id = text(r.get("hotButtonId"), p + ".hotButtonId");
            if (!hotButtonIds.contains(id)) {
                throw invalid(p + ".hotButtonId", "hotButtons 에 없는 id 입니다: " + id);
            }
            String axis = oneOf(r.get("axis"), AXES, p + ".axis");
            if (!axesByHotButton.computeIfAbsent(id, k -> new HashSet<>()).add(axis)) {
                throw invalid(p + ".axis", id + " 의 " + axis + " 가 겹칩니다");
            }
            if (isBlank(r.get("solution")) && isBlank(r.get("emptyReason"))) {
                throw invalid(p, "solution 이나 emptyReason 가운데 하나가 있어야 합니다");
            }
        }
        for (String id : hotButtonIds) {
            if (axesByHotButton.getOrDefault(id, Set.of()).size() != AXES.size()) {
                throw invalid("positioning", id + " 의 네 축(" + String.join(", ", sorted(AXES)) + ")이 모두 있어야 합니다");
            }
        }
    }

    private static void gateEvidence(List<Object> rows, boolean required, Set<String> matrixReqIds) {
        if (required && rows.isEmpty()) {
            throw invalid("gateEvidence", "적합 판정 요소마다 한 줄 이상 있어야 합니다");
        }
        for (int i = 0; i < rows.size(); i++) {
            String p = "gateEvidence[" + i + "]";
            Map<String, Object> g = object(rows.get(i), p);
            text(g.get("factor"), p + ".factor");
            text(g.get("requirement"), p + ".requirement");
            evidence(g.get("evidence"), p + ".evidence");
            if (g.get("reqIds") != null) {
                reqIds(g.get("reqIds"), p + ".reqIds", matrixReqIds);
            }
        }
    }

    private static void delivery(List<Object> rows) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            String p = "delivery[" + i + "]";
            Map<String, Object> d = object(rows.get(i), p);
            if (!seen.add(oneOf(d.get("element"), DELIVERY_ELEMENTS, p + ".element"))) {
                throw invalid(p + ".element", "요소가 겹칩니다");
            }
            text(d.get("what"), p + ".what");
            if (!(d.get("commitment") instanceof Boolean)) {
                throw invalid(p + ".commitment", "true 나 false 여야 합니다");
            }
            evidence(d.get("basis"), p + ".basis");
        }
        if (!seen.equals(DELIVERY_ELEMENTS)) {
            throw invalid("delivery", "여섯 요소(" + String.join(", ", sorted(DELIVERY_ELEMENTS)) + ")가 모두 있어야 합니다");
        }
    }

    /** BIZ-119: 조건은 회차 입력 조건과 글자 그대로 같고, 조건마다 한 줄이다 */
    private static void conditionResolutions(List<Object> rows, List<String> goConditions,
                                             Map<String, ConfirmationResult> confirmations) {
        List<String> remaining = new ArrayList<>(goConditions);
        for (int i = 0; i < rows.size(); i++) {
            String p = "conditionResolutions[" + i + "]";
            Map<String, Object> c = object(rows.get(i), p);
            String condition = text(c.get("condition"), p + ".condition");
            if (!remaining.remove(condition)) {
                throw invalid(p + ".condition", "입력 goConditions 에 없는 조건이거나 겹칩니다: " + condition);
            }
            text(c.get("resolution"), p + ".resolution");
            String status = oneOf(c.get("status"), RESOLUTION_STATUSES, p + ".status");
            ConfirmationResult confirmed = confirmations.get(condition);
            if (confirmed == ConfirmationResult.MET
                    && (!"RESOLVED".equals(status) || !Boolean.FALSE.equals(c.get("needsCustomer")))) {
                throw invalid(p, "고객 확인(conditionConfirmations) result 가 MET 인 조건은 status RESOLVED, needsCustomer false 여야 합니다");
            }
            if (confirmed == ConfirmationResult.NOT_MET && !Boolean.FALSE.equals(c.get("needsCustomer"))) {
                throw invalid(p, "고객 확인(conditionConfirmations) result 가 NOT_MET 인 조건은 needsCustomer false 여야 합니다");
            }
        }
        if (!remaining.isEmpty()) {
            throw invalid("conditionResolutions", "해소가 없는 조건이 있습니다: " + String.join(" / ", remaining));
        }
    }

    private static void winningTheme(Map<String, Object> w, boolean tradeoff) {
        oneOf(w.get("position"), POSITIONS, "winningTheme.position");
        text(w.get("theme"), "winningTheme.theme");
        if (!tradeoff && w.get("discriminators") == null) {
            return;
        }
        List<Object> discriminators = array(w.get("discriminators"), "winningTheme.discriminators");
        if (tradeoff && (discriminators.size() < DISCRIMINATOR_MIN || discriminators.size() > DISCRIMINATOR_MAX)) {
            throw invalid("winningTheme.discriminators", DISCRIMINATOR_MIN + "~" + DISCRIMINATOR_MAX + "개여야 합니다");
        }
        for (int i = 0; i < discriminators.size(); i++) {
            String p = "winningTheme.discriminators[" + i + "]";
            Map<String, Object> d = object(discriminators.get(i), p);
            text(d.get("text"), p + ".text");
            evidence(d.get("basis"), p + ".basis");
        }
        if (tradeoff) {
            text(w.get("slogan"), "winningTheme.slogan");
        }
    }

    private static void whyUs(List<Object> rows) {
        if (rows.isEmpty() || rows.size() > WHY_US_MAX) {
            throw invalid("whyUs", "1~" + WHY_US_MAX + "개여야 합니다");
        }
        for (int i = 0; i < rows.size(); i++) {
            String p = "whyUs[" + i + "]";
            Map<String, Object> w = object(rows.get(i), p);
            text(w.get("benefit"), p + ".benefit");
            evidence(w.get("proof"), p + ".proof");
            oneOf(w.get("audience"), AUDIENCES, p + ".audience");
        }
    }

    private static void blueTeam(List<Object> rows) {
        if (rows.size() != BLUE_TEAM_CHECKS) {
            throw invalid("blueTeam", "점검 " + BLUE_TEAM_CHECKS + "개가 순번 1~6 으로 있어야 합니다");
        }
        Set<Integer> numbers = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            String p = "blueTeam[" + i + "]";
            Map<String, Object> b = object(rows.get(i), p);
            numbers.add(integer(b.get("no"), 1, BLUE_TEAM_CHECKS, p + ".no"));
            oneOf(b.get("result"), BLUE_TEAM_RESULTS, p + ".result");
        }
        if (numbers.size() != BLUE_TEAM_CHECKS) {
            throw invalid("blueTeam", "순번 1~6 이 한 번씩 있어야 합니다");
        }
    }

    private static void reqIds(Object raw, String path, Set<String> matrixReqIds) {
        List<Object> ids = array(raw, path);
        for (int i = 0; i < ids.size(); i++) {
            String id = text(ids.get(i), path + "[" + i + "]");
            if (!matrixReqIds.contains(id)) {
                throw invalid(path + "[" + i + "]", "컴플라이언스 매트릭스에 없는 REQ ID 입니다: " + id);
            }
        }
    }

    // ─── 공통 ─────────────────────────────────────────────────────────────

    /** 근거 값 {value, confidence, source}. 미상이면 value 는 비어도 된다 */
    private static void evidence(Object raw, String path) {
        Map<String, Object> e = object(raw, path);
        oneOf(e.get("confidence"), CONFIDENCES, path + ".confidence");
        text(e.get("source"), path + ".source");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object raw, String path) {
        if (!(raw instanceof Map)) throw invalid(path, "객체여야 합니다");
        return (Map<String, Object>) raw;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> array(Object raw, String path) {
        if (!(raw instanceof List)) throw invalid(path, "배열이어야 합니다");
        return (List<Object>) raw;
    }

    private static String text(Object raw, String path) {
        if (!(raw instanceof String s) || s.isBlank()) throw invalid(path, "글이 있어야 합니다");
        return s;
    }

    private static boolean isBlank(Object raw) {
        return !(raw instanceof String s) || s.isBlank();
    }

    private static String oneOf(Object raw, Set<String> allowed, String path) {
        if (!(raw instanceof String s) || !allowed.contains(s)) {
            throw invalid(path, String.join(", ", sorted(allowed)) + " 가운데 하나여야 합니다");
        }
        return s;
    }

    private static int integer(Object raw, int min, int max, String path) {
        if (!(raw instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())
                || n.intValue() < min || n.intValue() > max) {
            throw invalid(path, min + "~" + max + " 의 정수여야 합니다");
        }
        return n.intValue();
    }

    private static List<String> sorted(Collection<String> values) {
        return values.stream().sorted().toList();
    }

    private static <E extends Enum<E>> Set<String> names(E[] values) {
        Set<String> out = new HashSet<>();
        for (E e : values) out.add(e.name());
        return Set.copyOf(out);
    }

    private static IllegalArgumentException invalid(String path, String problem) {
        return new IllegalArgumentException(path + ": " + problem);
    }

    /** 승인 조건 4 를 보는 데 쓴다. 해소 상태가 RESOLVED 가 아닌 조건이 있는지 */
    static boolean hasOpenCondition(Object strategy) {
        if (!(strategy instanceof Map<?, ?> s) || !(s.get("conditionResolutions") instanceof List<?> rows)) {
            return false;
        }
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> r) || !"RESOLVED".equals(r.get("status"))) return true;
        }
        return false;
    }
}
