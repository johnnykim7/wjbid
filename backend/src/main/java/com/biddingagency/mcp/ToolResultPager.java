package com.biddingagency.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 큰 도구 결과를 나눠 준다 (CR-225, BIZ-172).
 * AI 실행기는 결과가 상한(Aimbase 설정, 지금 20만 자)을 넘으면 앞 2KB 만 모델에 주고 나머지는 모델이 열 수 없는 파일로 돌린다.
 * 그러면 모델이 자료 없이 쓰거나 쓰기를 그만두므로, 그 상한보다 작게 나눠 모델이 chunk 를 올려 끝까지 읽게 한다.
 */
@Slf4j
@Component
public class ToolResultPager {

    public static final String CHUNK = "chunk";
    public static final Map<String, Object> CHUNK_PROPERTY = Map.of("type", "integer",
            "description", "나눠 온 자료의 부분 번호. 처음에는 비우고, 응답의 chunkNotice 가 알려 주는 번호를 넣어 다시 부릅니다");
    public static final String CHUNK_DESCRIPTION = " CR-225: 자료가 크면 나눠서 옵니다(chunk, totalChunks). " +
            "그때는 chunkNotice 대로 같은 인자에 chunk 를 더해 끝 부분까지 모두 부른 뒤에 쓰세요.";

    /** 나눈 부분마다 앞에 붙는 chunk, totalChunks, chunkNotice 의 자리 */
    private static final int HEADER_CHARS = 800;
    /** 이보다 짧은 값(id, 제목)은 부분마다 되풀이해 어느 것의 이어지는 자료인지 알게 한다 */
    private static final int REPEAT_MAX_CHARS = 200;

    private final ObjectMapper objectMapper;
    private final int maxChars;

    public ToolResultPager(ObjectMapper objectMapper,
                           @Value("${app.mcp.tool-result-max-chars:150000}") int maxChars) {
        this.objectMapper = objectMapper;
        this.maxChars = maxChars;
    }

    public String page(String toolName, Map<String, Object> args, String result) {
        int part = partOf(args);
        if (result.length() <= maxChars) {
            requireInRange(toolName, part, 1);
            return result;
        }
        try {
            if (!(objectMapper.readTree(result) instanceof ObjectNode source)) {
                log.warn("[CR-225] 나눌 수 없는 도구 결과: tool={}, chars={}", toolName, result.length());
                return result;
            }
            List<ObjectNode> parts = split(source, maxChars - HEADER_CHARS);
            requireInRange(toolName, part, parts.size());
            ObjectNode out = objectMapper.createObjectNode();
            out.put(CHUNK, part);
            out.put("totalChunks", parts.size());
            out.put("chunkNotice", notice(toolName, part, parts.size()));
            out.setAll(parts.get(part - 1));
            String text = objectMapper.writeValueAsString(out);
            log.info("[CR-225] 도구 결과 나눠 줌: tool={}, chars={}, part={}/{}, partChars={}",
                    toolName, result.length(), part, parts.size(), text.length());
            if (text.length() > maxChars) {
                log.warn("[CR-225] 나눈 뒤에도 상한을 넘는 부분: tool={}, part={}, chars={}", toolName, part, text.length());
            }
            return text;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("도구 결과를 나누지 못했습니다: " + toolName, e);
        }
    }

    public boolean exceeds(String result) {
        return result != null && result.length() > maxChars;
    }

    private static int partOf(Map<String, Object> args) {
        Object raw = args.get(CHUNK);
        if (raw == null || raw.toString().isBlank()) {
            return 1;
        }
        try {
            return raw instanceof Number n ? n.intValue() : Integer.parseInt(raw.toString().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("chunk 는 1 이상 정수여야 합니다: " + raw);
        }
    }

    private static void requireInRange(String toolName, int part, int total) {
        if (part < 1 || part > total) {
            throw new IllegalArgumentException(toolName + " 의 자료는 모두 " + total + "부분입니다. chunk 는 1부터 " + total + "까지입니다: " + part);
        }
    }

    private static String notice(String toolName, int part, int total) {
        String head = "이 자료는 모두 " + total + "부분이고 지금 것은 " + part + "번째입니다. 같은 이름의 목록은 앞 부분에 이어지는 줄입니다. ";
        return part < total
                ? head + "아직 쓰거나 판정하지 말고 같은 인자에 chunk=" + (part + 1) + " 을 더해 " + toolName + " 을 다시 불러 끝 부분까지 모두 읽으세요."
                : head + "마지막 부분입니다. 앞에서 읽은 부분과 합쳐 쓰세요.";
    }

    /** 칸 차례를 지키며 채우고, 다 들어가지 않는 목록은 줄 단위로 다음 부분에 잇는다 */
    private List<ObjectNode> split(ObjectNode source, int budget) throws JsonProcessingException {
        ObjectNode repeated = objectMapper.createObjectNode();
        for (Iterator<Map.Entry<String, JsonNode>> it = source.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> field = it.next();
            if (field.getValue().isValueNode() && !field.getValue().isNull() && length(field.getValue()) <= REPEAT_MAX_CHARS) {
                repeated.set(field.getKey(), field.getValue());
            }
        }
        Packer packer = new Packer(repeated, budget);
        for (Iterator<Map.Entry<String, JsonNode>> it = source.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> field = it.next();
            String key = field.getKey();
            JsonNode value = field.getValue();
            if (repeated.has(key)) {
                continue;
            }
            if (packer.fits(key, value) || !value.isArray() || value.isEmpty()) {
                packer.put(key, value);
                continue;
            }
            for (JsonNode row : value) {
                int rowBudget = packer.emptyRoom(key);
                if (row instanceof ObjectNode object && length(row) > rowBudget) {
                    for (ObjectNode piece : split(object, rowBudget)) {
                        packer.append(key, piece);
                    }
                } else {
                    packer.append(key, row);
                }
            }
        }
        return packer.parts;
    }

    private int length(JsonNode node) throws JsonProcessingException {
        return objectMapper.writeValueAsString(node).length();
    }

    private final class Packer {
        private final List<ObjectNode> parts = new ArrayList<>();
        private final ObjectNode repeated;
        private final int budget;
        private final int baseLength;
        private ObjectNode current;
        private int used;

        private Packer(ObjectNode repeated, int budget) throws JsonProcessingException {
            this.repeated = repeated;
            this.budget = budget;
            this.baseLength = length(repeated);
            open();
        }

        private void open() {
            current = repeated.deepCopy();
            used = baseLength;
            parts.add(current);
        }

        private boolean isEmpty() {
            return used == baseLength;
        }

        private static int keyLength(String key) {
            return key.length() + 4;
        }

        /** 빈 부분 하나에서 이 목록의 줄 하나가 쓸 수 있는 글자 수 */
        private int emptyRoom(String key) {
            return budget - baseLength - keyLength(key) - 2;
        }

        private boolean fits(String key, JsonNode value) throws JsonProcessingException {
            return used + keyLength(key) + length(value) <= budget;
        }

        private void put(String key, JsonNode value) throws JsonProcessingException {
            if (!fits(key, value) && !isEmpty()) {
                open();
            }
            current.set(key, value);
            used += keyLength(key) + length(value);
        }

        private void append(String key, JsonNode row) throws JsonProcessingException {
            int rowLength = length(row) + 1;
            int opening = current.has(key) ? 0 : keyLength(key) + 2;
            if (used + opening + rowLength > budget && !isEmpty()) {
                open();
                opening = keyLength(key) + 2;
            }
            ArrayNode rows = current.has(key) ? (ArrayNode) current.get(key) : current.putArray(key);
            rows.add(row);
            used += opening + rowLength;
        }
    }
}
