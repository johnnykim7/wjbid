package com.biddingagency.domain.sharedfile.service;

import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.domain.sharedfile.SharedFileError;
import com.biddingagency.domain.sharedfile.SharedFileException;
import com.biddingagency.domain.sharedfile.entity.SharedFile;
import com.biddingagency.domain.sharedfile.entity.SharedFileLog;
import com.biddingagency.domain.sharedfile.entity.SharedFileUpload;
import com.biddingagency.domain.sharedfile.repository.SharedFileLogRepository;
import com.biddingagency.domain.sharedfile.repository.SharedFileRepository;
import com.biddingagency.domain.sharedfile.repository.SharedFileUploadRepository;
import com.biddingagency.dto.SharedFileResponses;
import com.biddingagency.integration.notification.BpNotificationClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** 조각 폴더는 실제 임시 폴더, 암호화는 진짜, DB 와 메일은 가짜로 둔다 (CR-206). */
class SharedFileUploadServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final Instant T0 = Instant.parse("2026-11-18T01:00:00Z");
    private static final String IP = "10.0.0.1";
    private static final int MB = 1024 * 1024;

    @TempDir
    Path partsRoot;

    private final Map<UUID, SharedFile> rows = new LinkedHashMap<>();
    private final Map<UUID, SharedFileUpload> uploads = new LinkedHashMap<>();
    private final List<SharedFileLog> logs = new ArrayList<>();
    private final List<String> mailedPasswords = new ArrayList<>();
    private final FakeStorage storage = new FakeStorage();

    private final SharedFileRepository fileRepository = mock(SharedFileRepository.class);
    private final SharedFileLogRepository logRepository = mock(SharedFileLogRepository.class);
    private final SharedFileUploadRepository uploadRepository = mock(SharedFileUploadRepository.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final BpNotificationClient mail = mock(BpNotificationClient.class);

    private Member alice;
    private Member bob;
    private SharedFilePolicy policy;
    private SharedFilePartStore partStore;
    private SharedFileService fileService;
    private SharedFileUploadService service;

    @BeforeEach
    void setUp() {
        alice = member("alice@example.com");
        bob = member("bob@example.com");
        given(fileRepository.save(any(SharedFile.class))).willAnswer(inv -> {
            SharedFile file = inv.getArgument(0);
            ReflectionTestUtils.setField(file, "id", UUID.randomUUID());
            rows.put(file.getId(), file);
            return file;
        });
        given(fileRepository.findByIdForUpdate(any(UUID.class))).willAnswer(inv -> Optional.ofNullable(rows.get(inv.<UUID>getArgument(0))));
        given(fileRepository.findById(any(UUID.class))).willAnswer(inv -> Optional.ofNullable(rows.get(inv.<UUID>getArgument(0))));
        given(fileRepository.existsById(any(UUID.class))).willAnswer(inv -> rows.containsKey(inv.<UUID>getArgument(0)));
        org.mockito.BDDMockito.willAnswer(inv -> rows.remove(inv.<SharedFile>getArgument(0).getId()))
                .given(fileRepository).delete(any(SharedFile.class));
        given(logRepository.save(any(SharedFileLog.class))).willAnswer(inv -> {
            logs.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        given(uploadRepository.save(any(SharedFileUpload.class))).willAnswer(inv -> {
            SharedFileUpload upload = inv.getArgument(0);
            ReflectionTestUtils.setField(upload, "id", UUID.randomUUID());
            ReflectionTestUtils.setField(upload, "createdAt", LocalDateTime.ofInstant(T0, ZONE));
            uploads.put(upload.getId(), upload);
            return upload;
        });
        given(uploadRepository.findByIdAndUploadedById(any(UUID.class), any(UUID.class))).willAnswer(inv -> {
            SharedFileUpload upload = uploads.get(inv.<UUID>getArgument(0));
            return Optional.ofNullable(upload).filter(u -> u.getUploadedById().equals(inv.getArgument(1)));
        });
        given(uploadRepository.deleteOwned(any(UUID.class), any(UUID.class))).willAnswer(inv -> {
            SharedFileUpload upload = uploads.get(inv.<UUID>getArgument(0));
            if (upload == null || !upload.getUploadedById().equals(inv.getArgument(1))) {
                return 0;
            }
            uploads.remove(upload.getId());
            return 1;
        });
        given(uploadRepository.findAllByCreatedAtBefore(any(LocalDateTime.class))).willAnswer(inv -> uploads.values().stream()
                .filter(u -> u.getCreatedAt().isBefore(inv.getArgument(0))).toList());
        given(uploadRepository.existsById(any(UUID.class))).willAnswer(inv -> uploads.containsKey(inv.<UUID>getArgument(0)));
        given(mail.sendEmail(anyString(), eq("BID_SHARED_FILE_PASSWORD"), anyMap())).willAnswer(inv -> {
            mailedPasswords.add(String.valueOf(inv.<Map<String, Object>>getArgument(2).get("password")));
            return new BpNotificationClient.SendResult(true, "r1", null);
        });

        Clock clock = Clock.fixed(T0, ZONE);
        policy = new SharedFilePolicy(settings);
        partStore = new SharedFilePartStore(partsRoot);
        SharedFileCrypto crypto = new SharedFileCrypto();
        SharedFileGate gate = new SharedFileGate(fileRepository, logRepository, crypto, policy, clock);
        fileService = new SharedFileService(fileRepository, logRepository, gate, crypto, policy, storage, mail,
                new SharedFileDownloadTickets(clock, 60), clock);
        service = new SharedFileUploadService(uploadRepository, partStore, fileService, policy, clock, 1);
    }

    private static Member member(String email) {
        Member member = Member.builder().email(email).passwordHash("x").companyName("시험").build();
        ReflectionTestUtils.setField(member, "id", UUID.randomUUID());
        return member;
    }

    private static byte[] randomBytes(int size, long seed) {
        byte[] bytes = new byte[size];
        new Random(seed).nextBytes(bytes);
        return bytes;
    }

    private void put(UUID uploadId, int index, byte[] content, Member uploader) {
        service.putPart(uploadId, index, content.length, new ByteArrayInputStream(content), uploader);
    }

    private void putAll(SharedFileResponses.UploadStarted started, byte[] content) {
        for (int i = 0; i < started.partCount(); i++) {
            int from = i * started.partBytes();
            put(started.uploadId(), i, Arrays.copyOfRange(content, from, Math.min(content.length, from + started.partBytes())), alice);
        }
    }

    private byte[] receive(UUID id, String password) throws IOException {
        SharedFileService.Download download = fileService.redeemDownloadTicket(
                fileService.issueDownloadTicket(id, password, bob, IP));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        fileService.writeContent(download, out);
        return out.toByteArray();
    }

    private boolean folderExists(UUID uploadId) {
        return Files.exists(partStore.folder(uploadId));
    }

    private List<SharedFileLog.Action> actions() {
        return logs.stream().map(SharedFileLog::getAction).toList();
    }

    private SharedFileException failure(Runnable action) {
        return catchThrowableOfType(action::run, SharedFileException.class);
    }

    @Test
    @DisplayName("TC-SHARE-034")
    void 시작_상한초과_거부() {
        SharedFileException failure = failure(() -> service.start("big.zip", 1024L * MB + 1, false, alice));

        assertThat(failure.getError()).isEqualTo(SharedFileError.TOO_LARGE);
        assertThat(uploads).isEmpty();
    }

    @Test
    @DisplayName("TC-SHARE-035")
    void 시작_빈파일_거부() {
        assertThat(failure(() -> service.start("a.zip", 0, false, alice)).getError()).isEqualTo(SharedFileError.EMPTY_FILE);
        assertThat(uploads).isEmpty();
    }

    @Test
    @DisplayName("TC-SHARE-036")
    void 시작_막는확장자_거부() {
        assertThat(failure(() -> service.start("a.exe", 10, false, alice)).getError())
                .isEqualTo(SharedFileError.BLOCKED_EXTENSION);
        assertThat(uploads).isEmpty();
    }

    @ParameterizedTest(name = "TC-SHARE-037 [비밀자료 {0}]")
    @ValueSource(booleans = {true, false})
    void 모으기_여러조각_원본과같음(boolean secret) throws IOException {
        byte[] original = randomBytes(2 * MB + MB / 2, 7);

        SharedFileResponses.UploadStarted started = service.start("big.zip", original.length, secret, alice);
        putAll(started, original);
        SharedFileResponses.Uploaded uploaded = service.complete(started.uploadId(), alice, IP);

        assertThat(started.partCount()).isEqualTo(3);
        assertThat(started.partBytes()).isEqualTo(MB);
        assertThat(uploaded.secret()).isEqualTo(secret);
        assertThat(uploaded.sizeBytes()).isEqualTo(original.length);
        assertThat(receive(uploaded.id(), secret ? uploaded.password() : null)).isEqualTo(original);
        assertThat(folderExists(started.uploadId())).isFalse();
        assertThat(uploads).isEmpty();
        assertThat(actions()).filteredOn(a -> a == SharedFileLog.Action.UPLOAD).hasSize(1);
    }

    @Test
    @DisplayName("TC-SHARE-038")
    void 조각_번호나크기틀림_거부() throws IOException {
        SharedFileResponses.UploadStarted started = service.start("a.zip", 2L * MB + 10, false, alice);
        UUID id = started.uploadId();

        assertThat(failure(() -> put(id, 0, new byte[100], alice)).getError()).isEqualTo(SharedFileError.PART_INVALID);
        assertThat(failure(() -> put(id, 2, new byte[11], alice)).getError()).isEqualTo(SharedFileError.PART_INVALID);
        assertThat(failure(() -> put(id, 3, new byte[10], alice)).getError()).isEqualTo(SharedFileError.PART_INVALID);
        assertThat(failure(() -> put(id, -1, new byte[MB], alice)).getError()).isEqualTo(SharedFileError.PART_INVALID);
        // 길이를 알리지 않은 본문도 읽어 보고 거절한다
        assertThat(failure(() -> service.putPart(id, 2, -1, new ByteArrayInputStream(new byte[MB]), alice)).getError())
                .isEqualTo(SharedFileError.PART_INVALID);

        try (Stream<Path> left = Files.exists(partStore.folder(id)) ? Files.list(partStore.folder(id)) : Stream.empty()) {
            assertThat(left.toList()).isEmpty();
        }
    }

    @Test
    @DisplayName("TC-SHARE-039")
    void 모으기_빠진조각_거부와정리() {
        byte[] original = randomBytes(2 * MB + 5, 9);
        SharedFileResponses.UploadStarted started = service.start("a.zip", original.length, false, alice);
        put(started.uploadId(), 0, Arrays.copyOfRange(original, 0, MB), alice);
        put(started.uploadId(), 2, Arrays.copyOfRange(original, 2 * MB, original.length), alice);

        assertThat(failure(() -> service.complete(started.uploadId(), alice, IP)).getError())
                .isEqualTo(SharedFileError.PARTS_MISSING);
        assertThat(folderExists(started.uploadId())).isFalse();
        assertThat(uploads).isEmpty();
        assertThat(rows).isEmpty();
        assertThat(storage.files).isEmpty();
    }

    @Test
    @DisplayName("TC-SHARE-040")
    void 정리_지난올리기만지움() throws IOException {
        SharedFileResponses.UploadStarted old = service.start("old.zip", 10, false, alice);
        put(old.uploadId(), 0, new byte[10], alice);
        ReflectionTestUtils.setField(uploads.get(old.uploadId()), "createdAt", LocalDateTime.ofInstant(T0, ZONE).minusHours(25));
        SharedFileResponses.UploadStarted recent = service.start("recent.zip", 10, false, alice);
        put(recent.uploadId(), 0, new byte[10], alice);
        ReflectionTestUtils.setField(uploads.get(recent.uploadId()), "createdAt", LocalDateTime.ofInstant(T0, ZONE).minusHours(1));
        UUID orphan = UUID.randomUUID();
        Files.createDirectories(partStore.folder(orphan));
        Files.setLastModifiedTime(partStore.folder(orphan), FileTime.from(T0.minus(Duration.ofHours(25))));
        Path unrelated = Files.createDirectories(partsRoot.resolve("keep-me"));
        Files.setLastModifiedTime(unrelated, FileTime.from(T0.minus(Duration.ofHours(25))));

        service.sweep();

        assertThat(uploads).containsOnlyKeys(recent.uploadId());
        assertThat(folderExists(old.uploadId())).isFalse();
        assertThat(folderExists(recent.uploadId())).isTrue();
        assertThat(folderExists(orphan)).isFalse();
        assertThat(unrelated).exists();
    }

    @Test
    @DisplayName("TC-SHARE-041")
    void 모으기_두번_자료하나() {
        SharedFileResponses.UploadStarted started = service.start("a.zip", 10, false, alice);
        put(started.uploadId(), 0, new byte[10], alice);
        service.complete(started.uploadId(), alice, IP);

        assertThat(failure(() -> service.complete(started.uploadId(), alice, IP)).getError())
                .isEqualTo(SharedFileError.UPLOAD_NOT_FOUND);
        assertThat(rows).hasSize(1);
        assertThat(actions()).containsExactly(SharedFileLog.Action.UPLOAD);
    }

    @Test
    @DisplayName("TC-SHARE-042")
    void 조각_같은번호다시_마지막내용() throws IOException {
        byte[] first = randomBytes(10, 1);
        byte[] second = randomBytes(10, 2);
        SharedFileResponses.UploadStarted started = service.start("a.zip", 10, false, alice);
        put(started.uploadId(), 0, first, alice);
        put(started.uploadId(), 0, second, alice);

        SharedFileResponses.Uploaded uploaded = service.complete(started.uploadId(), alice, IP);

        assertThat(receive(uploaded.id(), null)).isEqualTo(second);
    }

    @Test
    @DisplayName("TC-SHARE-043")
    void 올리기_남의것_거부() throws IOException {
        SharedFileResponses.UploadStarted started = service.start("a.zip", 2L * MB, false, alice);
        put(started.uploadId(), 0, new byte[MB], alice);
        UUID id = started.uploadId();

        assertThat(failure(() -> put(id, 1, new byte[MB], bob)).getError()).isEqualTo(SharedFileError.UPLOAD_NOT_FOUND);
        assertThat(failure(() -> service.complete(id, bob, IP)).getError()).isEqualTo(SharedFileError.UPLOAD_NOT_FOUND);
        assertThat(failure(() -> service.cancel(id, bob)).getError()).isEqualTo(SharedFileError.UPLOAD_NOT_FOUND);
        assertThat(uploads).containsKey(id);
        try (Stream<Path> parts = Files.list(partStore.folder(id))) {
            assertThat(parts.map(p -> p.getFileName().toString()).toList()).containsExactly("0.part");
        }
    }

    @Test
    @DisplayName("TC-SHARE-044")
    void 모으기_저장실패_정리() {
        SharedFileResponses.UploadStarted started = service.start("a.zip", 10, false, alice);
        put(started.uploadId(), 0, new byte[10], alice);
        storage.failNextStore = true;

        assertThat(catchThrowable(() -> service.complete(started.uploadId(), alice, IP))).isNotNull();
        assertThat(folderExists(started.uploadId())).isFalse();
        assertThat(uploads).isEmpty();
        assertThat(rows).isEmpty();
        assertThat(storage.files).isEmpty();
        assertThat(logs).isEmpty();
    }

    @Test
    @DisplayName("TC-SHARE-045")
    void 설정_비었거나범위밖_초기값() {
        assertThat(policy.maxUploadMb()).isEqualTo(1024);
        assertThat(policy.uploadExpiry()).isEqualTo(Duration.ofHours(24));

        given(settings.findLong(SettingKey.SHARED_FILE_MAX_UPLOAD_MB)).willReturn(Optional.of(0L));
        given(settings.findLong(SettingKey.SHARED_FILE_UPLOAD_EXPIRE_HOURS)).willReturn(Optional.of(0L));

        assertThat(policy.maxUploadMb()).isEqualTo(1024);
        assertThat(policy.uploadExpiry()).isEqualTo(Duration.ofHours(24));
    }

    @Test
    @DisplayName("TC-SHARE-046")
    void 그만두기_조각지움() {
        SharedFileResponses.UploadStarted started = service.start("a.zip", 3L * MB, false, alice);
        put(started.uploadId(), 0, new byte[MB], alice);
        put(started.uploadId(), 1, new byte[MB], alice);

        service.cancel(started.uploadId(), alice);

        assertThat(uploads).isEmpty();
        assertThat(folderExists(started.uploadId())).isFalse();
        assertThat(failure(() -> put(started.uploadId(), 2, new byte[MB], alice)).getError())
                .isEqualTo(SharedFileError.UPLOAD_NOT_FOUND);
    }

    @Test
    @DisplayName("TC-SHARE-048")
    void 모으기_비밀자료메일실패_정리() {
        given(mail.sendEmail(anyString(), eq("BID_SHARED_FILE_PASSWORD"), anyMap()))
                .willReturn(new BpNotificationClient.SendResult(false, null, "down"));
        SharedFileResponses.UploadStarted started = service.start("a.zip", 10, true, alice);
        put(started.uploadId(), 0, new byte[10], alice);

        assertThat(failure(() -> service.complete(started.uploadId(), alice, IP)).getError())
                .isEqualTo(SharedFileError.MAIL_FAILED);
        assertThat(storage.files).isEmpty();
        assertThat(rows).isEmpty();
        assertThat(uploads).isEmpty();
        assertThat(folderExists(started.uploadId())).isFalse();
    }

    @Test
    @DisplayName("TC-SHARE-049")
    void 받기표_비밀자료_원본과같음() throws IOException {
        byte[] original = randomBytes(MB + 3, 11);
        SharedFileResponses.UploadStarted started = service.start("a.zip", original.length, true, alice);
        putAll(started, original);
        SharedFileResponses.Uploaded uploaded = service.complete(started.uploadId(), alice, IP);
        logs.clear();

        assertThat(receive(uploaded.id(), mailedPasswords.get(0))).isEqualTo(original);
        assertThat(actions()).containsExactly(SharedFileLog.Action.DOWNLOAD);
    }

    @Test
    @DisplayName("TC-SHARE-049 받기표를 준 뒤 지운 파일")
    void 받기표_지운파일_거절() {
        SharedFileResponses.UploadStarted started = service.start("a.zip", 10, false, alice);
        put(started.uploadId(), 0, new byte[10], alice);
        UUID id = service.complete(started.uploadId(), alice, IP).id();
        String ticket = fileService.issueDownloadTicket(id, null, bob, IP);
        fileService.delete(id, alice, IP);

        assertThat(failure(() -> fileService.redeemDownloadTicket(ticket)).getError()).isEqualTo(SharedFileError.NOT_FOUND);
    }
}
