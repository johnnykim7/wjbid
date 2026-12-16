-- CR-228 가입할 때 받는 사업자등록증 확인 기록과 회원 가입 승인 상태 (BIZ-174, BIZ-175, BIZ-176, POL-049)
CREATE TABLE business_registration_checks (
    id BINARY(16) NOT NULL,
    token_hash VARCHAR(100) NOT NULL,
    email VARCHAR(255) NULL,
    file_name VARCHAR(255) NULL,
    content_type VARCHAR(100) NULL,
    file_size BIGINT NULL,
    storage_url VARCHAR(1000) NULL,
    read_status VARCHAR(20) NOT NULL DEFAULT 'READING',
    read_is_certificate BOOLEAN NULL,
    read_business_number VARCHAR(20) NULL,
    read_company_name VARCHAR(255) NULL,
    read_representative_name VARCHAR(100) NULL,
    read_opened_on DATE NULL,
    read_finished_at DATETIME(6) NULL,
    workflow_run_id VARCHAR(100) NULL,
    input_business_number VARCHAR(20) NULL,
    input_representative_name VARCHAR(100) NULL,
    input_opened_on DATE NULL,
    nts_result VARCHAR(20) NULL,
    nts_business_status VARCHAR(2) NULL,
    nts_checked_at DATETIME(6) NULL,
    nts_attempts INT NOT NULL DEFAULT 0,
    reasons VARCHAR(300) NULL,
    member_id BINARY(16) NULL,
    decision VARCHAR(20) NULL,
    decision_reason VARCHAR(500) NULL,
    decided_by BINARY(16) NULL,
    decided_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_business_checks_token UNIQUE (token_hash),
    CONSTRAINT fk_business_checks_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE SET NULL,
    INDEX idx_business_checks_email_created (email, created_at),
    INDEX idx_business_checks_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 이 변경 전에 가입한 회원은 모두 승인된 회원이다
ALTER TABLE members
    ADD COLUMN approval_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED' AFTER role;

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('SIGNUP_CHECK_DAILY_LIMIT', '5', '이메일 하나에 하루 올릴 수 있는 사업자등록증 수'),
('SIGNUP_CHECK_NTS_ATTEMPTS', '10', '확인 하나로 국세청을 조회할 수 있는 수'),
('SIGNUP_CHECK_READ_WAIT_SECONDS', '60', '가입 화면이 등록증 읽기를 기다리는 시간(초)'),
('SIGNUP_CHECK_KEEP_HOURS', '24', '가입으로 이어지지 않은 확인을 보관하는 시간'),
('SIGNUP_CHECK_MAX_FILE_MB', '10', '사업자등록증 파일 크기(MB)');
