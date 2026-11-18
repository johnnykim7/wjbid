package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.service.AdminAccountService;
import com.biddingagency.security.AdminMenuAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/admin/admins")
@RequiredArgsConstructor
@Tag(name = "Admin - Permissions", description = "관리자 등급과 메뉴 권한 (CR-207)")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.ADMIN_PERMISSIONS)
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    @GetMapping
    @Operation(summary = "관리자 목록 (CR-207)")
    public ResponseEntity<List<AdminAccountService.AdminLine>> list() {
        return ResponseEntity.ok(adminAccountService.list());
    }

    @GetMapping("/candidate")
    @Operation(summary = "관리자 추가 전에 회원 찾기 (CR-207)")
    public ResponseEntity<AdminAccountService.Candidate> candidate(@RequestParam(required = false) String email) {
        return ResponseEntity.ok(adminAccountService.candidate(email));
    }

    @PostMapping
    @Operation(summary = "관리자 추가 (CR-207)")
    public ResponseEntity<AdminAccountService.AdminLine> add(@RequestBody AddRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(adminAccountService.add(request.memberId(), request.gradeId()));
    }

    @PutMapping("/{memberId}/grade")
    @Operation(summary = "관리자 등급 바꾸기 (CR-207)")
    public ResponseEntity<AdminAccountService.AdminLine> changeGrade(@PathVariable UUID memberId,
                                                                     @RequestBody GradeChangeRequest request) {
        return ResponseEntity.ok(adminAccountService.changeGrade(memberId, request.gradeId()));
    }

    @DeleteMapping("/{memberId}")
    @Operation(summary = "관리자 해제 (CR-207)")
    public ResponseEntity<Void> revoke(@PathVariable UUID memberId) {
        adminAccountService.revoke(memberId);
        return ResponseEntity.noContent().build();
    }

    public record AddRequest(UUID memberId, UUID gradeId) {
    }

    public record GradeChangeRequest(UUID gradeId) {
    }
}
