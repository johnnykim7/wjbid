package com.biddingagency.domain.inquiry.service;

import com.biddingagency.domain.inquiry.entity.Inquiry;
import com.biddingagency.domain.inquiry.entity.InquiryAttachment;
import com.biddingagency.domain.inquiry.entity.InquiryStatus;
import com.biddingagency.domain.inquiry.entity.InquiryType;
import com.biddingagency.domain.inquiry.exception.InquiryAttachmentError;
import com.biddingagency.domain.inquiry.exception.InquiryAttachmentException;
import com.biddingagency.domain.inquiry.repository.InquiryAttachmentRepository;
import com.biddingagency.domain.inquiry.repository.InquiryRepository;
import com.biddingagency.domain.inquiry.repository.InquiryTypeRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.notification.repository.NotificationLogRepository;
import com.biddingagency.domain.notification.service.NotificationService;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.dto.InquiryResponses;
import com.biddingagency.dto.InquirySubmitRequest;
import com.biddingagency.integration.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;

/**
 * CR-202 1:1 문의 파일 붙이기 (TC-INQ-015~025). 문의 접수와 함께 돌려 모두 받거나 모두 거부하는지 본다.
 */
@ExtendWith(MockitoExtension.class)
class InquiryAttachmentServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T02:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final int MB = 1024 * 1024;

    @Mock private InquiryRepository inquiryRepository;
    @Mock private InquiryTypeRepository inquiryTypeRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private NotificationService notificationService;
    @Mock private NotificationLogRepository notificationLogRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private InquiryAttachmentRepository attachmentRepository;
    @Mock private SystemSettingService settings;
    @Mock private StorageService storageService;

    private InquiryAttachmentPolicy policy;
    private InquiryService inquiryService;

    @BeforeEach
    void setUp() {
        MultipartProperties multipart = new MultipartProperties();
        multipart.setMaxFileSize(DataSize.ofMegabytes(50));
        policy = new InquiryAttachmentPolicy(settings, multipart);
        InquiryAttachmentService attachmentService = new InquiryAttachmentService(attachmentRepository, policy, storageService);
        inquiryService = new InquiryService(inquiryRepository, inquiryTypeRepository, memberRepository,
                notificationService, notificationLogRepository, eventPublisher, attachmentService, CLOCK);
    }

    private InquirySubmitRequest request() {
        InquirySubmitRequest r = new InquirySubmitRequest();
        r.setTypeCode("SERVICE");
        r.setTitle("서류 보냅니다");
        r.setContent("사업자등록증을 붙입니다");
        r.setName("홍길동");
        r.setEmail("user@example.com");
        return r;
    }

    private void givenType() {
        given(inquiryTypeRepository.findById("SERVICE"))
                .willReturn(Optional.of(new InquiryType("SERVICE", "서비스 이용 문의", 1, true)));
    }

    private void givenInquirySaved() {
        given(inquiryRepository.save(any(Inquiry.class))).willAnswer(inv -> {
            Inquiry i = inv.getArgument(0);
            ReflectionTestUtils.setField(i, "id", UUID.randomUUID());
            ReflectionTestUtils.setField(i, "createdAt", LocalDateTime.now(CLOCK));
            return i;
        });
    }

    private Member member() {
        Member m = Member.builder().email("user@example.com").companyName("우진").build();
        ReflectionTestUtils.setField(m, "id", UUID.randomUUID());
        return m;
    }

    private static MultipartFile file(String name, int size) {
        return new MockMultipartFile("files", name, "application/octet-stream", new byte[size]);
    }

    private InquiryAttachmentError errorOf(Throwable t) {
        return ((InquiryAttachmentException) t).getError();
    }

    @Test
    @DisplayName("TC-INQ-015 로그인 고객이 파일 두 개를 붙이면 문의와 붙은 파일 두 줄이 저장된다")
    void 로그인회원_파일붙여문의등록_문의와파일저장됨() {
        givenType();
        givenInquirySaved();
        given(storageService.store(eq("inquiry-attachments"), eq("data.bin"), any(InputStream.class))).willReturn("p1", "p2");

        inquiryService.submit(request(), member(), List.of(file("등록증.pdf", 3), file("사진.png", 4)));

        ArgumentCaptor<InquiryAttachment> rows = ArgumentCaptor.forClass(InquiryAttachment.class);
        then(attachmentRepository).should(times(2)).save(rows.capture());
        assertThat(rows.getAllValues())
                .extracting(InquiryAttachment::getFileName, InquiryAttachment::getSizeBytes, InquiryAttachment::getStoragePath)
                .containsExactly(tuple("등록증.pdf", 3L, "p1"), tuple("사진.png", 4L, "p2"));
    }

    @Test
    @DisplayName("TC-INQ-016 로그인하지 않고 파일을 붙이면 문의째 거부하고 아무것도 저장하지 않는다")
    void 비로그인_파일붙여문의등록_거부되고저장없음() {
        givenType();

        Throwable thrown = catchThrowable(() -> inquiryService.submit(request(), null, List.of(file("a.pdf", 3))));

        assertThat(errorOf(thrown)).isEqualTo(InquiryAttachmentError.LOGIN_REQUIRED);
        then(inquiryRepository).should(never()).save(any());
        then(storageService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("TC-INQ-017 붙일 수 있는 수를 넘으면 거부한다")
    void 상한넘는파일수_문의등록_거부됨() {
        givenType();
        List<MultipartFile> six = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            six.add(file("f" + i + ".pdf", 1));
        }

        Throwable thrown = catchThrowable(() -> inquiryService.submit(request(), member(), six));

        assertThat(errorOf(thrown)).isEqualTo(InquiryAttachmentError.TOO_MANY);
        then(inquiryRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-INQ-018 파일 하나가 파일당 상한을 넘으면 거부한다")
    void 파일당상한넘는파일_문의등록_거부됨() {
        givenType();

        Throwable thrown = catchThrowable(() -> inquiryService.submit(request(), member(),
                List.of(file("작은.pdf", 1), file("큰.pdf", 10 * MB + 1))));

        assertThat(errorOf(thrown)).isEqualTo(InquiryAttachmentError.TOO_LARGE);
        then(storageService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("TC-INQ-019 받지 않는 확장자는 대소문자와 상관없이 거부한다")
    void 받지않는확장자_문의등록_거부됨() {
        givenType();

        Throwable thrown = catchThrowable(() -> inquiryService.submit(request(), member(), List.of(file("run.EXE", 3))));

        assertThat(errorOf(thrown)).isEqualTo(InquiryAttachmentError.BLOCKED);
        then(inquiryRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-INQ-020 빈 파일은 거부한다")
    void 빈파일_문의등록_거부됨() {
        givenType();

        Throwable thrown = catchThrowable(() -> inquiryService.submit(request(), member(), List.of(file("빈.pdf", 0))));

        assertThat(errorOf(thrown)).isEqualTo(InquiryAttachmentError.EMPTY);
        then(inquiryRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-INQ-021 경로가 섞인 파일 이름은 이름만 남긴다")
    void 경로섞인파일이름_문의등록_이름만남김() {
        givenType();
        givenInquirySaved();
        given(storageService.store(any(), any(), any(InputStream.class))).willReturn("p1");

        inquiryService.submit(request(), member(), List.of(file("../../a/보고서.pdf", 3)));

        ArgumentCaptor<InquiryAttachment> row = ArgumentCaptor.forClass(InquiryAttachment.class);
        then(attachmentRepository).should().save(row.capture());
        assertThat(row.getValue().getFileName()).isEqualTo("보고서.pdf");
    }

    @Test
    @DisplayName("TC-INQ-022 두 번째 파일 저장에 실패하면 앞서 저장한 파일을 지우고 오류를 낸다")
    void 두번째파일저장실패_문의등록_앞서저장한파일지우고오류() {
        givenType();
        givenInquirySaved();
        given(storageService.store(any(), any(), any(InputStream.class)))
                .willReturn("p1")
                .willThrow(new UncheckedIOException("디스크 가득", new java.io.IOException()));

        Throwable thrown = catchThrowable(() -> inquiryService.submit(request(), member(),
                List.of(file("a.pdf", 3), file("b.pdf", 3))));

        assertThat(thrown).isInstanceOf(UncheckedIOException.class);
        then(storageService).should().delete("p1");
        then(eventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("TC-INQ-023 붙은 파일이 있는 문의 상세는 파일 목록을 올린 순서로 준다")
    void 붙은파일있는문의_상세_파일목록포함() {
        UUID id = UUID.randomUUID();
        Inquiry inquiry = Inquiry.builder().typeCode("SERVICE").title("제목").content("내용")
                .name("홍길동").email("user@example.com").status(InquiryStatus.RECEIVED).build();
        ReflectionTestUtils.setField(inquiry, "id", id);
        ReflectionTestUtils.setField(inquiry, "createdAt", LocalDateTime.now(CLOCK));
        given(inquiryRepository.findById(id)).willReturn(Optional.of(inquiry));
        given(inquiryTypeRepository.findById("SERVICE"))
                .willReturn(Optional.of(new InquiryType("SERVICE", "서비스 이용 문의", 1, true)));
        given(attachmentRepository.findByInquiryIdOrderByCreatedAtAsc(id))
                .willReturn(List.of(row(id, "첫째.pdf", 10), row(id, "둘째.png", 20)));

        InquiryResponses.Detail detail = inquiryService.detail(id);

        assertThat(detail.attachments())
                .extracting(InquiryResponses.Attachment::fileName, InquiryResponses.Attachment::sizeBytes)
                .containsExactly(tuple("첫째.pdf", 10L), tuple("둘째.png", 20L));
    }

    @Test
    @DisplayName("TC-INQ-024 다른 문의에 붙은 파일을 받으려 하면 찾을 수 없음으로 답한다")
    void 다른문의의파일_내려받기_찾을수없음() {
        UUID inquiryA = UUID.randomUUID();
        UUID attachmentOfB = UUID.randomUUID();
        given(attachmentRepository.findByIdAndInquiryId(attachmentOfB, inquiryA)).willReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> inquiryService.openAttachment(inquiryA, attachmentOfB));

        assertThat(errorOf(thrown)).isEqualTo(InquiryAttachmentError.NOT_FOUND);
        then(storageService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("TC-INQ-025 범위 밖 설정값은 기본값과 서버 한 파일 상한으로 줄인다")
    void 범위밖설정값_파일붙이기제한_기본값과상한으로줄임() {
        given(settings.findLong(SettingKey.INQUIRY_ATTACHMENT_MAX_FILES)).willReturn(Optional.of(0L));
        given(settings.findLong(SettingKey.INQUIRY_ATTACHMENT_MAX_MB)).willReturn(Optional.of(80L));

        InquiryResponses.AttachmentRules rules = inquiryService.attachmentRules();

        assertThat(rules).extracting(InquiryResponses.AttachmentRules::maxFiles, InquiryResponses.AttachmentRules::maxMb)
                .containsExactly(5, 50L);
    }

    private static InquiryAttachment row(UUID inquiryId, String name, long size) {
        InquiryAttachment a = InquiryAttachment.builder().inquiryId(inquiryId).fileName(name).sizeBytes(size)
                .storagePath("p-" + name).build();
        ReflectionTestUtils.setField(a, "id", UUID.randomUUID());
        return a;
    }
}
