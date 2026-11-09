package com.biddingagency.domain.strategy.service;

import com.biddingagency.domain.strategy.entity.EvaluationRating;
import com.biddingagency.domain.strategy.service.WinStrategyBodyValidator.DeliveryElement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 수주 전략 저장 본문 견본 (CR-171). 시험마다 칸 하나를 바꿔 쓰려고 고칠 수 있는 Map 으로 만든다 */
final class WinStrategyFixtures {

    static final String REQ_1 = "REQ-001";
    static final String REQ_2 = "REQ-002";

    private WinStrategyFixtures() {
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            out.put((String) kv[i], kv[i + 1]);
        }
        return out;
    }

    static List<Object> l(Object... items) {
        return new ArrayList<>(List.of(items));
    }

    static Map<String, Object> evidence() {
        return m("value", "견본 근거", "confidence", "CONFIRMED", "source", "공고 3쪽");
    }

    static Map<String, Object> evaluation(EvaluationRating... ratings) {
        List<Object> factors = new ArrayList<>();
        for (int i = 0; i < ratings.length; i++) {
            factors.add(m("factor", "요소 " + (i + 1), "rating", ratings[i].name(), "basis", "견본 판정 근거",
                    "source", "공고 " + (i + 1) + "쪽"));
        }
        return m("factors", factors, "conflicts", l(), "summary", "견본 요약");
    }

    /** LPTA 와 UNKNOWN 이 따르는 꼴. 경쟁 분석과 포지셔닝 없이 적합 증빙이 있다 */
    static Map<String, Object> gateStrategy(String method, List<String> conditions, String status) {
        return m(
                "method", method,
                "decisionStructure", l(m("type", "EB", "who", "계약 담당관")),
                "hotButtons", l(hotButton("HB-1")),
                "competition", null,
                "positioning", l(),
                "gateEvidence", l(m("factor", "기술 적합", "requirement", "자격 보유", "evidence", evidence(),
                        "reqIds", l(REQ_1))),
                "delivery", delivery(),
                "conditionResolutions", resolutions(conditions, status),
                "winningTheme", null,
                "whyUs", l(m("benefit", "적시 납품", "proof", evidence(), "audience", "TB")),
                "blueTeam", blueTeam());
    }

    static Map<String, Object> tradeoffStrategy(List<String> conditions) {
        List<Object> positioning = new ArrayList<>();
        for (String id : List.of("HB-1", "HB-2", "HB-3")) {
            for (String axis : List.of("STRENGTH", "WEAKNESS", "GHOST", "COMPETITOR_WEAKNESS")) {
                positioning.add(m("hotButtonId", id, "axis", axis, "solution", "견본 대응"));
            }
        }
        return m(
                "method", "TRADEOFF",
                "decisionStructure", l(m("type", "TB", "who", "기술 평가단")),
                "hotButtons", l(hotButton("HB-1"), hotButton("HB-2"), hotButton("HB-3")),
                "competition", m("expected", l(), "ghosts", l(), "counterGhosts", l(), "battlegrounds", l()),
                "positioning", positioning,
                "delivery", delivery(),
                "conditionResolutions", resolutions(conditions, "RESOLVED"),
                "winningTheme", m("position", "CHALLENGER", "theme", "견본 주제",
                        "discriminators", l(m("text", "견본 차별점", "basis", evidence())), "slogan", "견본 문구"),
                "whyUs", l(m("benefit", "적시 납품", "proof", evidence(), "audience", "EB")),
                "blueTeam", blueTeam());
    }

    static Map<String, Object> hotButton(String id) {
        return m("id", id, "title", "견본 관심사 " + id, "basis", "공고 2쪽", "audience", "EB", "reqIds", l(REQ_1));
    }

    private static List<Object> delivery() {
        List<Object> out = new ArrayList<>();
        for (DeliveryElement e : DeliveryElement.values()) {
            out.add(m("element", e.name(), "what", "견본 " + e.name(), "commitment", Boolean.TRUE, "basis", evidence()));
        }
        return out;
    }

    private static List<Object> resolutions(List<String> conditions, String status) {
        List<Object> out = new ArrayList<>();
        for (String c : conditions) {
            out.add(m("condition", c, "resolution", "견본 해소", "status", status));
        }
        return out;
    }

    private static List<Object> blueTeam() {
        List<Object> out = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            out.add(m("no", i, "result", "PASS"));
        }
        return out;
    }
}
