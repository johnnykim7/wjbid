package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.collection.entity.CollectorRun;
import com.biddingagency.domain.collection.repository.CollectorRunRepository;
import com.biddingagency.domain.samkey.dto.SamKeyStatus;
import com.biddingagency.domain.samkey.service.SamApiKeyService;
import com.biddingagency.security.CustomUserDetails;
import com.biddingagency.integration.samgov.scheduler.OpportunityCollectionScheduler;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Opportunity Collection Controller (Admin)
 *
 * Manual control for SAM.gov opportunity collection
 */
@Slf4j
@RestController
@RequestMapping("/admin/collection")
@RequiredArgsConstructor
@Tag(name = "Admin - Collection", description = "SAM.gov opportunity collection management")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.COLLECTION)
public class OpportunityCollectionController {

    private final OpportunityCollectionScheduler collectionScheduler;
    private final CollectorRunRepository collectorRunRepository;
    private final SamApiKeyService samApiKeyService;

    /**
     * Manually trigger opportunity collection
     */
    @PostMapping("/trigger")
    @Operation(summary = "Trigger collection", description = "Manually trigger SAM.gov opportunity collection")
    public ResponseEntity<Map<String, String>> triggerCollection(
            @RequestParam(defaultValue = "30") int daysBack) {
        log.info("Manual collection triggered by admin for last {} days", daysBack);

        // Execute collection asynchronously
        new Thread(() -> collectionScheduler.triggerManualCollection(daysBack)).start();

        return ResponseEntity.accepted().body(Map.of(
                "status", "ACCEPTED",
                "message", "Collection started in background for last " + daysBack + " days",
                "note", "Check logs for progress and results"
        ));
    }

    /**
     * Get collection status (placeholder for future implementation)
     */
    @GetMapping("/status")
    @Operation(summary = "Collection status", description = "Get current collection job status")
    public ResponseEntity<Map<String, String>> getCollectionStatus() {
        // TODO: Implement actual status tracking (e.g., with Redis or DB)
        return ResponseEntity.ok(Map.of(
                "status", "NOT_IMPLEMENTED",
                "message", "Status tracking will be implemented in Phase 2"
        ));
    }

    /**
     * Get collection run history
     */
    @GetMapping("/runs")
    @Operation(summary = "수집 이력", description = "수집 실행 이력 조회 (페이징)")
    public ResponseEntity<Page<CollectorRun>> getCollectionRuns(
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(collectorRunRepository.findAllByOrderByStartedAtDesc(pageable));
    }

    @GetMapping("/sam-key")
    @Operation(summary = "SAM 키", description = "지금 SAM 키 앞 12자, 등록 시각, 만료 예정일, 남은 날 (CR-203)")
    public ResponseEntity<SamKeyStatus> getSamKey() {
        return ResponseEntity.ok(samApiKeyService.status());
    }

    /** 요청 본문은 기록에 남기지 않는다 (BIZ-142) */
    @PutMapping("/sam-key")
    @Operation(summary = "SAM 키 교체", description = "SAM.gov 검색 한 번으로 확인한 뒤 새 키를 저장한다 (CR-203)")
    public ResponseEntity<SamKeyStatus> replaceSamKey(@RequestBody SamKeyReplaceRequest request,
                                                      @AuthenticationPrincipal CustomUserDetails user) {
        return ResponseEntity.ok(samApiKeyService.replace(request.apiKey(), user.getMember().getId()));
    }

    public record SamKeyReplaceRequest(String apiKey) {
        /** 키가 기록에 섞이지 않도록 record 기본 toString 을 덮는다 (BIZ-142) */
        @Override
        public String toString() {
            return "SamKeyReplaceRequest[apiKey=" + com.biddingagency.domain.samkey.SamKeys.mask(apiKey) + "]";
        }
    }
}
