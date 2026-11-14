-- CR-174 전체 리뷰와 최종 파일 검사(BID-DOC-012, BID-COMP-004, BIZ-144~148).
-- 리뷰 회차와 지적은 입찰 건 하나에 여러 줄이고 지금 회차는 started_at 이 가장 늦은 회차다.
-- 최종 파일 검사는 검사할 때마다 한 줄이고 지금 결과는 checked_at 이 가장 늦은 줄이다.
-- 고칠 것(fix_notes_json)은 서버가 절 작성을 부르기 직전마다 정한다. 옮길 자료는 없다
CREATE TABLE proposal_reviews (
    id BINARY(16) NOT NULL,
    bid_request_id BINARY(16) NOT NULL,
    status VARCHAR(20) NOT NULL,
    evaluation_method VARCHAR(20) NULL,
    sections_json JSON NOT NULL,
    started_by BINARY(16) NOT NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    failure_reason VARCHAR(500) NULL,
    findings_saved_at DATETIME(6) NULL,
    finding_count INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_proposal_reviews_bid_request FOREIGN KEY (bid_request_id) REFERENCES bid_requests (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_proposal_reviews_bid_request ON proposal_reviews (bid_request_id, started_at);

CREATE TABLE proposal_review_findings (
    id BINARY(16) NOT NULL,
    review_id BINARY(16) NOT NULL,
    order_no INT NOT NULL,
    finding_type VARCHAR(20) NOT NULL,
    critical BOOLEAN NOT NULL,
    locations_json JSON NOT NULL,
    problem VARCHAR(2000) NOT NULL,
    fix_direction VARCHAR(2000) NOT NULL,
    basis VARCHAR(1000) NULL,
    status VARCHAR(20) NOT NULL,
    decline_reason VARCHAR(1000) NULL,
    decided_by BINARY(16) NULL,
    decided_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_proposal_review_findings_review FOREIGN KEY (review_id) REFERENCES proposal_reviews (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_proposal_review_findings_review ON proposal_review_findings (review_id, order_no);

CREATE TABLE final_file_checks (
    id BINARY(16) NOT NULL,
    bid_request_id BINARY(16) NOT NULL,
    status VARCHAR(20) NOT NULL,
    checked_by BINARY(16) NOT NULL,
    checked_at DATETIME(6) NOT NULL,
    input_hash VARCHAR(64) NOT NULL,
    result_json JSON NULL,
    failure_reason VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_final_file_checks_bid_request FOREIGN KEY (bid_request_id) REFERENCES bid_requests (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_final_file_checks_bid_request ON final_file_checks (bid_request_id, checked_at);

ALTER TABLE proposal_section
    ADD COLUMN fix_notes_json JSON NULL;
