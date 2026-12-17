-- CR-229 정부 양식 칸에 고객이 넣은 답 (BIZ-177, POL-050)
CREATE TABLE bid_form_inputs (
    id BINARY(16) NOT NULL,
    bid_request_id BINARY(16) NOT NULL,
    field_key CHAR(64) NOT NULL,
    source_file VARCHAR(500) NOT NULL,
    page_no INT NOT NULL,
    anchor TEXT NOT NULL,
    input_type VARCHAR(20) NOT NULL,
    slot_count INT NOT NULL,
    left_blank BOOLEAN NOT NULL,
    choice_index INT NULL,
    values_json JSON NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_bid_form_inputs_field UNIQUE (bid_request_id, field_key),
    CONSTRAINT fk_bid_form_inputs_bid FOREIGN KEY (bid_request_id) REFERENCES bid_requests (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('FORM_INPUT_MAX_LENGTH', '500', '정부 양식 입력에서 값 하나의 글자 수 상한');
