package com.biddingagency.domain.planning.entity;

/** 기획 회차 상태 (CR-172, BIZ-125). 화면 이름은 기획 중, 확정 대기, 확정, 기획 실패다 */
public enum PlanningStatus {
    RUNNING,
    WAITING,
    CONFIRMED,
    FAILED
}
