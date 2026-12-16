package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.security.AdminMenuAccess;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.service.MemberDocumentService;
import com.biddingagency.domain.member.service.MemberService;
import com.biddingagency.domain.member.service.MembershipService;
import com.biddingagency.domain.member.service.SignupApprovalService;
import com.biddingagency.security.CustomUserDetails;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/admin/members")
@RequiredArgsConstructor
@Tag(name = "Admin - Members", description = "Admin member management")
@PreAuthorize("hasRole('ADMIN')")
@AdminMenuAccess(AdminMenu.MEMBERS)
public class MemberAdminController {

    private final MemberRepository memberRepository;
    private final MemberService memberService;
    private final MembershipService membershipService;
    private final AdminGradeRepository adminGradeRepository;
    private final MemberDocumentService memberDocumentService;
    private final SignupApprovalService signupApprovalService;

    @GetMapping
    @Operation(summary = "List all members")
    public ResponseEntity<Page<MemberDto>> listMembers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) MemberApprovalStatus approvalStatus) {
        // 거르면 먼저 신청한 고객부터 처리하도록 오래된 순이다 (CR-228)
        Page<Member> members = approvalStatus == null
                ? memberRepository.findAll(PageRequest.of(page, size, Sort.by("createdAt").descending()))
                : memberRepository.findByApprovalStatus(approvalStatus,
                        PageRequest.of(page, size, Sort.by("createdAt").ascending()));
        Map<UUID, LocalDate> endsOn = membershipService.currentEndsOn(
                members.getContent().stream().map(Member::getId).toList());
        Map<UUID, String> gradeNames = gradeNames(members.getContent());
        return ResponseEntity.ok(members.map(m -> MemberDto.from(m, endsOn.get(m.getId()),
                gradeNameOf(gradeNames, m))));
    }

    @GetMapping("/{memberId}")
    @Operation(summary = "회원 상세 (CR-183)")
    public ResponseEntity<MemberDetailDto> getMember(@PathVariable UUID memberId) {
        MembershipService.Detail detail = membershipService.detail(memberId);
        return ResponseEntity.ok(MemberDetailDto.from(detail.member(), detail.status(),
                gradeNameOf(gradeNames(List.of(detail.member())), detail.member())));
    }

    @PatchMapping("/{memberId}")
    @Operation(summary = "회원 정보 수정 (CR-183)")
    public ResponseEntity<MemberDetailDto> updateMember(@PathVariable UUID memberId,
                                                        @Valid @RequestBody UpdateMemberRequest request) {
        Member member = memberService.updateByAdmin(memberId, request.companyName(),
                request.businessRegistrationNumber(), request.contactPerson(), request.phone(), request.address());
        return ResponseEntity.ok(MemberDetailDto.from(member, membershipService.status(member),
                gradeNameOf(gradeNames(List.of(member)), member)));
    }

    @GetMapping("/{memberId}/memberships")
    @Operation(summary = "회원 기간 이력 (CR-157)")
    public ResponseEntity<List<MembershipService.Line>> listMemberships(@PathVariable UUID memberId) {
        return ResponseEntity.ok(membershipService.history(memberId));
    }

    @PostMapping("/{memberId}/memberships")
    @Operation(summary = "회원 기간 넣기 (CR-157)")
    public ResponseEntity<MembershipService.Line> grantMembership(
            @PathVariable UUID memberId,
            @Valid @RequestBody GrantMembershipRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        MembershipService.Line saved = membershipService.grant(memberId, request.startsOn(), request.endsOn(),
                request.memo(), userDetails.getMember().getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @DeleteMapping("/{memberId}/memberships/{membershipId}")
    @Operation(summary = "회원 기간 지우기 (CR-157)")
    public ResponseEntity<Void> deleteMembership(@PathVariable UUID memberId, @PathVariable UUID membershipId) {
        membershipService.delete(memberId, membershipId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{memberId}/documents")
    @Operation(summary = "회원 공통 서류함 목록 (CR-227)")
    public ResponseEntity<List<MemberDocumentService.AdminLine>> listDocuments(@PathVariable UUID memberId) {
        return ResponseEntity.ok(memberDocumentService.listForAdmin(memberId));
    }

    // 서버가 주는 원본은 브라우저가 열지 못하게 언제나 내려받기다. 열 수 있는 파일은 화면이 viewAs 로 연다(BIZ-173)
    @GetMapping("/{memberId}/documents/{documentId}/file")
    @Operation(summary = "회원 공통 서류 원본 (CR-227)")
    public void downloadDocument(@PathVariable UUID memberId, @PathVariable UUID documentId,
                                 @AuthenticationPrincipal CustomUserDetails userDetails,
                                 HttpServletResponse response) throws IOException {
        MemberDocumentService.Download download = memberDocumentService.openForAdmin(memberId, documentId,
                userDetails.getMember().getId());
        try (InputStream content = download.content()) {
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setContentLengthLong(download.sizeBytes());
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(download.fileName(), StandardCharsets.UTF_8).build().toString());
            content.transferTo(response.getOutputStream());
        } catch (RuntimeException | IOException e) {
            if (!response.isCommitted()) {
                response.reset();
            }
            throw e;
        }
    }

    @GetMapping("/{memberId}/signup-check")
    @Operation(summary = "가입 확인 (CR-228)")
    public ResponseEntity<SignupApprovalService.View> getSignupCheck(@PathVariable UUID memberId) {
        return ResponseEntity.ok(signupApprovalService.view(memberId));
    }

    @PostMapping("/{memberId}/signup-check/recheck")
    @Operation(summary = "국세청 재조회 (CR-228)")
    public ResponseEntity<SignupApprovalService.View> recheckSignup(@PathVariable UUID memberId) {
        return ResponseEntity.ok(signupApprovalService.recheck(memberId));
    }

    @PostMapping("/{memberId}/signup-approval")
    @Operation(summary = "가입 승인, 반려 (CR-228)")
    public ResponseEntity<SignupApprovalService.View> decideSignup(
            @PathVariable UUID memberId,
            @Valid @RequestBody SignupDecisionRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        UUID adminId = userDetails.getMember().getId();
        return switch (request.decision()) {
            case APPROVED -> {
                signupApprovalService.approve(memberId, adminId);
                yield ResponseEntity.ok(signupApprovalService.view(memberId));
            }
            case REJECTED -> {
                signupApprovalService.reject(memberId, request.reason(), adminId);
                yield ResponseEntity.noContent().build();
            }
        };
    }

    /** 관리자 회원의 등급 이름. 고객은 등급이 없어 빠진다 (CR-207) */
    private Map<UUID, String> gradeNames(List<Member> members) {
        Set<UUID> ids = members.stream().filter(Member::isAdmin).map(Member::getAdminGradeId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return adminGradeRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(AdminGrade::getId, AdminGrade::getName));
    }

    /** 고객은 등급 번호가 없다. Map.of() 는 null 키로 찾으면 예외를 던져 고객 상세와 고객만 있는 목록 쪽이 500 이 났다 */
    private static String gradeNameOf(Map<UUID, String> names, Member member) {
        return member.getAdminGradeId() == null ? null : names.get(member.getAdminGradeId());
    }

    /** 길이는 표 칸과 같다. 회사명만 비울 수 없다 (CR-183) */
    public record UpdateMemberRequest(
            @NotBlank @Size(max = 255) String companyName,
            @Size(max = 50) String businessRegistrationNumber,
            @Size(max = 100) String contactPerson,
            @Size(max = 50) String phone,
            String address
    ) {}

    /** 자동 승인은 서버만 하므로 관리자가 고르는 값에 없다 (CR-228) */
    public enum AdminSignupDecision {
        APPROVED,
        REJECTED
    }

    /** 사유는 반려할 때 있어야 한다 */
    public record SignupDecisionRequest(
            @NotNull AdminSignupDecision decision,
            @Size(max = 500) String reason
    ) {}

    public record GrantMembershipRequest(
            LocalDate startsOn,
            LocalDate endsOn,
            @Size(max = 500) String memo
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MemberDto(
            String id,
            String email,
            String companyName,
            String contactPerson,
            String phone,
            String role,
            String createdAt,
            String lastLoginAt,
            boolean member,
            LocalDate membershipEndsOn,
            String adminGradeName,
            MemberApprovalStatus approvalStatus
    ) {
        private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

        /** membershipEndsOn 은 지금 기간의 끝일. 관리자는 기간 없이 회원이다 (CR-157, BIZ-072) */
        public static MemberDto from(Member m, LocalDate membershipEndsOn, String adminGradeName) {
            return new MemberDto(
                    m.getId() != null ? m.getId().toString() : null,
                    m.getEmail(),
                    m.getCompanyName(),
                    m.getContactPerson(),
                    m.getPhone(),
                    m.getRole() != null ? m.getRole().name() : null,
                    m.getCreatedAt() != null ? m.getCreatedAt().format(FMT) : null,
                    m.getLastLoginAt() != null ? m.getLastLoginAt().format(FMT) : null,
                    m.isAdmin() || membershipEndsOn != null,
                    membershipEndsOn,
                    m.isAdmin() ? adminGradeName : null,
                    m.getApprovalStatus()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MemberDetailDto(
            String id,
            String email,
            String emailVerifiedAt,
            String companyName,
            String businessRegistrationNumber,
            String contactPerson,
            String phone,
            String address,
            String role,
            String createdAt,
            String lastLoginAt,
            boolean member,
            LocalDate membershipEndsOn,
            String adminGradeName
    ) {
        public static MemberDetailDto from(Member m, MembershipService.Status status, String adminGradeName) {
            return new MemberDetailDto(
                    m.getId().toString(),
                    m.getEmail(),
                    format(m.getEmailVerifiedAt()),
                    m.getCompanyName(),
                    m.getBusinessRegistrationNumber(),
                    m.getContactPerson(),
                    m.getPhone(),
                    m.getAddress(),
                    m.getRole().name(),
                    format(m.getCreatedAt()),
                    format(m.getLastLoginAt()),
                    status.member(),
                    status.endsOn(),
                    m.isAdmin() ? adminGradeName : null
            );
        }

        private static String format(LocalDateTime t) {
            return t != null ? t.format(MemberDto.FMT) : null;
        }
    }
}
