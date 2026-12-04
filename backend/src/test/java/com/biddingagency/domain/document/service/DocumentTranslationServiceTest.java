package com.biddingagency.domain.document.service;

import com.biddingagency.domain.document.DocumentTranslationException;
import com.biddingagency.domain.document.dto.DocumentTranslationView;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentTranslation;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.DocumentStatus;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.entity.TranslationStatus;
import com.biddingagency.domain.document.repository.BidDocumentRepository;
import com.biddingagency.domain.document.repository.BidDocumentTranslationRepository;
import com.biddingagency.domain.document.repository.BidDocumentVersionRepository;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TC-DOC-708 ~ TC-DOC-722 (CR-215, BIZ-169, BIZ-070): 한글 번역 시작, 실행, 조회, 서버 재시작.
 * 번역 줄 저장소는 메모리 표로 흉내 내고 워크플로우는 Mock 이다.
 */
class DocumentTranslationServiceTest {

    private static final UUID DOC_ID = UUID.randomUUID();
    private static final UUID MEMBER_ID = UUID.randomUUID();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-04T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    private BidDocumentRepository documentRepository;
    private BidDocumentVersionRepository versionRepository;
    private BidDocumentTranslationRepository translationRepository;
    private LLMPlatformClient llm;
    private Executor executor;
    private final List<BidDocumentTranslation> rows = new ArrayList<>();
    private BidDocument document;

    @BeforeEach
    void setUp() {
        documentRepository = mock(BidDocumentRepository.class);
        versionRepository = mock(BidDocumentVersionRepository.class);
        translationRepository = mock(BidDocumentTranslationRepository.class);
        llm = mock(LLMPlatformClient.class);
        executor = mock(Executor.class);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(executor).execute(any());

        document = BidDocument.builder()
                .documentType(DocumentType.TECHNICAL_PROPOSAL)
                .status(DocumentStatus.DRAFT)
                .currentVersionNo(3)
                .build();
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(document));
        when(versionRepository.findByDocumentIdAndVersionNo(eq(DOC_ID), any())).thenReturn(Optional.empty());

        when(translationRepository.findById(any())).thenAnswer(inv ->
                rows.stream().filter(r -> r.getId().equals(inv.getArgument(0))).findFirst());
        when(translationRepository.existsByDocumentIdAndVersionNo(any(), any(Integer.class)))
                .thenAnswer(inv -> row(inv.getArgument(1)).isPresent());
        when(translationRepository.findForUpdate(any(), any(Integer.class))).thenAnswer(inv -> row(inv.getArgument(1)));
        when(translationRepository.findByDocumentIdAndVersionNo(any(), any(Integer.class)))
                .thenAnswer(inv -> row(inv.getArgument(1)));
        when(translationRepository.saveAndFlush(any())).thenAnswer(inv -> store(inv.getArgument(0)));
        when(translationRepository.findByStatus(any())).thenAnswer(inv ->
                rows.stream().filter(r -> r.getStatus() == inv.getArgument(0)).toList());
        when(translationRepository.findFirstByDocumentIdAndVersionNoLessThanAndStatusOrderByVersionNoDesc(
                any(), any(Integer.class), any())).thenAnswer(inv -> rows.stream()
                .filter(r -> r.getVersionNo() < (int) inv.getArgument(1) && r.getStatus() == inv.getArgument(2))
                .max(Comparator.comparingInt(BidDocumentTranslation::getVersionNo)));
    }

    private DocumentTranslationService service(int chunkChars) {
        TransactionTemplate tx = new TransactionTemplate(mock(PlatformTransactionManager.class));
        return new DocumentTranslationService(documentRepository, versionRepository, translationRepository,
                llm, tx, executor, CLOCK, chunkChars);
    }

    private Optional<BidDocumentTranslation> row(int versionNo) {
        return rows.stream().filter(r -> r.getVersionNo() == versionNo).findFirst();
    }

    private BidDocumentTranslation store(BidDocumentTranslation t) {
        if (t.getId() == null) {
            ReflectionTestUtils.setField(t, "id", UUID.randomUUID());
        }
        if (!rows.contains(t)) {
            rows.add(t);
        }
        return t;
    }

    private BidDocumentTranslation existing(int versionNo, TranslationStatus status) {
        BidDocumentTranslation t = store(BidDocumentTranslation.start(DOC_ID, versionNo, 1, MEMBER_ID, NOW));
        if (status == TranslationStatus.DONE) {
            t.markDone(Map.of("type", "doc", "content", List.of()), NOW);
        } else if (status == TranslationStatus.FAILED) {
            t.markFailed("앞 실패", NOW);
        }
        return t;
    }

    private static Map<String, Object> paragraph(String text) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("type", "text");
        t.put("text", text);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "paragraph");
        p.put("content", new ArrayList<>(List.of(t)));
        return p;
    }

    private void version(int versionNo, Map<String, Object> content) {
        BidDocumentVersion v = BidDocumentVersion.builder()
                .document(document).versionNo(versionNo).contentJson(content)
                .editedBy(MEMBER_ID).editedAt(NOW).build();
        when(versionRepository.findByDocumentIdAndVersionNo(DOC_ID, versionNo)).thenReturn(Optional.of(v));
    }

    /** 칸마다 8자인 문단 셋. 조각 글자 수 10 이면 조각 셋이다 */
    private void threeChunkVersion(int versionNo) {
        version(versionNo, new LinkedHashMap<>(Map.of("type", "doc", "content",
                new ArrayList<>(List.of(paragraph("Alpha aa"), paragraph("Bravo bb"), paragraph("Charl cc"))))));
    }

    private static List<Map<String, Object>> answer(Object... idAndKo) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < idAndKo.length; i += 2) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", idAndKo[i]);
            m.put("ko", idAndKo[i + 1]);
            out.add(m);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static int sentId(List<?> segments) {
        return (int) ((Map<String, Object>) segments.get(0)).get("id");
    }

    @Test
    @DisplayName("IT-10-204 3 TC-DOC-708 응답대조_칸빠짐_실패")
    void missingSegmentFails() {
        threeChunkVersion(3);
        when(llm.translateDocumentSegments(anyString(), anyList())).thenReturn(answer(1, "알파", 2, "브라보"));

        service(6000).start(DOC_ID, 3, MEMBER_ID);

        BidDocumentTranslation t = row(3).orElseThrow();
        assertThat(t.getStatus()).isEqualTo(TranslationStatus.FAILED);
        assertThat(t.getFailureReason()).contains("응답 항목 수가 맞지 않습니다(보낸 항목 3, 받은 항목 2");
        assertThat(t.getContentJson()).isNull();
    }

    @Test
    @DisplayName("IT-10-204 4 TC-DOC-709 응답대조_빈한글_실패")
    void blankKoreanFails() {
        threeChunkVersion(3);
        when(llm.translateDocumentSegments(anyString(), anyList()))
                .thenReturn(answer(1, "알파", 2, " ", 3, "찰리"));

        service(6000).start(DOC_ID, 3, MEMBER_ID);

        assertThat(row(3).orElseThrow().getStatus()).isEqualTo(TranslationStatus.FAILED);
        assertThat(row(3).orElseThrow().getFailureReason()).contains("빈 한글 항목이 1개");
    }

    @Test
    @DisplayName("TC-DOC-710 시작_같은판번역중_새로안함")
    void runningReturnsSameRow() {
        threeChunkVersion(3);
        BidDocumentTranslation running = existing(3, TranslationStatus.RUNNING);

        DocumentTranslationService.StartResult result = service(6000).start(DOC_ID, 3, MEMBER_ID);

        assertThat(result.started()).isFalse();
        assertThat(result.translation()).isSameAs(running);
        verify(executor, never()).execute(any());
    }

    @Test
    @DisplayName("TC-DOC-710 시작_동시에줄만들기_먼저만든줄받음")
    void uniqueRaceReturnsFirstRow() {
        threeChunkVersion(3);
        BidDocumentTranslation first = BidDocumentTranslation.start(DOC_ID, 3, 1, UUID.randomUUID(), NOW);
        doAnswer(inv -> false).when(translationRepository).existsByDocumentIdAndVersionNo(any(), any(Integer.class));
        doAnswer(inv -> {
            store(first);
            throw new DataIntegrityViolationException("uk_bid_document_translations_doc_version");
        }).when(translationRepository).saveAndFlush(any());

        DocumentTranslationService.StartResult result = service(6000).start(DOC_ID, 3, MEMBER_ID);

        assertThat(result.started()).isFalse();
        assertThat(result.translation()).isSameAs(first);
        verify(executor, never()).execute(any());
    }

    @Test
    @DisplayName("TC-DOC-711 시작_같은판번역끝_409")
    void doneConflicts() {
        threeChunkVersion(3);
        existing(3, TranslationStatus.DONE);

        assertThatThrownBy(() -> service(6000).start(DOC_ID, 3, MEMBER_ID))
                .isInstanceOfSatisfying(DocumentTranslationException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getCode()).isEqualTo("TRANSLATION_ALREADY_DONE");
                });
    }

    @Test
    @DisplayName("TC-DOC-712 시작_보낼글없음_409")
    void nothingToTranslate() {
        Map<String, Object> evidence = new LinkedHashMap<>(Map.of("type", "evidencePages",
                "attrs", Map.of("fileName", "license.pdf")));
        version(3, new LinkedHashMap<>(Map.of("type", "doc", "content", new ArrayList<>(List.of(evidence)))));

        assertThatThrownBy(() -> service(6000).start(DOC_ID, 3, MEMBER_ID))
                .isInstanceOfSatisfying(DocumentTranslationException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getCode()).isEqualTo("NOTHING_TO_TRANSLATE");
                });
        verify(translationRepository, never()).saveAndFlush(any());
        assertThat(rows).isEmpty();
    }

    @Test
    @DisplayName("IT-10-201 2 TC-DOC-713 시작_실패한판다시번역")
    void failedRestartsFromZero() {
        threeChunkVersion(3);
        BidDocumentTranslation failed = store(BidDocumentTranslation.start(DOC_ID, 3, 5, MEMBER_ID, NOW));
        failed.recordChunkDone(2);
        failed.markFailed("조각 3/5 번역이 시한을 초과했습니다.", NOW);
        doAnswer(inv -> null).when(executor).execute(any());

        DocumentTranslationService.StartResult result = service(6000).start(DOC_ID, 3, MEMBER_ID);

        assertThat(result.started()).isTrue();
        assertThat(result.translation()).isSameAs(failed);
        assertThat(failed.getStatus()).isEqualTo(TranslationStatus.RUNNING);
        assertThat(failed.getChunkDone()).isZero();
        assertThat(failed.getChunkTotal()).isEqualTo(1);
        assertThat(failed.getFailureReason()).isNull();
        verify(executor, times(1)).execute(any());
    }

    @Test
    @DisplayName("TC-DOC-714 시작_없는판_404")
    void missingVersionNotFound() {
        assertThatThrownBy(() -> service(6000).start(DOC_ID, 9, MEMBER_ID))
                .isInstanceOfSatisfying(DocumentTranslationException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("IT-10-205 5 TC-DOC-715 실행_조각순서대로_번역끝")
    @SuppressWarnings("unchecked")
    void runsChunksInOrderOnTranslationExecutor() {
        threeChunkVersion(3);
        when(llm.translateDocumentSegments(anyString(), anyList())).thenAnswer(inv -> {
            int id = sentId(inv.getArgument(1));
            return answer(id, "한글 " + id);
        });

        DocumentTranslationService.StartResult result = service(10).start(DOC_ID, 3, MEMBER_ID);

        verify(executor, times(1)).execute(any());
        ArgumentCaptor<List<Map<String, Object>>> sent = ArgumentCaptor.forClass(List.class);
        InOrder order = inOrder(llm);
        order.verify(llm, times(3)).translateDocumentSegments(eq("TECHNICAL_PROPOSAL"), sent.capture());
        assertThat(sent.getAllValues()).extracting(DocumentTranslationServiceTest::sentId).containsExactly(1, 2, 3);
        BidDocumentTranslation t = result.translation();
        assertThat(t.getStatus()).isEqualTo(TranslationStatus.DONE);
        assertThat(t.getChunkDone()).isEqualTo(3);
        assertThat(t.getChunkTotal()).isEqualTo(3);
        List<Object> blocks = (List<Object>) t.getContentJson().get("content");
        assertThat(((Map<String, Object>) blocks.get(2)).get("content"))
                .isEqualTo(List.of(Map.of("type", "text", "text", "한글 3")));
    }

    @Test
    @DisplayName("IT-10-201 1 TC-DOC-716 실행_둘째조각실패_번역실패")
    void secondChunkFailureStops() {
        threeChunkVersion(3);
        when(llm.translateDocumentSegments(anyString(), anyList()))
                .thenReturn(answer(1, "알파"))
                .thenThrow(new LLMPlatformException("워크플로우 실행 실패: runId=r2"));

        service(10).start(DOC_ID, 3, MEMBER_ID);

        verify(llm, times(2)).translateDocumentSegments(anyString(), anyList());
        BidDocumentTranslation t = row(3).orElseThrow();
        assertThat(t.getStatus()).isEqualTo(TranslationStatus.FAILED);
        assertThat(t.getChunkDone()).isEqualTo(1);
        assertThat(t.getFailureReason()).startsWith("조각 2/3 번역에 실패했습니다.");
        assertThat(t.getContentJson()).isNull();
    }

    @Test
    @DisplayName("IT-10-201 3 TC-DOC-717 시작_대기칸가득_번역실패")
    void queueFullFails() {
        threeChunkVersion(3);
        doThrow(new RejectedExecutionException("full")).when(executor).execute(any());

        DocumentTranslationService.StartResult result = service(6000).start(DOC_ID, 3, MEMBER_ID);

        assertThat(result.started()).isTrue();
        assertThat(result.translation().getStatus()).isEqualTo(TranslationStatus.FAILED);
        assertThat(result.translation().getFailureReason())
                .isEqualTo("번역 대기가 가득 찼습니다. 잠시 뒤 다시 번역해 주세요.");
    }

    @Test
    @DisplayName("IT-10-201 4 TC-DOC-718 서버시작_번역중을실패로")
    void restartFailsRunning() {
        BidDocumentTranslation a = existing(1, TranslationStatus.RUNNING);
        BidDocumentTranslation b = existing(2, TranslationStatus.RUNNING);
        BidDocumentTranslation done = existing(3, TranslationStatus.DONE);

        int failed = service(6000).failInterrupted();

        assertThat(failed).isEqualTo(2);
        assertThat(List.of(a, b)).allSatisfy(t -> {
            assertThat(t.getStatus()).isEqualTo(TranslationStatus.FAILED);
            assertThat(t.getFailureReason()).isEqualTo("서버가 다시 시작되어 번역이 멈췄습니다.");
        });
        assertThat(done.getStatus()).isEqualTo(TranslationStatus.DONE);
        assertThat(done.getContentJson()).isNotNull();
    }

    @Test
    @DisplayName("TC-DOC-719 조회_그판번역끝")
    void viewDoneVersion() {
        existing(3, TranslationStatus.DONE);

        DocumentTranslationView view = service(6000).view(DOC_ID, 3);

        assertThat(view.versionNo()).isEqualTo(3);
        assertThat(view.current().versionNo()).isEqualTo(3);
        assertThat(view.current().contentJson()).isNotNull();
        assertThat(view.previous()).isNull();
    }

    @Test
    @DisplayName("TC-DOC-720 조회_그판없음_예전판번역")
    void viewPreviousDone() {
        existing(1, TranslationStatus.DONE);

        DocumentTranslationView view = service(6000).view(DOC_ID, null);

        assertThat(view.versionNo()).isEqualTo(3);
        assertThat(view.current()).isNull();
        assertThat(view.previous().versionNo()).isEqualTo(1);
        assertThat(view.previous().contentJson()).isNotNull();
    }

    @Test
    @DisplayName("TC-DOC-721 조회_그판번역중_예전판함께")
    void viewRunningWithPrevious() {
        existing(2, TranslationStatus.DONE);
        existing(3, TranslationStatus.RUNNING);

        DocumentTranslationView view = service(6000).view(DOC_ID, 3);

        assertThat(view.current().status()).isEqualTo(TranslationStatus.RUNNING);
        assertThat(view.current().contentJson()).isNull();
        assertThat(view.previous().versionNo()).isEqualTo(2);
    }

    @Test
    @DisplayName("TC-DOC-722 조회_뒤판번역은안줌")
    void viewIgnoresLaterVersion() {
        existing(3, TranslationStatus.DONE);

        DocumentTranslationView view = service(6000).view(DOC_ID, 2);

        assertThat(view.current()).isNull();
        assertThat(view.previous()).isNull();
    }
}
