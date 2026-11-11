package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.opportunity.entity.AttachmentDownloadStatus;
import com.biddingagency.domain.opportunity.entity.OpportunityAttachment;
import com.biddingagency.domain.opportunity.repository.OpportunityAttachmentRepository;
import com.biddingagency.integration.storage.StorageService;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 정부 양식 절의 양식 원문을 공고 첨부에서 뽑는다 (CR-173, BIZ-133).
 * AI 가 양식 글을 옮겨 적으면 조항이 빠지거나 바뀌어도 알 길이 없어 서버가 파일에서 직접 뽑는다.
 */
@Slf4j
@Service
public class FormSourceService {

    /** 쪽 사이에 두는 쪽 나눔 문자. 본문을 만들 때 이 자리에서 블록을 나눈다 */
    public static final String PAGE_BREAK = "\f";

    /** 공고 분석이 쓰는 첨부 경로 앞머리. 작업장의 첨부 자리와 같다 */
    private static final String ATTACHMENT_PREFIX = "attachments/";

    private final OpportunityAttachmentRepository attachmentRepository;
    private final StorageService storageService;
    private final int maxPages;

    public FormSourceService(OpportunityAttachmentRepository attachmentRepository, StorageService storageService,
                             @Value("${app.proposal.form-source.max-pages:20}") int maxPages) {
        this.attachmentRepository = attachmentRepository;
        this.storageService = storageService;
        this.maxPages = maxPages;
    }

    /** 뽑은 양식 원문 또는 뽑지 못한 사유 */
    public record Extracted(Map<String, Object> formSource, String error) {
        static Extracted fail(String error) {
            return new Extracted(null, error);
        }
    }

    public Extracted extract(UUID opportunityId, Map<String, Object> raw) {
        String requested = raw.get("sourceFile") == null ? "" : raw.get("sourceFile").toString().trim();
        String fileName = requested.startsWith(ATTACHMENT_PREFIX) ? requested.substring(ATTACHMENT_PREFIX.length()) : requested;
        Integer from = page(raw.get("pageFrom"));
        Integer to = page(raw.get("pageTo"));
        if (fileName.isEmpty()) {
            return Extracted.fail("formSource.sourceFile 이 비어 있습니다");
        }
        if (from == null || to == null || from < 1 || to < from) {
            return Extracted.fail("쪽 범위가 맞지 않습니다: pageFrom " + raw.get("pageFrom") + ", pageTo " + raw.get("pageTo")
                    + ". 1 이상이고 pageFrom 이 pageTo 이하여야 합니다");
        }
        if (to - from + 1 > maxPages) {
            return Extracted.fail("쪽 범위가 " + maxPages + "쪽을 넘습니다: " + from + "~" + to + ". 양식마다 절을 나누세요");
        }
        Optional<OpportunityAttachment> attachment = findAttachment(opportunityId, fileName);
        if (attachment.isEmpty()) {
            return Extracted.fail("공고 첨부에 없는 파일입니다: " + requested);
        }
        try {
            byte[] bytes = storageService.load(attachment.get().getStorageUrl());
            PdfReader reader = new PdfReader(new ByteArrayInputStream(bytes)).setUnethicalReading(true);
            try (PdfDocument pdf = new PdfDocument(reader)) {
                int total = pdf.getNumberOfPages();
                if (to > total) {
                    return Extracted.fail(fileName + " 의 쪽수는 " + total + "쪽입니다: pageTo " + to);
                }
                StringBuilder text = new StringBuilder();
                for (int p = from; p <= to; p++) {
                    if (p > from) text.append(PAGE_BREAK);
                    text.append(PdfTextExtractor.getTextFromPage(pdf.getPage(p)).strip());
                }
                if (text.toString().replace(PAGE_BREAK, "").isBlank()) {
                    return Extracted.fail(fileName + " " + from + "~" + to + "쪽에서 뽑은 글이 없습니다");
                }
                Map<String, Object> formSource = new LinkedHashMap<>();
                formSource.put("sourceFile", attachment.get().getFileName());
                formSource.put("pageFrom", from);
                formSource.put("pageTo", to);
                formSource.put("text", text.toString());
                return new Extracted(formSource, null);
            }
        } catch (Exception e) {
            log.warn("[CR-173] 양식 원문을 뽑지 못함: opportunityId={}, file={}, reason={}", opportunityId, fileName, e.getMessage());
            return Extracted.fail(fileName + " 을 PDF 로 읽지 못했습니다");
        }
    }

    private Optional<OpportunityAttachment> findAttachment(UUID opportunityId, String fileName) {
        List<OpportunityAttachment> success = attachmentRepository
                .findByOpportunityIdAndDownloadStatus(opportunityId, AttachmentDownloadStatus.SUCCESS);
        return success.stream()
                .filter(a -> fileName.equals(a.getFileName()) && a.getStorageUrl() != null)
                .findFirst();
    }

    private static Integer page(Object raw) {
        if (raw instanceof Number n && n.doubleValue() == Math.floor(n.doubleValue())) {
            return n.intValue();
        }
        if (raw instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
