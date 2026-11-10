-- CR-171 후속 결정 조건 고객 확인(BIZ-124).
-- 관리자가 결정 조건마다 고객에게 확인한 내용을 남긴다. 회차가 아니라 회차의 입력 결정(입찰 분석 회차와 결정 시각)에 묶어
-- 같은 결정으로 도는 다음 회차가 받는다. 조건 글자는 길 수 있어 SHA-256 으로 유일 키를 건다
CREATE TABLE win_strategy_confirmations (
    id BINARY(16) NOT NULL,
    bid_request_id BINARY(16) NOT NULL,
    bid_analysis_id BINARY(16) NOT NULL,
    input_decided_at DATETIME(6) NOT NULL,
    condition_text TEXT NOT NULL,
    condition_hash CHAR(64) NOT NULL,
    note VARCHAR(1000) NOT NULL,
    confirmed_by BINARY(16) NOT NULL,
    confirmed_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_win_strategy_confirmations UNIQUE (bid_analysis_id, input_decided_at, condition_hash),
    CONSTRAINT fk_win_strategy_confirmations_bid_request FOREIGN KEY (bid_request_id) REFERENCES bid_requests (id),
    CONSTRAINT fk_win_strategy_confirmations_bid_analysis FOREIGN KEY (bid_analysis_id) REFERENCES bid_analyses (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_win_strategy_confirmations_bid_request ON win_strategy_confirmations (bid_request_id);
