-- CR-203 SAM 키 교체 (BID-OPP-012, BIZ-141 ~ 143, POL-044)
-- 키 행은 넣지 않는다. 배포 때 서버 설정 파일의 지금 키를 등록 시각과 함께 한 행으로 넣는다
CREATE TABLE sam_api_keys (
    id BINARY(16) NOT NULL PRIMARY KEY,
    api_key VARCHAR(100) NOT NULL,
    registered_at DATETIME(6) NOT NULL,
    registered_by_id BINARY(16) NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_sam_api_keys_registered (registered_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('SAM_KEY_VALID_DAYS', '90', 'SAM 키 유효 일수'),
('SAM_KEY_ALERT_DAYS', '14,7,3,1', 'SAM 키 교체 임박 알림을 보내는 날(만료 며칠 전, 쉼표로 나눔)'),
('SAM_KEY_ISSUE_URL', 'https://sam.gov/profile/details', 'SAM.gov 키 발급 화면 주소');
