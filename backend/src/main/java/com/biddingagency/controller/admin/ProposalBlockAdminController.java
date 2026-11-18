package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.proposal.service.EvidenceAttachService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** 증빙 블록의 붙임 쪽 보기 (CR-173 2회차, BID-DOC-001) */
@RestController
@RequestMapping("/admin/proposal-blocks")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin - Proposal Block", description = "증빙 블록의 붙임")
@AdminMenuAccess(AdminMenu.BID_REQUESTS)
public class ProposalBlockAdminController {

    private final EvidenceAttachService evidenceAttachService;

    @GetMapping("/{blockId}/attachments/{index}/pages")
    @Operation(summary = "붙임 쪽 보기", description = "증빙 블록의 index 번째 붙임의 쪽만 담은 PDF. 블록이나 붙임이 없으면 404, 파일이나 쪽이 없으면 409")
    public ResponseEntity<byte[]> pages(@PathVariable UUID blockId, @PathVariable int index) {
        byte[] pdf = evidenceAttachService.attachmentPdf(blockId, index);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdf.length)
                .body(pdf);
    }
}
