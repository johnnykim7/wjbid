package com.biddingagency.domain.document.service;

import com.biddingagency.domain.document.DocumentTranslationException;
import com.biddingagency.domain.document.dto.DocumentTranslationDto;
import com.biddingagency.domain.document.dto.DocumentTranslationView;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentTranslation;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.TranslationStatus;
import com.biddingagency.domain.document.repository.BidDocumentRepository;
import com.biddingagency.domain.document.repository.BidDocumentTranslationRepository;
import com.biddingagency.domain.document.repository.BidDocumentVersionRepository;
import com.biddingagency.domain.document.service.TranslationSegments.Segment;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import com.biddingagency.integration.llmplatform.WorkflowErrorKind;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * 문서 판 한글 번역 (CR-215, BID-EDIT-004, BIZ-169). 관리자가 누를 때만 판 하나를 번역해 따로 둔 표에 저장한다.
 * 번역기(Aimbase 실행기)는 한 번에 한 건만 받으므로 공고 번역과 같은 번역 전용 실행 줄에서 조각을 하나씩 부른다(BIZ-070).
 * 워크플로우를 기다리는 동안 DB 연결을 잡지 않도록 조각마다 짧게 저장한다.
 */
@Slf4j
@Service
public class DocumentTranslationService {

    static final String QUEUE_FULL_REASON = "번역 대기가 가득 찼습니다. 잠시 뒤 다시 번역해 주세요.";
    static final String RESTART_REASON = "서버가 다시 시작되어 번역이 멈췄습니다.";

    /** started 는 이번 요청이 번역을 새로 시작했는지다. 이미 번역 중인 줄을 돌려주면 false 다 */
    public record StartResult(BidDocumentTranslation translation, boolean started) {
    }

    private record Work(String documentType, Map<String, Object> content) {
    }

    private final BidDocumentRepository documentRepository;
    private final BidDocumentVersionRepository versionRepository;
    private final BidDocumentTranslationRepository translationRepository;
    private final LLMPlatformClient llmPlatformClient;
    private final TransactionTemplate transactionTemplate;
    private final Executor translationExecutor;
    private final Clock clock;
    private final int chunkChars;

    public DocumentTranslationService(BidDocumentRepository documentRepository,
                                      BidDocumentVersionRepository versionRepository,
                                      BidDocumentTranslationRepository translationRepository,
                                      LLMPlatformClient llmPlatformClient,
                                      TransactionTemplate transactionTemplate,
                                      @Qualifier("translationExecutor") Executor translationExecutor,
                                      Clock clock,
                                      @Value("${app.document-translation.chunk-chars}") int chunkChars) {
        this.documentRepository = documentRepository;
        this.versionRepository = versionRepository;
        this.translationRepository = translationRepository;
        this.llmPlatformClient = llmPlatformClient;
        this.transactionTemplate = transactionTemplate;
        this.translationExecutor = translationExecutor;
        this.clock = clock;
        this.chunkChars = chunkChars;
    }

    @Transactional(readOnly = true)
    public DocumentTranslationView view(UUID documentId, Integer versionNo) {
        BidDocument doc = documentRepository.findById(documentId)
                .orElseThrow(DocumentTranslationException::notFound);
        int vno = versionNo != null ? versionNo : doc.getCurrentVersionNo();
        BidDocumentTranslation current = translationRepository.findByDocumentIdAndVersionNo(documentId, vno)
                .orElse(null);
        BidDocumentTranslation previous = current != null && current.isDone() ? null
                : translationRepository.findFirstByDocumentIdAndVersionNoLessThanAndStatusOrderByVersionNoDesc(
                        documentId, vno, TranslationStatus.DONE).orElse(null);
        return new DocumentTranslationView(vno, DocumentTranslationDto.from(current),
                DocumentTranslationDto.from(previous));
    }

    public StartResult start(UUID documentId, Integer versionNo, UUID memberId) {
        BidDocument doc = documentRepository.findById(documentId)
                .orElseThrow(DocumentTranslationException::notFound);
        int vno = versionNo != null ? versionNo : doc.getCurrentVersionNo();
        BidDocumentVersion version = versionRepository.findByDocumentIdAndVersionNo(documentId, vno)
                .orElseThrow(DocumentTranslationException::notFound);
        int chunkTotal = TranslationSegments.chunk(TranslationSegments.collect(version.getContentJson()), chunkChars)
                .size();
        if (chunkTotal == 0) {
            throw DocumentTranslationException.nothingToTranslate();
        }

        StartResult claimed;
        try {
            claimed = transactionTemplate.execute(status -> claim(documentId, vno, chunkTotal, memberId));
        } catch (DataIntegrityViolationException e) {
            // 두 요청이 같은 판 줄을 동시에 만들면 유니크에 걸린 쪽은 먼저 만든 줄을 받는다
            BidDocumentTranslation existing = transactionTemplate.execute(status ->
                    translationRepository.findByDocumentIdAndVersionNo(documentId, vno).orElseThrow(() -> e));
            return new StartResult(existing, false);
        }
        if (!claimed.started()) {
            return claimed;
        }

        UUID translationId = claimed.translation().getId();
        try {
            translationExecutor.execute(() -> run(translationId));
        } catch (RejectedExecutionException e) {
            log.warn("[CR-215] 번역 대기열이 가득 차 번역을 넣지 못함: translation={}", translationId);
            BidDocumentTranslation failed = transactionTemplate.execute(status -> {
                BidDocumentTranslation t = translationRepository.findById(translationId).orElseThrow();
                t.markFailed(QUEUE_FULL_REASON, now());
                return t;
            });
            return new StartResult(failed, true);
        }
        log.info("[CR-215] 한글 번역 시작: document={}, version={}, chunks={}", documentId, vno, chunkTotal);
        return claimed;
    }

    private StartResult claim(UUID documentId, int vno, int chunkTotal, UUID memberId) {
        // 줄이 없는 자리를 잠가 읽으면 동시에 온 두 요청이 서로의 빈자리 잠금을 기다리다 한쪽이 교착으로 끊긴다.
        // 없으면 잠그지 않고 바로 넣고, 동시에 넣은 쪽은 유니크 키에 걸려 start 에서 먼저 만든 줄을 받는다
        if (!translationRepository.existsByDocumentIdAndVersionNo(documentId, vno)) {
            BidDocumentTranslation created = translationRepository.saveAndFlush(
                    BidDocumentTranslation.start(documentId, vno, chunkTotal, memberId, now()));
            return new StartResult(created, true);
        }
        BidDocumentTranslation found = translationRepository.findForUpdate(documentId, vno)
                .orElseThrow(DocumentTranslationException::notFound);
        if (found.isRunning()) {
            return new StartResult(found, false);
        }
        if (found.isDone()) {
            throw DocumentTranslationException.alreadyDone();
        }
        found.restart(chunkTotal, memberId, now());
        return new StartResult(found, true);
    }

    void run(UUID translationId) {
        try {
            Work work = transactionTemplate.execute(status -> loadWork(translationId));
            if (work == null) {
                return;
            }
            List<List<Segment>> chunks = TranslationSegments.chunk(TranslationSegments.collect(work.content()),
                    chunkChars);
            Map<Integer, String> koById = new HashMap<>();
            for (int i = 0; i < chunks.size(); i++) {
                koById.putAll(translateChunk(work.documentType(), chunks.get(i), (i + 1) + "/" + chunks.size()));
                int done = i + 1;
                transactionTemplate.executeWithoutResult(status ->
                        translationRepository.findById(translationId).ifPresent(t -> t.recordChunkDone(done)));
            }
            Map<String, Object> translated = TranslationSegments.rebuild(work.content(), koById);
            transactionTemplate.executeWithoutResult(status ->
                    translationRepository.findById(translationId).ifPresent(t -> t.markDone(translated, now())));
            log.info("[CR-215] 한글 번역 완료: translation={}, chunks={}", translationId, chunks.size());
        } catch (TranslationFailure e) {
            fail(translationId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("[CR-215] 한글 번역 중 오류: translation={}", translationId, e);
            fail(translationId, "번역 중 서버 오류가 발생했습니다. " + e.getMessage());
        }
    }

    private Work loadWork(UUID translationId) {
        BidDocumentTranslation t = translationRepository.findById(translationId).orElse(null);
        if (t == null || !t.isRunning()) {
            return null;
        }
        BidDocument doc = documentRepository.findById(t.getDocumentId()).orElseThrow();
        BidDocumentVersion version = versionRepository.findByDocumentIdAndVersionNo(t.getDocumentId(), t.getVersionNo())
                .orElseThrow();
        return new Work(doc.getDocumentType().name(), version.getContentJson());
    }

    private Map<Integer, String> translateChunk(String documentType, List<Segment> chunk, String label) {
        List<Map<String, Object>> input = chunk.stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id());
            m.put("text", s.text());
            return m;
        }).toList();
        List<Map<String, Object>> output;
        try {
            output = llmPlatformClient.translateDocumentSegments(documentType, input);
        } catch (LLMPlatformException e) {
            if (e.getErrorKind() == WorkflowErrorKind.TIMEOUT) {
                throw new TranslationFailure("조각 " + label + " 번역이 시한을 초과했습니다.");
            }
            throw new TranslationFailure("조각 " + label + " 번역에 실패했습니다. " + e.getMessage());
        }

        Set<Integer> sent = new HashSet<>();
        chunk.forEach(s -> sent.add(s.id()));
        Map<Integer, String> koById = new HashMap<>();
        for (Map<String, Object> seg : output) {
            Integer id = toId(seg.get("id"));
            if (id != null) {
                koById.put(id, seg.get("ko") instanceof String ko ? ko : null);
            }
        }
        if (output.size() != sent.size() || !koById.keySet().equals(sent)) {
            long matched = koById.keySet().stream().filter(sent::contains).count();
            throw new TranslationFailure("조각 " + label + " 응답 항목 수가 맞지 않습니다(보낸 항목 " + sent.size()
                    + ", 받은 항목 " + output.size() + ", 맞는 항목 " + matched + ").");
        }
        long blank = koById.values().stream().filter(ko -> ko == null || ko.isBlank()).count();
        if (blank > 0) {
            throw new TranslationFailure("조각 " + label + " 응답에 빈 한글 항목이 " + blank + "개 있습니다.");
        }
        return koById;
    }

    private static Integer toId(Object raw) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        if (raw instanceof String s && s.trim().matches("\\d+")) {
            return Integer.valueOf(s.trim());
        }
        return null;
    }

    private void fail(UUID translationId, String reason) {
        log.warn("[CR-215] 한글 번역 실패: translation={}, reason={}", translationId, reason);
        transactionTemplate.executeWithoutResult(status ->
                translationRepository.findById(translationId).ifPresent(t -> t.markFailed(reason, now())));
    }

    /** 서버가 다시 시작되면 돌던 번역은 이어지지 않는다(실행 줄이 서버 안에 있다) */
    @Transactional
    public int failInterrupted() {
        List<BidDocumentTranslation> running = translationRepository.findByStatus(TranslationStatus.RUNNING);
        LocalDateTime now = now();
        running.forEach(t -> t.markFailed(RESTART_REASON, now));
        return running.size();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static final class TranslationFailure extends RuntimeException {
        TranslationFailure(String message) {
            super(message);
        }
    }
}
