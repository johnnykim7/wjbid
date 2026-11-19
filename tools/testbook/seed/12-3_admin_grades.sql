-- @marker SEED-12-3
-- 대상 IT-12-082 IT-12-083 IT-12-084 IT-12-088 IT-12-089 IT-12-090 IT-12-091 IT-12-092 IT-12-093 IT-12-095 IT-12-096 IT-12-098 IT-12-101 IT-12-102 IT-12-105 IT-12-106
-- CR-207 관리자 등급 시험 재료. 바꾸거나 지우는 시험은 서버 판정 몫과 화면 시험 몫을 따로 둔다. 한 회차에 둘 다 돌기 때문이다.
-- 로그인하는 시딩 회원은 시험 관리자(smoke-admin@example.com)의 비밀번호를 그대로 받아 같은 시험 비밀번호로 들어간다.
-- 시딩 관리자 메뉴는 되도록 관리자 알림 메일이 없는 메뉴로 둔다. 문의와 입찰 메뉴 관리자는 시험 사이에 그 알림을 받을 수 있다.
-- 시험이 이름으로 만드는 등급은 관리자가 붙지 않았을 때만 지운다. 시험이 끝나기 전에 사람이 붙였으면 남긴다.
-- @cleanup DELETE g FROM admin_grades g WHERE g.name IN ('시험 영업', '동시 시험') AND g.super_admin = 0 AND NOT EXISTS (SELECT 1 FROM members m WHERE m.admin_grade_id = g.id)
-- @key 12.c207_grade_edit_s SELECT '[[uuid:0f:4]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:4]]
-- @key 12.c207_grade_edit_v SELECT '[[uuid:0f:5]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:5]]
-- @key 12.c207_grade_del_s SELECT '[[uuid:0f:6]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:6]]
-- @key 12.c207_grade_del_v SELECT '[[uuid:0f:7]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:7]]
-- @key 12.c207_grade_inq SELECT '[[uuid:0f:3]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:3]]
-- @key 12.c207_grade_general SELECT '[[uuid:0f:8]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:8]]
-- @key 12.c207_grade_other SELECT '[[uuid:0f:9]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:9]]
-- @key 12.c207_grade_dup_a SELECT '[[uuid:0f:11]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:11]]
-- @key 12.c207_grade_dup_b SELECT '[[uuid:0f:12]]' AS id, HEX(id) AS hex, name FROM admin_grades WHERE id = [[id:0f:12]]
-- @key 12.c207_grade_in_use SELECT '[[uuid:0f:15]]' AS id, HEX(g.id) AS hex, g.name, (SELECT COUNT(*) FROM admin_grade_menus x WHERE x.grade_id = g.id) AS menus, (SELECT COUNT(*) FROM members m WHERE m.admin_grade_id = g.id) AS admins FROM admin_grades g WHERE g.id = [[id:0f:15]]
-- @key 12.c207_admin_mi SELECT '[[uuid:01:1]]' AS id, HEX(m.id) AS hex, m.email, g.name AS grade FROM members m JOIN admin_grades g ON g.id = m.admin_grade_id WHERE m.id = [[id:01:1]] AND m.role = 'ADMIN' AND m.password_hash IS NOT NULL
-- @key 12.c207_admin_m_s SELECT '[[uuid:01:2]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:2]] AND role = 'ADMIN' AND password_hash IS NOT NULL
-- @key 12.c207_admin_m_v SELECT '[[uuid:01:3]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:3]] AND admin_grade_id = [[id:0f:2]]
-- @key 12.c207_admin_rel_s SELECT '[[uuid:01:4]]' AS id, HEX(m.id) AS hex, m.email, (SELECT COUNT(*) FROM member_memberships x WHERE x.member_id = m.id) AS ms FROM members m WHERE m.id = [[id:01:4]] AND m.role = 'ADMIN'
-- @key 12.c207_admin_rel_v SELECT '[[uuid:01:5]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:5]] AND role = 'ADMIN'
-- @key 12.c207_admin_rel_again SELECT '[[uuid:01:6]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:6]] AND password_hash IS NOT NULL
-- @key 12.c207_admin_nomenu SELECT '[[uuid:01:7]]' AS id, HEX(m.id) AS hex, m.email FROM members m WHERE m.id = [[id:01:7]] AND m.role = 'ADMIN' AND m.password_hash IS NOT NULL AND NOT EXISTS (SELECT 1 FROM admin_grade_menus x WHERE x.grade_id = m.admin_grade_id)
-- @key 12.c207_cust_add_s SELECT '[[uuid:01:8]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:8]] AND role = 'CUSTOMER'
-- @key 12.c207_cust_add_v SELECT '[[uuid:01:9]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:9]] AND role = 'CUSTOMER'
-- @key 12.c207_cust_twice SELECT '[[uuid:01:10]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:10]]
-- @key 12.c207_admin_bid SELECT '[[uuid:01:11]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:11]] AND role = 'ADMIN' AND password_hash IS NOT NULL
-- @key 12.c207_admin_all SELECT '[[uuid:01:12]]' AS id, HEX(m.id) AS hex, m.email FROM members m WHERE m.id = [[id:01:12]] AND m.role = 'ADMIN' AND m.password_hash IS NOT NULL AND (SELECT COUNT(*) FROM admin_grade_menus x WHERE x.grade_id = m.admin_grade_id) = 12
-- @key 12.c207_cust SELECT '[[uuid:01:13]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:13]] AND role = 'CUSTOMER' AND password_hash IS NOT NULL
-- @key 12.c207_admin_mn SELECT '[[uuid:01:16]]' AS id, HEX(m.id) AS hex, m.email, '[[uuid:0f:16]]' AS gid, g.name AS grade FROM members m JOIN admin_grades g ON g.id = m.admin_grade_id WHERE m.id = [[id:01:16]] AND m.role = 'ADMIN' AND m.password_hash IS NOT NULL
-- @key 12.c207_cust_nopw SELECT '[[uuid:01:17]]' AS id, HEX(id) AS hex, email FROM members WHERE id = [[id:01:17]] AND role = 'CUSTOMER' AND password_hash IS NULL
-- @key 12.c207_bid_analysis SELECT '[[uuid:03:2]]' AS id, HEX(id) AS hex FROM bid_requests WHERE id = [[id:03:2]] AND state = 'ANALYZING' AND EXISTS (SELECT 1 FROM bid_analyses ba WHERE ba.bid_request_id = [[id:03:2]] AND ba.status = 'DONE')
-- @key 12.c207_bid_notice SELECT '[[uuid:10:1]]' AS id, '[[uuid:03:1]]' AS bid FROM notices WHERE id = [[id:10:1]]
SET @pw := (SELECT password_hash FROM members WHERE email = 'smoke-admin@example.com');
SET @by := (SELECT id FROM members WHERE email = 'smoke-admin@example.com');
INSERT INTO admin_grades (id, name, super_admin, created_at, updated_at)
VALUES ([[id:0f:1]], 'SEED-12-3 회원 문의', 0, [[now]], [[now]]),
       ([[id:0f:2]], 'SEED-12-3 회원', 0, [[now]], [[now]]),
       ([[id:0f:3]], 'SEED-12-3 문의', 0, [[now]], [[now]]),
       ([[id:0f:4]], 'SEED-12-3 수정 서버', 0, [[now]], [[now]]),
       ([[id:0f:5]], 'SEED-12-3 수정 화면', 0, [[now]], [[now]]),
       ([[id:0f:6]], 'SEED-12-3 삭제 서버', 0, [[now]], [[now]]),
       ([[id:0f:7]], 'SEED-12-3 삭제 화면', 0, [[now]], [[now]]),
       ([[id:0f:8]], 'SEED-12-3 일반', 0, [[now]], [[now]]),
       ([[id:0f:9]], 'SEED-12-3 다른 일반', 0, [[now]], [[now]]),
       ([[id:0f:10]], 'SEED-12-3 메뉴 없음', 0, [[now]], [[now]]),
       ([[id:0f:11]], 'SEED-12-3 중복 A', 0, [[now]], [[now]]),
       ([[id:0f:12]], 'SEED-12-3 중복 B', 0, [[now]], [[now]]),
       ([[id:0f:13]], 'SEED-12-3 입찰', 0, [[now]], [[now]]),
       ([[id:0f:14]], 'SEED-12-3 전체', 0, [[now]], [[now]]),
       ([[id:0f:15]], 'SEED-12-3 사용 중', 0, [[now]], [[now]]),
       ([[id:0f:16]], 'SEED-12-3 회원 공고문', 0, [[now]], [[now]]);
INSERT INTO admin_grade_menus (grade_id, menu)
VALUES ([[id:0f:1]], 'MEMBERS'), ([[id:0f:1]], 'INQUIRIES'),
       ([[id:0f:2]], 'MEMBERS'),
       ([[id:0f:3]], 'INQUIRIES'),
       ([[id:0f:4]], 'MEMBERS'), ([[id:0f:4]], 'NOTICES'),
       ([[id:0f:5]], 'MEMBERS'), ([[id:0f:5]], 'NOTICES'),
       ([[id:0f:6]], 'DASHBOARD'),
       ([[id:0f:7]], 'DASHBOARD'),
       ([[id:0f:8]], 'DASHBOARD'),
       ([[id:0f:9]], 'SITE_PHOTOS'),
       ([[id:0f:11]], 'DASHBOARD'),
       ([[id:0f:12]], 'DASHBOARD'),
       ([[id:0f:13]], 'BID_REQUESTS'),
       ([[id:0f:14]], 'DASHBOARD'), ([[id:0f:14]], 'MEMBERS'), ([[id:0f:14]], 'BID_REQUESTS'), ([[id:0f:14]], 'OPPORTUNITIES'),
       ([[id:0f:14]], 'NOTICES'), ([[id:0f:14]], 'COLLECTION'), ([[id:0f:14]], 'BASES'), ([[id:0f:14]], 'SITE_PHOTOS'),
       ([[id:0f:14]], 'TEMPLATES'), ([[id:0f:14]], 'RFP_SAMPLES'), ([[id:0f:14]], 'SHARED_FILES'), ([[id:0f:14]], 'INQUIRIES'),
       ([[id:0f:15]], 'DASHBOARD'),
       ([[id:0f:16]], 'MEMBERS'), ([[id:0f:16]], 'NOTICES');
INSERT INTO members (id, email, password_hash, company_name, contact_person, role, admin_grade_id, created_at, updated_at)
VALUES ([[id:01:1]], '[[email:a]]', @pw, '시딩 회사 12-3 a', '시딩 담당 a', 'ADMIN', [[id:0f:1]], [[now]], [[now]]),
       ([[id:01:2]], '[[email:b1]]', @pw, '시딩 회사 12-3 b1', '시딩 담당 b1', 'ADMIN', [[id:0f:2]], [[now]], [[now]]),
       ([[id:01:3]], '[[email:b2]]', @pw, '시딩 회사 12-3 b2', '시딩 담당 b2', 'ADMIN', [[id:0f:2]], [[now]], [[now]]),
       ([[id:01:4]], '[[email:c1]]', @pw, '시딩 회사 12-3 c1', '시딩 담당 c1', 'ADMIN', [[id:0f:8]], [[now]], [[now]]),
       ([[id:01:5]], '[[email:c2]]', @pw, '시딩 회사 12-3 c2', '시딩 담당 c2', 'ADMIN', [[id:0f:8]], [[now]], [[now]]),
       ([[id:01:6]], '[[email:d]]', @pw, '시딩 회사 12-3 d', '시딩 담당 d', 'ADMIN', [[id:0f:8]], [[now]], [[now]]),
       ([[id:01:7]], '[[email:e]]', @pw, '시딩 회사 12-3 e', '시딩 담당 e', 'ADMIN', [[id:0f:10]], [[now]], [[now]]),
       ([[id:01:8]], '[[email:f1]]', @pw, '시딩 회사 12-3 f1', '시딩 담당 f1', 'CUSTOMER', NULL, [[now]], [[now]]),
       ([[id:01:9]], '[[email:f2]]', @pw, '시딩 회사 12-3 f2', '시딩 담당 f2', 'CUSTOMER', NULL, [[now]], [[now]]),
       ([[id:01:10]], '[[email:f3]]', @pw, '시딩 회사 12-3 f3', '시딩 담당 f3', 'CUSTOMER', NULL, [[now]], [[now]]),
       ([[id:01:11]], '[[email:g]]', @pw, '시딩 회사 12-3 g', '시딩 담당 g', 'ADMIN', [[id:0f:13]], [[now]], [[now]]),
       ([[id:01:12]], '[[email:h]]', @pw, '시딩 회사 12-3 h', '시딩 담당 h', 'ADMIN', [[id:0f:14]], [[now]], [[now]]),
       ([[id:01:13]], '[[email:i]]', @pw, '시딩 회사 12-3 i', '시딩 담당 i', 'CUSTOMER', NULL, [[now]], [[now]]),
       ([[id:01:14]], '[[email:j1]]', @pw, '시딩 회사 12-3 j1', '시딩 담당 j1', 'ADMIN', [[id:0f:15]], [[now]], [[now]]),
       ([[id:01:15]], '[[email:j2]]', @pw, '시딩 회사 12-3 j2', '시딩 담당 j2', 'ADMIN', [[id:0f:15]], [[now]], [[now]]),
       ([[id:01:16]], '[[email:k]]', @pw, '시딩 회사 12-3 k', '시딩 담당 k', 'ADMIN', [[id:0f:16]], [[now]], [[now]]),
       ([[id:01:17]], '[[email:n]]', NULL, '시딩 회사 12-3 n', '시딩 담당 n', 'CUSTOMER', NULL, [[now]], [[now]]);
INSERT INTO member_memberships (id, member_id, starts_on, ends_on, memo, created_by, created_at)
VALUES ([[id:11:1]], [[id:01:4]], '2026-01-01', '2026-12-31', '시딩 12-3 해제 전 회원 기간', @by, [[now]]);
INSERT INTO opportunities (id, notice_id, title, active, created_at, updated_at)
VALUES ([[id:02:1]], '[[notice:1]]', 'Seed opportunity 12-3', 1, [[now]], [[now]]);
INSERT INTO notices (id, opportunity_id)
VALUES ([[id:10:1]], [[id:02:1]]);
INSERT INTO bid_requests (id, member_id, opportunity_id, state, state_history, service_level, created_at, updated_at)
VALUES ([[id:03:1]], [[id:01:13]], [[id:02:1]], 'DOCS_RECEIVED', '[]', 'FULL_PACKAGE', [[now]], [[now]]);
-- IT-12-096 기대결과 2 는 입찰 상세 입찰 분석 패널에서 공고 요구 항목 문장이 보여야 판정된다. 패널은 분석이 있는 분석 단계 건에만 뜨고,
-- 요구 문장은 공개 공고문의 요구 표에서 읽으므로 10-17 의 1번 건처럼 한글 요구 문장이 셋 이상인 공개 공고에 시딩 고객 i 의 분석 완료 건을 건다.
-- 맞는 공고가 없으면 입찰 건이 생기지 않아 재료 없음이 된다. 분석 본문은 10-17 1번과 같다
INSERT INTO bid_requests (id, member_id, opportunity_id, state, state_history, service_level, created_at, updated_at)
SELECT [[id:03:2]], [[id:01:13]], x.id, 'ANALYZING', JSON_ARRAY(JSON_OBJECT('fromState', 'DOCS_RECEIVED', 'toState', 'ANALYZING', 'userId', NULL, 'username', 'seed', 'timestamp', JSON_ARRAY(YEAR([[now]] - INTERVAL 3 HOUR), MONTH([[now]] - INTERVAL 3 HOUR), DAY([[now]] - INTERVAL 3 HOUR), HOUR([[now]] - INTERVAL 3 HOUR), MINUTE([[now]] - INTERVAL 3 HOUR), SECOND([[now]] - INTERVAL 3 HOUR), 0), 'notes', '시딩', 'automatic', FALSE)), 'FULL_PACKAGE', [[now]], [[now]] FROM (SELECT o.id FROM opportunities o JOIN notices n ON n.opportunity_id = o.id AND n.generation_status = 'COMPLETED' AND n.visibility = 'VISIBLE' WHERE o.deleted_at IS NULL AND (SELECT COUNT(*) FROM opportunity_requirement_items r WHERE r.opportunity_id = o.id AND r.req_id IS NOT NULL AND JSON_VALUE(r.requirement_json, '$.translation') IS NOT NULL) >= 3 ORDER BY o.updated_at DESC LIMIT 1) x;
SET @req1 := (SELECT r.req_id FROM opportunity_requirement_items r JOIN bid_requests br ON br.opportunity_id = r.opportunity_id WHERE br.id = [[id:03:2]] AND r.req_id IS NOT NULL AND JSON_VALUE(r.requirement_json, '$.translation') IS NOT NULL ORDER BY r.sort_order, r.req_id LIMIT 1 OFFSET 0);
SET @req2 := (SELECT r.req_id FROM opportunity_requirement_items r JOIN bid_requests br ON br.opportunity_id = r.opportunity_id WHERE br.id = [[id:03:2]] AND r.req_id IS NOT NULL AND JSON_VALUE(r.requirement_json, '$.translation') IS NOT NULL ORDER BY r.sort_order, r.req_id LIMIT 1 OFFSET 1);
SET @req3 := (SELECT r.req_id FROM opportunity_requirement_items r JOIN bid_requests br ON br.opportunity_id = r.opportunity_id WHERE br.id = [[id:03:2]] AND r.req_id IS NOT NULL AND JSON_VALUE(r.requirement_json, '$.translation') IS NOT NULL ORDER BY r.sort_order, r.req_id LIMIT 1 OFFSET 2);
INSERT INTO bid_analyses (id, bid_request_id, status, workflow_run_id, started_at, finished_at, failure_reason, report_json, capture_plan_json, decision_json, questions_json, pwin_percent, ai_verdict, verdict_reason, scores_json, strengths_json, weaknesses_json, issue_ranking_json, admin_decision, admin_note, decided_by, decided_at, started_by, created_at, updated_at)
SELECT [[id:0c:1]], br.id, 'DONE', NULL, [[now]] - INTERVAL 2 HOUR, [[now]] - INTERVAL 1 HOUR, NULL, REPLACE(REPLACE(REPLACE('{"overview":{"projectName":{"value":"Camp Humphreys 배관 유지보수","confidence":"CONFIRMED","source":"공고 본문"},"agency":{"value":"411th CSB","confidence":"CONFIRMED","source":"공고 본문"},"budget":{"value":"USD 1,200,000","confidence":"ESTIMATED","source":"같은 기관 과거 계약 금액"},"period":{"value":"12개월","confidence":"CONFIRMED","source":"공고 본문"},"contractType":{"value":"FFP","confidence":"CONFIRMED","source":"공고 본문"},"background":"노후 배관 누수가 잦아 연간 유지보수 계약으로 발주","wbs":[{"task":"정기 점검","basis":"PWS 3.1"},{"task":"긴급 수리","basis":"PWS 3.2"}],"submission":{"pageLimit":{"value":"20쪽","confidence":"CONFIRMED","source":"공고 본문"},"format":{"value":"PDF","confidence":"CONFIRMED","source":"공고 본문"},"method":{"value":"PIEE","confidence":"CONFIRMED","source":"공고 본문"},"deadline":{"value":"2026-11-20","confidence":"CONFIRMED","source":"공고 본문"},"presentation":{"value":"없음","confidence":"CONFIRMED","source":"공고 본문"}},"schedule":[{"step":"질의 마감","date":"2026-11-05","source":"공고 본문"},{"step":"제출 마감","date":"2026-11-20","source":"공고 본문"}]},"agency":{"overview":{"value":"주한미군 계약 지원 부대","confidence":"CONFIRMED","source":"공고 본문"},"trends":{"value":"","confidence":"UNKNOWN","source":"웹 자료 미사용"},"motive":{"value":"누수 민원 증가","confidence":"ESTIMATED","source":"공고 배경"},"decisionInfo":{"office":{"value":"411th CSB Camp Humphreys","confidence":"CONFIRMED","source":"공고 본문"},"evaluationMethod":{"value":"LPTA","confidence":"CONFIRMED","source":"공고 본문"}}},"orderHistory":{"rows":[{"source":"FEDERAL_CONTRACT","piid":"W91QVN-24-C-0012","title":"Plumbing maintenance","awardee":"Beta Facility Services","amountUsd":"980000","period":"2024-01-01 ~ 2024-12-31","contractType":"FFP"}],"verdict":"RECURRING","incumbent":{"value":"Beta Facility Services","confidence":"CONFIRMED","source":"미 연방 계약 W91QVN-24-C-0012"},"incumbentAdvantage":{"value":"중간","confidence":"ESTIMATED","source":"발주 이력 1건"}},"requirements":{"themes":[{"theme":"긴급 수리 대응","basis":"PWS 3.2","reqIds":["REQ-PDF-1","REQ-PDF-2","REQ-PDF-3"]},{"theme":"현장 인력","basis":"PWS 4.1"}],"evaluation":[{"factor":"기술","importance":"높음","method":"LPTA","reqIds":["REQ-PDF-1"]}],"questionCandidates":[{"question":"야간 출동 범위","reason":"PWS 에 시간대가 없음","reqId":"REQ-PDF-2"}]},"eligibility":[{"item":"SAM 등록","requirement":"유효한 SAM 등록","status":"MET","evidence":{"value":"등록됨","confidence":"CONFIRMED","source":"고객 회사 칸"},"remedy":""},{"item":"기계설비공사업 면허","requirement":"현지 면허","status":"CONDITIONAL","evidence":{"value":"보유한다고 답함","confidence":"ESTIMATED","source":"참가 자격 답(고객이 스스로 답한 것)"},"remedy":"면허증 사본 받기"}],"competitors":{"companies":[{"name":"Beta Facility Services","uei":"SEEDUEI00001","likelihood":"HIGH","isIncumbent":true,"relevantAwards":[{"piid":"W91QVN-24-C-0012","title":"Plumbing maintenance","amountUsd":"980000"}],"expectedStrategy":"현 계약 가격 유지","relationship":"현 수행사","basis":"발주 이력"}],"bcc":{"themes":["긴급 수리 대응","현장 인력","가격"],"scores":{"OUR_COMPANY":{"긴급 수리 대응":5,"현장 인력":2,"가격":3},"Beta Facility Services":{"긴급 수리 대응":3,"현장 인력":4,"가격":3}}}},"fairness":{"indicators":[{"no":1,"value":"NO","basis":"공고 본문"},{"no":2,"value":"NO","basis":"공고 본문"},{"no":3,"value":"NO","basis":"공고 본문"},{"no":4,"value":"NO","basis":"공고 본문"},{"no":5,"value":"NO","basis":"공고 본문"},{"no":6,"value":"NO","basis":"공고 본문"},{"no":7,"value":"NO","basis":"공고 본문"},{"no":8,"value":"NO","basis":"공고 본문"},{"no":9,"value":"NO","basis":"공고 본문"},{"no":10,"value":"NO","basis":"공고 본문"}],"judgement":"GOOD"},"hiddenIssues":[{"issue":"현 수행사 인력 승계","basis":"같은 기관 과거 공고"}],"insights":["긴급 수리 대응을 앞세우고 현장 인력 약점은 협력사로 메운다"]}', 'REQ-PDF-1', @req1), 'REQ-PDF-2', @req2), 'REQ-PDF-3', @req3), '{"business":{"basic":{"사업명":{"value":"Camp Humphreys 배관 유지보수","confidence":"CONFIRMED","source":"공고 본문"}},"team":{"담당":{"value":"미정","confidence":"UNKNOWN","source":"고객 서류 없음"}},"agencyInfo":{"기관":{"value":"411th CSB","confidence":"CONFIRMED","source":"공고 본문"}},"project":{"기간":{"value":"12개월","confidence":"CONFIRMED","source":"공고 본문"}}},"issues":{"stakeholderIssues":[{"id":"S1","stakeholder":"계약관","issue":"일정 준수","influence":5,"importance":4},{"id":"S2","stakeholder":"현장 감독","issue":"야간 출입","influence":2,"importance":2},{"id":"S3","stakeholder":"사용 부대","issue":"수리 품질","influence":3,"importance":3}],"groupedIssues":[{"issue":"품질","memberIssues":["S3"]},{"issue":"일정","memberIssues":["S1","S2"]}]},"competitors":[{"name":"Beta Facility Services","competitiveness":{"overall":{"level":"EQUAL","basis":"현 수행사"},"sales":{"level":"ADVANTAGE","basis":"관계"},"technical":{"level":"EQUAL","basis":"실적"},"price":{"level":"EQUAL","basis":"가격 유지"}},"solutions":[{"issue":"일정","solution":"현 인력 유지","differentiation":"없음"}]}],"company":{"competitiveness":{"overall":{"level":"EQUAL","basis":"실적 대등"},"sales":{"level":"DISADVANTAGE","basis":"첫 참여"},"technical":{"level":"ADVANTAGE","basis":"긴급 수리 실적"},"price":{"level":"EQUAL","basis":"시장가"}},"solutions":[{"issue":"일정","solution":"24시간 출동조","differentiation":"응답 2시간 보장"}]},"other":{"risks":{"value":"인력 승계 협의","confidence":"ESTIMATED","source":"같은 기관 과거 공고"},"politics":{"value":"","confidence":"UNKNOWN","source":"웹 자료 미사용"},"timing":{"value":"회계연도 초","confidence":"CONFIRMED","source":"공고 게시일"}}}', '{"scorecard":[{"company":"OUR_COMPANY","scores":{"CUSTOMER_RELATION":{"score":3,"basis":"CUSTOMER_RELATION 근거"},"SOLUTION_FIT":{"score":4,"basis":"SOLUTION_FIT 근거"},"COMPETITION":{"score":3,"basis":"COMPETITION 근거"},"PRICE":{"score":4,"basis":"PRICE 근거"},"PAST_PERFORMANCE":{"score":4,"basis":"PAST_PERFORMANCE 근거"},"PERSONNEL":{"score":3,"basis":"PERSONNEL 근거"},"ENVIRONMENT":{"score":4,"basis":"ENVIRONMENT 근거"}}},{"company":"Beta Facility Services","scores":{"CUSTOMER_RELATION":{"score":4,"basis":"CUSTOMER_RELATION 근거"},"SOLUTION_FIT":{"score":3,"basis":"SOLUTION_FIT 근거"},"COMPETITION":{"score":3,"basis":"COMPETITION 근거"},"PRICE":{"score":3,"basis":"PRICE 근거"},"PAST_PERFORMANCE":{"score":4,"basis":"PAST_PERFORMANCE 근거"},"PERSONNEL":{"score":3,"basis":"PERSONNEL 근거"},"ENVIRONMENT":{"score":3,"basis":"ENVIRONMENT 근거"}}}],"sensitivity":{"factor":"PRICE","reason":"LPTA 라 가격 한 단계가 판정을 바꾼다"},"qualification":[{"item":"기계설비공사업 면허","resolvable":true,"remedy":"면허증 사본 받기"}],"profitability":{"priceBasis":{"기준":{"value":"과거 계약 USD 980,000","confidence":"CONFIRMED","source":"공고 본문"}},"scenarios":[{"label":"공격","priceUsd":"950000","margin":"8%","basis":"현 계약보다 3% 낮게"},{"label":"기준","priceUsd":"1000000","margin":"12%","basis":"시장가"}],"costNote":"인건비가 원가의 70%"},"risks":[{"area":"FINANCIAL","risk":"가격 경쟁","probability":"H","impact":"H","note":"LPTA"},{"area":"TECHNICAL","risk":"야간 출입 승인","probability":"M","impact":"L","note":"보안 절차"}],"conditions":["참여 인력 이력서를 고객에게 받는다"],"advice":"가격을 기준안으로 두고 긴급 수리 대응을 앞세워 참여한다"}', '[{"target":"CUSTOMER","question":"현장 상주 가능 인원은 몇 명입니까","reason":"고객 서류에 인력 현황이 없음","field":"competitors.bcc","part":"REPORT"},{"target":"ADMIN","question":"발주처 최근 동향을 확인하세요","reason":"웹 자료 미사용","field":"agency.trends","part":"REPORT"}]', 72.0, 'STRONG_GO', 'Pwin 72.0% 가 Strong Go 문턱 70 이상', '[{"company":"OUR_COMPANY","percent":72.0},{"company":"Beta Facility Services","percent":66.0}]', '[{"theme":"긴급 수리 대응","our":5,"bestCompetitor":3,"diff":2}]', '[{"theme":"현장 인력","our":2,"bestCompetitor":4,"diff":-2}]', '[{"issue":"일정","score":24,"memberIssues":[{"id":"S1","stakeholder":"계약관","issue":"일정 준수","influence":5,"importance":4,"score":20},{"id":"S2","stakeholder":"현장 감독","issue":"야간 출입","influence":2,"importance":2,"score":4}]},{"issue":"품질","score":9,"memberIssues":[{"id":"S3","stakeholder":"사용 부대","issue":"수리 품질","influence":3,"importance":3,"score":9}]}]', 'CONDITIONAL_GO', '참여 인력 이력서를 고객에게 받은 뒤 진행한다', (SELECT a.id FROM members a WHERE a.email = 'smoke-admin@example.com'), [[now]] - INTERVAL 30 MINUTE, (SELECT a.id FROM members a WHERE a.email = 'smoke-admin@example.com'), [[now]] - INTERVAL 2 HOUR, [[now]] - INTERVAL 30 MINUTE FROM bid_requests br WHERE br.id = [[id:03:2]] AND @req3 IS NOT NULL;
