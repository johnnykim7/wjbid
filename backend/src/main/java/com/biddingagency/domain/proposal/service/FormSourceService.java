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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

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

    /** 첨부의 쪽 글. pages 는 쪽마다 {page, text}. 읽지 못하면 error 만 있다 */
    public record Pages(String sourceFile, Integer totalPages, List<Map<String, Object>> pages, String error) {
        static Pages fail(String error) {
            return new Pages(null, null, null, error);
        }
    }

    public Extracted extract(UUID opportunityId, Map<String, Object> raw) {
        Pages read = pages(opportunityId, raw);
        if (read.error() != null) {
            return Extracted.fail(read.error());
        }
        String text = read.pages().stream().map(p -> (String) p.get("text")).collect(Collectors.joining(PAGE_BREAK));
        Object from = read.pages().get(0).get("page");
        Object to = read.pages().get(read.pages().size() - 1).get("page");
        if (text.replace(PAGE_BREAK, "").isBlank()) {
            return Extracted.fail(read.sourceFile() + " " + from + "~" + to + "쪽에서 뽑은 글이 없습니다");
        }
        Map<String, Object> formSource = new LinkedHashMap<>();
        formSource.put("sourceFile", read.sourceFile());
        formSource.put("pageFrom", from);
        formSource.put("pageTo", to);
        formSource.put("text", text);
        return new Extracted(formSource, null);
    }

    /**
     * 공고 첨부의 쪽 글을 쪽마다 뽑는다. 목차 설계의 작업 자리에는 공고 첨부가 없어
     * 양식 전문의 쪽 범위를 이것으로 읽어 정한다(BIZ-133). 파일과 쪽 범위 검사는 양식 원문과 같다
     */
    public Pages pages(UUID opportunityId, Map<String, Object> raw) {
        String requested = raw.get("sourceFile") == null ? "" : raw.get("sourceFile").toString().trim();
        String fileName = requested.startsWith(ATTACHMENT_PREFIX) ? requested.substring(ATTACHMENT_PREFIX.length()) : requested;
        Integer from = page(raw.get("pageFrom"));
        Integer to = page(raw.get("pageTo"));
        if (fileName.isEmpty()) {
            return Pages.fail("sourceFile 이 비어 있습니다");
        }
        if (from == null || to == null || from < 1 || to < from) {
            return Pages.fail("쪽 범위가 맞지 않습니다: pageFrom " + raw.get("pageFrom") + ", pageTo " + raw.get("pageTo")
                    + ". 1 이상이고 pageFrom 이 pageTo 이하여야 합니다");
        }
        if (to - from + 1 > maxPages) {
            return Pages.fail("쪽 범위가 " + maxPages + "쪽을 넘습니다: " + from + "~" + to + ". 양식마다 절을 나누세요");
        }
        Optional<OpportunityAttachment> attachment = findAttachment(opportunityId, fileName);
        if (attachment.isEmpty()) {
            return Pages.fail("공고 첨부에 없는 파일입니다: " + requested);
        }
        try {
            byte[] bytes = storageService.load(attachment.get().getStorageUrl());
            PdfReader reader = new PdfReader(new ByteArrayInputStream(bytes)).setUnethicalReading(true);
            try (PdfDocument pdf = new PdfDocument(reader)) {
                int total = pdf.getNumberOfPages();
                if (to > total) {
                    return Pages.fail(fileName + " 의 쪽수는 " + total + "쪽입니다: pageTo " + to);
                }
                List<Map<String, Object>> pages = new ArrayList<>();
                for (int p = from; p <= to; p++) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("page", p);
                    one.put("text", PdfTextExtractor.getTextFromPage(pdf.getPage(p)).strip());
                    pages.add(one);
                }
                return new Pages(attachment.get().getFileName(), total, pages, null);
            }
        } catch (Exception e) {
            log.warn("[CR-173] 첨부 쪽 글을 뽑지 못함: opportunityId={}, file={}, reason={}", opportunityId, fileName, e.getMessage());
            return Pages.fail(fileName + " 을 PDF 로 읽지 못했습니다");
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
