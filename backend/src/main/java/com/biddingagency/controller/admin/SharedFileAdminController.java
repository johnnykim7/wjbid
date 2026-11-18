package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.sharedfile.service.SharedFileService;
import com.biddingagency.domain.sharedfile.service.SharedFileUploadService;
import com.biddingagency.dto.SharedFileResponses;
import com.biddingagency.security.CustomUserDetails;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/admin/shared-files")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.SHARED_FILES)
public class SharedFileAdminController {

    private static final int MAX_PAGE_SIZE = 100;

    private final SharedFileService sharedFileService;
    private final SharedFileUploadService uploadService;

    // 일반자료는 비밀번호 없이 받으므로 본문이 비어도 된다. 비밀자료의 빈 비밀번호는 서비스가 거절한다 (CR-199)
    public record DownloadRequest(String password) {
    }

    public record StartUploadRequest(String fileName, long sizeBytes, boolean secret) {
    }

    @GetMapping
    public ResponseEntity<SharedFileResponses.ListView> list(@RequestParam(defaultValue = "0") int page,
                                                             @RequestParam(defaultValue = "20") int size,
                                                             @RequestParam(required = false) String q,
                                                             @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(sharedFileService.list(page, clampSize(size), q, user.getMember()));
    }

    @PostMapping("/uploads")
    public ResponseEntity<SharedFileResponses.UploadStarted> startUpload(@RequestBody StartUploadRequest body,
                                                                         @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(uploadService.start(body.fileName(), body.sizeBytes(), body.secret(), user.getMember()));
    }

    // 조각은 multipart 가 아니라 바이트 그대로 받아 앱의 multipart 상한과 무관하다 (CR-206)
    @PutMapping(value = "/uploads/{uploadId}/parts/{index}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<Void> putPart(@PathVariable UUID uploadId,
                                        @PathVariable int index,
                                        @AuthenticationPrincipal CustomUserDetails user,
                                        HttpServletRequest request) throws IOException {
        uploadService.putPart(uploadId, index, request.getContentLengthLong(), request.getInputStream(), user.getMember());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/uploads/{uploadId}/complete")
    public ResponseEntity<SharedFileResponses.Uploaded> completeUpload(@PathVariable UUID uploadId,
                                                                       @AuthenticationPrincipal CustomUserDetails user,
                                                                       HttpServletRequest request) {
        // 응답에 파일 비밀번호가 실려 브라우저나 중간 서버가 담아 두지 않게 한다
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(uploadService.complete(uploadId, user.getMember(), clientIp(request)));
    }

    @DeleteMapping("/uploads/{uploadId}")
    public ResponseEntity<Void> cancelUpload(@PathVariable UUID uploadId,
                                             @AuthenticationPrincipal CustomUserDetails user) {
        uploadService.cancel(uploadId, user.getMember());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/download-ticket")
    public ResponseEntity<SharedFileResponses.DownloadTicket> downloadTicket(@PathVariable UUID id,
                                                                             @RequestBody(required = false) DownloadRequest body,
                                                                             @AuthenticationPrincipal CustomUserDetails user,
                                                                             HttpServletRequest request) {
        String ticket = sharedFileService.issueDownloadTicket(id, body == null ? null : body.password(),
                user.getMember(), clientIp(request));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new SharedFileResponses.DownloadTicket(ticket));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id,
                                       @AuthenticationPrincipal CustomUserDetails user,
                                       HttpServletRequest request) {
        sharedFileService.delete(id, user.getMember(), clientIp(request));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/logs")
    public ResponseEntity<SharedFileResponses.LogPage> logs(@RequestParam(defaultValue = "0") int page,
                                                            @RequestParam(defaultValue = "20") int size,
                                                            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(sharedFileService.logs(page, clampSize(size), q));
    }

    private static int clampSize(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    }

    // 상용은 nginx 뒤에 있고 앱 포트가 밖으로 열려 있지 않아 nginx 가 넣은 X-Real-IP 를 믿을 수 있다
    private static String clientIp(HttpServletRequest request) {
        String realIp = request.getHeader("X-Real-IP");
        return realIp == null || realIp.isBlank() ? request.getRemoteAddr() : realIp;
    }
}
