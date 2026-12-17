package com.biddingagency.domain.member.service;

import com.biddingagency.common.ContentHash;
import com.biddingagency.common.UploadFileNames;
import com.biddingagency.domain.member.MembershipError;
import com.biddingagency.domain.member.MembershipException;
import com.biddingagency.domain.member.entity.DocumentCategory;
import com.biddingagency.domain.member.entity.DocumentLanguage;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.repository.MemberDocumentRepository;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.integration.storage.StorageService;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 회사 공통 서류함 서비스 (CR-125)
 *
 * - 고정 카테고리(fixed=true): member당 1건. 재업로드=교체(기존 파일 삭제 후 갱신).
 * - 국문·영문 칸(bilingual=true): 언어마다 1건. 같은 언어로 다시 올리면 그 언어 파일만 교체(BIZ-065).
 * - OTHER: 다건 허용. displayName(필수)·description(선택).
 * - 소유 검증: 모든 수정/삭제와 원본 받기는 본인 memberId 일치 확인.
 * - 관리자는 회원 관리 화면에서 목록과 원본을 읽기만 한다(CR-227, BIZ-173).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MemberDocumentService {

    private static final long MAX_FILE_SIZE = 50L * 1024 * 1024; // BIZ-011: 50MB
    /** 국문·영문 칸에서 한 건을 고를 때 차례. 미 정부 제출은 영문이라 영문이 먼저다(BIZ-065) */
    private static final List<DocumentLanguage> PICK_ORDER = List.of(DocumentLanguage.EN, DocumentLanguage.KO);

    /** 화면이 새 탭으로 여는 파일(BIZ-173). 스크립트를 담을 수 있는 html, svg 가 들어오지 않게 이 목록만 연다 */
    private static final Map<String, String> VIEW_TYPES = Map.of(
            "pdf", MediaType.APPLICATION_PDF_VALUE,
            "jpg", MediaType.IMAGE_JPEG_VALUE,
            "jpeg", MediaType.IMAGE_JPEG_VALUE,
            "png", MediaType.IMAGE_PNG_VALUE);

    private final MemberDocumentRepository repository;
    private final MemberRepository memberRepository;
    private final StorageService storageService;

    @Transactional(readOnly = true)
    public List<MemberDocument> list(UUID memberId) {
        return repository.findByMemberIdOrderByCreatedAtDesc(memberId);
    }

    @Transactional
    public MemberDocument upload(UUID memberId, DocumentCategory category, DocumentLanguage language,
                                 String displayName, String description, MultipartFile file,
                                 ExpiryChange expiry) {
        DocumentLanguage lang = languageOf(category, language);
        validateFile(file);

        // 고정 카테고리: 기존 보유분 있으면 교체(파일 삭제 후 레코드 갱신)
        if (category.isFixed()) {
            var existing = lang == null
                    ? repository.findFirstByMemberIdAndCategory(memberId, category)
                    : repository.findFirstByMemberIdAndCategoryAndLanguage(memberId, category, lang);
            if (existing.isPresent()) {
                return replace(memberId, existing.get().getId(),
                        category.getDisplayName(), null, file, expiry);
            }
        }

        String storageUrl = storageService.store("member-docs/" + memberId, file);

        MemberDocument doc = MemberDocument.builder()
                .memberId(memberId)
                .category(category)
                .language(lang)
                .fileName(file.getOriginalFilename())
                .fileSize(file.getSize())
                .contentType(file.getContentType())
                .storageUrl(storageUrl)
                .contentSha256(ContentHash.of(file))
                .displayName(resolveDisplayName(category, lang, displayName))
                .description(category.isFixed() ? null : description)
                .expiresOn(expiry.keep() ? null : expiry.value())
                .build();

        MemberDocument saved = repository.save(doc);
        log.info("[member-doc] uploaded {} ({}) for member {}", saved.getId(), category, memberId);
        return saved;
    }

    @Transactional
    public MemberDocument replace(UUID memberId, UUID docId,
                                  String displayName, String description, MultipartFile file,
                                  ExpiryChange expiry) {
        MemberDocument doc = findOwned(memberId, docId);

        if (file != null && !file.isEmpty()) {
            validateFile(file);
            String oldStorageUrl = doc.getStorageUrl();
            String storageUrl = storageService.store("member-docs/" + memberId, file);
            doc.replaceFile(file.getOriginalFilename(), file.getSize(), file.getContentType(), storageUrl,
                    ContentHash.of(file));
            // 기존 파일 삭제(실패해도 레코드 갱신은 진행)
            safeDelete(oldStorageUrl);
        }

        doc.updateMeta(
                resolveDisplayName(doc.getCategory(), doc.getLanguage(), displayName),
                doc.getCategory().isFixed() ? null : description);
        if (!expiry.keep()) {
            doc.changeExpiry(expiry.value());
        }
        log.info("[member-doc] replaced {} for member {}", docId, memberId);
        return doc;
    }

    /**
     * 가입할 때 올린 사업자등록증을 서류함 칸에 넣는다 (CR-228). 새 회원이라 칸이 비어 있다.
     * 파일은 복사하지 않고 저장된 자리를 그대로 가리킨다. 내용 해시는 서류 읽기를 시작할 때 채운다.
     */
    @Transactional
    public MemberDocument adoptBusinessRegistration(UUID memberId, String fileName, long fileSize,
                                                    String contentType, String storageUrl) {
        DocumentCategory category = DocumentCategory.BUSINESS_REGISTRATION;
        return repository.save(MemberDocument.builder()
                .memberId(memberId)
                .category(category)
                .fileName(fileName)
                .fileSize(fileSize)
                .contentType(contentType)
                .storageUrl(storageUrl)
                .displayName(category.getDisplayName())
                .build());
    }

    /** CR-136: 만료일만 넣거나 고치거나 지운다(BID-MKT-012). 지난 날짜도 받는다 */
    @Transactional
    public MemberDocument changeExpiry(UUID memberId, UUID docId, LocalDate expiresOn) {
        MemberDocument doc = findOwned(memberId, docId);
        doc.changeExpiry(expiresOn);
        log.info("[member-doc] expiry {} -> {} for member {}", docId, expiresOn, memberId);
        return doc;
    }

    /**
     * CR-136: 올리기·바꾸기에서 만료일을 어떻게 할지.
     * keep 이면 그대로 두고(새 서류는 만료일 없음), 아니면 value 로 바꾼다(null 이면 지움).
     */
    public record ExpiryChange(boolean keep, LocalDate value) {
        public static final ExpiryChange KEEP = new ExpiryChange(true, null);

        public static ExpiryChange to(LocalDate value) {
            return new ExpiryChange(false, value);
        }
    }

    @Transactional
    public void delete(UUID memberId, UUID docId) {
        MemberDocument doc = findOwned(memberId, docId);
        String storageUrl = doc.getStorageUrl();
        repository.delete(doc);
        safeDelete(storageUrl);
        log.info("[member-doc] deleted {} for member {}", docId, memberId);
    }

    /** CR-125 2단계 자동채움용 — 고정 카테고리별 보유 서류 1건 조회 (없으면 null). 국문·영문 칸은 영문 먼저(BIZ-065) */
    @Transactional(readOnly = true)
    public MemberDocument findFixed(UUID memberId, DocumentCategory category) {
        if (!category.isFixed()) {
            return null;
        }
        if (!category.isBilingual()) {
            return repository.findFirstByMemberIdAndCategory(memberId, category).orElse(null);
        }
        for (DocumentLanguage language : PICK_ORDER) {
            var doc = repository.findFirstByMemberIdAndCategoryAndLanguage(memberId, category, language);
            if (doc.isPresent()) {
                return doc.get();
            }
        }
        return null;
    }

    /** 국문·영문 칸은 언어가 있어야 하고, 다른 칸은 언어를 두지 않는다(BIZ-065) */
    private static DocumentLanguage languageOf(DocumentCategory category, DocumentLanguage language) {
        if (!category.isBilingual()) {
            return null;
        }
        if (language == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "국문과 영문 중 어느 파일인지 골라 주세요");
        }
        return language;
    }

    /** CR-141 제출 전 검사의 서류함에서 고르기. 자기 서류만, 아니면 404 (BIZ-049) */
    @Transactional(readOnly = true)
    public MemberDocument getOwned(UUID memberId, UUID docId) {
        return findOwned(memberId, docId);
    }

    /** 관리자 회원 상세의 서류 한 줄. 올리지 않은 고정 칸은 분류와 제목만 있다 (CR-227) */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AdminLine(UUID documentId, DocumentCategory category, String title, String fileName, Long fileSize,
                            LocalDate registeredOn, String viewAs) {

        private static AdminLine empty(DocumentCategory category, String title) {
            return new AdminLine(null, category, title, null, null, null, null);
        }

        private static AdminLine of(MemberDocument doc, String title) {
            return new AdminLine(doc.getId(), doc.getCategory(), title, doc.getFileName(), doc.getFileSize(),
                    doc.getCreatedAt().toLocalDate(), viewTypeOf(doc.getFileName()));
        }
    }

    public record Download(String fileName, long sizeBytes, InputStream content) {
    }

    /** 고객 화면 서류함과 같은 차례로 고정 칸을 먼저, 기타 서류를 최근 등록 순으로 뒤에 둔다 (CR-227) */
    @Transactional(readOnly = true)
    public List<AdminLine> listForAdmin(UUID memberId) {
        requireMember(memberId);
        List<MemberDocument> docs = repository.findByMemberIdOrderByCreatedAtDesc(memberId);
        List<AdminLine> lines = new ArrayList<>();
        for (DocumentCategory category : DocumentCategory.values()) {
            if (!category.isFixed()) {
                continue;
            }
            for (DocumentLanguage language : languagesOf(category)) {
                String title = fixedTitle(category, language);
                lines.add(docs.stream()
                        .filter(d -> d.getCategory() == category && d.getLanguage() == language)
                        .findFirst()
                        .map(d -> AdminLine.of(d, title))
                        .orElseGet(() -> AdminLine.empty(category, title)));
            }
        }
        docs.stream().filter(d -> !d.getCategory().isFixed())
                .forEach(d -> lines.add(AdminLine.of(d, d.getDisplayName())));
        return lines;
    }

    /** 요청한 회원의 서류만 연다. 저장본이 없어도 찾을 수 없음으로 답한다 (CR-227, BIZ-173) */
    @Transactional(readOnly = true)
    public Download openForAdmin(UUID memberId, UUID docId, UUID adminId) {
        requireMember(memberId);
        Download download = open(memberId, docId);
        log.info("[member-doc] admin {} opened {} of member {}", adminId, docId, memberId);
        return download;
    }

    /** 고객이 자기 서류함에서 원본을 연다. 남의 서류와 저장본이 없는 서류는 찾을 수 없음으로 답한다 (CR-230, BIZ-173) */
    @Transactional(readOnly = true)
    public Download openOwn(UUID memberId, UUID docId) {
        return open(memberId, docId);
    }

    /** 올린 사람이 보낸 형식은 믿지 않고 파일 이름으로 정한다. 여는 파일이 아니면 null (BIZ-173) */
    public static String viewTypeOf(String fileName) {
        return VIEW_TYPES.get(UploadFileNames.extensionOf(fileName));
    }

    // ── helpers ──────────────────────────────────────────────

    private void requireMember(UUID memberId) {
        if (!memberRepository.existsById(memberId)) {
            throw new MembershipException(MembershipError.MEMBER_NOT_FOUND);
        }
    }

    private Download open(UUID memberId, UUID docId) {
        MemberDocument doc = repository.findById(docId)
                .filter(d -> d.getMemberId().equals(memberId))
                .orElseThrow(() -> new MembershipException(MembershipError.MEMBER_DOCUMENT_NOT_FOUND));
        try {
            return new Download(doc.getFileName(), doc.getFileSize(), storageService.open(doc.getStorageUrl()));
        } catch (UncheckedIOException e) {
            log.warn("[member-doc] 저장본 없음: {}", docId, e);
            throw new MembershipException(MembershipError.MEMBER_DOCUMENT_NOT_FOUND);
        }
    }

    private static List<DocumentLanguage> languagesOf(DocumentCategory category) {
        return category.isBilingual() ? Arrays.asList(DocumentLanguage.values()) : Collections.singletonList(null);
    }

    /** 국문·영문 칸은 언어를 붙여 서류함에서 고를 때 두 파일을 가른다 */
    private static String fixedTitle(DocumentCategory category, DocumentLanguage language) {
        return language == null ? category.getDisplayName()
                : category.getDisplayName() + "(" + language.getLabel() + ")";
    }

    private MemberDocument findOwned(UUID memberId, UUID docId) {
        MemberDocument doc = repository.findById(docId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "서류를 찾을 수 없습니다"));
        if (!doc.getMemberId().equals(memberId)) {
            // 소유자 아님 — 존재 노출 방지로 404 (BIZ-125-1)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "서류를 찾을 수 없습니다");
        }
        return doc;
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "파일이 비어 있습니다");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "파일 크기가 50MB를 초과합니다");
        }
    }

    private String resolveDisplayName(DocumentCategory category, DocumentLanguage language, String displayName) {
        if (category.isFixed()) {
            return fixedTitle(category, language);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "문서제목을 입력하세요");
        }
        return displayName.trim();
    }

    private void safeDelete(String storageUrl) {
        try {
            if (storageUrl != null) {
                storageService.delete(storageUrl);
            }
        } catch (Exception e) {
            log.warn("[member-doc] 파일 삭제 실패(무시): {}", storageUrl, e);
        }
    }
}
