package com.biddingagency.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TC-MCP-006 ~ TC-MCP-010: 큰 도구 결과 나눠 주기 (CR-225, BIZ-172) */
class ToolResultPagerTest {

    private static final int MAX_CHARS = 3000;
    private static final String TOOL = "get_section_context";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ToolResultPager pager = new ToolResultPager(objectMapper, MAX_CHARS);

    @Test
    @DisplayName("TC-MCP-006 상한이하자료_받은그대로")
    void 상한이하자료_받은그대로() throws Exception {
        String result = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(context(1, 3));

        assertThat(pager.page(TOOL, Map.of("sectionId", "s1"), result)).isEqualTo(result);
    }

    @Test
    @DisplayName("TC-MCP-007 상한초과자료_부분을합치면원본과같고부분마다상한이하")
    void 상한초과자료_부분을합치면원본과같고부분마다상한이하() throws Exception {
        ObjectNode source = context(24, 6);

        List<JsonNode> parts = readAll(source);

        assertThat(parts).hasSizeGreaterThan(2);
        assertThat(parts).allSatisfy(p -> assertThat(objectMapper.writeValueAsString(p).length()).isLessThanOrEqualTo(MAX_CHARS));
        ArrayNode documents = objectMapper.createArrayNode();
        parts.forEach(p -> p.path("sourceDocuments").forEach(documents::add));
        assertThat(documents).isEqualTo(source.get("sourceDocuments"));
        assertThat(parts.get(0).get("plan")).isEqualTo(source.get("plan"));
    }

    @Test
    @DisplayName("TC-MCP-008 서류하나가상한초과_사실을나누고서류이름은되풀이")
    void 서류하나가상한초과_사실을나누고서류이름은되풀이() throws Exception {
        ObjectNode source = context(1, 120);

        List<JsonNode> parts = readAll(source);

        assertThat(parts).allSatisfy(p -> assertThat(objectMapper.writeValueAsString(p).length()).isLessThanOrEqualTo(MAX_CHARS));
        ArrayNode facts = objectMapper.createArrayNode();
        for (JsonNode p : parts) {
            for (JsonNode d : p.path("sourceDocuments")) {
                assertThat(d.get("readingId").asText()).isEqualTo("r0");
                d.path("facts").forEach(facts::add);
            }
        }
        assertThat(facts).isEqualTo(source.get("sourceDocuments").get(0).get("facts"));
    }

    @Test
    @DisplayName("TC-MCP-009 부분안내_다음번호를알리고끝부분은마지막이라함")
    void 부분안내_다음번호를알리고끝부분은마지막이라함() throws Exception {
        List<JsonNode> parts = readAll(context(24, 6));

        assertThat(parts.get(0).get("chunkNotice").asText()).contains("chunk=2", TOOL);
        assertThat(parts.get(parts.size() - 1).get("chunkNotice").asText()).contains("마지막 부분").doesNotContain("chunk=");
    }

    @Test
    @DisplayName("TC-MCP-010 없는부분번호_거부")
    void 없는부분번호_거부() throws Exception {
        String large = objectMapper.writeValueAsString(context(24, 6));
        String small = objectMapper.writeValueAsString(context(1, 3));

        assertThatThrownBy(() -> pager.page(TOOL, Map.of("chunk", 99), large)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pager.page(TOOL, Map.of("chunk", "둘"), large)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pager.page(TOOL, Map.of("chunk", 2), small)).isInstanceOf(IllegalArgumentException.class);
    }

    /** 응답이 알려 준 부분 수만큼 글로 온 번호를 넣어 끝까지 부른다 */
    private List<JsonNode> readAll(ObjectNode source) throws Exception {
        String result = objectMapper.writeValueAsString(source);
        List<JsonNode> parts = new ArrayList<>();
        JsonNode first = objectMapper.readTree(pager.page(TOOL, Map.of("sectionId", "s1"), result));
        parts.add(first);
        for (int n = 2; n <= first.get("totalChunks").asInt(); n++) {
            parts.add(objectMapper.readTree(pager.page(TOOL, Map.of("sectionId", "s1", "chunk", String.valueOf(n)), result)));
        }
        return parts;
    }

    private ObjectNode context(int documents, int factsPerDocument) {
        ObjectNode source = objectMapper.createObjectNode();
        source.put("sectionId", "s1");
        source.put("title", "SECTION K-OTHER");
        source.putNull("formSource");
        source.putObject("plan").put("topic", "registration and certifications");
        ArrayNode rows = source.putArray("sourceDocuments");
        for (int d = 0; d < documents; d++) {
            ObjectNode document = rows.addObject().put("readingId", "r" + d).put("fileName", "document-" + d + ".pdf");
            ArrayNode facts = document.putArray("facts");
            for (int f = 0; f < factsPerDocument; f++) {
                facts.addObject().put("key", "fact-" + d + "-" + f).put("value", "값 " + f).put("page", f + 1);
            }
        }
        return source;
    }
}
