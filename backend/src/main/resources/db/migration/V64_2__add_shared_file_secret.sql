-- CR-199 자료실 비밀자료와 일반자료 (BIZ-111)
-- 이 전에 올라온 파일은 모두 암호화돼 있어 비밀자료로 채운다. 기본값은 남기지 않아 앱이 늘 구분을 넣게 한다
ALTER TABLE shared_files
    ADD COLUMN secret BOOLEAN NOT NULL DEFAULT TRUE AFTER storage_path,
    MODIFY key_salt BINARY(16) NULL,
    MODIFY password_check BINARY(32) NULL;

ALTER TABLE shared_files ALTER COLUMN secret DROP DEFAULT;
