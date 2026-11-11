-- CR-173 정부 양식 채우기(BIZ-132~135).
-- 양식 원문은 서버가 공고 첨부에서 뽑은 쪽 글이고, 양식 채움은 서버 검사를 통과한 채움 목록이다.
-- 배포 전에 만든 정부 양식 절은 NULL 이라 지금처럼 본문을 쓰는 절로 남는다. 다시 기획으로 목차를 다시 짜면 채워진다
ALTER TABLE proposal_section
    ADD COLUMN form_source_json JSON NULL,
    ADD COLUMN form_fills_json JSON NULL;
