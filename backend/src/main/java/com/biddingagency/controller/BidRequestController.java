package com.biddingagency.controller;

import com.biddingagency.domain.bid.dto.BidRequestDto;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.service.BidFSMService;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.service.NoticeService;
import com.biddingagency.dto.BidRequestCreateRequest;
import com.biddingagency.dto.StateTransitionRequest;
import com.biddingagency.domain.member.service.MembershipService;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/bid-requests")
@RequiredArgsConstructor
@Tag(name = "Bid Requests", description = "입찰 요청 관리")
public class BidRequestController {

    private final BidRequestService bidRequestService;
    private final BidFSMService fsmService;
    private final DocumentVersionService documentVersionService;
    private final NoticeService noticeService;
    private final MembershipService membershipService;

    @PostMapping
    @Operation(summary = "입찰 요청 생성", description = "고객은 공고문(noticeId)으로 신청 → 원본 opportunity 기준 BidRequest 생성")
    public ResponseEntity<BidRequestDto> createBidRequest(
            @Valid @RequestBody BidRequestCreateRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        // CR-157: 입찰 신청은 공고문 상세에서 하므로 회원만(BIZ-071)
        membershipService.requireMember(userDetails.getMember().getId());
        // CR-016: 고객이 보유한 id는 noticeId. 신청은 원본 opportunity 단위로 받는다. 숨긴 공고문은 받지 않는다(BIZ-161)
        Notice notice = noticeService.findVisibleForApply(request.getOpportunityId());
        UUID opportunityId = notice.getOpportunity().getId();
        BidRequest bidRequest = bidRequestService.createBidRequest(
                userDetails.getMember().getId(),
                opportunityId,
                userDetails.getMember().getId(),
                userDetails.getUsername()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(BidRequestDto.from(bidRequest, notice));
    }

    @GetMapping("/my")
    @Operation(summary = "내 입찰 요청 목록")
    public ResponseEntity<Page<BidRequestDto>> getMyBidRequests(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<BidRequestDto> page = bidRequestService.findByMember(
                userDetails.getMember().getId(), pageable)
                .map(br -> BidRequestDto.from(br, findLatestVisibleNotice(br)));
        return ResponseEntity.ok(page);
    }

    @GetMapping("/{id}")
    @Operation(summary = "입찰 요청 상세")
    public ResponseEntity<BidRequestDto> getBidRequest(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        BidRequest bidRequest = bidRequestService.findAccessible(id, userDetails.getMember());
        return ResponseEntity.ok(BidRequestDto.withHistory(bidRequest, findLatestVisibleNotice(bidRequest)));
    }

    @PatchMapping("/{id}/state")
    @Operation(summary = "상태 전환")
    public ResponseEntity<BidRequestDto> transitionState(
            @PathVariable UUID id,
            @Valid @RequestBody StateTransitionRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        // CR-017 ③: 고객은 허용 화이트리스트(DOCS_RECEIVED) 전이만 가능. 관리자 전용 전이는 거부.
        BidRequest bidRequest = fsmService.customerTransition(
                id, request.getToState(),
                userDetails.getMember(),
                userDetails.getUsername(),
                request.getNotes()
        );
        return ResponseEntity.ok(BidRequestDto.withHistory(bidRequest, findLatestVisibleNotice(bidRequest)));
    }

    /** CR-024: BidRequest의 원본 opportunity에 딸린 노출 노티 최신 1건 (한글 타이틀+필요서류 매핑용) */
    private Notice findLatestVisibleNotice(BidRequest br) {
        if (br.getOpportunity() == null) return null;
        return noticeService.findLatestVisibleByOpportunityId(br.getOpportunity().getId()).orElse(null);
    }

    @GetMapping("/{id}/next-states")
    @Operation(summary = "가능한 다음 상태 목록")
    public ResponseEntity<List<com.biddingagency.domain.bid.entity.BidRequestState>> getValidNextStates(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        BidRequest bidRequest = bidRequestService.findAccessible(id, userDetails.getMember());
        return ResponseEntity.ok(fsmService.getValidNextStates(bidRequest.getState()));
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "상태 전환 이력")
    public ResponseEntity<List<?>> getStateHistory(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        BidRequest bidRequest = bidRequestService.findAccessible(id, userDetails.getMember());
        return ResponseEntity.ok(bidRequest.getStateHistory());
    }

    @GetMapping("/{id}/documents")
    @Operation(summary = "입찰 요청의 문서 목록 (최신 버전 내용 포함)")
    public ResponseEntity<List<java.util.Map<String, Object>>> getDocuments(
            @PathVariable UUID id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        BidRequest bidRequest = bidRequestService.findAccessible(id, userDetails.getMember());
        return ResponseEntity.ok(documentVersionService.getDocumentSummaries(bidRequest.getId()));
    }
}
