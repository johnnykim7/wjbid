package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.sharedfile.service.SharedFileService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 자료실 브라우저 내려받기 (CR-206). 브라우저가 디스크로 바로 받게 하려면 주소만으로 열려야 해서 로그인 토큰 대신
 * 받기표를 본다. 표는 받기 허가(비밀번호 판정)를 마친 관리자에게만 나가고 60초 안에 한 번만 쓰인다.
 */
@RestController
@RequestMapping("/admin/shared-files/download")
@RequiredArgsConstructor
@AdminMenuAccess(AdminMenu.SHARED_FILES)
public class SharedFileDownloadController {

    private final SharedFileService sharedFileService;

    @GetMapping("/{ticket}")
    public void download(@PathVariable String ticket, HttpServletResponse response) throws IOException {
        SharedFileService.Download download = sharedFileService.redeemDownloadTicket(ticket);
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setContentLengthLong(download.sizeBytes());
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(download.fileName(), StandardCharsets.UTF_8).build().toString());
        try {
            sharedFileService.writeContent(download, response.getOutputStream());
        } catch (RuntimeException | IOException e) {
            if (!response.isCommitted()) {
                response.reset();
            }
            throw e;
        }
    }
}
