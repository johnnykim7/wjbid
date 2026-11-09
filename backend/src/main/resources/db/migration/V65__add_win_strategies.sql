-- CR-171 수주 전략과 관리자 승인 관문(BID-DOC-010, BIZ-117~121).
-- 입찰 건 하나에 회차 여러 줄이고 지금 전략은 started_at 이 가장 늦은 회차다.
-- 배포 전부터 분석 단계에서 Go 로 정한 건의 회차는 만들지 않는다. 관리자가 수주 전략 작성으로 시작한다
CREATE TABLE win_strategies (
    id BINARY(16) NOT NULL,
    bid_request_id BINARY(16) NOT NULL,
    bid_analysis_id BINARY(16) NOT NULL,
    status VARCHAR(20) NOT NULL,
    workflow_run_id VARCHAR(100) NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    failure_reason VARCHAR(500) NULL,
    started_by BINARY(16) NULL,
    input_decision VARCHAR(20) NOT NULL,
    input_decided_at DATETIME(6) NOT NULL,
    input_conditions_json TEXT NULL,
    supplement BOOLEAN NOT NULL DEFAULT FALSE,
    instruction VARCHAR(2000) NULL,
    evaluation_json LONGTEXT NULL,
    evaluation_method VARCHAR(20) NULL,
    method_choice VARCHAR(20) NULL,
    method_choice_reason VARCHAR(1000) NULL,
    method_chosen_by BINARY(16) NULL,
    method_chosen_at DATETIME(6) NULL,
    strategy_json LONGTEXT NULL,
    questions_json LONGTEXT NULL,
    approved_by BINARY(16) NULL,
    approved_at DATETIME(6) NULL,
    approval_note VARCHAR(2000) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_win_strategies_bid_request FOREIGN KEY (bid_request_id) REFERENCES bid_requests (id),
    CONSTRAINT fk_win_strategies_bid_analysis FOREIGN KEY (bid_analysis_id) REFERENCES bid_analyses (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_win_strategies_bid_request ON win_strategies (bid_request_id, started_at);
