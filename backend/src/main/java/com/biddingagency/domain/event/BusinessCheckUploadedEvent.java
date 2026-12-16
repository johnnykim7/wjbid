package com.biddingagency.domain.event;

import java.util.UUID;

/**
 * 사업자등록증이 올라와 읽기를 시작할 때 (CR-228).
 * 가입 전이라 이력에 남길 회원이 없고 읽기만 맡기는 신호이므로 DomainEvent 를 잇지 않는다.
 */
public record BusinessCheckUploadedEvent(UUID checkId) {
}
