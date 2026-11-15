package com.biddingagency.integration.samgov.client;

import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse;
import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse.OpportunityData;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

/**
 * SAM 검색을 쪽마다 끝까지 부른다 (BID-OPP-001, BIZ-150).
 * SAM 의 offset 은 쪽 번호(0, 1, 2)다. 받은 건수를 더해 부르면 둘째 쪽부터 빈 쪽이 온다.
 */
final class SamPaging {

    /** SAM 검색 한 번의 최대 건수 */
    static final int PAGE_LIMIT = 1000;

    private SamPaging() {
    }

    /**
     * 쪽을 받을 때마다 pageHandler 에 넘긴다. SAM 호출이 실패하면 그 예외를 그대로 던진다.
     * 앞 쪽은 이미 처리된 뒤다.
     *
     * @return 부른 SAM 검색 수
     */
    static int forEachPage(SAMGovApiClient client, String keyword, LocalDate postedFrom, LocalDate postedTo,
                           String procurementType, Consumer<List<OpportunityData>> pageHandler) {
        int calls = 0;
        int received = 0;
        for (int page = 0; ; page++) {
            calls++;
            SAMOpportunityResponse response =
                    client.searchOpportunities(keyword, postedFrom, postedTo, PAGE_LIMIT, page, procurementType);
            List<OpportunityData> data = response.getOpportunitiesData();
            if (data == null || data.isEmpty()) return calls;
            pageHandler.accept(data);
            received += data.size();
            int total = response.getTotalRecords() != null ? response.getTotalRecords() : 0;
            if (data.size() < PAGE_LIMIT || received >= total) return calls;
        }
    }
}
