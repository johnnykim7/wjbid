package com.biddingagency.domain.proposal.entity;

/**
 * 정부 양식에서 고객이 정할 칸의 종류 (CR-229, BIZ-177).
 * SIGNATURE 는 출력한 뒤 적는 칸이라 입력받지 않는다.
 */
public enum FormInputType {
    SIGNATURE,
    CHOICE,
    BLANKS,
    AFTER
}
