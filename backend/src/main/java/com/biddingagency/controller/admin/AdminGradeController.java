package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.service.AdminGradeService;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/admin/grades")
@RequiredArgsConstructor
@Tag(name = "Admin - Permissions", description = "관리자 등급과 메뉴 권한 (CR-207)")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.ADMIN_PERMISSIONS)
public class AdminGradeController {

    private final AdminGradeService adminGradeService;

    @GetMapping
    @Operation(summary = "등급 목록 (CR-207)")
    public ResponseEntity<List<AdminGradeService.GradeLine>> list() {
        return ResponseEntity.ok(adminGradeService.list());
    }

    @PostMapping
    @Operation(summary = "등급 만들기 (CR-207)")
    public ResponseEntity<AdminGradeService.GradeLine> create(@RequestBody GradeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(adminGradeService.create(request.name(), request.menus()));
    }

    @PutMapping("/{gradeId}")
    @Operation(summary = "등급 고치기 (CR-207)")
    public ResponseEntity<AdminGradeService.GradeLine> update(@PathVariable UUID gradeId,
                                                              @RequestBody GradeRequest request) {
        return ResponseEntity.ok(adminGradeService.update(gradeId, request.name(), request.menus()));
    }

    @DeleteMapping("/{gradeId}")
    @Operation(summary = "등급 지우기 (CR-207)")
    public ResponseEntity<Void> delete(@PathVariable UUID gradeId) {
        adminGradeService.delete(gradeId);
        return ResponseEntity.noContent().build();
    }

    /** 메뉴는 글자로 받아 없는 값도 ADMIN_MENU_INVALID 로 돌려준다 */
    public record GradeRequest(String name, List<String> menus) {
    }
}
