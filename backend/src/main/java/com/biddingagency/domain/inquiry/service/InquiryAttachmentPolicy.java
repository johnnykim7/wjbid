package com.biddingagency.domain.inquiry.service;

import com.biddingagency.common.UploadFileNames;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/** 1:1 문의 붙은 파일 정책값(POL-043). 비었거나 1 보다 작으면 기본값을 쓴다. */
@Component
@RequiredArgsConstructor
public class InquiryAttachmentPolicy {

    static final long DEFAULT_MAX_FILES = 5;
    static final long DEFAULT_MAX_MB = 10;

    private final SystemSettingService systemSettingService;
    private final MultipartProperties multipartProperties;

    public int maxFiles() {
        return (int) read(SettingKey.INQUIRY_ATTACHMENT_MAX_FILES, DEFAULT_MAX_FILES);
    }

    /** 서버가 받는 한 파일 상한보다 크게 정해도 그 상한에서 멈춘다. 넘는 파일은 서비스에 닿기 전에 거부되기 때문이다 */
    public long maxMb() {
        long configured = read(SettingKey.INQUIRY_ATTACHMENT_MAX_MB, DEFAULT_MAX_MB);
        long serverMb = multipartProperties.getMaxFileSize().toMegabytes();
        return serverMb > 0 ? Math.min(configured, serverMb) : configured;
    }

    public List<String> blockedExtensions() {
        return UploadFileNames.parseExtensions(
                systemSettingService.findValue(SettingKey.INQUIRY_ATTACHMENT_BLOCKED_EXTENSIONS).orElse(null));
    }

    private long read(String key, long fallback) {
        return systemSettingService.findLong(key).filter(v -> v >= 1).orElse(fallback);
    }
}
