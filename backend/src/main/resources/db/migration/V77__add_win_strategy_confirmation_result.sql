-- CR-221 고객 확인 결과 (BID-DOC-010, BIZ-109, BIZ-124).
-- 결과 칸이 생기기 전 기록은 기록하면 해소로 보던 규칙으로 남긴 것이라 MET 으로 채운다.
-- 기본값을 두지 않아 새 기록은 결과를 꼭 받는다
ALTER TABLE win_strategy_confirmations
    ADD COLUMN result VARCHAR(10) NULL AFTER condition_hash;

UPDATE win_strategy_confirmations SET result = 'MET' WHERE result IS NULL;

ALTER TABLE win_strategy_confirmations
    MODIFY COLUMN result VARCHAR(10) NOT NULL;
