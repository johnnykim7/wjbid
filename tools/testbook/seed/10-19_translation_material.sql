-- @marker SEED-10-19
-- 대상 IT-10-198 IT-10-199 IT-10-205
-- CR-215 한글 번역 시험 재료. 시험 고객(qa-cr143)의 입찰 건 셋에 잠긴 문서, 보관 문서, 붙임 칸만 들어 있는 판의 문서를 하나씩 둔다
-- 잠긴 문서와 보관 문서는 짧은 글 두 칸이라 번역이 조각 하나로 끝난다. 번역 줄은 문서를 지우면 함께 지워지므로 다시 넣으면 번역 없는 처음 상태가 된다
-- 입찰 건은 관리자 검토(REVIEW)가 아닌 문서 작성 중으로 둔다. 번역 끝 문서로 최종 파일 검사를 거는 조회(IT-10-202 4번)가 이 건을 집지 않게 한다
-- 입찰 요청 관리 메뉴가 없는 시험 관리자는 대시보드 메뉴만 가진 등급이고 시험 관리자(smoke-admin@example.com)의 비밀번호를 그대로 받는다
-- 시험 고객 계정이 없는 서버에서는 입찰 건이 생기지 않아 문서 키가 비고 재료 없음이 된다. 공고는 비활성으로 둬 고객 공고 목록에 뜨지 않게 한다
-- @key 10.b198_locked SELECT '[[uuid:07:1]]' AS id, HEX(id) AS hex FROM bid_documents WHERE id = [[id:07:1]] AND status = 'LOCKED'
-- @key 10.b198_archived SELECT '[[uuid:07:2]]' AS id, HEX(id) AS hex FROM bid_documents WHERE id = [[id:07:2]] AND status = 'ARCHIVED'
-- @key 10.b199_doc SELECT '[[uuid:07:3]]' AS id, HEX(id) AS hex, current_version_no AS cur FROM bid_documents WHERE id = [[id:07:3]]
-- @key 10.b205_admin SELECT '[[uuid:01:1]]' AS id, email FROM members WHERE id = [[id:01:1]] AND role = 'ADMIN' AND password_hash IS NOT NULL
SET @pw := (SELECT password_hash FROM members WHERE email = 'smoke-admin@example.com');
INSERT INTO admin_grades (id, name, super_admin, created_at, updated_at)
VALUES ([[id:0f:1]], 'SEED-10-19 대시보드', 0, [[now]], [[now]]);
INSERT INTO admin_grade_menus (grade_id, menu)
VALUES ([[id:0f:1]], 'DASHBOARD');
INSERT INTO members (id, email, password_hash, company_name, contact_person, role, admin_grade_id, created_at, updated_at)
VALUES ([[id:01:1]], '[[email:cs]]', @pw, '시딩 회사 10-19', '시딩 담당 cs', 'ADMIN', [[id:0f:1]], [[now]], [[now]]);
INSERT INTO opportunities (id, notice_id, title, active, created_at, updated_at)
VALUES ([[id:02:1]], '[[notice:1]]', 'Seed opportunity 10-19', 0, [[now]], [[now]]);
INSERT INTO bid_requests (id, member_id, opportunity_id, state, state_history, service_level, created_at, updated_at)
SELECT x.id, m.id, [[id:02:1]], 'GENERATING', '[]', 'FULL_PACKAGE', [[now]], [[now]]
FROM members m JOIN (SELECT [[id:03:1]] AS id UNION ALL SELECT [[id:03:2]] UNION ALL SELECT [[id:03:3]]) x
WHERE m.email = 'qa-cr143@example.com';
INSERT INTO bid_documents (id, bid_request_id, document_type, title, status, current_version_no, created_at, updated_at)
SELECT d.id, d.bid, 'TECHNICAL_PROPOSAL', d.title, d.st, 1, [[now]], [[now]]
FROM (SELECT [[id:07:1]] AS id, [[id:03:1]] AS bid, 'Seed locked proposal 10-19' AS title, 'LOCKED' AS st
      UNION ALL SELECT [[id:07:2]], [[id:03:2]], 'Seed archived proposal 10-19', 'ARCHIVED'
      UNION ALL SELECT [[id:07:3]], [[id:03:3]], 'Seed attachment only proposal 10-19', 'DRAFT') d
WHERE EXISTS (SELECT 1 FROM bid_requests br WHERE br.id = d.bid);
INSERT INTO bid_document_versions (id, document_id, version_no, content_json, edited_by, edited_at, change_summary, word_count, created_at, updated_at)
SELECT v.id, v.doc, 1, v.body, [[id:01:1]], [[now]], 'Seed 10-19', v.words, [[now]], [[now]]
FROM (SELECT [[id:13:1]] AS id, [[id:07:1]] AS doc, 18 AS words,
             '{"type":"doc","content":[{"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"Technical Approach"}]},{"type":"paragraph","content":[{"type":"text","text":"The contractor performs monthly preventive maintenance on each generator and reports the results to the COR."}]}]}' AS body
      UNION ALL SELECT [[id:13:2]], [[id:07:2]], 18,
             '{"type":"doc","content":[{"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"Quality Control"}]},{"type":"paragraph","content":[{"type":"text","text":"The site lead inspects every completed work order and records any deficiency within one business day."}]}]}'
      UNION ALL SELECT [[id:13:3]], [[id:07:3]], 0,
             '{"type":"doc","content":[{"type":"evidencePages","attrs":{"reqId":"REQ-SEED-1","clientDocumentId":"00000000-0000-0000-0000-000000001019","fileName":"Seed certificate 10-19.pdf","pageFrom":1,"pageTo":1}}]}') v
WHERE EXISTS (SELECT 1 FROM bid_documents bd WHERE bd.id = v.doc);
