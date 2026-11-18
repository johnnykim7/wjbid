-- CR-206 자료실 큰 파일 나눠 올리기 (BIZ-154, POL-042)
-- 모으기를 끝내지 못한 올리기. 모으기를 시작할 때 행을 지워 같은 올리기를 두 번 모으지 못하게 한다
CREATE TABLE shared_file_uploads (
    id BINARY(16) NOT NULL PRIMARY KEY,
    file_name VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL,
    secret BOOLEAN NOT NULL,
    part_bytes INT NOT NULL,
    part_count INT NOT NULL,
    uploaded_by_id BINARY(16) NOT NULL,
    uploaded_by_email VARCHAR(255) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    INDEX idx_shared_file_uploads_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

UPDATE system_settings SET setting_value = '1024' WHERE setting_key = 'SHARED_FILE_MAX_UPLOAD_MB';

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('SHARED_FILE_UPLOAD_EXPIRE_HOURS', '24', '자료실 끝내지 못한 올리기를 지우기까지의 시간');
