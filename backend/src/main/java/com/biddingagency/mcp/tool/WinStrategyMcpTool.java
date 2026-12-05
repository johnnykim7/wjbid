package com.biddingagency.mcp.tool;

import com.biddingagency.domain.strategy.service.WinStrategyBodyValidator.Part;
import com.biddingagency.domain.strategy.service.WinStrategyInputService;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * MCP 도구: 수주 전략 (CR-171, BID-DOC-010).
 *
 * - get_win_strategy_input : 단계마다 필요한 자료 조회
 * - save_win_strategy      : 평가 방식 판정과 전략서 저장. EVALUATION 이면 서버가 평가 방식을 계산한다
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WinStrategyMcpTool {

    private final WinStrategyInputService inputService;
    private final WinStrategyService strategyService;
    private final ObjectMapper objectMapper;

    public static final List<Map<String, Object>> TOOL_DEFINITIONS = List.of(
        Map.of(
            "name", "get_win_strategy_input",
            "description", "수주 전략 단계의 입력 자료를 조회합니다. step EVALUATION: 공고 메타, 평가 항목 구조, 공고 분석 요약, "
                + "평가와 낙찰에 관한 공고 사실(보완 회차면 공고 사실 전부와 공고 원문 본문), 매트릭스 줄 요약. step STRATEGY: 공고 메타, "
                + "평가 방식 판정 결과 evaluation{method, choice, effective, factors, conflicts}, 입찰 분석의 종합 분석 리포트와 캡처플랜, "
                + "Bid/No-Bid 결정, 해소할 조건 goConditions, 고객 회사 칸, 고객 서류 사실, 참가 자격 답, 매트릭스 줄 요약, 다시 쓰기 지시, "
                + "앞 단계 확인 필요, 관리자가 고객에게 확인한 조건 conditionConfirmations{condition, result(MET 충족, NOT_MET 미충족), note}.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "bidRequestId", Map.of("type", "string", "description", "입찰 요청 UUID"),
                    "strategyId", Map.of("type", "string", "description", "수주 전략 회차 UUID(워크플로우 입력)"),
                    "step", Map.of("type", "string", "enum", List.of("EVALUATION", "STRATEGY"))
                ),
                "required", List.of("bidRequestId", "strategyId", "step")
            )
        ),
        Map.of(
            "name", "save_win_strategy",
            "description", "수주 전략 단계 산출물을 저장합니다. 회차가 작성 중일 때만 저장하고, part 는 EVALUATION, STRATEGY 순서이며 "
                + "앞 단계가 없으면 거부합니다. 본문 꼴이 틀리면 틀린 곳의 경로(예: hotButtons[0].reqIds[1])를 응답하고 거부하니 고쳐 "
                + "다시 저장하세요. EVALUATION 을 저장하면 서버가 평가 방식(LPTA, TRADEOFF, UNKNOWN)을 계산해 응답의 effectiveMethod 로 "
                + "줍니다. STRATEGY 의 method 는 그 값과 같아야 하고, conditionResolutions 의 condition 은 goConditions 와 글자 그대로 "
                + "같아야 하며, reqIds 는 매트릭스에 있는 번호만 씁니다. conditionConfirmations 의 result 가 MET 인 조건은 status RESOLVED, "
                + "needsCustomer false 이고, NOT_MET 인 조건은 needsCustomer false 여야 합니다. STRATEGY 를 저장하면 작성 완료로 바꿉니다.",
            "inputSchema", Map.of(
                "type", "object",
                "properties", Map.of(
                    "bidRequestId", Map.of("type", "string", "description", "입찰 요청 UUID"),
                    "strategyId", Map.of("type", "string", "description", "수주 전략 회차 UUID"),
                    "part", Map.of("type", "string", "enum", List.of("EVALUATION", "STRATEGY")),
                    "body", Map.of("type", "object", "description", "그 단계 산출물(워크플로우 지시문의 꼴)"),
                    "questions", Map.of("type", "array", "description",
                        "확인 필요 [{target CUSTOMER|ADMIN, question, reason, field}]")
                ),
                "required", List.of("bidRequestId", "strategyId", "part", "body")
            )
        )
    );

    public String getWinStrategyInput(Map<String, Object> args) {
        UUID bidRequestId = uuid(args.get("bidRequestId"), "bidRequestId");
        UUID strategyId = uuid(args.get("strategyId"), "strategyId");
        Part step = enumOf(args.get("step"), "step");
        log.info("MCP get_win_strategy_input: bidRequestId={}, strategyId={}, step={}", bidRequestId, strategyId, step);
        return toJson(inputService.input(bidRequestId, strategyId, step));
    }

    public String saveWinStrategy(Map<String, Object> args) {
        UUID bidRequestId = uuid(args.get("bidRequestId"), "bidRequestId");
        UUID strategyId = uuid(args.get("strategyId"), "strategyId");
        Part part = enumOf(args.get("part"), "part");
        Map<String, Object> body = map(args.get("body"));
        if (body == null) {
            throw new IllegalArgumentException("body: 객체여야 합니다");
        }
        List<Object> questions = args.get("questions") == null ? List.of() : list(args.get("questions"));
        log.info("MCP save_win_strategy: bidRequestId={}, strategyId={}, part={}, questions={}",
                bidRequestId, strategyId, part, questions.size());
        return toJson(strategyService.save(bidRequestId, strategyId, part, body, questions));
    }

    // ─── 인자 읽기 ───────────────────────────────────────────────────────

    private static UUID uuid(Object raw, String name) {
        if (raw == null) throw new IllegalArgumentException(name + " 가 필요합니다");
        try {
            return UUID.fromString(raw.toString().trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " 는 UUID 여야 합니다");
        }
    }

    private static Part enumOf(Object raw, String name) {
        if (raw == null) throw new IllegalArgumentException(name + " 가 필요합니다");
        try {
            return Part.valueOf(raw.toString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " 값이 틀렸습니다: " + raw);
        }
    }

    /** Aimbase 변수 치환이 배열과 객체를 JSON 문자열로 보내는 경우가 있어 양쪽 받는다 */
    @SuppressWarnings("unchecked")
    private List<Object> list(Object value) {
        if (value instanceof String s) {
            try {
                value = objectMapper.readValue(s, Object.class);
            } catch (Exception e) {
                throw new IllegalArgumentException("questions 는 배열이어야 합니다");
            }
        }
        if (!(value instanceof List<?>)) {
            throw new IllegalArgumentException("questions 는 배열이어야 합니다");
        }
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        if (value instanceof String s) {
            try {
                value = objectMapper.readValue(s, Object.class);
            } catch (Exception e) {
                return null;
            }
        }
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /** 입력 자료가 앱 도구 응답 한도(CR-169 2.11)에 들게 들여쓰기 없이 쓴다 */
    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return obj.toString();
        }
    }
}
