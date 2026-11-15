package com.biddingagency.integration.samgov.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TC-OPP-033 ~ 040, 051, 052 (CR-205): 수행 장소가 한국인지 본다(BIZ-149).
 */
class KoreaPlaceMatcherTest {

    private final KoreaPlaceMatcher matcher = KoreaPlaceMatcher.of(List.of("Korea", "Osan", "Camp Henry"));

    @Test
    @DisplayName("TC-OPP-033 한국수행판정_나라코드KOR_받음")
    void 한국수행판정_나라코드KOR_받음() {
        assertThat(matcher.matches(Map.of("country", Map.of("code", "KOR", "name", "KOREA, SOUTH")))).isTrue();
    }

    @Test
    @DisplayName("TC-OPP-034 한국수행판정_주소에SouthKorea_받음")
    void 한국수행판정_주소에SouthKorea_받음() {
        assertThat(matcher.matches(Map.of("streetAddress", "South Korea. See attached PWS", "zip", ""))).isTrue();
    }

    @Test
    @DisplayName("TC-OPP-035 한국수행판정_주소에한국지명_받음")
    void 한국수행판정_주소에한국지명_받음() {
        assertThat(matcher.matches(Map.of("streetAddress", "Osan Air Base", "zip", ""))).isTrue();
    }

    @Test
    @DisplayName("TC-OPP-036 한국수행판정_도시이름에한국낱말_받음")
    void 한국수행판정_도시이름에한국낱말_받음() {
        assertThat(matcher.matches(Map.of("city", Map.of("name", "Pyeongtaek, Korea")))).isTrue();
    }

    @Test
    @DisplayName("TC-OPP-037 한국수행판정_제목에만Korea_안받음")
    void 한국수행판정_제목에만Korea_안받음() {
        // 제목 "Korean War Memorial Maintenance" 는 판정에 들어가지 않는다. 수행 장소만 본다
        assertThat(matcher.matches(Map.of("state", Map.of("code", "DC")))).isFalse();
    }

    @Test
    @DisplayName("TC-OPP-038 한국수행판정_낱말단위_Koreatown안받음")
    void 한국수행판정_낱말단위_Koreatown안받음() {
        assertThat(matcher.matches(Map.of("streetAddress", "Koreatown, Los Angeles"))).isFalse();
    }

    @Test
    @DisplayName("TC-OPP-039 한국수행판정_수행장소없음_안받음")
    void 한국수행판정_수행장소없음_안받음() {
        assertThat(matcher.matches(null)).isFalse();
    }

    @Test
    @DisplayName("TC-OPP-040 한국수행판정_대소문자무시_받음")
    void 한국수행판정_대소문자무시_받음() {
        assertThat(matcher.matches(Map.of("streetAddress", "SOUTH KOREA"))).isTrue();
    }

    @Test
    @DisplayName("TC-OPP-051 한국수행판정_나라코드다른나라_주소에Korea있어도안받음")
    void 한국수행판정_나라코드다른나라_주소에Korea있어도안받음() {
        assertThat(matcher.matches(Map.of("country", Map.of("code", "USA"),
                "streetAddress", "1 Korea Plaza, Washington DC"))).isFalse();
    }

    @Test
    @DisplayName("TC-OPP-052 한국수행판정_기지흔한이름주소_안받음")
    void 한국수행판정_기지흔한이름주소_안받음() {
        // 기지 목록의 찾을 낱말 HENRY 는 쓰지 않는다. 한국 지명에는 Camp Henry 로 들어 있다
        assertThat(matcher.matches(Map.of("streetAddress", "Fort Henry Road, Dover TN"))).isFalse();
    }
}
