package com.biddingagency.controller.admin;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.service.MemberDocumentService;
import com.biddingagency.domain.member.service.MemberService;
import com.biddingagency.domain.member.service.MembershipService;
import com.biddingagency.security.CustomUserDetails;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;

/**
 * 관리자 회원 서류 원본 응답 (CR-227, BIZ-173, T3-5 TC-MEM-027)
 */
@ExtendWith(MockitoExtension.class)
class MemberAdminControllerTest {

    @Mock private MemberRepository memberRepository;
    @Mock private MemberService memberService;
    @Mock private MembershipService membershipService;
    @Mock private AdminGradeRepository adminGradeRepository;
    @Mock private MemberDocumentService memberDocumentService;

    @InjectMocks
    private MemberAdminController controller;

    @Test
    @DisplayName("TC-MEM-027 원본응답_항상내려받기머리")
    void 원본응답_항상내려받기머리() throws IOException {
        UUID memberId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        Member admin = TestHelper.withId(Member.builder().email("admin@test.com").passwordHash("hash")
                .role(Member.Role.ADMIN).build());
        given(memberDocumentService.openForAdmin(memberId, documentId, admin.getId())).willReturn(
                new MemberDocumentService.Download("회사 소개.html", 3, new ByteArrayInputStream(new byte[]{1, 2, 3})));
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.downloadDocument(memberId, documentId, new CustomUserDetails(admin, List.of()), response);

        ContentDisposition disposition = ContentDisposition.parse(response.getHeader(HttpHeaders.CONTENT_DISPOSITION));
        assertThat(tuple(response.getContentType(), disposition.isAttachment(), disposition.getFilename(),
                response.getHeader("X-Content-Type-Options"), response.getHeader(HttpHeaders.CACHE_CONTROL),
                response.getContentAsByteArray().length))
                .isEqualTo(tuple("application/octet-stream", true, "회사 소개.html", "nosniff", "no-store", 3));
    }
}
