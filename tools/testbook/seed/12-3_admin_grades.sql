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
