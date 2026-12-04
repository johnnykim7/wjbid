package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.review.dto.FinalFileCheckDto;
import com.biddingagency.domain.review.dto.ProposalReviewDto.ApplyRequest;
import com.biddingagency.domain.review.dto.ProposalReviewDto.ApplyResult;
import com.biddingagency.domain.review.dto.ProposalReviewDto.DeclineRequest;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Overview;
import com.biddingagency.domain.review.service.FinalFileCheckService;
import com.biddingagency.domain.review.service.ProposalReviewService;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin/bid-requests/{id}")
@RequiredArgsConstructor
@Tag(name = "Admin - Proposal Review", description = "CR-174, CR-212 전체 리뷰와 최종 파일 검사")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.BID_REQUESTS)
public class ProposalReviewAdminController {

    private final ProposalReviewService reviewService;
    private final FinalFileCheckService finalFileCheckService;

    @GetMapping("/review")
    @Operation(summary = "전체 리뷰 조회", description = "지금 회차와 실행 줄, 시작 가능 여부와 사유, 요약, 판정할 지적 목록(BIZ-165 순서)")
    public ResponseEntity<Overview> overview(@PathVariable UUID id) {
        return ResponseEntity.ok(reviewService.overview(id));
    }

    @PostMapping("/review")
    @Operation(summary = "전체 리뷰 시작", description = "시작 조건(BIZ-147)이 안 맞으면 409 와 reason")
    public ResponseEntity<Overview> start(@PathVariable UUID id,
                                          @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(reviewService.start(id, userDetails.getMember().getId()));
    }

    @PostMapping("/review/resume")
    @Operation(summary = "전체 리뷰 이어 하기", description = "실패한 지금 회차를 실패한 단계부터 이어 한다(BIZ-147 CR-220). 막히면 409 와 reason")
    public ResponseEntity<Overview> resume(@PathVariable UUID id,
                                           @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(reviewService.resume(id, userDetails.getMember().getId()));
    }

    @PostMapping("/review/apply")
    @Operation(summary = "리뷰 지적 반영", description = "판정할 지적 단위. 거부 조건(BIZ-146)에 하나라도 걸리면 409 와 rejected. 받으면 202 와 다시 쓸 절 목록")
    public ResponseEntity<ApplyResult> apply(@PathVariable UUID id,
                                             @RequestBody(required = false) ApplyRequest request,
                                             @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(reviewService.apply(id,
                request == null ? null : request.issueIds(), userDetails.getMember().getId()));
    }

    @PostMapping("/review/issues/{issueId}/decline")
    @Operation(summary = "리뷰 지적 받지 않음", description = "판정할 지적 단위. 이유가 없으면 400, 처리 전 지적이 아니면 409")
    public ResponseEntity<Overview> decline(@PathVariable UUID id, @PathVariable UUID issueId,
                                            @RequestBody(required = false) DeclineRequest request,
                                            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(reviewService.decline(id, issueId, request == null ? null : request.reason(),
                userDetails.getMember().getId()));
    }

    @PostMapping("/final-check")
    @Operation(summary = "최종 파일 검사", description = "관리자 검토나 확정이 아니면 409. 파일을 만들다 실패해도 200 과 status FAILED")
    public ResponseEntity<Map<String, FinalFileCheckDto.View>> finalCheck(@PathVariable UUID id,
                                                                         @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(Map.of("finalCheck", finalFileCheckService.run(id, userDetails.getMember().getId())));
    }
}
