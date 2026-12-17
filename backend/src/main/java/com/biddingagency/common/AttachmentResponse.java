package com.biddingagency.common;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 회원 서류 원본 응답 (BIZ-173). 브라우저가 열거나 저장해 두지 못하게 언제나 내려받기로 준다.
 * 열 수 있는 파일은 화면이 viewAs 로 연다.
 */
public final class AttachmentResponse {

    private AttachmentResponse() {
    }

    public static void write(HttpServletResponse response, String fileName, long sizeBytes, InputStream source)
            throws IOException {
        try (InputStream content = source) {
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setContentLengthLong(sizeBytes);
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString());
            content.transferTo(response.getOutputStream());
        } catch (RuntimeException | IOException e) {
            if (!response.isCommitted()) {
                response.reset();
            }
            throw e;
        }
    }
}
