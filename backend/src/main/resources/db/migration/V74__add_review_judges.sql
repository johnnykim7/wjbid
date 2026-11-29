-- CR-212 전체 리뷰 두 검토관과 네 심사위원 (BID-DOC-012, BIZ-145, BIZ-146, BIZ-147, BIZ-165).
-- 반영과 받지 않음의 단위가 리뷰 지적에서 판정할 지적으로 바뀌므로 처리 상태를 판정할 지적으로 옮긴다.
-- 예전 리뷰 지적은 지적 하나가 같은 id 의 판정할 지적 하나(LEGACY)가 되어, 화면과 고칠 것 기록에 남은 id 가 그대로 이어진다.
-- 예전 회차의 phase 는 NULL 로 두어 예전 회차임을 가르고 실행 줄은 만들지 않는다
ALTER TABLE proposal_reviews
    ADD COLUMN phase VARCHAR(20) NULL;

CREATE TABLE proposal_review_runs (
    id BINARY(16) NOT NULL,
    review_id BINARY(16) NOT NULL,
    role VARCHAR(20) NOT NULL,
    round_no INT NOT NULL,
    seq_no INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    saved_at DATETIME(6) NULL,
    failure_code VARCHAR(30) NULL,
    failure_reason VARCHAR(500) NULL,
    workflow_run_id VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_proposal_review_runs UNIQUE (review_id, role, round_no),
    CONSTRAINT fk_proposal_review_runs_review FOREIGN KEY (review_id) REFERENCES proposal_reviews (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_proposal_review_runs_review ON proposal_review_runs (review_id, seq_no);

CREATE TABLE proposal_review_issues (
    id BINARY(16) NOT NULL,
    review_id BINARY(16) NOT NULL,
    order_no INT NOT NULL,
    kind VARCHAR(20) NOT NULL,
    verdict VARCHAR(20) NULL,
    verdict_source VARCHAR(20) NULL,
    finding_type VARCHAR(20) NULL,
    critical BOOLEAN NULL,
    arbiter_reason VARCHAR(2000) NULL,
    criteria_json JSON NULL,
    status VARCHAR(20) NOT NULL,
    decline_reason VARCHAR(1000) NULL,
    decided_by BINARY(16) NULL,
    decided_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_proposal_review_issues_review FOREIGN KEY (review_id) REFERENCES proposal_reviews (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_proposal_review_issues_review ON proposal_review_issues (review_id, order_no);

CREATE TABLE proposal_review_judgments (
    id BINARY(16) NOT NULL,
    issue_id BINARY(16) NOT NULL,
    run_id BINARY(16) NOT NULL,
    judge VARCHAR(5) NOT NULL,
    round_no INT NOT NULL,
    verdict VARCHAR(20) NULL,
    reason VARCHAR(4000) NOT NULL,
    quotes_json JSON NULL,
    will_change BOOLEAN NULL,
    changed BOOLEAN NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_proposal_review_judgments UNIQUE (issue_id, judge, round_no),
    CONSTRAINT fk_proposal_review_judgments_issue FOREIGN KEY (issue_id) REFERENCES proposal_review_issues (id),
    CONSTRAINT fk_proposal_review_judgments_run FOREIGN KEY (run_id) REFERENCES proposal_review_runs (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

ALTER TABLE proposal_review_findings
    ADD COLUMN reviewer VARCHAR(10) NOT NULL DEFAULT 'CLAUDE',
    ADD COLUMN issue_id BINARY(16) NULL,
    ADD COLUMN selected BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO proposal_review_issues (id, review_id, order_no, kind, verdict, verdict_source, finding_type, critical,
                                    arbiter_reason, criteria_json, status, decline_reason, decided_by, decided_at,
                                    created_at, updated_at)
SELECT id, review_id, order_no, 'LEGACY', NULL, NULL, finding_type, critical,
       NULL, NULL, status, decline_reason, decided_by, decided_at,
       created_at, updated_at
FROM proposal_review_findings;

UPDATE proposal_review_findings SET issue_id = id;

ALTER TABLE proposal_review_findings
    ADD CONSTRAINT fk_proposal_review_findings_issue FOREIGN KEY (issue_id) REFERENCES proposal_review_issues (id);

ALTER TABLE proposal_review_findings
    DROP COLUMN status,
    DROP COLUMN decline_reason,
    DROP COLUMN decided_by,
    DROP COLUMN decided_at;
