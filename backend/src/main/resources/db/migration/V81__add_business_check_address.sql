-- CR-228 등록증에서 읽은 사업장 소재지. 가입 화면의 주소 칸을 채운다
ALTER TABLE business_registration_checks
    ADD COLUMN read_address VARCHAR(500) NULL AFTER read_opened_on;
