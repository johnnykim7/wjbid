package com.biddingagency.controller;

import com.biddingagency.domain.document.dto.BidDocumentDto;
import com.biddingagency.domain.document.dto.BidDocumentVersionDto;
import com.biddingagency.domain.document.dto.DocumentTranslationDto;
import com.biddingagency.domain.document.dto.DocumentTranslationView;
import com.biddingagency.domain.document.dto.SaveVersionRequest;
import com.biddingagency.domain.document.dto.StartTranslationRequest;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentPdfService;
import com.biddingagency.domain.document.service.DocumentTranslationService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/bid-documents")
@RequiredArgsConstructor
@Tag(name = "Bid Documents", description = "문서 편집 관리")
public class BidDocumentController {

    private final BidDocumentService bidDocumentService;
    private final DocumentVersionService documentVersionService;
    private final DocumentPdfService documentPdfService;
    private final com.biddingagency.domain.document.service.DocumentDocxService documentDocxService;
    private final DocumentTranslationService documentTranslationService;

    @GetMapping
    @Operation(summary = "입찰 요청별 문서 목록")
    public ResponseEntity<List<BidDocumentDto>> listByBidRequest(@RequestParam UUID bidRequestId) {
        List<BidDocumentDto> docs = bidDocumentService.findByBidRequest(bidRequestId)
                .stream()
                .map(BidDocumentDto::from)
                .toList();
        return ResponseEntity.ok(docs);
    }

    @GetMapping("/{id}")
    @Operation(summary = "문서 상세 (현재 버전 포함)")
    public ResponseEntity<BidDocumentDto> getDocument(@PathVariable UUID id) {
        BidDocument doc = bidDocumentService.findById(id);
        BidDocumentVersion latestVersion = documentVersionService.getLatestVersion(id);
        return ResponseEntity.ok(BidDocumentDto.withVersion(doc, latestVersion));
    }

    @GetMapping("/{id}/versions")
    @Operation(summary = "버전 목록")
    public ResponseEntity<List<BidDocumentVersionDto>> getVersions(@PathVariable UUID id) {
        bidDocumentService.findById(id); // existence check
        List<BidDocumentVersionDto> versions = documentVersionService.getAllVersions(id)
                .stream()
                .map(BidDocumentVersionDto::summary)
                .toList();
        return ResponseEntity.ok(versions);
    }

    @GetMapping("/{id}/versions/{versionNo}")
    @Operation(summary = "특정 버전 조회")
    public ResponseEntity<BidDocumentVersionDto> getVersion(
            @PathVariable UUID id,
            @PathVariable int versionNo) {
        bidDocumentService.findById(id); // existence check
        BidDocumentVersion version = documentVersionService.getVersion(id, versionNo);
        return ResponseEntity.ok(BidDocumentVersionDto.from(version));
    }

    @PostMapping("/{id}/versions")
    @Operation(summary = "새 버전 저장 (편집)")
    public ResponseEntity<BidDocumentVersionDto> saveVersion(
            @PathVariable UUID id,
            @Valid @RequestBody SaveVersionRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        BidDocumentVersion version = documentVersionService.saveVersion(
                id,
                request.getContentJson(),
                request.getChangeSummary(),
                userDetails.getMember().getId()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(BidDocumentVersionDto.from(version));
    }

    @PostMapping("/{id}/lock")
    @Operation(summary = "문서 잠금 (DRAFT → LOCKED)")
    public ResponseEntity<BidDocumentDto> lockDocument(@PathVariable UUID id) {
        documentVersionService.lockDocument(id);
        BidDocument doc = bidDocumentService.findById(id);
        return ResponseEntity.ok(BidDocumentDto.from(doc));
    }

    @PostMapping("/{id}/unlock")
    @Operation(summary = "잠금 해제 (LOCKED → DRAFT)")
    public ResponseEntity<BidDocumentDto> unlockDocument(@PathVariable UUID id) {
        documentVersionService.unlockDocument(id);
        BidDocument doc = bidDocumentService.findById(id);
        return ResponseEntity.ok(BidDocumentDto.from(doc));
    }

    @GetMapping("/{id}/export/pdf")
    @Operation(summary = "PDF 내보내기", description = "문서 서식대로 그리고 붙임 노드 자리에 고객 서류의 쪽을 원본 그대로 잇는다. 붙일 파일이나 쪽이 없으면 409 (CR-173 2회차, 4회차)")
    public ResponseEntity<byte[]> exportPdf(@PathVariable UUID id) {
        DocumentPdfService.Exported pdf = documentPdfService.export(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + pdf.fileName() + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdf.content().length)
                .body(pdf.content());
    }

    @GetMapping("/{id}/export/docx")
    @Operation(summary = "Word 파일 다운로드", description = "PDF 와 같은 버전, 같은 문서 서식으로 그린 고쳐 쓰기용 Word 파일. 붙임 자리에는 파일 이름과 쪽 범위를 한 줄로 적는다. 붙일 파일이나 쪽이 없으면 409 (CR-173 4회차)")
    public ResponseEntity<byte[]> exportDocx(@PathVariable UUID id) {
        com.biddingagency.domain.document.service.DocumentDocxService.Exported docx = documentDocxService.export(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + docx.fileName() + "\"")
                .contentType(MediaType.parseMediaType(
                        com.biddingagency.domain.document.service.DocumentDocxService.CONTENT_TYPE))
                .contentLength(docx.content().length)
                .body(docx.content());
    }

    @GetMapping("/{id}/translation")
    @Operation(summary = "한글 번역 조회", description = "그 판의 관리자 검토용 한글 번역과, 번역 끝이 아니면 앞 판의 가장 늦은 번역 끝. versionNo 가 없으면 지금 판 (CR-215)")
    public ResponseEntity<DocumentTranslationView> getTranslation(
            @PathVariable UUID id,
            @RequestParam(required = false) Integer versionNo) {
        return ResponseEntity.ok(documentTranslationService.view(id, versionNo));
    }

    @PostMapping("/{id}/translation")
    @Operation(summary = "한글 번역 시작", description = "202 새로 시작, 200 이미 번역 중, 409 TRANSLATION_ALREADY_DONE, NOTHING_TO_TRANSLATE (CR-215)")
    public ResponseEntity<DocumentTranslationDto> startTranslation(
            @PathVariable UUID id,
            @RequestBody(required = false) StartTranslationRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DocumentTranslationService.StartResult result = documentTranslationService.start(
                id, request == null ? null : request.versionNo(), userDetails.getMember().getId());
        return ResponseEntity.status(result.started() ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .body(DocumentTranslationDto.from(result.translation()));
    }
}
