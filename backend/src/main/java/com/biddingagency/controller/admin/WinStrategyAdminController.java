package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.strategy.dto.WinStrategyDto.Overview;
import com.biddingagency.domain.strategy.entity.ConfirmationResult;
import com.biddingagency.domain.strategy.entity.MethodChoice;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
@RequestMapping("/admin/bid-requests/{id}/win-strategy")
@RequiredArgsConstructor
@Tag(name = "Admin - Win Strategy", description = "CR-171 수주 전략과 관리자 승인 관문")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.BID_REQUESTS)
public class WinStrategyAdminController {

    private final WinStrategyService strategyService;

    @GetMapping
    @Operation(summary = "수주 전략 조회", description = "지금 전략(가장 늦게 시작한 회차)과 시작, 승인 가능 여부와 사유")
    public ResponseEntity<Overview> overview(@PathVariable UUID id) {
        return ResponseEntity.ok(strategyService.overview(id));
    }

    @PostMapping("/rerun")
    @Operation(summary = "수주 전략 작성, 다시 쓰기", description = "분석 단계이고 결정이 Go 나 조건부 Go 이며 작성 중이 아닐 때만")
    public ResponseEntity<Overview> rerun(@PathVariable UUID id,
                                          @Valid @RequestBody(required = false) RerunRequest request,
                                          @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(strategyService.rerun(id, request != null ? request.instruction() : null,
                userDetails.getMember().getId()));
    }

    @PostMapping("/supplement")
    @Operation(summary = "평가 방식 보완", description = "공고 사실 전부와 원문 본문을 읽는 회차. 앞 회차의 평가 방식 선택은 잇지 않는다")
    public ResponseEntity<Overview> supplement(@PathVariable UUID id,
                                               @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(strategyService.supplement(id, userDetails.getMember().getId()));
    }

    @PostMapping("/method")
    @Operation(summary = "평가 방식 선택", description = "계산값이 미상인 작성 완료 회차에서만. LPTA, TRADEOFF 는 신규 회차를 작성한다")
    public ResponseEntity<Overview> chooseMethod(@PathVariable UUID id,
                                                 @Valid @RequestBody MethodRequest request,
                                                 @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(strategyService.chooseMethod(id, request.choice(), request.reason(),
                userDetails.getMember().getId()));
    }

    @PostMapping("/approve")
    @Operation(summary = "수주 전략 승인", description = "승인 조건이 하나라도 어긋나면 409 와 approveBlockers")
    public ResponseEntity<Overview> approve(@PathVariable UUID id,
                                            @Valid @RequestBody(required = false) ApproveRequest request,
                                            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(strategyService.approve(id, request != null ? request.note() : null,
                userDetails.getMember().getId()));
    }

    @PostMapping("/confirmations")
    @Operation(summary = "결정 조건 고객 확인 기록", description = "작성 완료이고 승인 전인 지금 회차의 조건마다 결과(MET, NOT_MET)와 내용. 충족 확인만 다시 쓰기 회차에서 해소로 작성된다(BIZ-124 CR-221)")
    public ResponseEntity<Overview> confirm(@PathVariable UUID id,
                                            @Valid @RequestBody ConfirmRequest request,
                                            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(strategyService.confirm(id, request.condition(), request.result(), request.note(),
                userDetails.getMember().getId()));
    }

    /** result 가 비면 서비스가 CONFIRMATION_RESULT_REQUIRED 로 거부해 화면이 칸 오류를 보인다 */
    public record ConfirmRequest(@NotNull String condition, ConfirmationResult result, @Size(max = 1000) String note) {
    }

    public record RerunRequest(@Size(max = 2000) String instruction) {
    }

    public record MethodRequest(@NotNull MethodChoice choice, @Size(max = 1000) String reason) {
    }

    public record ApproveRequest(@Size(max = 2000) String note) {
    }
}
