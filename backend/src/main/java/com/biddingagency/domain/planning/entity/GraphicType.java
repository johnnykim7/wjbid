package com.biddingagency.domain.planning.entity;

/**
 * 섹션 기획서 그래픽 기획의 유형 (CR-172, BIZ-128).
 * 화면 이름은 As-is To-be, VS, 프로세스, 시계열, 구조도, 병렬, 없음이다.
 */
public enum GraphicType {
    AS_IS_TO_BE,
    VERSUS,
    PROCESS,
    TIMELINE,
    STRUCTURE,
    PARALLEL,
    NONE;

    /** 모르는 값이면 null */
    public static GraphicType parse(Object raw) {
        if (raw == null) {
            return null;
        }
        for (GraphicType type : values()) {
            if (type.name().equalsIgnoreCase(raw.toString().trim())) {
                return type;
            }
        }
        return null;
    }
}
