package com.biddingagency.domain.document.service;

import com.biddingagency.config.JpaConfig;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentTranslation;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.repository.BidDocumentRepository;
import com.biddingagency.domain.document.repository.BidDocumentTranslationRepository;
import com.biddingagency.domain.document.repository.BidDocumentVersionRepository;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * TC-DOC-735, 736 (CR-215): 같은 판 번역을 동시에 두 번 시작하거나 다시 번역해도 줄은 하나, 실행은 한 번이고 두 요청 모두 그 줄을 받는다.
 * 두 요청이 서로의 DB 잠금을 기다리다 한쪽이 끊기는 일은 실제 잠금이 맞물려야 나므로 상용과 같은 판의 MariaDB 로 본다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
@Testcontainers(disabledWithoutDocker = true)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DocumentTranslationConcurrencyTest {

    private static final int ROUNDS = 20;

    @Container
    static final MariaDBContainer<?> DB = new MariaDBContainer<>("mariadb:10.11.10");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        // 상용 앱처럼 MySQL 드라이버로 MariaDB 에 붙고 표는 Flyway 로 만든다
        registry.add("spring.datasource.url", () -> "jdbc:mysql://" + DB.getHost() + ":" + DB.getMappedPort(3306)
                + "/" + DB.getDatabaseName() + "?useSSL=false&allowPublicKeyRetrieval=true");
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.datasource.username", DB::getUsername);
        registry.add("spring.datasource.password", DB::getPassword);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MariaDBDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.flyway.enabled", () -> "true");
        // 번역 줄만 보므로 문서, 의뢰, 회원 줄은 만들지 않는다. 외래 키 검사만 끄고 번역 표의 유니크 색인은 상용 그대로다
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET FOREIGN_KEY_CHECKS=0");
    }

    @Autowired
    private BidDocumentTranslationRepository translationRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("TC-DOC-735 시작_같은판동시두요청_한줄만생기고둘다그줄받음")
    void concurrentStartsShareOneRow() throws Exception {
        UUID docId = UUID.randomUUID();
        DocumentTranslationService service = service(docId);

        List<String> errors = raceEveryVersion(service, docId);

        assertThat(errors).isEmpty();
        assertThat(translationRepository.findAll()).filteredOn(t -> t.getDocumentId().equals(docId))
                .hasSize(ROUNDS);
    }

    @Test
    @DisplayName("TC-DOC-736 다시번역_실패한판동시두요청_한번만다시시작")
    void concurrentRestartsOfFailedStartOnce() throws Exception {
        UUID docId = UUID.randomUUID();
        DocumentTranslationService service = service(docId);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int vno = 1; vno <= ROUNDS; vno++) {
            int round = vno;
            tx.executeWithoutResult(status -> {
                BidDocumentTranslation failed = BidDocumentTranslation.start(docId, round, 1, UUID.randomUUID(),
                        LocalDateTime.now());
                failed.markFailed("번역 실패", LocalDateTime.now());
                translationRepository.saveAndFlush(failed);
            });
        }

        List<String> errors = raceEveryVersion(service, docId);

        assertThat(errors).isEmpty();
        assertThat(translationRepository.findAll()).filteredOn(t -> t.getDocumentId().equals(docId))
                .hasSize(ROUNDS).allSatisfy(t -> assertThat(t.isRunning()).isTrue());
    }

    /** 판마다 두 요청을 한꺼번에 보내고, 한 요청만 새로 시작했고 둘이 같은 줄을 받았는지 본다. 끊긴 요청은 오류로 모은다 */
    private List<String> raceEveryVersion(DocumentTranslationService service, UUID docId) throws Exception {
        List<String> errors = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int vno = 1; vno <= ROUNDS; vno++) {
                int round = vno;
                CyclicBarrier together = new CyclicBarrier(2);
                List<Future<DocumentTranslationService.StartResult>> calls = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    calls.add(pool.submit(() -> {
                        together.await(10, TimeUnit.SECONDS);
                        return service.start(docId, round, UUID.randomUUID());
                    }));
                }
                List<DocumentTranslationService.StartResult> results = new ArrayList<>();
                for (Future<DocumentTranslationService.StartResult> call : calls) {
                    try {
                        results.add(call.get(30, TimeUnit.SECONDS));
                    } catch (ExecutionException e) {
                        errors.add("판 " + round + ": " + e.getCause());
                    }
                }
                if (results.size() == 2) {
                    assertThat(results).as("판 %d 새로 시작한 요청 수", round)
                            .filteredOn(DocumentTranslationService.StartResult::started).hasSize(1);
                    assertThat(results.get(0).translation().getId()).as("판 %d 두 요청이 받은 줄", round)
                            .isEqualTo(results.get(1).translation().getId());
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return errors;
    }

    private DocumentTranslationService service(UUID docId) {
        BidDocumentRepository documentRepository = mock(BidDocumentRepository.class);
        BidDocumentVersionRepository versionRepository = mock(BidDocumentVersionRepository.class);
        BidDocument document = BidDocument.builder().currentVersionNo(ROUNDS).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(document));
        when(versionRepository.findByDocumentIdAndVersionNo(eq(docId), any())).thenAnswer(inv ->
                Optional.of(BidDocumentVersion.builder().document(document).versionNo(inv.getArgument(1))
                        .contentJson(oneParagraph()).editedBy(UUID.randomUUID())
                        .editedAt(LocalDateTime.now()).build()));
        Clock clock = Clock.system(ZoneId.of("Asia/Seoul"));
        // 번역 실행은 이 시험이 보는 것이 아니므로 실행 줄에 넣기만 하고 돌리지 않는다
        return new DocumentTranslationService(documentRepository, versionRepository, translationRepository,
                mock(LLMPlatformClient.class), new TransactionTemplate(transactionManager), task -> { }, clock, 6000);
    }

    private static Map<String, Object> oneParagraph() {
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("type", "text");
        text.put("text", "Technical approach");
        Map<String, Object> paragraph = new LinkedHashMap<>();
        paragraph.put("type", "paragraph");
        paragraph.put("content", new ArrayList<>(List.of(text)));
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("type", "doc");
        doc.put("content", new ArrayList<>(List.of(paragraph)));
        return doc;
    }
}
