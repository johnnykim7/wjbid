package com.biddingagency.controller.admin;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.collection.repository.CollectorRunRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.samkey.service.SamApiKeyService;
import com.biddingagency.integration.samgov.scheduler.OpportunityCollectionScheduler;
import com.biddingagency.security.CustomUserDetails;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.then;

/**
 * TC-SAMKEY-024 (CR-203). 고객 토큰 403 은 메서드 보안이 막으므로 여기서는 관리자 전용 표시를 보고,
 * 실제 403 은 로컬 서버에 고객 토큰으로 GET, PUT 을 보내 확인한다.
 */
@ExtendWith(MockitoExtension.class)
class OpportunityCollectionControllerSamKeyTest {

    @Mock
    private OpportunityCollectionScheduler collectionScheduler;
    @Mock
    private CollectorRunRepository collectorRunRepository;
    @Mock
    private SamApiKeyService samApiKeyService;
    @InjectMocks
    private OpportunityCollectionController controller;

    // TC-SAMKEY-024
    @Test
    @DisplayName("키조회저장_관리자만")
    void 키조회저장_관리자만() {
        PreAuthorize guard = OpportunityCollectionController.class.getAnnotation(PreAuthorize.class);

        assertThat(guard).isNotNull();
        assertThat(guard.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    @DisplayName("키저장_로그인한관리자로등록")
    void 키저장_로그인한관리자로등록() {
        UUID adminId = UUID.randomUUID();
        Member admin = TestHelper.withId(Member.builder().email("admin@test.com").passwordHash("hash")
                .role(Member.Role.ADMIN).build(), adminId);

        controller.replaceSamKey(new OpportunityCollectionController.SamKeyReplaceRequest("SAM-x"),
                new CustomUserDetails(admin, List.of()));

        then(samApiKeyService).should().replace("SAM-x", adminId);
    }

    @Test
    @DisplayName("키저장요청_문자열에키전체값없음")
    void 키저장요청_문자열에키전체값없음() {
        String key = "SAM-0a1b2c3d-4e5f-6a7b-8c9d-0e1f2a3b4c5d";

        assertThat(new OpportunityCollectionController.SamKeyReplaceRequest(key).toString())
                .doesNotContain(key.substring(12));
    }
}
