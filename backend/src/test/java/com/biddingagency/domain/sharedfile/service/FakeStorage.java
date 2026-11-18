package com.biddingagency.domain.sharedfile.service;

import com.biddingagency.integration.storage.StorageService;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;

/** 자료실 시험용 저장소. 흐름을 끝까지 읽어 메모리에 두고, failNextStore 면 다음 저장을 쓰기 실패로 끝낸다. */
final class FakeStorage implements StorageService {

    final Map<String, byte[]> files = new HashMap<>();
    boolean failNextStore;
    private int sequence;

    @Override
    public String store(String keyPrefix, MultipartFile file) {
        throw new UnsupportedOperationException();
    }

    @Override
    public String store(String keyPrefix, String fileName, byte[] content) {
        String path = keyPrefix + "/" + (++sequence) + "_" + fileName;
        files.put(path, content);
        return path;
    }

    @Override
    public String store(String keyPrefix, String fileName, InputStream content) {
        try {
            byte[] bytes = content.readAllBytes();
            if (failNextStore) {
                failNextStore = false;
                throw new UncheckedIOException(new IOException("디스크가 찼습니다"));
            }
            return store(keyPrefix, fileName, bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public byte[] load(String storageUrl) {
        return files.get(storageUrl);
    }

    @Override
    public InputStream open(String storageUrl) {
        return new ByteArrayInputStream(files.get(storageUrl));
    }

    @Override
    public void delete(String storageUrl) {
        files.remove(storageUrl);
    }
}
