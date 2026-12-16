package com.biddingagency.mcp;

import com.biddingagency.mcp.tool.BidAnalysisMcpTool;
import com.biddingagency.mcp.tool.DocumentMcpTool;
import com.biddingagency.mcp.tool.DocumentReadingMcpTool;
import com.biddingagency.mcp.tool.DocumentTemplateMcpTool;
import com.biddingagency.mcp.tool.OpportunityAnalysisMcpTool;
import com.biddingagency.mcp.tool.OpportunityMcpTool;
import com.biddingagency.mcp.tool.PatternGuideMcpTool;
import com.biddingagency.mcp.tool.ProposalMcpTool;
import com.biddingagency.mcp.tool.StateMcpTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.*;

/**
 * TC-MCP-001 ~ TC-MCP-005, TC-MCP-011, TC-MCP-012: McpServerController + McpDispatcher 테스트 (CR-002 리팩토링)
 */
@ExtendWith(MockitoExtension.class)
class McpServerControllerTest {

    @Mock
    private OpportunityMcpTool opportunityMcpTool;
    @Mock
    private DocumentMcpTool documentMcpTool;
    @Mock
    private DocumentTemplateMcpTool documentTemplateMcpTool;
    @Mock
    private StateMcpTool stateMcpTool;
    @Mock
    private OpportunityAnalysisMcpTool opportunityAnalysisMcpTool;
    @Mock
    private PatternGuideMcpTool patternGuideMcpTool;
    @Mock
    private ProposalMcpTool proposalMcpTool;
    @Mock
    private DocumentReadingMcpTool documentReadingMcpTool;
    @Mock
    private BidAnalysisMcpTool bidAnalysisMcpTool;
    @Mock
    private com.biddingagency.mcp.tool.WinStrategyMcpTool winStrategyMcpTool;
    @Mock
    private com.biddingagency.mcp.tool.ProposalPlanningMcpTool proposalPlanningMcpTool;
    @Mock
    private com.biddingagency.mcp.tool.ProposalReviewMcpTool proposalReviewMcpTool;

    private static final int PART_MAX_CHARS = 3000;

    private McpServerController mcpServerController;

    @BeforeEach
    void setUp() {
        McpDispatcher dispatcher = new McpDispatcher(
            opportunityMcpTool, documentMcpTool,
            documentTemplateMcpTool, stateMcpTool, opportunityAnalysisMcpTool,
            patternGuideMcpTool, proposalMcpTool, documentReadingMcpTool, bidAnalysisMcpTool,
            winStrategyMcpTool, proposalPlanningMcpTool, proposalReviewMcpTool,
            new ToolResultPager(new com.fasterxml.jackson.databind.ObjectMapper(), PART_MAX_CHARS));
        mcpServerController = new McpServerController(dispatcher);
    }

    // TC-MCP-001: initialize 메서드
    @Test
    @DisplayName("initialize요청_서버정보와capabilities반환")
    @SuppressWarnings("unchecked")
    void initialize_서버정보반환() {
        // given
        Map<String, Object> request = Map.of(
                "jsonrpc", "2.0",
                "id", 1,
                "method", "initialize"
        );

        // when
        Map<String, Object> response = mcpServerController.handle(request);

        // then
        assertThat(response.get("jsonrpc")).isEqualTo("2.0");
        assertThat(response.get("id")).isEqualTo(1);
        Map<String, Object> result = (Map<String, Object>) response.get("result");
        assertThat(result).containsKey("protocolVersion");
        assertThat(result).containsKey("capabilities");
        assertThat(result).containsKey("serverInfo");
        Map<String, Object> serverInfo = (Map<String, Object>) result.get("serverInfo");
        assertThat(serverInfo.get("name")).isEqualTo("bidding-agency-mcp");
    }

    // TC-MCP-002: tools/list 메서드
    @Test
    @DisplayName("toolsList요청_등록된전체Tool목록반환")
    @SuppressWarnings("unchecked")
    void toolsList_전체도구목록반환() {
        // given
        Map<String, Object> request = Map.of(
                "jsonrpc", "2.0",
                "id", 2,
                "method", "tools/list"
        );

        // when
        Map<String, Object> response = mcpServerController.handle(request);

        // then
        Map<String, Object> result = (Map<String, Object>) response.get("result");
        assertThat(result).containsKey("tools");
        java.util.List<?> tools = (java.util.List<?>) result.get("tools");
        assertThat(tools).isNotEmpty();
        // 전체 도구 목록에 핵심 도구가 노출되는지 검증 (개수 하드코딩 대신 존재 단언 — 도구 추가 시 깨지지 않게)
        java.util.List<String> toolNames = tools.stream()
                .map(t -> (String) ((Map<String, Object>) t).get("name"))
                .toList();
        assertThat(toolNames).contains(
                "get_opportunity", "save_document_version",
                // CR-028 제안서 파이프라인
                "get_proposal_design_input", "save_proposal_structure",
                "get_section_context", "save_section_blocks",
                // CR-031 충실성 검증
                "get_section_verify_input", "get_notice_verify_input", "save_verification_result",
                // CR-170 입찰 분석
                "get_bid_analysis_input", "search_award_history", "save_bid_analysis");
        // CR-141: 요구 항목은 공고 분석에서 채우므로 저장 도구를 걷어냈다
        assertThat(toolNames).doesNotContain("save_requirements");
    }

    // TC-MCP-003: tools/call 유효 도구 (get_opportunity)
    @Test
    @DisplayName("toolsCall_get_opportunity_공고정보반환")
    @SuppressWarnings("unchecked")
    void toolsCall_getOpportunity_결과반환() {
        // given
        String mockResult = "{\"id\":\"test-id\",\"title\":\"Test\"}";
        given(opportunityMcpTool.getOpportunity(any())).willReturn(mockResult);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", "get_opportunity");
        params.put("arguments", Map.of("opportunityId", "550e8400-e29b-41d4-a716-446655440000"));

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("jsonrpc", "2.0");
        request.put("id", 3);
        request.put("method", "tools/call");
        request.put("params", params);

        // when
        Map<String, Object> response = mcpServerController.handle(request);

        // then
        assertThat(response.get("jsonrpc")).isEqualTo("2.0");
        Map<String, Object> result = (Map<String, Object>) response.get("result");
        assertThat(result).containsKey("content");
        java.util.List<?> content = (java.util.List<?>) result.get("content");
        assertThat(content).isNotEmpty();
    }

    // TC-MCP-004: tools/call 무효 도구
    @Test
    @DisplayName("toolsCall_존재하지않는Tool_에러응답")
    @SuppressWarnings("unchecked")
    void toolsCall_무효도구_에러() {
        // given
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", "nonexistent_tool");
        params.put("arguments", Map.of());

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("jsonrpc", "2.0");
        request.put("id", 4);
        request.put("method", "tools/call");
        request.put("params", params);

        // when
        Map<String, Object> response = mcpServerController.handle(request);

        // then
        Map<String, Object> result = (Map<String, Object>) response.get("result");
        assertThat(result.get("isError")).isEqualTo(true);
    }

    // TC-MCP-005: 무상태 검증 (동일 요청 2회 → 동일 결과)
    @Test
    @DisplayName("동일요청2회_동일결과반환_무상태_BIZ013")
    void 동일요청_2회_동일결과() {
        // given
        String mockResult = "{\"id\":\"test\",\"title\":\"Same\"}";
        given(opportunityMcpTool.getOpportunity(any())).willReturn(mockResult);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", "get_opportunity");
        params.put("arguments", Map.of("opportunityId", "550e8400-e29b-41d4-a716-446655440000"));

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("jsonrpc", "2.0");
        request.put("id", 5);
        request.put("method", "tools/call");
        request.put("params", params);

        // when
        Map<String, Object> response1 = mcpServerController.handle(request);
        Map<String, Object> response2 = mcpServerController.handle(request);

        // then
        assertThat(response1.get("result")).isEqualTo(response2.get("result"));
    }

    // TC-MCP-011: 상한을 넘은 절 작성 입력은 나눠 주고, 나눠 주지 않는 도구의 결과는 그대로 둔다 (CR-225, BIZ-172)
    @Test
    @DisplayName("상한초과_절작성입력은나눠주고_다른도구는그대로")
    void 상한초과_절작성입력은나눠주고_다른도구는그대로() {
        String large = "{\"rows\":[" + "{\"value\":\"0123456789\"},".repeat(300) + "{\"value\":\"end\"}]}";
        given(proposalMcpTool.getSectionContext(any())).willReturn(large);
        given(opportunityMcpTool.getOpportunity(any())).willReturn(large);

        assertThat(callText("get_section_context")).contains("\"chunk\":1", "chunkNotice").hasSizeLessThanOrEqualTo(PART_MAX_CHARS);
        assertThat(callText("get_opportunity")).isEqualTo(large);
    }

    // TC-MCP-012: 절 작성, 절 검증, 절 기획 입력 도구가 부분 번호를 받는다 (CR-225, BIZ-172)
    @Test
    @DisplayName("toolsList_절작성검증기획입력_부분번호인자")
    @SuppressWarnings("unchecked")
    void toolsList_절작성검증기획입력_부분번호인자() {
        Map<String, Object> response = mcpServerController.handle(Map.of("jsonrpc", "2.0", "id", 7, "method", "tools/list"));

        java.util.List<Map<String, Object>> tools =
                (java.util.List<Map<String, Object>>) ((Map<String, Object>) response.get("result")).get("tools");
        assertThat(tools).filteredOn(t -> ((Map<String, Object>) ((Map<String, Object>) t.get("inputSchema")).get("properties")).containsKey("chunk"))
                .extracting(t -> t.get("name"))
                .containsExactlyInAnyOrder("get_section_context", "get_section_verify_input", "get_section_plan_input");
    }

    @SuppressWarnings("unchecked")
    private String callText(String tool) {
        Map<String, Object> response = mcpServerController.handle(Map.of("jsonrpc", "2.0", "id", 8, "method", "tools/call",
                "params", Map.of("name", tool, "arguments", Map.of("sectionId", "s1"))));
        return (String) ((java.util.List<Map<String, Object>>) ((Map<String, Object>) response.get("result")).get("content")).get(0).get("text");
    }

    // 존재하지 않는 메서드
    @Test
    @DisplayName("미지원메서드_호출_에러응답")
    @SuppressWarnings("unchecked")
    void 미지원메서드_에러() {
        // given
        Map<String, Object> request = Map.of(
                "jsonrpc", "2.0",
                "id", 6,
                "method", "unknown/method"
        );

        // when
        Map<String, Object> response = mcpServerController.handle(request);

        // then
        assertThat(response).containsKey("error");
        Map<String, Object> error = (Map<String, Object>) response.get("error");
        assertThat(error.get("code")).isEqualTo(-32601);
    }
}
