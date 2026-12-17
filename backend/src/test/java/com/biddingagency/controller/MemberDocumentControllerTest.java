package com.biddingagency.controller;

import com.biddingagency.TestHelper;
import com.biddingagency.controller.MemberDocumentController.VaultResponse;
import com.biddingagency.domain.member.entity.DocumentCategory;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.service.DocumentExpiryService;
import com.biddingagency.domain.member.service.MemberDocumentService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;

/**
 * 고객 서류함의 여는 형식과 원본 응답 (CR-230, BIZ-173, T3-5 TC-MEM-030~031)
 */
@ExtendWith(MockitoExtension.class)
class MemberDocumentControllerTest {

    @Mock private MemberDocumentService service;
    @Mock private DocumentExpiryService documentExpiryService;

    @InjectMocks
    private MemberDocumentController controller;

    private final Member customer = TestHelper.withId(Member.builder().email("customer@example.com")
            .passwordHash("hash").role(Member.Role.CUSTOMER).build());
    private final CustomUserDetails login = new CustomUserDetails(customer, List.of());

    private MemberDocument uploaded(DocumentCategory category, String fileName) {
        return TestHelper.withId(MemberDocument.builder().memberId(customer.getId()).category(category)
                .displayName(fileName).fileName(fileName).fileSize(3L).contentType("application/pdf")
                .storageUrl("member-docs/" + fileName).build());
    }

    @Test
    @DisplayName("TC-MEM-030 서류함조회_여는형식은확장자로만정함")
    void 서류함조회_여는형식은확장자로만정함() {
        given(service.list(customer.getId())).willReturn(List.of(
                uploaded(DocumentCategory.BUSINESS_REGISTRATION, "reg.pdf"),
                uploaded(DocumentCategory.OTHER, "a.JPG"),
                uploaded(DocumentCategory.OTHER, "a.png"),
                uploaded(DocumentCategory.OTHER, "a.pptx"),
                uploaded(DocumentCategory.OTHER, "a.html"),
                uploaded(DocumentCategory.OTHER, "a")));

        VaultResponse vault = controller.vault(login).getBody();

        List<String> viewAs = new ArrayList<>();
        viewAs.add(vault.fixedSlots().get(0).files().get(0).document().viewAs());
        vault.others().forEach(d -> viewAs.add(d.viewAs()));
        assertThat(viewAs).containsExactly("application/pdf", "image/jpeg", "image/png", null, null, null);
    }

    @Test
    @DisplayName("TC-MEM-031 내서류원본응답_항상내려받기머리")
    void 내서류원본응답_항상내려받기머리() throws IOException {
        UUID documentId = UUID.randomUUID();
        given(service.openOwn(customer.getId(), documentId)).willReturn(
                new MemberDocumentService.Download("회사 소개.html", 3, new ByteArrayInputStream(new byte[]{1, 2, 3})));
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.download(documentId, login, response);

        ContentDisposition disposition = ContentDisposition.parse(response.getHeader(HttpHeaders.CONTENT_DISPOSITION));
        assertThat(tuple(response.getContentType(), disposition.isAttachment(), disposition.getFilename(),
                response.getHeader("X-Content-Type-Options"), response.getHeader(HttpHeaders.CACHE_CONTROL),
                response.getContentAsByteArray().length))
                .isEqualTo(tuple("application/octet-stream", true, "회사 소개.html", "nosniff", "no-store", 3));
    }
}
