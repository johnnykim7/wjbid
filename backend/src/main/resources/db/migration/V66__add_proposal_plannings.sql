-- CR-172 목차와 절 기획(BID-DOC-011, BIZ-125~131).
-- 입찰 건 하나에 회차 여러 줄이고 지금 회차는 started_at 이 가장 늦은 회차다.
-- 목차 전략표와 섹션 기획서는 회차가 아니라 절에 둔다. 새 회차가 장과 절을 다시 짜면 앞 회차의 것은 남지 않는다.
-- 배포 전부터 문서 작성 중인 건의 회차는 만들지 않는다. 관리자가 다시 기획으로 시작한다(BIZ-130)
CREATE TABLE proposal_plannings (
    id BINARY(16) NOT NULL,
    bid_request_id BINARY(16) NOT NULL,
    status VARCHAR(20) NOT NULL,
    instruction VARCHAR(2000) NULL,
    started_by BINARY(16) NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    failure_reason VARCHAR(500) NULL,
    confirmed_by BINARY(16) NULL,
    confirmed_at DATETIME(6) NULL,
    confirm_note VARCHAR(1000) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_proposal_plannings_bid_request FOREIGN KEY (bid_request_id) REFERENCES bid_requests (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_proposal_plannings_bid_request ON proposal_plannings (bid_request_id, started_at);

ALTER TABLE proposal_section
    ADD COLUMN outline_json JSON NULL,
    ADD COLUMN plan_json JSON NULL,
    ADD COLUMN planned_at DATETIME(6) NULL;
