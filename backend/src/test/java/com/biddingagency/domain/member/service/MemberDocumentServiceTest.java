package com.biddingagency.domain.member.service;

import com.biddingagency.TestHelper;
import com.biddingagency.controller.MemberDocumentController;
import com.biddingagency.controller.MemberDocumentController.FixedSlot;
import com.biddingagency.domain.member.MembershipError;
import com.biddingagency.domain.member.MembershipException;
import com.biddingagency.domain.member.entity.DocumentCategory;
import com.biddingagency.domain.member.entity.DocumentLanguage;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.repository.MemberDocumentRepository;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.service.MemberDocumentService.AdminLine;
import com.biddingagency.domain.member.service.MemberDocumentService.Download;
import com.biddingagency.integration.storage.StorageService;
import com.biddingagency.security.CustomUserDetails;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/**
 * 서류함 고정 칸과 국문·영문 칸 (CR-147, BIZ-065, BIZ-066, T3-5 TC-DOC-201~209),
 * 관리자 회원 상세의 서류 목록과 원본 (CR-227, BIZ-173, T3-5 TC-MEM-021~026),
 * 고객 본인의 서류 원본 (CR-230, BIZ-173, T3-5 TC-MEM-028~029)
 */
@ExtendWith(MockitoExtension.class)
class MemberDocumentServiceTest {

    @Mock private MemberDocumentRepository repository;
    @Mock private MemberRepository memberRepository;
    @Mock private StorageService storageService;

    @InjectMocks
    private MemberDocumentService service;

    private final UUID owner = UUID.randomUUID();

    private static MockMultipartFile file(String name) {
        return new MockMultipartFile("file", name, "application/pdf", new byte[]{1, 2, 3});
    }

    private MemberDocument stored(DocumentCategory category, DocumentLanguage language) {
        return TestHelper.withId(MemberDocument.builder().memberId(owner).category(category).language(language)
                .fileName(category.name() + "-" + language + ".pdf").storageUrl("old").build());
    }

    private void newUpload() {
        given(storageService.store(anyString(), any())).willReturn("url");
        given(repository.save(any(MemberDocument.class))).willAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("TC-DOC-201 국문·영문 칸에 국문으로 올리면 국문 파일로 저장하고 제목에 국문을 붙인다")
    void 국문영문칸국문_올리기_국문으로저장() {
        newUpload();
        given(repository.findFirstByMemberIdAndCategoryAndLanguage(owner,
                DocumentCategory.BUSINESS_REGISTRATION_CERTIFICATE, DocumentLanguage.KO)).willReturn(Optional.empty());

        MemberDocument d = service.upload(owner, DocumentCategory.BUSINESS_REGISTRATION_CERTIFICATE, DocumentLanguage.KO,
                null, null, file("ko.pdf"), MemberDocumentService.ExpiryChange.KEEP);

        assertThat(tuple(d.getLanguage(), d.getDisplayName())).isEqualTo(tuple(DocumentLanguage.KO, "사업자등록증명원(국문)"));
    }

    @Test
    @DisplayName("TC-DOC-202 같은 언어로 다시 올리면 그 언어 서류의 파일만 바꾼다")
    void 같은언어다시올림_올리기_그언어파일만교체() {
        MemberDocument ko = stored(DocumentCategory.COMPANY_PROFILE, DocumentLanguage.KO);
        given(repository.findFirstByMemberIdAndCategoryAndLanguage(owner, DocumentCategory.COMPANY_PROFILE,
                DocumentLanguage.KO)).willReturn(Optional.of(ko));
        given(repository.findById(ko.getId())).willReturn(Optional.of(ko));
        given(storageService.store(anyString(), any())).willReturn("url");

        MemberDocument d = service.upload(owner, DocumentCategory.COMPANY_PROFILE, DocumentLanguage.KO,
                null, null, file("new.pdf"), MemberDocumentService.ExpiryChange.KEEP);

        assertThat(tuple(d, d.getFileName(), d.getLanguage())).isEqualTo(tuple(ko, "new.pdf", DocumentLanguage.KO));
    }

    @Test
    @DisplayName("TC-DOC-203 국문·영문 칸에 언어 없이 올리면 400")
    void 국문영문칸언어없음_올리기_400() {
        ResponseStatusException e = catchThrowableOfType(() -> service.upload(owner, DocumentCategory.COMPANY_PROFILE,
                null, null, null, file("a.pdf"), MemberDocumentService.ExpiryChange.KEEP), ResponseStatusException.class);

        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("TC-DOC-204 국문·영문 칸이 아니면 보낸 언어를 두지 않는다")
    void 다른칸언어보냄_올리기_언어무시() {
        newUpload();
        given(repository.findFirstByMemberIdAndCategory(owner, DocumentCategory.BUSINESS_REGISTRATION))
                .willReturn(Optional.empty());

        MemberDocument d = service.upload(owner, DocumentCategory.BUSINESS_REGISTRATION, DocumentLanguage.EN,
                null, null, file("biz.pdf"), MemberDocumentService.ExpiryChange.KEEP);

        assertThat(tuple(d.getLanguage(), d.getDisplayName())).isEqualTo(tuple(null, "사업자등록증"));
    }

    @Test
    @DisplayName("TC-DOC-205 국문·영문 칸에서 한 건을 고르면 영문이 먼저다")
    void 영문있음_서류함에서고르기_영문() {
        MemberDocument en = stored(DocumentCategory.BUSINESS_REGISTRATION_CERTIFICATE, DocumentLanguage.EN);
        given(repository.findFirstByMemberIdAndCategoryAndLanguage(owner,
                DocumentCategory.BUSINESS_REGISTRATION_CERTIFICATE, DocumentLanguage.EN)).willReturn(Optional.of(en));

        assertThat(service.findFixed(owner, DocumentCategory.BUSINESS_REGISTRATION_CERTIFICATE)).isEqualTo(en);
    }

    @Test
    @DisplayName("TC-DOC-206 국문·영문 칸에 영문이 없으면 국문을 고른다")
    void 영문없음_서류함에서고르기_국문() {
        MemberDocument ko = stored(DocumentCategory.COMPANY_PROFILE, DocumentLanguage.KO);
        given(repository.findFirstByMemberIdAndCategoryAndLanguage(owner, DocumentCategory.COMPANY_PROFILE,
                DocumentLanguage.EN)).willReturn(Optional.empty());
        given(repository.findFirstByMemberIdAndCategoryAndLanguage(owner, DocumentCategory.COMPANY_PROFILE,
                DocumentLanguage.KO)).willReturn(Optional.of(ko));

        assertThat(service.findFixed(owner, DocumentCategory.COMPANY_PROFILE)).isEqualTo(ko);
    }

    @Test
    @DisplayName("TC-DOC-207 사업자등록증명원 글은 사업자등록증이 아니라 사업자등록증명원 칸으로 맞춘다")
    void 사업자등록증명원글_분류찾기_증명원() {
        assertThat(DocumentCategory.matchByText("사업자등록증명원 사본"))
                .isEqualTo(DocumentCategory.BUSINESS_REGISTRATION_CERTIFICATE);
    }

    @Test
    @DisplayName("TC-DOC-208 사업자등록증 글은 사업자등록증 칸으로 맞춘다")
    void 사업자등록증글_분류찾기_사업자등록증() {
        assertThat(DocumentCategory.matchByText("사업자등록증")).isEqualTo(DocumentCategory.BUSINESS_REGISTRATION);
    }

    @Test
    @DisplayName("TC-DOC-209 서류함 조회는 고정 칸 다섯을 내고 국문·영문 칸은 국문, 영문 두 줄이다")
    void 서류함조회_고정칸_국문영문두줄() {
        MemberDocument ko = stored(DocumentCategory.COMPANY_PROFILE, DocumentLanguage.KO);
        MemberDocumentService docs = org.mockito.Mockito.mock(MemberDocumentService.class);
        given(docs.list(owner)).willReturn(List.of(ko));
        Member member = TestHelper.withId(Member.builder().email("t@t.com").passwordHash("h").companyName("Co").build(), owner);
        MemberDocumentController controller = new MemberDocumentController(docs, null);

        List<FixedSlot> slots = controller.vault(new CustomUserDetails(member, List.of())).getBody().fixedSlots();

        assertThat(slots).extracting(FixedSlot::category, s -> s.files().stream()
                        .map(f -> tuple(f.language(), f.document() == null ? null : f.document().id())).toList())
                .containsExactly(
                        tuple("BUSINESS_REGISTRATION", List.of(tuple(null, null))),
                        tuple("BUSINESS_REGISTRATION_CERTIFICATE", List.of(tuple("KO", null), tuple("EN", null))),
                        tuple("COMPANY_PROFILE", List.of(tuple("KO", ko.getId().toString()), tuple("EN", null))),
                        tuple("FINANCIAL_STATEMENT", List.of(tuple(null, null))),
                        tuple("LICENSE", List.of(tuple(null, null))));
    }

    private MemberDocument uploaded(DocumentCategory category, DocumentLanguage language, String title,
                                    String fileName, LocalDateTime createdAt) {
        MemberDocument d = TestHelper.withId(MemberDocument.builder().memberId(owner).category(category)
                .language(language).displayName(title).fileName(fileName).fileSize(3L)
                .contentType("application/pdf").storageUrl("member-docs/" + fileName).build());
        ReflectionTestUtils.setField(d, "createdAt", createdAt);
        return d;
    }

    private static MembershipError errorOf(ThrowingCallable call) {
        return catchThrowableOfType(call, MembershipException.class).getError();
    }

    @Test
    @DisplayName("TC-MEM-021 서류목록_고정일곱줄다음기타_고객화면차례")
    void 서류목록_고정일곱줄다음기타_고객화면차례() {
        given(memberRepository.existsById(owner)).willReturn(true);
        given(repository.findByMemberIdOrderByCreatedAtDesc(owner)).willReturn(List.of(
                uploaded(DocumentCategory.OTHER, null, "품질 인증서", "iso.pdf", LocalDateTime.of(2026, 12, 3, 9, 0)),
                uploaded(DocumentCategory.COMPANY_PROFILE, DocumentLanguage.EN, "지명원·회사소개 PPT(영문)", "en.pptx",
                        LocalDateTime.of(2026, 12, 2, 9, 0)),
                uploaded(DocumentCategory.OTHER, null, "안전 교육 수료증", "safety.pdf", LocalDateTime.of(2026, 12, 1, 9, 0)),
                uploaded(DocumentCategory.BUSINESS_REGISTRATION, null, "사업자등록증", "reg.pdf",
                        LocalDateTime.of(2026, 11, 30, 23, 59))));

        assertThat(service.listForAdmin(owner))
                .extracting(AdminLine::title, AdminLine::fileName, AdminLine::registeredOn)
                .containsExactly(
                        tuple("사업자등록증", "reg.pdf", LocalDate.of(2026, 11, 30)),
                        tuple("사업자등록증명원(국문)", null, null),
                        tuple("사업자등록증명원(영문)", null, null),
                        tuple("지명원·회사소개 PPT(국문)", null, null),
                        tuple("지명원·회사소개 PPT(영문)", "en.pptx", LocalDate.of(2026, 12, 2)),
                        tuple("재무제표", null, null),
                        tuple("인허가증", null, null),
                        tuple("품질 인증서", "iso.pdf", LocalDate.of(2026, 12, 3)),
                        tuple("안전 교육 수료증", "safety.pdf", LocalDate.of(2026, 12, 1)));
    }

    @Test
    @DisplayName("TC-MEM-022 서류목록_안올린고정칸_서류번호없음")
    void 서류목록_안올린고정칸_서류번호없음() {
        given(memberRepository.existsById(owner)).willReturn(true);
        given(repository.findByMemberIdOrderByCreatedAtDesc(owner)).willReturn(List.of());

        assertThat(service.listForAdmin(owner)).hasSize(7)
                .allSatisfy(line -> assertThat(line)
                        .extracting(AdminLine::documentId, AdminLine::fileName, AdminLine::fileSize,
                                AdminLine::registeredOn, AdminLine::viewAs)
                        .containsOnlyNulls());
    }

    @Test
    @DisplayName("TC-MEM-023 서류목록과원본_없는회원_MEMBER_NOT_FOUND")
    void 서류목록과원본_없는회원_MEMBER_NOT_FOUND() {
        given(memberRepository.existsById(owner)).willReturn(false);

        assertThat(List.of(errorOf(() -> service.listForAdmin(owner)),
                errorOf(() -> service.openForAdmin(owner, UUID.randomUUID(), UUID.randomUUID()))))
                .containsOnly(MembershipError.MEMBER_NOT_FOUND);
    }

    @Test
    @DisplayName("TC-MEM-024 여는형식_확장자로만정함")
    void 여는형식_확장자로만정함() {
        given(memberRepository.existsById(owner)).willReturn(true);
        given(repository.findByMemberIdOrderByCreatedAtDesc(owner)).willReturn(
                Stream.of("a.pdf", "a.JPG", "a.jpeg", "a.png", "a.pptx", "a.html", "a.svg", "a")
                        .map(name -> uploaded(DocumentCategory.OTHER, null, name, name, LocalDateTime.of(2026, 12, 1, 9, 0)))
                        .toList());

        assertThat(service.listForAdmin(owner)).filteredOn(line -> line.category() == DocumentCategory.OTHER)
                .extracting(AdminLine::viewAs)
                .containsExactly("application/pdf", "image/jpeg", "image/jpeg", "image/png", null, null, null, null);
    }

    @Test
    @DisplayName("TC-MEM-025 원본_그회원서류_파일이름과내용")
    void 원본_그회원서류_파일이름과내용() throws IOException {
        MemberDocument doc = uploaded(DocumentCategory.BUSINESS_REGISTRATION, null, "사업자등록증", "사업자등록증.pdf",
                LocalDateTime.of(2026, 12, 1, 9, 0));
        given(memberRepository.existsById(owner)).willReturn(true);
        given(repository.findById(doc.getId())).willReturn(Optional.of(doc));
        given(storageService.open(doc.getStorageUrl())).willReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));

        Download download = service.openForAdmin(owner, doc.getId(), UUID.randomUUID());

        assertThat(tuple(download.fileName(), download.sizeBytes(), List.of(1, 2, 3)))
                .isEqualTo(tuple("사업자등록증.pdf", 3L, List.of(download.content().read(), download.content().read(),
                        download.content().read())));
    }

    @Test
    @DisplayName("TC-MEM-026 원본_다른회원서류와저장본없음_찾을수없음")
    void 원본_다른회원서류와저장본없음_찾을수없음() {
        UUID other = UUID.randomUUID();
        MemberDocument doc = uploaded(DocumentCategory.BUSINESS_REGISTRATION, null, "사업자등록증", "reg.pdf",
                LocalDateTime.of(2026, 12, 1, 9, 0));
        given(memberRepository.existsById(any(UUID.class))).willReturn(true);
        given(repository.findById(doc.getId())).willReturn(Optional.of(doc));

        MembershipError otherMember = errorOf(() -> service.openForAdmin(other, doc.getId(), UUID.randomUUID()));
        then(storageService).should(never()).open(anyString());
        given(storageService.open(doc.getStorageUrl()))
                .willThrow(new UncheckedIOException("파일 열기 실패", new IOException()));
        MembershipError missingFile = errorOf(() -> service.openForAdmin(owner, doc.getId(), UUID.randomUUID()));

        assertThat(List.of(otherMember, missingFile)).containsOnly(MembershipError.MEMBER_DOCUMENT_NOT_FOUND);
    }

    @Test
    @DisplayName("TC-MEM-028 내서류원본_파일이름과내용")
    void 내서류원본_파일이름과내용() throws IOException {
        MemberDocument doc = uploaded(DocumentCategory.COMPANY_PROFILE, DocumentLanguage.KO, "지명원·회사소개 PPT(국문)",
                "회사소개.pptx", LocalDateTime.of(2026, 12, 1, 9, 0));
        given(repository.findById(doc.getId())).willReturn(Optional.of(doc));
        given(storageService.open(doc.getStorageUrl())).willReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));

        Download download = service.openOwn(owner, doc.getId());

        assertThat(tuple(download.fileName(), download.sizeBytes(), download.content().readAllBytes()))
                .isEqualTo(tuple("회사소개.pptx", 3L, new byte[]{1, 2, 3}));
    }

    @Test
    @DisplayName("TC-MEM-029 내서류원본_남의서류와저장본없음_찾을수없음")
    void 내서류원본_남의서류와저장본없음_찾을수없음() {
        MemberDocument doc = uploaded(DocumentCategory.BUSINESS_REGISTRATION, null, "사업자등록증", "reg.pdf",
                LocalDateTime.of(2026, 12, 1, 9, 0));
        given(repository.findById(doc.getId())).willReturn(Optional.of(doc));

        MembershipError notOwner = errorOf(() -> service.openOwn(UUID.randomUUID(), doc.getId()));
        then(storageService).should(never()).open(anyString());
        given(storageService.open(doc.getStorageUrl()))
                .willThrow(new UncheckedIOException("파일 열기 실패", new IOException()));
        MembershipError missingFile = errorOf(() -> service.openOwn(owner, doc.getId()));

        assertThat(List.of(notOwner, missingFile)).containsOnly(MembershipError.MEMBER_DOCUMENT_NOT_FOUND);
    }
}
