package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.service.AdminAccessService;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/me")
@RequiredArgsConstructor
@Tag(name = "Admin - Permissions", description = "관리자 등급과 메뉴 권한 (CR-207)")
@PreAuthorize("hasRole('ADMIN')")
public class AdminMeController {

    private final AdminAccessService adminAccessService;

    @GetMapping
    @AdminMenuAccess(anyAdmin = true)
    @Operation(summary = "내 등급과 열 수 있는 메뉴 (CR-207)")
    public ResponseEntity<AdminAccessService.Me> me(@AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(adminAccessService.me(user.getMember()));
    }
}
