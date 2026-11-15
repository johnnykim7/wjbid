-- @marker SEED-10-18
-- 대상 IT-10-125 IT-10-133
-- 전체 리뷰와 최종 파일 검사가 시작 조건에서 막히는 장면. 시딩 공고에는 SHALL 줄 하나가 있어 제출 검사 영역이 그려진다
-- 1번은 문서 작성 중이고 리뷰 회차가 없는 건, 2번은 관리자 검토인데 아직 쓰지 않은 절이 하나 있는 건,
-- 3번은 최종 파일 검사를 누를 문서 작성 중인 건이다. 공고에 사전 분석이 없어 어느 건도 제안서를 작성하지 않는다
-- 공고는 비활성으로 둬 고객 공고 목록에 뜨지 않게 한다
-- @key 10.b125_a_bid SELECT '[[uuid:03:1]]' AS id, HEX(id) AS hex FROM bid_requests WHERE id = [[id:03:1]] AND state = 'GENERATING' AND NOT EXISTS (SELECT 1 FROM proposal_reviews WHERE bid_request_id = [[id:03:1]])
-- @key 10.b125_b_bid SELECT '[[uuid:03:2]]' AS id, HEX(id) AS hex FROM bid_requests WHERE id = [[id:03:2]] AND state = 'REVIEW' AND EXISTS (SELECT 1 FROM proposal_section WHERE id = [[id:09:2]] AND status = 'PENDING')
-- @key 10.b133_bid SELECT '[[uuid:03:3]]' AS id, HEX(id) AS hex FROM bid_requests WHERE id = [[id:03:3]] AND state = 'GENERATING'
INSERT INTO members (id, email, company_name, role, created_at, updated_at)
VALUES ([[id:01:1]], '[[email:a]]', '시딩 회사 10-18', 'CUSTOMER', [[now]], [[now]]);
INSERT INTO opportunities (id, notice_id, title, active, created_at, updated_at)
VALUES ([[id:02:1]], '[[notice:1]]', 'Seed opportunity 10-18', 0, [[now]], [[now]]);
INSERT INTO opportunity_requirement_items (id, opportunity_id, category, title, requirement_json, req_id, req_level, sort_order, created_at, updated_at)
VALUES ([[id:0a:1]], [[id:02:1]], 'DOCUMENT', '수행 실적 증명서', '{}', 'REQ-SEED-1', 'SHALL', 1, [[now]], [[now]]);
INSERT INTO bid_requests (id, member_id, opportunity_id, state, state_history, service_level, created_at, updated_at)
VALUES ([[id:03:1]], [[id:01:1]], [[id:02:1]], 'GENERATING', '[]', 'FULL_PACKAGE', [[now]], [[now]]),
       ([[id:03:2]], [[id:01:1]], [[id:02:1]], 'REVIEW', '[]', 'FULL_PACKAGE', [[now]], [[now]]),
       ([[id:03:3]], [[id:01:1]], [[id:02:1]], 'GENERATING', '[]', 'FULL_PACKAGE', [[now]], [[now]]);
INSERT INTO bid_documents (id, bid_request_id, document_type, title, status, current_version_no, created_at, updated_at)
VALUES ([[id:07:1]], [[id:03:1]], 'TECHNICAL_PROPOSAL', 'Seed proposal 10-18 A', 'DRAFT', 0, [[now]], [[now]]),
       ([[id:07:2]], [[id:03:2]], 'TECHNICAL_PROPOSAL', 'Seed proposal 10-18 B', 'DRAFT', 0, [[now]], [[now]]),
       ([[id:07:3]], [[id:03:3]], 'TECHNICAL_PROPOSAL', 'Seed proposal 10-18 C', 'DRAFT', 0, [[now]], [[now]]);
INSERT INTO proposal_chapter (id, document_id, factor_label, factor_title, order_no, created_at, updated_at)
VALUES ([[id:08:1]], [[id:07:1]], '1', 'Technical Approach', 1, [[now]], [[now]]),
       ([[id:08:2]], [[id:07:2]], '1', 'Technical Approach', 1, [[now]], [[now]]),
       ([[id:08:3]], [[id:07:3]], '1', 'Technical Approach', 1, [[now]], [[now]]);
INSERT INTO proposal_section (id, chapter_id, subfactor_label, title, scope, requirement_refs, min_words, status, order_no, created_at, updated_at)
VALUES ([[id:09:1]], [[id:08:1]], '1.1', 'Work Plan', 'How the work is done', '[]', 200, 'PENDING', 1, [[now]], [[now]]),
       ([[id:09:2]], [[id:08:2]], '1.1', 'Work Plan', 'How the work is done', '[]', 200, 'PENDING', 1, [[now]], [[now]]),
       ([[id:09:3]], [[id:08:3]], '1.1', 'Work Plan', 'How the work is done', '[]', 200, 'PENDING', 1, [[now]], [[now]]);
