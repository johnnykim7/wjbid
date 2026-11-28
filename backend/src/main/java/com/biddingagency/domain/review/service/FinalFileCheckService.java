package com.biddingagency.domain.review.service;

import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.BidPriceService;
import com.biddingagency.domain.bid.service.BidPriceService.Line;
import com.biddingagency.domain.bid.service.BidPriceService.Period;
import com.biddingagency.domain.bid.service.BidPriceService.PriceTable;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.format.EffectiveFormat;
import com.biddingagency.domain.document.format.SubmissionFormatService;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.repository.BidDocumentVersionRepository;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentPdfService;
import com.biddingagency.domain.document.service.DocumentPdfService.NodeText;
import com.biddingagency.domain.document.service.RequiredClientDocuments;
import com.biddingagency.domain.document.service.RequiredClientDocuments.Required;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalAssembleService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.SectionBodyCheck;
import com.biddingagency.domain.review.dto.FinalFileCheckDto.View;
import com.biddingagency.domain.review.entity.FinalCheckStatus;
import com.biddingagency.domain.review.entity.FinalFileCheck;
import com.biddingagency.domain.review.repository.FinalFileCheckRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 최종 파일 검사 (CR-174, BID-COMP-004, BIZ-148).
 *
 * 관리자가 돌리면 실제로 내보낼 파일(문서 PDF, 관리자 가격 표 엑셀)을 만들고 그 파일에 들어간 글로 센다.
 * 결과와 입력 지문을 남기고, 그 뒤 판이나 절 본문이나 가격이 바뀌면 지문이 달라져 다시 검사해야 한다.
 */
@Slf4j
@Service
public class FinalFileCheckService {

    public static final String FINAL_PLACEHOLDER = "FINAL_PLACEHOLDER";
    public static final String FINAL_MARKER = "FINAL_MARKER";
    public static final String FINAL_EMPTY = "FINAL_EMPTY";
    public static final String FINAL_ATTACHMENT = "FINAL_ATTACHMENT";
    public static final String FINAL_BEHIND = "FINAL_BEHIND";
    /** 쪽수 제한을 넘은 파일 (CR-173 4회차) */
    public static final String FINAL_PAGE_LIMIT = "FINAL_PAGE_LIMIT";
    /** 문서 구성의 어느 문서 파일에도 붙지 않은 필수 서류 (CR-210 8차) */
    public static final String FINAL_UNATTACHED = "FINAL_UNATTACHED";
    public static final String FINAL_FAILED = "FINAL_FAILED";
    public static final String FINAL_STALE = "FINAL_STALE";
    /** 결과 칸 순서. 화면이 이 순서로 보인다 */
    public static final List<String> HIT_CODES = List.of(FINAL_PLACEHOLDER, FINAL_MARKER, FINAL_EMPTY,
            FINAL_ATTACHMENT, FINAL_UNATTACHED, FINAL_BEHIND, FINAL_PAGE_LIMIT);
    static final String DOCUMENT_PDF = "DOCUMENT_PDF";
    static final String PRICE_XLSX = "PRICE_XLSX";
    /** 필수 서류 줄. 파일 하나가 아니라 입찰 건의 필수 서류 전체를 본다 */
    static final String CLIENT_DOCUMENTS = "CLIENT_DOCUMENTS";
    static final Pattern PLACEHOLDER = Pattern.compile("\\[Client data required:[^\\]]*\\]");
    private static final int REASON_MAX = 500;

    private final FinalFileCheckRepository checkRepository;
    private final BidRequestRepository bidRequestRepository;
    private final BidDocumentService bidDocumentService;
    private final BidDocumentVersionRepository versionRepository;
    private final DocumentPdfService documentPdfService;
    private final ProposalAssembleService assembleService;
    private final ProposalService proposalService;
    private final DocumentCompositionService documentCompositionService;
    private final BidPriceService bidPriceService;
    private final BidAnalysisService analysisService;
    private final SubmissionFormatService submissionFormatService;
    private final RequiredClientDocuments requiredClientDocuments;
    private final ObjectMapper hashMapper;
    private final Clock clock;

    public FinalFileCheckService(FinalFileCheckRepository checkRepository,
                                 BidRequestRepository bidRequestRepository,
                                 BidDocumentService bidDocumentService,
                                 BidDocumentVersionRepository versionRepository,
                                 DocumentPdfService documentPdfService,
                                 ProposalAssembleService assembleService,
                                 ProposalService proposalService,
                                 DocumentCompositionService documentCompositionService,
                                 BidPriceService bidPriceService,
                                 BidAnalysisService analysisService,
                                 SubmissionFormatService submissionFormatService,
                                 RequiredClientDocuments requiredClientDocuments,
                                 ObjectMapper objectMapper,
                                 Clock clock) {
        this.submissionFormatService = submissionFormatService;
        this.requiredClientDocuments = requiredClientDocuments;
        this.checkRepository = checkRepository;
        this.bidRequestRepository = bidRequestRepository;
        this.bidDocumentService = bidDocumentService;
        this.versionRepository = versionRepository;
        this.documentPdfService = documentPdfService;
        this.assembleService = assembleService;
        this.proposalService = proposalService;
        this.documentCompositionService = documentCompositionService;
        this.bidPriceService = bidPriceService;
        this.analysisService = analysisService;
        // 지문은 저장된 JSON 의 키 차례와 상관없이 같은 내용이면 같아야 한다
        this.hashMapper = objectMapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.clock = clock;
    }

    /**
     * 입찰 건 문서 하나의 지금 입력: 마지막 판(없으면 null)과 지금 절 본문으로 묶은 글.
     * CR-173 4회차: 그릴 문서 서식(문서가 없으면 null)도 입력이다. 다시 기획으로 쪽수 제한이 바뀌면 다시 검사해야 한다
     */
    private record DocumentInput(DocumentType type, BidDocument document, BidDocumentVersion latest,
                                 Map<String, Object> built, EffectiveFormat format) {
    }

    /** BIZ-148: 관리자 검토나 확정일 때만 돌린다. 파일을 만들다 실패해도 결과를 남긴다 */
    @Transactional
    public View run(UUID bidRequestId, UUID adminId) {
        BidRequest bidRequest = bidRequest(bidRequestId);
        if (bidRequest.getState() != BidRequestState.REVIEW && bidRequest.getState() != BidRequestState.CONFIRMED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "관리자 검토나 확정일 때만 최종 파일 검사를 합니다");
        }
        DocumentComposition composition = documentCompositionService.compose(bidRequest.getOpportunity().getId());
        List<DocumentInput> inputs = inputs(bidRequestId, composition);
        PriceTable price = bidPriceService.adminTable(bidRequestId);
        List<Required> required = requiredClientDocuments.of(bidRequestId);

        List<Map<String, Object>> files = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (DocumentInput input : inputs) {
            files.add(checkDocument(input, failures));
        }
        if (!required.isEmpty()) {
            files.add(checkRequired(inputs, required));
        }
        if (hasPrice(composition, price)) {
            files.add(checkPrice(bidRequestId, failures));
        }

        FinalFileCheck saved = checkRepository.save(FinalFileCheck.builder()
                .bidRequestId(bidRequestId)
                .status(failures.isEmpty() ? FinalCheckStatus.DONE : FinalCheckStatus.FAILED)
                .checkedBy(adminId)
                .checkedAt(now())
                .inputHash(inputHash(inputs, price, required))
                .resultJson(Map.of("files", files))
                .failureReason(failures.isEmpty() ? null : truncate(String.join("; ", failures)))
                .build());
        log.info("[CR-174] 최종 파일 검사: bidRequest={}, check={}, status={}, files={}",
                bidRequestId, saved.getId(), saved.getStatus(), files.size());
        return view(saved, false);
    }

    /** 마지막 검사와 지금 지문 비교. 검사한 적이 없으면 null */
    @Transactional(readOnly = true)
    public View latest(UUID bidRequestId) {
        FinalFileCheck last = checkRepository.findFirstByBidRequestIdOrderByCheckedAtDesc(bidRequestId).orElse(null);
        if (last == null) {
            return null;
        }
        BidRequest bidRequest = bidRequest(bidRequestId);
        DocumentComposition composition = documentCompositionService.compose(bidRequest.getOpportunity().getId());
        String current = inputHash(inputs(bidRequestId, composition), bidPriceService.adminTable(bidRequestId),
                requiredClientDocuments.of(bidRequestId));
        return view(last, !current.equals(last.getInputHash()));
    }

    /**
     * BIZ-148: 막는 사유와 수. 검사한 적이 없거나 지났으면 FINAL_STALE 하나만 낸다.
     * 그 밖에는 파일마다 센 수를 사유별로 더하고, 파일을 만들다 실패했으면 FINAL_FAILED 를 더한다.
     */
    public static Map<String, Long> blockers(View view) {
        Map<String, Long> counts = new LinkedHashMap<>();
        if (view == null || view.stale()) {
            counts.put(FINAL_STALE, 1L);
            return counts;
        }
        for (String code : HIT_CODES) {
            long n = 0;
            for (Map<String, Object> file : view.files()) {
                if (file.get("counts") instanceof Map<?, ?> c && c.get(code) instanceof Number num) {
                    n += num.longValue();
                }
            }
            if (n > 0) {
                counts.put(code, n);
            }
        }
        if (view.status() == FinalCheckStatus.FAILED) {
            counts.put(FINAL_FAILED, 1L);
        }
        return counts;
    }

    private Map<String, Object> checkDocument(DocumentInput input, List<String> failures) {
        Tally tally = new Tally(DOCUMENT_PDF, input.type());
        if (input.document() == null || input.latest() == null) {
            tally.hit(FINAL_EMPTY, null, null, null);
            return tally.toMap(null);
        }
        String fileName = null;
        try {
            DocumentPdfService.Exported pdf = documentPdfService.export(input.document().getId());
            fileName = pdf.fileName();
            countPages(tally, pdf);
        } catch (DocumentExportException e) {
            e.getAttachments().forEach(a -> tally.hit(FINAL_ATTACHMENT, null, a, null));
        } catch (RuntimeException e) {
            log.error("[CR-174] 최종 파일 검사 중 문서 PDF 를 만들지 못함: document={}", input.document().getId(), e);
            tally.fail(e.getMessage());
            failures.add(input.type().name() + ": " + e.getMessage());
        }

        String sectionTitle = null;
        boolean anyText = false;
        for (NodeText node : DocumentPdfService.nodeTexts(input.latest().getContentJson())) {
            if (node.headingLevel() == 2) {
                sectionTitle = node.text();
            }
            if (node.text().isEmpty()) {
                continue;
            }
            anyText = anyText || node.headingLevel() == 0;
            countText(tally, node.text(), sectionTitle, null);
        }
        if (!anyText) {
            tally.hit(FINAL_EMPTY, null, null, null);
        }
        for (ProposalChapter chapter : proposalService.getChapters(input.document().getId())) {
            for (ProposalSection section : proposalService.getSections(chapter.getId())) {
                if (proposalService.getBlocks(section.getId()).isEmpty()) {
                    tally.hit(FINAL_EMPTY, section.getTitle(), null, null);
                }
            }
        }
        if (!ProposalAssembleService.sameContent(input.latest().getContentJson(), input.built())) {
            tally.hit(FINAL_BEHIND, null, input.latest().getVersionLabel(), null);
        }
        return tally.toMap(fileName);
    }

    /**
     * BIZ-148 (CR-210 8차): 필수 서류마다 문서 구성의 어느 문서 마지막 판에 붙었는지 본다.
     * 같은 내용의 다른 올림이 붙었으면 붙은 것이다. 걸린 자리는 붙지 않은 서류의 파일 이름이다
     */
    private Map<String, Object> checkRequired(List<DocumentInput> inputs, List<Required> required) {
        List<UUID> placedIds = new ArrayList<>();
        for (DocumentInput input : inputs) {
            if (input.latest() != null) {
                RequiredClientDocuments.placedAttachments(DocumentRenderModel.parse(input.latest().getContentJson()))
                        .forEach(a -> placedIds.add(a.documentId()));
            }
        }
        Set<String> placedKeys = new HashSet<>(requiredClientDocuments.contentKeys(placedIds).values());
        Tally tally = new Tally(CLIENT_DOCUMENTS, null);
        for (Required r : required) {
            if (!placedKeys.contains(r.contentKey())) {
                tally.hit(FINAL_UNATTACHED, null, r.fileName(), null);
            }
        }
        return tally.toMap(null);
    }

    private Map<String, Object> checkPrice(UUID bidRequestId, List<String> failures) {
        Tally tally = new Tally(PRICE_XLSX, null);
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bidPriceService.adminExport(bidRequestId)))) {
            for (Sheet sheet : workbook) {
                for (Row row : sheet) {
                    for (Cell cell : row) {
                        if (cell.getCellType() == CellType.STRING && !cell.getStringCellValue().isBlank()) {
                            countText(tally, cell.getStringCellValue(), null,
                                    new CellReference(cell.getRowIndex(), cell.getColumnIndex()).formatAsString());
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("[CR-174] 최종 파일 검사 중 가격 표 엑셀을 만들지 못함: bidRequest={}", bidRequestId, e);
            tally.fail(e.getMessage());
            failures.add(PRICE_XLSX + ": " + e.getMessage());
        }
        return tally.toMap("price_table.xlsx");
    }

    /**
     * BIZ-148 (CR-173 4회차, CR-210 11차): 쪽수 제한이 있으면 문서 PDF 의 쪽 수에서 빼는 것(표지, 목차 쪽, 간지,
     * 고객 서류 붙임 쪽)을 뺀 값을 맞댄다.
     * 쪽수 제한이 없으면 세지 않는다
     */
    private static void countPages(Tally tally, DocumentPdfService.Exported pdf) {
        Integer limit = pdf.format() == null ? null : pdf.format().pageLimit();
        if (limit == null || pdf.pages() == null) {
            return;
        }
        int counted = pdf.pages().counted(pdf.format());
        if (counted > limit) {
            tally.pageHit(counted, limit);
        }
    }

    /** 자리표시는 내부 표기로 다시 세지 않도록 지운 글에서 내부 표기를 센다 */
    private static void countText(Tally tally, String text, String sectionTitle, String cell) {
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            tally.hit(FINAL_PLACEHOLDER, sectionTitle, m.group(), cell);
        }
        String rest = PLACEHOLDER.matcher(text).replaceAll(" ");
        for (SectionBodyCheck.Hit hit : SectionBodyCheck.markers(Arrays.asList(rest.split("\n")))) {
            tally.hit(FINAL_MARKER, sectionTitle, hit.quote(), cell);
        }
    }

    /** 파일 하나의 사유별 수와 걸린 자리 */
    private static final class Tally {
        private final String fileKind;
        private final DocumentType documentType;
        private final Map<String, Long> counts = new LinkedHashMap<>();
        private final List<Map<String, Object>> hits = new ArrayList<>();
        private String failureReason;

        Tally(String fileKind, DocumentType documentType) {
            this.fileKind = fileKind;
            this.documentType = documentType;
        }

        void hit(String code, String sectionTitle, String quote, String cell) {
            counts.merge(code, 1L, Long::sum);
            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("code", code);
            hit.put("documentType", documentType == null ? null : documentType.name());
            hit.put("sectionTitle", sectionTitle);
            hit.put("quote", quote);
            hit.put("cell", cell);
            hits.add(hit);
        }

        /** 쪽수 제한을 넘은 파일. 걸린 자리는 절 제목과 인용 대신 센 쪽수와 제한이다 */
        void pageHit(int pageCount, int pageLimit) {
            counts.merge(FINAL_PAGE_LIMIT, 1L, Long::sum);
            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("code", FINAL_PAGE_LIMIT);
            hit.put("documentType", documentType == null ? null : documentType.name());
            hit.put("pageCount", pageCount);
            hit.put("pageLimit", pageLimit);
            hits.add(hit);
        }

        void fail(String message) {
            failureReason = truncate(message == null ? "" : message);
        }

        Map<String, Object> toMap(String fileName) {
            Map<String, Object> file = new LinkedHashMap<>();
            file.put("fileKind", fileKind);
            file.put("documentType", documentType == null ? null : documentType.name());
            file.put("fileName", fileName);
            file.put("counts", counts);
            file.put("hits", hits);
            file.put("failureReason", failureReason);
            return file;
        }
    }

    private List<DocumentInput> inputs(UUID bidRequestId, DocumentComposition composition) {
        List<DocumentInput> inputs = new ArrayList<>();
        for (DocumentType type : composition.documents()) {
            BidDocument document = bidDocumentService.findOptionalByBidRequestAndType(bidRequestId, type).orElse(null);
            BidDocumentVersion latest = document == null ? null
                    : versionRepository.findLatestVersion(document.getId()).orElse(null);
            Map<String, Object> built = document == null ? null : assembleService.buildDocument(document.getId());
            EffectiveFormat format = document == null ? null : submissionFormatService.effective(document);
            inputs.add(new DocumentInput(type, document, latest, built, format));
        }
        return inputs;
    }

    /**
     * BIZ-148: 문서마다 종류, 마지막 판 번호, 지금 절 본문으로 묶은 글, 그릴 문서 서식과 가격 표 줄(CLIN, 연차, 수량, 단가).
     * CR-210 8차: 필수 서류 칸의 서류(내용 키와 쪽 수)도 입력이다. 칸을 바꾸면 붙일 쪽과 붙지 않은 서류가 달라진다
     */
    private String inputHash(List<DocumentInput> inputs, PriceTable price, List<Required> required) {
        StringBuilder sb = new StringBuilder();
        for (DocumentInput input : inputs) {
            sb.append(input.type().name()).append('\u0001')
                    .append(input.latest() == null ? "" : input.latest().getVersionNo()).append('\u0001')
                    .append(input.built() == null ? "" : json(input.built())).append('\u0001')
                    .append(input.format() == null ? "" : input.format().fingerprint()).append('\u0002');
        }
        for (Period period : price.periods()) {
            for (Line line : period.lines()) {
                sb.append(line.clin()).append('\u0001').append(period.period()).append('\u0001')
                        .append(plain(line.quantity())).append('\u0001').append(plain(line.unitPrice())).append('\u0002');
            }
        }
        required.stream()
                .map(r -> r.contentKey() + '\u0001' + (r.pageCount() == null ? "" : r.pageCount()))
                .sorted()
                .forEach(r -> sb.append(r).append('\u0002'));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean hasPrice(DocumentComposition composition, PriceTable price) {
        return composition.priceOwner() != null && !BidPriceService.NOT_APPLICABLE.equals(price.status())
                && price.lineCount() > 0;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private String json(Object value) {
        try {
            return hashMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("문서 글을 읽지 못했습니다", e);
        }
    }

    @SuppressWarnings("unchecked")
    private View view(FinalFileCheck check, boolean stale) {
        Object files = check.getResultJson() == null ? null : check.getResultJson().get("files");
        return new View(check.getId(), check.getStatus(), analysisService.person(check.getCheckedBy()),
                check.getCheckedAt(), stale, check.getFailureReason(),
                files instanceof List<?> list ? (List<Map<String, Object>>) list : List.of());
    }

    private BidRequest bidRequest(UUID bidRequestId) {
        return bidRequestRepository.findByIdWithDetails(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private static String truncate(String s) {
        return s.length() > REASON_MAX ? s.substring(0, REASON_MAX) : s;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
