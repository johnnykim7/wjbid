package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Overview;
import com.biddingagency.domain.planning.service.ProposalPlanningService;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/admin/bid-requests/{id}/proposal-planning")
@RequiredArgsConstructor
@Tag(name = "Admin - Proposal Planning", description = "CR-172 목차와 절 기획, 목차 확정 관문")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.BID_REQUESTS)
public class ProposalPlanningAdminController {

    private final ProposalPlanningService planningService;

    @GetMapping
    @Operation(summary = "목차와 절 기획 조회", description = "지금 기획 회차, 문서마다 장과 절의 목차 전략표 줄과 섹션 기획서, 확정과 다시 기획 가능 여부와 사유")
    public ResponseEntity<Overview> overview(@PathVariable UUID id) {
        return ResponseEntity.ok(planningService.overview(id));
    }

    @PostMapping("/confirm")
    @Operation(summary = "목차 확정", description = "확정 조건이 하나라도 어긋나면 409 와 confirmBlockers. 확정하면 절 작성을 시작한다")
    public ResponseEntity<Overview> confirm(@PathVariable UUID id,
                                            @Valid @RequestBody(required = false) ConfirmRequest request,
                                            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(planningService.confirm(id, request != null ? request.note() : null,
                userDetails.getMember().getId()));
    }

    @PostMapping("/rerun")
    @Operation(summary = "다시 기획", description = "문서 생성 단계이고 기획 중도 확정도 아닐 때만. 지시는 목차 설계와 절 기획 입력에 들어간다")
    public ResponseEntity<Overview> rerun(@PathVariable UUID id,
                                          @Valid @RequestBody(required = false) RerunRequest request,
                                          @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(planningService.rerun(id, request != null ? request.instruction() : null,
                userDetails.getMember().getId()));
    }

    public record ConfirmRequest(@Size(max = 1000) String note) {
    }

    public record RerunRequest(@Size(max = 2000) String instruction) {
    }
}
