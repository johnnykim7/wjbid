-- CR-202 1:1 문의 붙은 파일 (BID-SUPPORT-006, POL-043). 상용은 V64_2 다음이고 V65 는 아직 상용에 없어 64.3 을 쓴다
CREATE TABLE inquiry_attachments (
    id BINARY(16) NOT NULL PRIMARY KEY,
    inquiry_id BINARY(16) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    INDEX idx_inquiry_attachments_inquiry (inquiry_id),
    CONSTRAINT fk_inquiry_attachments_inquiry FOREIGN KEY (inquiry_id) REFERENCES inquiries (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('INQUIRY_ATTACHMENT_MAX_FILES', '5', '1:1 문의 한 건에 붙일 수 있는 파일 수'),
('INQUIRY_ATTACHMENT_MAX_MB', '10', '1:1 문의 파일당 크기 상한(MB)'),
('INQUIRY_ATTACHMENT_BLOCKED_EXTENSIONS', 'exe,bat,cmd,com,scr,msi,ps1,vbs,js,jar,sh,html,htm,xhtml,svg,php,jsp', '1:1 문의에서 받지 않는 확장자(쉼표로 나눔)');
