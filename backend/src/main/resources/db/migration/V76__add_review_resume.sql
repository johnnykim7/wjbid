-- CR-220 전체 리뷰 실패한 단계부터 이어 하기 (BID-DOC-012, BIZ-147).
-- 이어 하면 같은 회차와 같은 실행 줄을 되돌리므로 새 줄을 만들지 않고, 마지막으로 이어 한 관리자와 시각만 회차에 남긴다.
-- resets_at 은 구독 한도 실패 때 Aimbase 실행 오류 error.resetsAt 을 서버 시간대로 옮긴 값이다(Aimbase CR-219)
ALTER TABLE proposal_reviews
    ADD COLUMN resumed_by BINARY(16) NULL,
    ADD COLUMN resumed_at DATETIME(6) NULL;

ALTER TABLE proposal_review_runs
    ADD COLUMN resets_at DATETIME(6) NULL;
