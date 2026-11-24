-- @marker SEED-11-1
-- 대상 IT-11-036
-- 정부 양식 문서 절에만 걸린 요구 줄을 그 절의 결과로 가르는 장면(CR-210 5차, BIZ-105). 관리자 검토 상태 입찰 건 하나에
-- 정부 양식 문서 하나, 양식 절 둘(SF 1449, 52.204-24)이 있고 두 절 모두 마지막 채움 검사가 통과이며 고객이 정할 채움이 남는다.
-- 요구 줄 셋은 모두 SYSTEM_FORM SHALL 줄이고 충족 기록이 없어 그 절에만 걸린다. 회사 값 채움은 시딩 회원의 회사 이름, UEI 와
-- 글자가 같아 제출 검사가 지금 출처 값으로 다시 검사해도 사유가 없다. 문서 판 본문에는 고객 자료 자리표시가 절 제목 아래에 있어
-- 최종 파일 검사가 그 절 제목으로 자리표시를 센다. 공고문은 설계용으로 노출 중이지만 시험 공고이고 원본이 비활성이라 고객 목록에 뜨지 않는다
-- @key 11.b036_bid SELECT '[[uuid:03:1]]' AS id, HEX(id) AS hex FROM bid_requests WHERE id = [[id:03:1]] AND state = 'REVIEW'
-- @key 11.b036_forms SELECT HEX(s.id) AS id, s.title, s.requirement_refs AS refs FROM proposal_section s WHERE s.id IN ([[id:09:1]], [[id:09:2]]) AND s.form_source_json IS NOT NULL AND EXISTS (SELECT 1 FROM verification_log v WHERE v.target_id = s.id AND v.method = 'RULE' AND v.verdict = 'PASS')
INSERT INTO members (id, email, company_name, role, uei, created_at, updated_at)
VALUES ([[id:01:1]], '[[email:a]]', 'Seed Forms Company 11-1', 'CUSTOMER', 'SEEDUEI11001', [[now]], [[now]]);
INSERT INTO opportunities (id, notice_id, title, active, test_notice, created_at, updated_at)
VALUES ([[id:02:1]], '[[notice:1]]', 'Seed opportunity 11-1 government forms', 0, 1, [[now]], [[now]]);
INSERT INTO notices (id, opportunity_id, generation_status, visibility, analyzed_at, factor_tree_json, compliance_matrix_json, created_at, updated_at)
VALUES ([[id:10:1]], [[id:02:1]], 'COMPLETED', 'VISIBLE', [[now]],
        '{"method":"LPTA","coverLetterRequired":false,"factors":[{"factorId":"F1","title":"Technical","relativeImportance":"","documentType":"TECHNICAL_PROPOSAL","subfactors":[]}]}',
        '{"lines":[{"text":"The offeror shall complete and sign blocks 17a and 30 of the SF 1449.","level":"SHALL","verb":"shall","category":"SUBMISSION","fulfillmentParty":"SYSTEM_FORM","clause":"L.1","page":"1","sourceFile":"solicitation.pdf","quote":"complete and sign blocks 17a and 30 of the SF 1449","translation":"제안자는 SF 1449 의 17a 항목과 30 항목을 작성하고 서명해야 합니다.","queryCandidate":false},{"text":"The offeror shall include its UEI on the SF 1449.","level":"SHALL","verb":"shall","category":"SUBMISSION","fulfillmentParty":"SYSTEM_FORM","clause":"L.2","page":"1","sourceFile":"solicitation.pdf","quote":"include its UEI on the SF 1449","translation":"제안자는 SF 1449 에 UEI 를 적어야 합니다.","queryCandidate":false},{"text":"The offeror shall complete the representation at FAR 52.204-24.","level":"SHALL","verb":"shall","category":"SUBMISSION","fulfillmentParty":"SYSTEM_FORM","clause":"K.1","page":"2","sourceFile":"solicitation.pdf","quote":"complete the representation at FAR 52.204-24","translation":"제안자는 FAR 52.204-24 진술서를 작성해야 합니다.","queryCandidate":false}]}',
        [[now]], [[now]]);
INSERT INTO opportunity_requirement_items (id, opportunity_id, category, title, requirement_json, req_id, req_level, sort_order, created_at, updated_at)
VALUES ([[id:0a:1]], [[id:02:1]], 'SUBMISSION', 'SF 1449 offeror blocks',
        '{"text":"The offeror shall complete and sign blocks 17a and 30 of the SF 1449.","translation":"제안자는 SF 1449 의 17a 항목과 30 항목을 작성하고 서명해야 합니다.","verb":"shall","fulfillmentParty":"SYSTEM_FORM","clause":"L.1","page":"1","sourceFile":"solicitation.pdf","quote":"complete and sign blocks 17a and 30 of the SF 1449","queryCandidate":false}',
        'REQ-SEED-1', 'SHALL', 1, [[now]], [[now]]),
       ([[id:0a:2]], [[id:02:1]], 'SUBMISSION', 'UEI on SF 1449',
        '{"text":"The offeror shall include its UEI on the SF 1449.","translation":"제안자는 SF 1449 에 UEI 를 적어야 합니다.","verb":"shall","fulfillmentParty":"SYSTEM_FORM","clause":"L.2","page":"1","sourceFile":"solicitation.pdf","quote":"include its UEI on the SF 1449","queryCandidate":false}',
        'REQ-SEED-2', 'SHALL', 2, [[now]], [[now]]),
       ([[id:0a:3]], [[id:02:1]], 'SUBMISSION', 'FAR 52.204-24 representation',
        '{"text":"The offeror shall complete the representation at FAR 52.204-24.","translation":"제안자는 FAR 52.204-24 진술서를 작성해야 합니다.","verb":"shall","fulfillmentParty":"SYSTEM_FORM","clause":"K.1","page":"2","sourceFile":"solicitation.pdf","quote":"complete the representation at FAR 52.204-24","queryCandidate":false}',
        'REQ-SEED-3', 'SHALL', 3, [[now]], [[now]]);
INSERT INTO bid_requests (id, member_id, opportunity_id, state, state_history, service_level, created_at, updated_at)
VALUES ([[id:03:1]], [[id:01:1]], [[id:02:1]], 'REVIEW', '[]', 'FULL_PACKAGE', [[now]], [[now]]);
INSERT INTO bid_documents (id, bid_request_id, document_type, title, status, current_version_no, created_at, updated_at)
VALUES ([[id:07:1]], [[id:03:1]], 'GOVERNMENT_FORMS', 'Seed government forms 11-1', 'DRAFT', 1, [[now]], [[now]]);
INSERT INTO proposal_chapter (id, document_id, factor_label, factor_title, order_no, created_at, updated_at)
VALUES ([[id:08:1]], [[id:07:1]], 'F', 'Government Forms', 1, [[now]], [[now]]);
INSERT INTO proposal_section (id, chapter_id, subfactor_label, title, scope, requirement_refs, status, order_no, form_source_json, form_fills_json, created_at, updated_at)
VALUES ([[id:09:1]], [[id:08:1]], 'F.1', 'SF 1449 Offeror Blocks', 'Government form', '["REQ-SEED-1","REQ-SEED-2"]', 'DRAFTED', 1,
        '{"sourceFile":"SF1449.pdf","pageFrom":1,"pageTo":1,"text":"STANDARD FORM 1449\\nSOLICITATION/CONTRACT/ORDER FOR COMMERCIAL PRODUCTS AND COMMERCIAL SERVICES\\n17a. CONTRACTOR/OFFEROR __________\\nUEI __________\\n30a. SIGNATURE OF OFFEROR/CONTRACTOR __________\\n30c. DATE SIGNED __________\\n"}',
        '[{"anchor":"17a. CONTRACTOR/OFFEROR","kind":"TEXT","value":"Seed Forms Company 11-1","source":"COMPANY","sourceKey":"companyName","readingId":null,"reason":null},{"anchor":"UEI","kind":"TEXT","value":"SEEDUEI11001","source":"COMPANY","sourceKey":"uei","readingId":null,"reason":null},{"anchor":"30a. SIGNATURE OF OFFEROR/CONTRACTOR","kind":"TEXT","value":"","source":"CLIENT","sourceKey":null,"readingId":null,"reason":"Offeror signature"},{"anchor":"30c. DATE SIGNED","kind":"TEXT","value":"","source":"CLIENT","sourceKey":null,"readingId":null,"reason":"Date of offeror signature"}]',
        [[now]], [[now]]),
       ([[id:09:2]], [[id:08:1]], 'F.2', 'Telecommunications Representation', 'Government form', '["REQ-SEED-3"]', 'DRAFTED', 2,
        '{"sourceFile":"FAR52204-24.pdf","pageFrom":1,"pageTo":1,"text":"52.204-24 REPRESENTATION REGARDING CERTAIN TELECOMMUNICATIONS AND VIDEO SURVEILLANCE SERVICES OR EQUIPMENT\\nOfferor name __________\\n(d)(1) The Offeror represents that it [ ] will [ ] will not provide covered telecommunications equipment or services.\\n"}',
        '[{"anchor":"Offeror name","kind":"TEXT","value":"Seed Forms Company 11-1","source":"COMPANY","sourceKey":"companyName","readingId":null,"reason":null},{"anchor":"(d)(1) The Offeror represents that it","kind":"CHECK","value":"","source":"CLIENT","sourceKey":null,"readingId":null,"reason":"Offeror choice between will and will not"}]',
        [[now]], [[now]]);
INSERT INTO proposal_block (id, section_id, block_type, content_json, order_no, created_at, updated_at)
VALUES ([[id:12:1]], [[id:09:1]], 'PARAGRAPH',
        '{"type":"paragraph","content":[{"type":"text","text":"STANDARD FORM 1449\\nSOLICITATION/CONTRACT/ORDER FOR COMMERCIAL PRODUCTS AND COMMERCIAL SERVICES\\n17a. CONTRACTOR/OFFEROR Seed Forms Company 11-1\\nUEI SEEDUEI11001\\n30a. SIGNATURE OF OFFEROR/CONTRACTOR [Client data required: Offeror signature]\\n30c. DATE SIGNED [Client data required: Date of offeror signature]\\n"}]}',
        1, [[now]], [[now]]),
       ([[id:12:2]], [[id:09:2]], 'PARAGRAPH',
        '{"type":"paragraph","content":[{"type":"text","text":"52.204-24 REPRESENTATION REGARDING CERTAIN TELECOMMUNICATIONS AND VIDEO SURVEILLANCE SERVICES OR EQUIPMENT\\nOfferor name Seed Forms Company 11-1\\n[Client data required: Offeror choice between will and will not] (d)(1) The Offeror represents that it [ ] will [ ] will not provide covered telecommunications equipment or services.\\n"}]}',
        1, [[now]], [[now]]);
INSERT INTO bid_document_versions (id, document_id, version_no, content_json, edited_by, edited_at, change_summary)
VALUES ([[id:13:1]], [[id:07:1]], 1,
        '{"type":"doc","content":[{"type":"heading","attrs":{"level":1},"content":[{"type":"text","text":"Government Forms"}]},{"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"SF 1449 Offeror Blocks"}]},{"type":"paragraph","content":[{"type":"text","text":"STANDARD FORM 1449\\nSOLICITATION/CONTRACT/ORDER FOR COMMERCIAL PRODUCTS AND COMMERCIAL SERVICES\\n17a. CONTRACTOR/OFFEROR Seed Forms Company 11-1\\nUEI SEEDUEI11001\\n30a. SIGNATURE OF OFFEROR/CONTRACTOR [Client data required: Offeror signature]\\n30c. DATE SIGNED [Client data required: Date of offeror signature]\\n"}]},{"type":"heading","attrs":{"level":2},"content":[{"type":"text","text":"Telecommunications Representation"}]},{"type":"paragraph","content":[{"type":"text","text":"52.204-24 REPRESENTATION REGARDING CERTAIN TELECOMMUNICATIONS AND VIDEO SURVEILLANCE SERVICES OR EQUIPMENT\\nOfferor name Seed Forms Company 11-1\\n[Client data required: Offeror choice between will and will not] (d)(1) The Offeror represents that it [ ] will [ ] will not provide covered telecommunications equipment or services.\\n"}]}]}',
        [[id:01:1]], [[now]], 'seed 11-1');
INSERT INTO verification_log (id, target_type, target_id, method, verdict, rule_findings, word_count, attempt, verified_at)
VALUES ([[id:14:1]], 'PROPOSAL_SECTION', [[id:09:1]], 'RULE', 'PASS', '[]', 40, 1, [[now]]),
       ([[id:14:2]], 'PROPOSAL_SECTION', [[id:09:2]], 'RULE', 'PASS', '[]', 30, 1, [[now]]);
