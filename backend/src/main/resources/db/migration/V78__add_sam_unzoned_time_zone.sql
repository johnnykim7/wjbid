-- CR-223 시간대 표시가 없는 SAM 날짜 시각을 읽을 시간대 (POL-047, BIZ-004). 표와 칸은 바꾸지 않는다.
INSERT INTO system_settings (setting_key, setting_value, description) VALUES
('SAM_UNZONED_TIME_ZONE', 'Asia/Seoul', '시간대 표시가 없는 SAM 날짜 시각을 읽을 시간대(IANA 시간대 이름)');

-- 시간대 없는 마감을 읽지 못해 빈칸으로 저장된 공고를 원본 마감으로 채운다.
-- 위 초기값이 서울이고 저장 칸도 서울 시각이라 원본 글자의 날짜 시각 그대로다.
UPDATE opportunities
SET response_deadline = STR_TO_DATE(JSON_UNQUOTE(JSON_EXTRACT(raw_json, '$.responseDeadLine')), '%Y-%m-%dT%H:%i:%s')
WHERE response_deadline IS NULL
  AND JSON_UNQUOTE(JSON_EXTRACT(raw_json, '$.responseDeadLine'))
      REGEXP '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}$';
