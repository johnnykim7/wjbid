package com.biddingagency.mcp.tool;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.document.repository.BidDocumentRepository;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.entity.NoticeGenerationStatus;
import com.biddingagency.domain.notice.service.NoticeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

/**
 * TC-OPP-021: 공고 분석이 남긴 평가 항목별 문서 종류와 커버레터 요구 여부를 그대로 저장한다 (CR-180, BIZ-096)
 */
@ExtendWith(MockitoExtension.class)
class OpportunityAnalysisMcpToolTest {

    @Mock private NoticeService noticeService;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private BidDocumentRepository bidDocumentRepository;

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("TC-OPP-021 공고분석저장_문서종류와커버레터요구_그대로담김")
    void 공고분석저장_문서종류와커버레터요구_그대로담김() {
        OpportunityAnalysisMcpTool tool = new OpportunityAnalysisMcpTool(noticeService, bidRequestRepository,
                bidDocumentRepository, new ObjectMapper());
        UUID noticeId = UUID.randomUUID();
        Map<String, Object> factorTree = Map.of("method", "LPTA", "coverLetterRequired", false, "factors", List.of(
                Map.of("factorId", "F1", "documentType", "TECHNICAL_PROPOSAL"),
                Map.of("factorId", "F2", "documentType", "PAST_PERFORMANCE")));
        given(noticeService.saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(TestHelper.withId(Notice.builder().generationStatus(NoticeGenerationStatus.COMPLETED).build()));

        tool.saveOpportunityAnalysis(Map.of("noticeId", noticeId.toString(), "koreanTitle", "제목", "factorTree", factorTree));

        ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
        then(noticeService).should().saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(),
                saved.capture(), any(), any());
        assertThat(saved.getValue()).isEqualTo(factorTree);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("TC-OPP-027 공고분석저장_가격항목_그대로담김")
    void 공고분석저장_가격항목_그대로담김() {
        OpportunityAnalysisMcpTool tool = new OpportunityAnalysisMcpTool(noticeService, bidRequestRepository,
                bidDocumentRepository, new ObjectMapper());
        UUID noticeId = UUID.randomUUID();
        // Aimbase 변수 치환은 객체를 JSON 문자열로 보내기도 해 문자열로 넣는다
        String priceItems = "{\"items\":["
                + "{\"clin\":\"0001AA\",\"description\":\"Grounds Maintenance\",\"quantity\":843.5,\"unit\":\"Acre\",\"period\":\"Base Year\",\"sourceRef\":\"Section B\"},"
                + "{\"clin\":\"1001AA\",\"description\":\"Grounds Maintenance\",\"quantity\":843.5,\"unit\":\"Acre\",\"period\":\"Option Year 1\",\"sourceRef\":\"Section B\"}]}";
        given(noticeService.saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(TestHelper.withId(Notice.builder().generationStatus(NoticeGenerationStatus.COMPLETED).build()));

        tool.saveOpportunityAnalysis(Map.of("noticeId", noticeId.toString(), "koreanTitle", "제목", "priceItems", priceItems));

        ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
        then(noticeService).should().saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), saved.capture(), any());
        assertThat((List<Map<String, Object>>) saved.getValue().get("items"))
                .extracting(item -> item.get("clin"), item -> item.get("period"))
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("0001AA", "Base Year"),
                        org.assertj.core.groups.Tuple.tuple("1001AA", "Option Year 1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("TC-OPP-054 공고분석저장_가격항목기간_그대로담음")
    void 공고분석저장_가격항목기간_그대로담음() {
        OpportunityAnalysisMcpTool tool = new OpportunityAnalysisMcpTool(noticeService, bidRequestRepository,
                bidDocumentRepository, new ObjectMapper());
        UUID noticeId = UUID.randomUUID();
        String priceItems = "{\"items\":[{\"clin\":\"0001AA\",\"quantity\":6,\"unit\":\"Months\",\"period\":\"Base Period\","
                + "\"sourceRef\":\"Amendment 0002 p.1\"}],"
                + "\"periods\":[{\"period\":\"Base Period\",\"start\":\"2025-06-15\",\"end\":\"2025-12-14\",\"sourceRef\":\"Amendment 0002 p.1\"}]}";
        given(noticeService.saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(TestHelper.withId(Notice.builder().generationStatus(NoticeGenerationStatus.COMPLETED).build()));

        tool.saveOpportunityAnalysis(Map.of("noticeId", noticeId.toString(), "koreanTitle", "제목", "priceItems", priceItems));

        ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
        then(noticeService).should().saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), saved.capture(), any());
        assertThat((List<Map<String, Object>>) saved.getValue().get("periods")).containsExactly(Map.of(
                "period", "Base Period", "start", "2025-06-15", "end", "2025-12-14", "sourceRef", "Amendment 0002 p.1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("TC-OPP-056 공고분석도구설명_수정공고와기간")
    void 공고분석도구설명_수정공고와기간() {
        Map<String, Object> save = OpportunityAnalysisMcpTool.TOOL_DEFINITIONS.stream()
                .filter(tool -> "save_opportunity_analysis".equals(tool.get("name")))
                .findFirst().orElseThrow();
        Map<String, Object> properties = (Map<String, Object>) ((Map<String, Object>) save.get("inputSchema")).get("properties");
        String description = (String) ((Map<String, Object>) properties.get("priceItems")).get("description");

        assertThat(description).contains("periods").contains("수정 공고");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("TC-OPP-058 공고분석저장_원문줄JSON글_받음")
    void 공고분석저장_원문줄JSON글_받음() {
        OpportunityAnalysisMcpTool tool = new OpportunityAnalysisMcpTool(noticeService, bidRequestRepository,
                bidDocumentRepository, new ObjectMapper());
        UUID noticeId = UUID.randomUUID();
        // 저장 단계는 읽기 단계 결과 목록을 {{extract_facts.structured_data}} 로 넘겨 JSON 글로 오기도 한다
        String priceSources = "[{\"index\":0,\"structured_data\":{\"priceLines\":[{\"clin\":\"0001AA\",\"quantity\":\"6\"}],"
                + "\"priceChanges\":[{\"clin\":\"0003AD\",\"field\":\"DESCRIPTION\"}]}}]";
        given(noticeService.saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(TestHelper.withId(Notice.builder().generationStatus(NoticeGenerationStatus.COMPLETED).build()));

        tool.saveOpportunityAnalysis(Map.of("noticeId", noticeId.toString(), "koreanTitle", "제목",
                "priceItems", Map.of("items", List.of()), "priceSources", priceSources));

        ArgumentCaptor<List<Map<String, Object>>> saved = ArgumentCaptor.forClass(List.class);
        then(noticeService).should().saveResult(eq(noticeId), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), saved.capture());
        assertThat(saved.getValue()).hasSize(1);
        Map<String, Object> data = (Map<String, Object>) saved.getValue().get(0).get("structured_data");
        assertThat((List<Map<String, Object>>) data.get("priceLines")).extracting(line -> line.get("clin")).containsExactly("0001AA");
        assertThat((List<Map<String, Object>>) data.get("priceChanges")).extracting(change -> change.get("field")).containsExactly("DESCRIPTION");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("TC-OPP-063 공고분석도구설명_priceSources")
    void 공고분석도구설명_priceSources() {
        Map<String, Object> save = OpportunityAnalysisMcpTool.TOOL_DEFINITIONS.stream()
                .filter(tool -> "save_opportunity_analysis".equals(tool.get("name")))
                .findFirst().orElseThrow();
        Map<String, Object> properties = (Map<String, Object>) ((Map<String, Object>) save.get("inputSchema")).get("properties");

        assertThat(properties).containsKey("priceSources").containsKey("priceItems").containsKey("noticeId");
        assertThat((String) ((Map<String, Object>) properties.get("priceSources")).get("description")).contains("읽기 단계");
    }

    @Test
    @DisplayName("TC-OPP-053 공고분석조회_없는공고문_NOT_FOUND응답")
    void 공고분석조회_없는공고문_NOT_FOUND응답() throws Exception {
        OpportunityAnalysisMcpTool tool = new OpportunityAnalysisMcpTool(noticeService, bidRequestRepository,
                bidDocumentRepository, new ObjectMapper());
        UUID noticeId = UUID.randomUUID();
        given(noticeService.find(noticeId)).willReturn(java.util.Optional.empty());

        String json = tool.getOpportunityAnalysis(Map.of("noticeId", noticeId.toString()));

        Map<?, ?> result = new ObjectMapper().readValue(json, Map.class);
        assertThat(result.get("status")).isEqualTo("NOT_FOUND");
        assertThat(result.get("noticeId")).isEqualTo(noticeId.toString());
    }
}
