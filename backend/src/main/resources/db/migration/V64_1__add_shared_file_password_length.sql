-- CR-198 자료실 파일 비밀번호 글자 수 (POL-042). 다른 창의 V65 와 겹치지 않게 64.1 을 쓴다
INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('SHARED_FILE_PASSWORD_LENGTH', '8', '자료실 파일 비밀번호 글자 수(8~32)');
