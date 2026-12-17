package com.biddingagency.controller;

import com.biddingagency.domain.member.entity.BusinessReadStatus;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import com.biddingagency.domain.member.service.BusinessRegistrationCheckService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 가입 화면의 사업자등록증 올리기와 읽은 값 (CR-228, BID-AUTH-011). 로그인 전에 부른다 */
@RestController
@RequestMapping("/auth/business-registrations")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "User authentication and registration")
public class BusinessRegistrationController {

    private final BusinessRegistrationCheckService checkService;

    public record Uploaded(String checkToken, BusinessReadStatus readStatus, long readWaitSeconds,
                           LocalDateTime expiresAt) {
    }

    /** 안 보이는 값은 null 로 내려 화면이 그 칸을 고객에게 맡기게 한다 */
    public record ReadResult(BusinessReadStatus readStatus, Boolean certificate, String companyName,
                             String businessRegistrationNumber, String representativeName, LocalDate openedOn,
                             String address) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "사업자등록증 올리기 (CR-228)")
    public Uploaded upload(@RequestParam(required = false) String email,
                           @RequestParam(required = false) String ticket,
                           @RequestParam(required = false) MultipartFile file) {
        BusinessRegistrationCheckService.Uploaded uploaded = checkService.upload(email, ticket, file);
        return new Uploaded(uploaded.checkToken(), uploaded.check().getReadStatus(),
                uploaded.readWait().toSeconds(), uploaded.expiresAt());
    }

    @GetMapping("/{checkToken}")
    @Operation(summary = "사업자등록증 읽기 상태와 읽은 값 (CR-228)")
    public ReadResult read(@PathVariable String checkToken) {
        BusinessRegistrationCheck check = checkService.find(checkToken);
        return new ReadResult(check.getReadStatus(), check.getReadIsCertificate(), check.getReadCompanyName(),
                check.getReadBusinessNumber(), check.getReadRepresentativeName(), check.getReadOpenedOn(),
                check.getReadAddress());
    }
}
