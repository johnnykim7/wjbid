package com.biddingagency.controller;

import com.biddingagency.common.AttachmentResponse;
import com.biddingagency.domain.member.entity.DocumentCategory;
import com.biddingagency.domain.member.entity.DocumentLanguage;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.service.DocumentExpiryService;
import com.biddingagency.domain.member.service.MemberDocumentService;
import com.biddingagency.security.CustomUserDetails;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 회사 공통 서류함 (CR-125)
 *
 * member 종속 공통 서류 보관 + 재사용. 인증된 본인 member 기준.
 */
@Slf4j
@RestController
@RequestMapping("/member-documents")
@RequiredArgsConstructor
@Tag(name = "Member Documents", description = "회사 공통 서류함 (CR-125)")
public class MemberDocumentController {

    private final MemberDocumentService service;
    private final DocumentExpiryService documentExpiryService;

    /** 서류 응답 DTO (LAZY 폭발 방지 — ClientDocumentDto 패턴) */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MemberDocumentDto(
            String id,
            String category,
            String categoryLabel,
            boolean fixed,
            String language,
            String fileName,
            Long fileSize,
            String contentType,
            String storageUrl,
            String displayName,
            String description,
            LocalDate expiresOn,
            LocalDateTime createdAt,
            /** 새 탭으로 여는 형식. 여는 파일이 아니면 싣지 않는다 (CR-230, BIZ-173) */
            String viewAs
    ) {
        public static MemberDocumentDto from(MemberDocument d) {
            return new MemberDocumentDto(
                    d.getId() != null ? d.getId().toString() : null,
                    d.getCategory().name(),
                    d.getCategory().getDisplayName(),
                    d.getCategory().isFixed(),
                    d.getLanguage() != null ? d.getLanguage().name() : null,
                    d.getFileName(),
                    d.getFileSize(),
                    d.getContentType(),
                    d.getStorageUrl(),
                    d.getDisplayName(),
                    d.getDescription(),
                    d.getExpiresOn(),
                    d.getCreatedAt(),
                    MemberDocumentService.viewTypeOf(d.getFileName())
            );
        }
    }

    /**
     * 고정 슬롯 메타 (서류 없어도 카드를 그릴 수 있도록 비어있는 슬롯도 내려줌).
     * 국문·영문 칸은 files 가 KO, EN 두 줄, 다른 칸은 언어 없는 한 줄이다(CR-147)
     */
    public record FixedSlot(
            String category,
            String categoryLabel,
            List<SlotFile> files
    ) {}

    /** 칸 안 파일 한 줄. language 는 국문·영문 칸만, document 가 null 이면 미등록 */
    public record SlotFile(
            String language,
            MemberDocumentDto document
    ) {}

    /** 서류함 전체 응답 — 고정 슬롯 다섯 개(순서 고정) + 기타 목록 */
    public record VaultResponse(
            List<FixedSlot> fixedSlots,
            List<MemberDocumentDto> others
    ) {}

    @GetMapping
    @Operation(summary = "내 서류함 조회")
    public ResponseEntity<VaultResponse> vault(@AuthenticationPrincipal CustomUserDetails userDetails) {
        UUID memberId = userDetails.getMember().getId();
        List<MemberDocument> docs = service.list(memberId);

        Map<String, MemberDocument> fixedBySlot = docs.stream()
                .filter(d -> d.getCategory().isFixed())
                .collect(Collectors.toMap(d -> slotKey(d.getCategory(), d.getLanguage()), d -> d, (a, b) -> a));

        List<FixedSlot> fixedSlots = new ArrayList<>();
        for (DocumentCategory c : DocumentCategory.values()) {
            if (!c.isFixed()) continue;
            List<DocumentLanguage> languages = c.isBilingual()
                    ? List.of(DocumentLanguage.values()) : Collections.singletonList(null);
            List<SlotFile> files = languages.stream().map(lang -> {
                MemberDocument d = fixedBySlot.get(slotKey(c, lang));
                return new SlotFile(lang != null ? lang.name() : null, d != null ? MemberDocumentDto.from(d) : null);
            }).toList();
            fixedSlots.add(new FixedSlot(c.name(), c.getDisplayName(), files));
        }

        List<MemberDocumentDto> others = docs.stream()
                .filter(d -> !d.getCategory().isFixed())
                .map(MemberDocumentDto::from)
                .toList();

        return ResponseEntity.ok(new VaultResponse(fixedSlots, others));
    }

    @GetMapping("/{id}/file")
    @Operation(summary = "내 서류 원본 (CR-230)")
    public void download(@PathVariable UUID id, @AuthenticationPrincipal CustomUserDetails userDetails,
                         HttpServletResponse response) throws IOException {
        MemberDocumentService.Download download = service.openOwn(userDetails.getMember().getId(), id);
        AttachmentResponse.write(response, download.fileName(), download.sizeBytes(), download.content());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "서류 업로드")
    public ResponseEntity<MemberDocumentDto> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam("category") DocumentCategory category,
            @RequestParam(value = "language", required = false) DocumentLanguage language,
            @RequestParam(value = "displayName", required = false) String displayName,
            @RequestParam(value = "description", required = false) String description,
            @RequestParam(value = "expiresOn", required = false) String expiresOn,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        UUID memberId = userDetails.getMember().getId();
        MemberDocument saved = service.upload(memberId, category, language, displayName, description, file,
                expiryChange(expiresOn));
        return ResponseEntity.status(HttpStatus.CREATED).body(MemberDocumentDto.from(saved));
    }

    @PutMapping(path = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "서류 교체/수정")
    public ResponseEntity<MemberDocumentDto> replace(
            @PathVariable UUID id,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "displayName", required = false) String displayName,
            @RequestParam(value = "description", required = false) String description,
            @RequestParam(value = "expiresOn", required = false) String expiresOn,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        UUID memberId = userDetails.getMember().getId();
        MemberDocument updated = service.replace(memberId, id, displayName, description, file,
                expiryChange(expiresOn));
        return ResponseEntity.ok(MemberDocumentDto.from(updated));
    }

    /** 만료일 본문. expiresOn 이 null 이면 지운다 (CR-136) */
    public record ExpiryRequest(String expiresOn) {}

    @GetMapping("/expiry")
    @Operation(summary = "서류별 만료 상태 (CR-136)")
    public ResponseEntity<DocumentExpiryService.ExpiryOverview> expiry(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(documentExpiryService.overview(userDetails.getMember().getId()));
    }

    @PatchMapping("/{id}/expiry")
    @Operation(summary = "만료일 넣기, 고치기, 지우기 (CR-136)")
    public ResponseEntity<MemberDocumentDto> changeExpiry(
            @PathVariable UUID id,
            @RequestBody ExpiryRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        UUID memberId = userDetails.getMember().getId();
        LocalDate expiresOn = request == null ? null : parseDate(request.expiresOn());
        return ResponseEntity.ok(MemberDocumentDto.from(service.changeExpiry(memberId, id, expiresOn)));
    }

    /** 칸이 오지 않으면 그대로, 빈 값이면 지움, 날짜면 그 날로 */
    private static MemberDocumentService.ExpiryChange expiryChange(String raw) {
        if (raw == null) return MemberDocumentService.ExpiryChange.KEEP;
        return MemberDocumentService.ExpiryChange.to(parseDate(raw));
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료일은 YYYY-MM-DD 형식이어야 합니다");
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "서류 삭제")
    public ResponseEntity<Void> delete(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        UUID memberId = userDetails.getMember().getId();
        service.delete(memberId, id);
        return ResponseEntity.noContent().build();
    }

    private static String slotKey(DocumentCategory category, DocumentLanguage language) {
        return language == null ? category.name() : category.name() + ":" + language.name();
    }
}
