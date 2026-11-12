package com.biddingagency.domain.reading.service;

import com.biddingagency.domain.reading.entity.ReadAs;
import com.biddingagency.domain.reading.service.DocumentReadingService.EvidenceFile;
import com.biddingagency.domain.reading.service.DocumentReadingService.StoredFile;
import com.biddingagency.integration.storage.StorageService;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.utils.PdfMerger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 고객 서류의 쪽을 읽고 떼어 낸다 (CR-173 2회차, BIZ-136, BIZ-137).
 * 절 기획은 증빙 줄에 붙일 쪽을 정하려고 쪽 글을 읽고, 문서 PDF 와 붙임 쪽 보기는 그 쪽을 원본 그대로 잇는다.
 * 그림 서류는 서류 읽기와 같이 한 쪽 PDF 로 감싸 1쪽으로 다룬다.
 */
@Slf4j
@Service
public class DocumentPagesService {

    private final DocumentReadingService readingService;
    private final StorageService storageService;
    private final int maxPages;

    public DocumentPagesService(DocumentReadingService readingService, StorageService storageService,
                                @Value("${app.proposal.form-source.max-pages:20}") int maxPages) {
        this.readingService = readingService;
        this.storageService = storageService;
        this.maxPages = maxPages;
    }

    /** 근거 서류를 쪽으로 붙일 수 있는지와 쪽수. 읽음이 아니거나 파일을 열지 못하면 error 가 있다 */
    public record PageInfo(String readingId, UUID documentId, String fileName, boolean attachable, Integer totalPages,
                           String error) {
    }

    /** 근거 서류 하나의 쪽 글. pages 는 쪽마다 {page, text, facts}. 읽지 못하면 error 만 있다 */
    public record Pages(String fileName, Integer totalPages, List<Map<String, Object>> pages, String error) {
        static Pages fail(String error) {
            return new Pages(null, null, null, error);
        }
    }

    /** 붙임을 잇지 못하는 사유. 문서 PDF 와 붙임 쪽 보기가 409 로 돌려준다 */
    public static class PagesUnavailableException extends RuntimeException {
        public PagesUnavailableException(String message) {
            super(message);
        }
    }

    public static boolean attachable(String fileName, String contentType) {
        return ReadableForm.readAs(fileName, contentType) == ReadAs.PDF;
    }

    public Map<String, PageInfo> pageInfo(UUID bidRequestId, Collection<String> readingIds) {
        Map<String, EvidenceFile> files = readingService.evidenceFiles(bidRequestId, readingIds);
        Map<String, PageInfo> out = new LinkedHashMap<>();
        for (String id : readingIds) {
            EvidenceFile f = files.get(id);
            if (f == null) {
                out.put(id, new PageInfo(id, null, null, false, null, "읽음인 고객 서류가 아닙니다"));
            } else if (!attachable(f.fileName(), f.contentType())) {
                out.put(id, new PageInfo(id, f.documentId(), f.fileName(), false, null, null));
            } else {
                Integer total = totalPages(f.fileName(), f.contentType(), f.storageUrl());
                out.put(id, new PageInfo(id, f.documentId(), f.fileName(), true, total,
                        total == null ? f.fileName() + " 파일을 열지 못했습니다" : null));
            }
        }
        return out;
    }

    /** get_document_pages: 그 절의 근거 서류 하나의 쪽 글과 서류 읽기가 그 쪽에서 뽑은 사실 */
    public Pages pages(UUID bidRequestId, List<String> sourceReadingIds, String readingId, Object rawFrom, Object rawTo) {
        if (readingId == null || sourceReadingIds == null || !sourceReadingIds.contains(readingId)) {
            return Pages.fail("이 절의 근거 서류가 아닙니다: " + readingId);
        }
        Integer from = page(rawFrom);
        Integer to = page(rawTo);
        if (from == null || to == null || from < 1 || to < from) {
            return Pages.fail("쪽 범위가 맞지 않습니다: pageFrom " + rawFrom + ", pageTo " + rawTo
                    + ". 1 이상이고 pageFrom 이 pageTo 이하여야 합니다");
        }
        if (to - from + 1 > maxPages) {
            return Pages.fail("쪽 범위가 " + maxPages + "쪽을 넘습니다: " + from + "~" + to + ". 나눠 읽으세요");
        }
        EvidenceFile f = readingService.evidenceFiles(bidRequestId, List.of(readingId)).get(readingId);
        if (f == null) {
            return Pages.fail("읽음인 고객 서류가 아닙니다: " + readingId);
        }
        if (!attachable(f.fileName(), f.contentType())) {
            return Pages.fail(f.fileName() + " 은 쪽으로 읽을 수 없는 꼴입니다. PDF 와 그림만 쪽으로 읽고 붙입니다");
        }
        byte[] pdfBytes;
        try {
            pdfBytes = asPdf(f.fileName(), f.contentType(), f.storageUrl());
        } catch (Exception e) {
            log.warn("[CR-173] 고객 서류 파일을 열지 못함: reading={}, reason={}", readingId, e.getMessage());
            return Pages.fail(f.fileName() + " 파일을 찾지 못했습니다");
        }
        try (PdfDocument pdf = new PdfDocument(reader(pdfBytes))) {
            int total = pdf.getNumberOfPages();
            if (to > total) {
                return Pages.fail(f.fileName() + " 의 쪽수는 " + total + "쪽입니다: pageTo " + to);
            }
            List<Map<String, Object>> pages = new ArrayList<>();
            for (int p = from; p <= to; p++) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("page", p);
                one.put("text", PdfTextExtractor.getTextFromPage(pdf.getPage(p)).strip());
                one.put("facts", DocumentReadingService.factsOnPages(f.facts(), p, p));
                pages.add(one);
            }
            return new Pages(f.fileName(), total, pages, null);
        } catch (Exception e) {
            log.warn("[CR-173] 고객 서류 쪽 글을 뽑지 못함: reading={}, reason={}", readingId, e.getMessage());
            return Pages.fail(f.fileName() + " 을 PDF 로 읽지 못했습니다");
        }
    }

    /** 서류 파일의 from~to 쪽만 담은 PDF (붙임 쪽 보기). 파일이 없거나 쪽이 모자라면 PagesUnavailableException */
    public byte[] extract(UUID documentId, String fileName, int from, int to) {
        try (PdfDocument source = openChecked(documentId, fileName, from, to)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (PdfDocument target = new PdfDocument(new PdfWriter(out))) {
                new PdfMerger(target).merge(source, from, to);
            }
            return out.toByteArray();
        }
    }

    /** 붙임 쪽을 문서 PDF 에 원본 그대로 잇는다. 파일이 없거나 쪽이 모자라면 PagesUnavailableException */
    public void copyInto(PdfMerger merger, UUID documentId, String fileName, int from, int to) {
        try (PdfDocument source = openChecked(documentId, fileName, from, to)) {
            merger.merge(source, from, to);
        }
    }

    /** 붙임을 잇기 전에 파일과 쪽이 있는지 본다. 없으면 사유, 있으면 null */
    public String unavailable(UUID documentId, String fileName, int from, int to) {
        try (PdfDocument ignored = openChecked(documentId, fileName, from, to)) {
            return null;
        } catch (PagesUnavailableException e) {
            return e.getMessage();
        }
    }

    private PdfDocument openChecked(UUID documentId, String fileName, int from, int to) {
        byte[] bytes = sourcePdf(documentId, fileName, from, to);
        PdfDocument source;
        try {
            source = new PdfDocument(reader(bytes));
        } catch (Exception e) {
            throw new PagesUnavailableException(label(fileName, from, to) + ": PDF 로 읽지 못했습니다");
        }
        if (to > source.getNumberOfPages()) {
            int total = source.getNumberOfPages();
            source.close();
            throw new PagesUnavailableException(label(fileName, from, to) + ": 서류 쪽수가 " + total + "쪽입니다");
        }
        return source;
    }

    private byte[] sourcePdf(UUID documentId, String fileName, int from, int to) {
        if (from < 1 || to < from) {
            throw new PagesUnavailableException(label(fileName, from, to) + ": 쪽 범위가 맞지 않습니다");
        }
        StoredFile file = readingService.storedFile(documentId)
                .orElseThrow(() -> new PagesUnavailableException(label(fileName, from, to) + ": 서류 파일을 찾지 못했습니다"));
        try {
            return asPdf(file.fileName(), file.contentType(), file.storageUrl());
        } catch (Exception e) {
            log.warn("[CR-173] 붙임 파일을 열지 못함: document={}, reason={}", documentId, e.getMessage());
            throw new PagesUnavailableException(label(fileName, from, to) + ": 서류 파일을 찾지 못했습니다");
        }
    }

    private Integer totalPages(String fileName, String contentType, String storageUrl) {
        try (PdfDocument pdf = new PdfDocument(reader(asPdf(fileName, contentType, storageUrl)))) {
            return pdf.getNumberOfPages();
        } catch (Exception e) {
            log.warn("[CR-173] 고객 서류 쪽수를 세지 못함: file={}, reason={}", fileName, e.getMessage());
            return null;
        }
    }

    private byte[] asPdf(String fileName, String contentType, String storageUrl) {
        return ReadableForm.render(storageService.load(storageUrl), fileName, contentType).content();
    }

    private static PdfReader reader(byte[] pdf) {
        try {
            return new PdfReader(new ByteArrayInputStream(pdf)).setUnethicalReading(true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String label(String fileName, int from, int to) {
        return fileName + " " + from + "~" + to + "쪽";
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
