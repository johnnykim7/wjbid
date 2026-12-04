-- CR-215 문서 판마다 관리자 검토용 한글 번역 한 줄 (BID-EDIT-004, BIZ-169).
-- 판 내용(bid_document_versions)은 바꾸지 않고 번역은 이 표에만 둔다. 옮길 자료는 없다
CREATE TABLE bid_document_translations (
    id BINARY(16) NOT NULL,
    document_id BINARY(16) NOT NULL,
    version_no INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    chunk_total INT NOT NULL,
    chunk_done INT NOT NULL,
    content_json JSON NULL,
    failure_reason VARCHAR(500) NULL,
    requested_by BINARY(16) NOT NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_bid_document_translations_doc_version UNIQUE (document_id, version_no),
    CONSTRAINT fk_bid_document_translations_document FOREIGN KEY (document_id) REFERENCES bid_documents (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
