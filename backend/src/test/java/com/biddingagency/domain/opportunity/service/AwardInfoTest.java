package com.biddingagency.domain.opportunity.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TC-OPP-050 (CR-205): 낙찰 업체 이름 칸의 자리표시 값은 업체 이름이 아니다(BIZ-151).
 */
class AwardInfoTest {

    private static final List<String> PLACEHOLDERS = List.of("See Description");

    @Test
    @DisplayName("TC-OPP-050 낙찰업체_자리표시대소문자공백_비움")
    void 낙찰업체_자리표시대소문자공백_비움() {
        AwardInfo info = AwardInfo.from(Map.of("awardee", Map.of("name", "  see description "), "amount", "100"),
                PLACEHOLDERS);

        assertThat(info.awardeeName()).isNull();
    }

    @Test
    @DisplayName("자리표시가 아닌 업체 이름은 그대로 둔다")
    void 낙찰업체_실제이름_그대로() {
        AwardInfo info = AwardInfo.from(Map.of("awardee", Map.of("name", "LK CONSTRUCTION CO., LTD."), "amount", "100"),
                PLACEHOLDERS);

        assertThat(info).extracting(AwardInfo::awardeeName, AwardInfo::amountUsd)
                .containsExactly("LK CONSTRUCTION CO., LTD.", new BigDecimal("100.00"));
    }
}
