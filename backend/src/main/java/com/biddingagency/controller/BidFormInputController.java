package com.biddingagency.controller;

import com.biddingagency.domain.proposal.service.FormInputService;
import com.biddingagency.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/bid-requests/{id}/form-inputs")
@RequiredArgsConstructor
@Tag(name = "Bid Form Inputs", description = "정부 양식 입력 (CR-229)")
public class BidFormInputController {

    private final FormInputService formInputService;

    @GetMapping
    @Operation(summary = "정부 양식과 고객이 정할 칸 조회")
    public ResponseEntity<FormInputService.FormInputs> get(@PathVariable UUID id,
                                                           @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(formInputService.customerInputs(id, userDetails.getMember()));
    }

    @PutMapping
    @Operation(summary = "정부 양식 답 저장", description = "바꾼 칸만 보낸다. 하나라도 걸리면 아무것도 저장하지 않는다")
    public ResponseEntity<FormInputService.FormInputs> save(@PathVariable UUID id,
                                                            @Valid @RequestBody SaveRequest request,
                                                            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(formInputService.save(id, userDetails.getMember(), userDetails.getUsername(), request.answers()));
    }

    public record SaveRequest(@NotNull List<FormInputService.@NotNull Answer> answers) {
    }
}
