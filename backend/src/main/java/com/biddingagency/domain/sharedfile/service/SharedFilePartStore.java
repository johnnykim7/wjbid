package com.biddingagency.domain.sharedfile.service;

import com.biddingagency.domain.sharedfile.SharedFileError;
import com.biddingagency.domain.sharedfile.SharedFileException;
import com.biddingagency.domain.sharedfile.entity.SharedFileUpload;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * 나눠 올린 조각을 모으기 전까지 두는 곳 (CR-206). 조각은 암호화 전 원본이라 저장 폴더 안 별도 폴더에 두고
 * 모으기가 끝나거나 실패하면 바로 지운다(BIZ-111).
 */
@Slf4j
@Component
public class SharedFilePartStore {

    static final String FOLDER = "shared-file-parts";
    private static final String PART_SUFFIX = ".part";
    private static final int COPY_BUFFER_BYTES = 64 * 1024;

    private final Path root;

    @Autowired
    public SharedFilePartStore(@Value("${app.storage.local.base-dir:./storage/rfp-samples}") String baseDir) {
        this(Paths.get(baseDir).toAbsolutePath().normalize().resolve(FOLDER));
    }

    SharedFilePartStore(Path root) {
        this.root = root;
    }

    /**
     * 크기가 정확히 expected 인 조각만 남긴다. 임시 이름에 쓴 뒤 바꿔 끼워, 같은 번호가 겹쳐 와도 온전한 조각 하나만 남는다.
     * 더 긴 본문은 expected 를 한 바이트 넘는 데서 읽기를 멈춘다.
     */
    public void write(UUID uploadId, int index, InputStream content, long expected) {
        Path dir = folder(uploadId);
        Path temp = dir.resolve(index + "." + UUID.randomUUID() + ".tmp");
        try {
            Files.createDirectories(dir);
            long written;
            try (OutputStream out = Files.newOutputStream(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                written = copyAtMost(content, out, expected + 1);
            }
            if (written != expected) {
                throw new SharedFileException(SharedFileError.PART_INVALID);
            }
            Files.move(temp, part(dir, index), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("자료실 조각 저장 실패", e);
        } finally {
            deleteQuietly(temp);
        }
    }

    public boolean hasAll(SharedFileUpload upload) {
        Path dir = folder(upload.getId());
        try {
            for (int i = 0; i < upload.getPartCount(); i++) {
                Path part = part(dir, i);
                if (!Files.isRegularFile(part) || Files.size(part) != upload.expectedPartBytes(i)) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException("자료실 조각 확인 실패", e);
        }
    }

    /** 조각을 차례로 이어 읽는다. 조각 파일은 읽을 차례가 와서야 연다. */
    public InputStream openJoined(UUID uploadId, int partCount) {
        Path dir = folder(uploadId);
        return new SequenceInputStream(new Enumeration<>() {
            private int next;

            @Override
            public boolean hasMoreElements() {
                return next < partCount;
            }

            @Override
            public InputStream nextElement() {
                if (next >= partCount) {
                    throw new NoSuchElementException();
                }
                try {
                    return Files.newInputStream(part(dir, next++));
                } catch (IOException e) {
                    throw new UncheckedIOException("자료실 조각 열기 실패", e);
                }
            }
        });
    }

    public void delete(UUID uploadId) {
        Path dir = folder(uploadId);
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(SharedFilePartStore::deleteQuietly);
        } catch (IOException e) {
            log.warn("자료실 조각 폴더 지우기 실패: {}", uploadId, e);
        }
    }

    /** 마지막으로 조각이 바뀐 때가 cutoff 보다 이른 폴더. 이름이 uploadId 가 아닌 것은 건드리지 않는다. */
    public List<UUID> foldersOlderThan(Instant cutoff) {
        List<UUID> found = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return found;
        }
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root, Files::isDirectory)) {
            for (Path dir : dirs) {
                UUID id = parseId(dir.getFileName().toString());
                if (id != null && Files.getLastModifiedTime(dir).toInstant().isBefore(cutoff)) {
                    found.add(id);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("자료실 조각 폴더 목록 실패", e);
        }
        return found;
    }

    Path folder(UUID uploadId) {
        return root.resolve(uploadId.toString());
    }

    private static Path part(Path dir, int index) {
        return dir.resolve(index + PART_SUFFIX);
    }

    private static long copyAtMost(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_BYTES];
        long total = 0;
        while (total < limit) {
            int read = in.read(buffer, 0, (int) Math.min(buffer.length, limit - total));
            if (read < 0) {
                break;
            }
            out.write(buffer, 0, read);
            total += read;
        }
        return total;
    }

    private static UUID parseId(String name) {
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (NoSuchFileException ignored) {
            // 겹친 지우기가 먼저 지웠다
        } catch (IOException e) {
            log.warn("자료실 조각 지우기 실패: {}", path, e);
        }
    }
}
