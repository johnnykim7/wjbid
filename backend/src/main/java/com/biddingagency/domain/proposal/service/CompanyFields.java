package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.member.entity.Member;

import java.util.LinkedHashMap;
import java.util.Map;

/** 절 작성과 양식 채움이 근거로 보는 회원 회사 칸 (CR-189 BIZ-101, CR-173 BIZ-135) */
public final class CompanyFields {

    private CompanyFields() {
    }

    public static Map<String, Object> of(Member member) {
        Map<String, Object> company = new LinkedHashMap<>();
        company.put("companyName", member.getCompanyName());
        company.put("businessRegistrationNumber", member.getBusinessRegistrationNumber());
        company.put("address", member.getAddress());
        company.put("uei", member.getUei());
        company.put("cageCode", member.getCageCode());
        company.put("contactPerson", member.getContactPerson());
        company.put("phone", member.getPhone());
        company.put("email", member.getEmail());
        return company;
    }
}
