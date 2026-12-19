# 영역 10 AI 문서 생성/편집 시험항목. 근거는 T1-1 기능요구사항 명세서 v1.19, T1-3 업무 규칙, T1-5 상태 정의, T3-1 데이터 모델, T3-2 API 설계, T3-3, T3-4 화면 설계다.

# 서버 판정이 상태를 건드릴 수 있는 호출(전환, 다시 읽기)은 시험 고객의 입찰 건에만 건다. 결함이 있어도 실제 고객 건이 움직이지 않는다
USER = 'user:qa-cr143@example.com'
ADMIN = 'admin:smoke-admin@example.com'
QA_BIDS = "JOIN members m ON m.id = br.member_id WHERE m.email = 'qa-cr143@example.com'"


def uuid_of(col):
    """바이너리 열쇠를 API 주소 꼴로 바꾼다. 조회 실행기가 INSERT, REPLACE 낱말을 막아 SUBSTR 로 잇는다"""
    return (f"LOWER(CONCAT_WS('-', SUBSTR(HEX({col}),1,8), SUBSTR(HEX({col}),9,4), SUBSTR(HEX({col}),13,4), "
            f"SUBSTR(HEX({col}),17,4), SUBSTR(HEX({col}),21,12)))")


def candidate_shas(bid):
    """그 입찰 건의 읽기 후보 내용. 공고별 서류와 만료되지 않은 서류함 서류다(DocumentReadingService.collect)"""
    return (f"(SELECT cd.content_sha256 FROM client_documents cd WHERE cd.bid_request_id = {bid} "
            f"UNION SELECT md.content_sha256 FROM member_documents md JOIN bid_requests b ON b.member_id = md.member_id "
            f"WHERE b.id = {bid} AND (md.expires_on IS NULL OR md.expires_on >= '{{today}}'))")


def reading_rows(bid):
    return (f"SELECT HEX(dr.id) AS hex, dr.status, dr.read_at FROM document_readings dr "
            f"WHERE dr.content_sha256 IN {candidate_shas(bid)} ORDER BY dr.id")


THIS_BID = "UNHEX('{val:0:hex}')"
READINGS = '/api/admin/bid-requests/{val:0:id}/document-readings'
TRANSITION = '/api/admin/bid-requests/{val:0:id}/transition'
LAST_STEP = (f"SELECT state, JSON_LENGTH(state_history) AS hist, "
             f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].fromState')) AS from_state, "
             f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].toState')) AS to_state FROM bid_requests WHERE id = {THIS_BID}")

# MCP 열쇠는 저장소에 둘 수 없어 실행기가 환경변수에서 싣는다(run_server 머리글 값)
MCP_KEY = {'X-API-Key': '$TESTBOOK_MCP_API_KEY'}


def mcp(tool, args):
    return ('api', 'guest', 'POST', '/api/mcp',
            {'jsonrpc': '2.0', 'id': 1, 'method': 'tools/call', 'params': {'name': tool, 'arguments': args}}, MCP_KEY)


def mcp_out(i):
    """MCP 도구 결과는 JSON 을 글자로 한 번 더 싸서 돌려준다"""
    return f"r[{i}]['body']['result']['content'][0]['text']"


def mcp_json(i):
    return f"loads({mcp_out(i)})"


def mcp_rejected(i, reading):
    return (f"r[{i}]['body']['result'].get('isError') and "
            f"('unknownReadingIds: [' + r[0][0]['{reading}'] + ']') in {mcp_out(i)}")


def save_structure(reading_cols):
    return mcp('save_proposal_structure', {'documentId': '{val:0:id}', 'chapters': [
        {'factorLabel': '1', 'factorTitle': 'Past Performance', 'sections': [
            {'subfactorLabel': '1.1', 'title': 'Relevant Contracts', 'scope': 'Recent relevant contracts',
             'requirementRefs': [], 'sourceReadingIds': [f'{{val:0:{c}}}' for c in reading_cols], 'minWords': 200}]}]})


# 근거 서류 E 의 읽기 결과를 Aimbase 가 보내는 꼴로 저장한다. 빠진 칸과 소문자 값을 서버가 저장 꼴로 맞추는지까지 본다
SAVE_E_FACTS = mcp('save_client_document_facts', {
    'bidRequestId': '{val:0:bid}',
    'targets': [{'readingId': '{val:0:e}', 'targetPath': 'docs/equipment.pdf'}],
    'results': [{'index': 0, 'facts': [{'category': 'equipment', 'key': '장비', 'value': '굴삭기 2대'},
                                       {'category': 'EQUIPMENT', 'key': '수량', 'value': '2', 'page': 3, 'readMode': 'vision'}]}]})
FACT_FIELDS = "{'category', 'key', 'value', 'page', 'anchor', 'confidence', 'readMode'}"
SECTION_SOURCES = ("SELECT ps.source_reading_ids FROM proposal_section ps JOIN proposal_chapter pc ON pc.id = ps.chapter_id "
                   f"WHERE pc.document_id = {THIS_BID}")
STRUCTURE = ("SELECT HEX(pc.id) AS chapter, pc.factor_label, HEX(ps.id) AS section, ps.subfactor_label, ps.title, ps.source_reading_ids "
             f"FROM proposal_chapter pc JOIN proposal_section ps ON ps.chapter_id = pc.id WHERE pc.document_id = {THIS_BID} "
             "ORDER BY pc.order_no, ps.order_no")

# CR-170 입찰 분석. 시딩의 분석 완료 회차도 이 본문을 서버에 저장해 얻은 값이다(seed/10-12 머리말)
ANALYSIS = '/api/admin/bid-requests/{val:0:id}/bid-analysis'
DECISION = ANALYSIS + '/decision'
# CR-171 수주 전략. 평가 방식이 이미 정해진 회차의 미상인 채 진행은 409 로 거절되고 승인에는 영향이 없다
STRATEGY = '/api/admin/bid-requests/{val:0:id}/win-strategy'
RERUN = ANALYSIS + '/run'
COMPETITOR = 'Beta Facility Services'
NO_WEB = '웹 자료 미사용'


def ev(value, confidence='CONFIRMED', source='공고 본문'):
    return {'value': value, 'confidence': confidence, 'source': source}


def factor_scores(**scores):
    return {f: {'score': s, 'basis': f'{f} 근거'} for f, s in scores.items()}


REPORT_BODY = {
    'overview': {
        'projectName': ev('Camp Humphreys 배관 유지보수'),
        'agency': ev('411th CSB'),
        'budget': ev('USD 1,200,000', 'ESTIMATED', '같은 기관 과거 계약 금액'),
        'period': ev('12개월'),
        'contractType': ev('FFP'),
        'background': '노후 배관 누수가 잦아 연간 유지보수 계약으로 발주',
        'wbs': [{'task': '정기 점검', 'basis': 'PWS 3.1'}, {'task': '긴급 수리', 'basis': 'PWS 3.2'}],
        'submission': {'pageLimit': ev('20쪽'), 'format': ev('PDF'), 'method': ev('PIEE'),
                       'deadline': ev('2026-11-20'), 'presentation': ev('없음')},
        'schedule': [{'step': '질의 마감', 'date': '2026-11-05', 'source': '공고 본문'},
                     {'step': '제출 마감', 'date': '2026-11-20', 'source': '공고 본문'}]},
    'agency': {
        'overview': ev('주한미군 계약 지원 부대'),
        'trends': ev('', 'UNKNOWN', NO_WEB),
        'motive': ev('누수 민원 증가', 'ESTIMATED', '공고 배경'),
        'decisionInfo': {'office': ev('411th CSB Camp Humphreys'), 'evaluationMethod': ev('LPTA')}},
    'orderHistory': {
        'rows': [{'source': 'FEDERAL_CONTRACT', 'piid': 'W91QVN-24-C-0012', 'title': 'Plumbing maintenance',
                  'awardee': COMPETITOR, 'amountUsd': '980000', 'period': '2024-01-01 ~ 2024-12-31', 'contractType': 'FFP'}],
        'verdict': 'RECURRING',
        'incumbent': ev(COMPETITOR, 'CONFIRMED', '미 연방 계약 W91QVN-24-C-0012'),
        'incumbentAdvantage': ev('중간', 'ESTIMATED', '발주 이력 1건')},
    'requirements': {
        'themes': [{'theme': '긴급 수리 대응', 'basis': 'PWS 3.2'}, {'theme': '현장 인력', 'basis': 'PWS 4.1'}],
        'evaluation': [{'factor': '기술', 'importance': '높음', 'method': 'LPTA', 'reqIds': ['REQ-001']}],
        'questionCandidates': [{'question': '야간 출동 범위', 'reason': 'PWS 에 시간대가 없음', 'reqId': 'REQ-002'}]},
    'eligibility': [
        {'item': 'SAM 등록', 'requirement': '유효한 SAM 등록', 'status': 'MET',
         'evidence': ev('등록됨', 'CONFIRMED', '고객 회사 칸'), 'remedy': ''},
        {'item': '기계설비공사업 면허', 'requirement': '현지 면허', 'status': 'CONDITIONAL',
         'evidence': ev('보유한다고 답함', 'ESTIMATED', '참가 자격 답(고객이 스스로 답한 것)'), 'remedy': '면허증 사본 받기'}],
    'competitors': {
        'companies': [{'name': COMPETITOR, 'uei': 'SEEDUEI00001', 'likelihood': 'HIGH', 'isIncumbent': True,
                       'relevantAwards': [{'piid': 'W91QVN-24-C-0012', 'title': 'Plumbing maintenance', 'amountUsd': '980000'}],
                       'expectedStrategy': '현 계약 가격 유지', 'relationship': '현 수행사', 'basis': '발주 이력'}],
        'bcc': {'themes': ['긴급 수리 대응', '현장 인력', '가격'],
                'scores': {'OUR_COMPANY': {'긴급 수리 대응': 5, '현장 인력': 2, '가격': 3},
                           COMPETITOR: {'긴급 수리 대응': 3, '현장 인력': 4, '가격': 3}}}},
    'fairness': {'indicators': [{'no': n, 'value': 'NO', 'basis': '공고 본문'} for n in range(1, 11)], 'judgement': 'GOOD'},
    'hiddenIssues': [{'issue': '현 수행사 인력 승계', 'basis': '같은 기관 과거 공고'}],
    'insights': ['긴급 수리 대응을 앞세우고 현장 인력 약점은 협력사로 메운다']}

REPORT_QUESTIONS = [
    {'target': 'CUSTOMER', 'question': '현장 상주 가능 인원은 몇 명입니까', 'reason': '고객 서류에 인력 현황이 없음', 'field': 'competitors.bcc'},
    {'target': 'ADMIN', 'question': '발주처 최근 동향을 확인하세요', 'reason': NO_WEB, 'field': 'agency.trends'}]

# 상위 열쇠 둘이 서로 다른 이슈 묶음에 들어가 순위가 점수 합으로 갈린다. 일정 5x4 + 2x2 = 24, 품질 3x3 = 9
CAPTURE_BODY = {
    'business': {'basic': {'사업명': ev('Camp Humphreys 배관 유지보수')}, 'team': {'담당': ev('미정', 'UNKNOWN', '고객 서류 없음')},
                 'agencyInfo': {'기관': ev('411th CSB')}, 'project': {'기간': ev('12개월')}},
    'issues': {
        'stakeholderIssues': [
            {'id': 'S1', 'stakeholder': '계약관', 'issue': '일정 준수', 'influence': 5, 'importance': 4},
            {'id': 'S2', 'stakeholder': '현장 감독', 'issue': '야간 출입', 'influence': 2, 'importance': 2},
            {'id': 'S3', 'stakeholder': '사용 부대', 'issue': '수리 품질', 'influence': 3, 'importance': 3}],
        'groupedIssues': [{'issue': '품질', 'memberIssues': ['S3']}, {'issue': '일정', 'memberIssues': ['S1', 'S2']}]},
    'competitors': [{'name': COMPETITOR,
                     'competitiveness': {'overall': {'level': 'EQUAL', 'basis': '현 수행사'}, 'sales': {'level': 'ADVANTAGE', 'basis': '관계'},
                                         'technical': {'level': 'EQUAL', 'basis': '실적'}, 'price': {'level': 'EQUAL', 'basis': '가격 유지'}},
                     'solutions': [{'issue': '일정', 'solution': '현 인력 유지', 'differentiation': '없음'}]}],
    'company': {'competitiveness': {'overall': {'level': 'EQUAL', 'basis': '실적 대등'}, 'sales': {'level': 'DISADVANTAGE', 'basis': '첫 참여'},
                                    'technical': {'level': 'ADVANTAGE', 'basis': '긴급 수리 실적'}, 'price': {'level': 'EQUAL', 'basis': '시장가'}},
                'solutions': [{'issue': '일정', 'solution': '24시간 출동조', 'differentiation': '응답 2시간 보장'}]},
    'other': {'risks': ev('인력 승계 협의', 'ESTIMATED', '같은 기관 과거 공고'), 'politics': ev('', 'UNKNOWN', NO_WEB),
              'timing': ev('회계연도 초', 'CONFIRMED', '공고 게시일')}}

# 자사 72.0(Strong Go), 경쟁사 66.0. 초기 가중치 CUSTOMER_RELATION 15, SOLUTION_FIT 20, COMPETITION 15, PRICE 15,
# PAST_PERFORMANCE 15, PERSONNEL 10, ENVIRONMENT 10 으로 계산한 값이다
DECISION_BODY = {
    'scorecard': [
        {'company': 'OUR_COMPANY', 'scores': factor_scores(CUSTOMER_RELATION=3, SOLUTION_FIT=4, COMPETITION=3, PRICE=4,
                                                           PAST_PERFORMANCE=4, PERSONNEL=3, ENVIRONMENT=4)},
        {'company': COMPETITOR, 'scores': factor_scores(CUSTOMER_RELATION=4, SOLUTION_FIT=3, COMPETITION=3, PRICE=3,
                                                         PAST_PERFORMANCE=4, PERSONNEL=3, ENVIRONMENT=3)}],
    'sensitivity': {'factor': 'PRICE', 'reason': 'LPTA 라 가격 한 단계가 판정을 바꾼다'},
    'qualification': [{'item': '기계설비공사업 면허', 'resolvable': True, 'remedy': '면허증 사본 받기'}],
    'profitability': {'priceBasis': {'기준': ev('과거 계약 USD 980,000')},
                      'scenarios': [{'label': '공격', 'priceUsd': '950000', 'margin': '8%', 'basis': '현 계약보다 3% 낮게'},
                                    {'label': '기준', 'priceUsd': '1000000', 'margin': '12%', 'basis': '시장가'}],
                      'costNote': '인건비가 원가의 70%'},
    'risks': [{'area': 'FINANCIAL', 'risk': '가격 경쟁', 'probability': 'H', 'impact': 'H', 'note': 'LPTA'},
              {'area': 'TECHNICAL', 'risk': '야간 출입 승인', 'probability': 'M', 'impact': 'L', 'note': '보안 절차'}],
    'conditions': ['참여 인력 이력서를 고객에게 받는다'],
    'advice': '가격을 기준안으로 두고 긴급 수리 대응을 앞세워 참여한다'}

# eligibility 첫 줄 근거의 확신도만 뺀 본문. 서버가 그 경로를 짚어 거부해야 한다
BAD_REPORT_BODY = {**REPORT_BODY, 'eligibility': [
    {**REPORT_BODY['eligibility'][0], 'evidence': {'value': '등록됨', 'source': '고객 회사 칸'}}] + REPORT_BODY['eligibility'][1:]}


def save_analysis(part, body, analysis_col='analysis', questions=None):
    args = {'bidRequestId': '{val:0:id}', 'analysisId': f'{{val:0:{analysis_col}}}', 'part': part, 'body': body}
    if questions is not None:
        args['questions'] = questions
    return mcp('save_bid_analysis', args)


def analysis_rows(bid=THIS_BID):
    return (f"SELECT HEX(id) AS hex, status, admin_decision, admin_note, HEX(decided_by) AS decided_by, decided_at, "
            f"HEX(started_by) AS started_by, started_at, finished_at, failure_reason, workflow_run_id, "
            f"report_json IS NOT NULL AS has_report, capture_plan_json IS NOT NULL AS has_plan, decision_json IS NOT NULL AS has_decision, "
            f"MD5(report_json) AS report_md5, pwin_percent FROM bid_analyses WHERE bid_request_id = {bid} ORDER BY started_at, created_at")


ADMIN_ID = "SELECT HEX(id) AS hex FROM members WHERE email = 'smoke-admin@example.com'"


def bid_api(col, tail=''):
    """키 줄의 다른 열에 든 입찰 건(같은 장면의 두 번째 건) 관리자 주소"""
    return f'/api/admin/bid-requests/{{val:0:{col}}}' + tail


def bid_of(col):
    return f"UNHEX('{{val:0:{col}}}')"


def evidences(expr):
    """근거 값(value 와 source 가 함께 있거나 confidence 가 달린 칸)을 어느 깊이에서든 모은다.
    판정식에는 isinstance 가 없어 꼴을 __class__ 로 가른다"""
    d, l = '{}.__class__', '[].__class__'
    return (f"(lambda w: w(w, {expr}))(lambda w, n: "
            f"([n] if n.__class__ == {d} and ('confidence' in n or ('value' in n and 'source' in n)) else []) + "
            f"sum([w(w, v) for v in (n.values() if n.__class__ == {d} else n if n.__class__ == {l} else [])], []))")


def ran(i):
    """새 회차를 워크플로우가 받았는지. 받지 못한 서버(Aimbase 가 닿지 않는 로컬)는 분석 중 판정을 할 재료가 없다"""
    return f"(r[{i}][-1]['status'] == 'RUNNING' or r[{i}][-1]['workflow_run_id'])"


def wait(sec):
    """뒤에서 도는 일(읽기 회차 끝의 분석 시작, 알림 발송)이 남길 흔적을 기다린다. 끝 식이 거짓이라 한도만큼 쉰다"""
    return ('poll', ADMIN, ANALYSIS, 'False', sec, 5)


def last_entered_gap(bid=THIS_BID):
    """지금 분석 시작 시각과 마지막 상태 이력 시각의 차(마이크로초). 이력 시각은 [년, 월, 일, 시, 분, 초, 나노초] 배열이다"""
    ts = lambda k: f"JSON_EXTRACT(br.state_history, '$[last].timestamp[{k}]')"
    at = (f"STR_TO_DATE(CONCAT({ts(0)}, '-', {ts(1)}, '-', {ts(2)}, ' ', {ts(3)}, ':', {ts(4)}, ':', {ts(5)}), "
          f"'%Y-%c-%e %k:%i:%s')")
    return (f"SELECT ba.status, ba.workflow_run_id, TIMESTAMPDIFF(MICROSECOND, {at}, ba.started_at) AS gap_us "
            f"FROM bid_analyses ba JOIN bid_requests br ON br.id = ba.bid_request_id WHERE br.id = {bid} ORDER BY ba.started_at")


def notification_count(email_col):
    return (f"SELECT COUNT(*) AS n FROM notification_logs WHERE reference_id = {THIS_BID} "
            f"OR recipient_email = '{{val:0:{email_col}}}'")


LATEST = ("SELECT status, workflow_run_id, report_json, capture_plan_json, decision_json FROM bid_analyses "
          f"WHERE bid_request_id = {THIS_BID} ORDER BY started_at DESC LIMIT 1")
OUTPUTS = "('report_json', 'capture_plan_json', 'decision_json')"
NOT_RUNNING = "x['status'] != 200 or x['body']['analysis'] is None or x['body']['analysis']['status'] != 'RUNNING'"
PWIN_WEIGHTS = {'CUSTOMER_RELATION': 15, 'SOLUTION_FIT': 20, 'COMPETITION': 15, 'PRICE': 15,
                'PAST_PERFORMANCE': 15, 'PERSONNEL': 10, 'ENVIRONMENT': 10}
CLOSE_STEP = (f"SELECT state, closed_at, JSON_LENGTH(state_history) AS hist, "
              f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].fromState')) AS from_state, "
              f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].toState')) AS to_state FROM bid_requests WHERE id = {THIS_BID}")


def saved_all():
    return [save_analysis('REPORT', REPORT_BODY, questions=REPORT_QUESTIONS), save_analysis('CAPTURE_PLAN', CAPTURE_BODY),
            save_analysis('DECISION', DECISION_BODY), ('api', ADMIN, 'GET', ANALYSIS)]


A4 = "r[4]['body']['analysis']"
SAVED = f"r[4]['status'] == 200 and {A4} is not None and {A4}['status'] == 'DONE' and {A4}['analysisId'] == r[0][0]['analysis']"


def mcp_error(i):
    return f"r[{i}]['body']['result'].get('isError')"


def refused(i, code, reason=None):
    s = f"r[{i}]['status'] == 409 and r[{i}]['body'].get('error') == '{code}'"
    return s + (f" and r[{i}]['body'].get('reason') == '{reason}'" if reason else '')


# CR-174 전체 리뷰와 최종 파일 검사. 리뷰 시작, 받지 않음, 절 다시 쓰기처럼 흔적이 남는 호출은 시험 고객 세 계정의 건에만 건다.
# 리뷰 지적 반영은 절 다시 쓰기를 부르므로 받아들여지게 부르지 않는다. 지남 거부는 없는 지적 번호를 함께 실어 어떤 경우에도 거부되게 한다
QA174 = ("JOIN members m ON m.id = br.member_id WHERE m.email IN "
         "('qa-cr143@example.com', 'qa-reg-1011@example.com', 'qa-cr171@example.com')")
REVIEW_API = '/api/admin/bid-requests/{val:0:id}/review'
APPLY_API = '/api/admin/bid-requests/{val:0:id}/review/apply'
DECLINE_API = '/api/admin/bid-requests/{val:0:bid}/review/issues/{val:0:iid}/decline'
CHECK_API = '/api/admin/bid-requests/{val:0:id}/submission-check'
FINAL_API = '/api/admin/bid-requests/{val:0:id}/final-check'
SECTION_API = '/api/admin/bid-documents/{val:0:doc}/sections/{val:0:id}'
REGEN_API = SECTION_API + '/regenerate'
NO_FINDING = '00000000-0000-0000-0000-000000000000'
DECLINE_REASON = '발주사 양식이 이 문장을 정합니다'
FINDING_TYPES = ('CONSISTENCY', 'COMPLIANCE', 'READABILITY', 'PROOF', 'EXPRESSION')
STARTED = "x['status'] == 200 and x['body']['status'] != 'DRAFTED'"
ENDED = "x['status'] == 200 and x['body']['status'] != 'DRAFTING'"


def loc_table(f, alias='jt'):
    return (f"JSON_TABLE({f}.locations_json, '$[*]' COLUMNS (sid VARCHAR(36) PATH '$.sectionId', "
            f"quote LONGTEXT PATH '$.quote')) {alias}")


def bid_sections(bid):
    return (f"proposal_section s9 JOIN proposal_chapter c9 ON c9.id = s9.chapter_id "
            f"JOIN bid_documents d9 ON d9.id = c9.document_id WHERE d9.bid_request_id = {bid}")


def busy(bid):
    """작성 중이거나 아직 쓰지 않은 절 수. 리뷰 시작(BIZ-147)과 반영(BIZ-146)을 막는다"""
    return f"(SELECT COUNT(*) FROM {bid_sections(bid)} AND s9.status IN ('DRAFTING', 'PENDING'))"


def latest_round(bid, col='r9.id'):
    """그 건의 지금 회차. 가장 늦게 시작한 회차다(ProposalReviewService.current)"""
    return f"(SELECT {col} FROM proposal_reviews r9 WHERE r9.bid_request_id = {bid} ORDER BY r9.started_at DESC LIMIT 1)"


def moved(f):
    """처리 전 지적 f 의 자리 절 가운데 회차 시작 뒤 블록이 바뀐 절이 있다. 지남(BIZ-145)은 시작 때와 지금의 본문 지문이
    다른지로 정하는데 지문은 SQL 로 셀 수 없어 블록 시각으로 가늠한다. 서버가 실제로 지남으로 보는지는 판정이 응답에서 본다"""
    return (f"EXISTS (SELECT 1 FROM {loc_table(f, 'jt9')} JOIN proposal_block b9 ON {uuid_of('b9.section_id')} = jt9.sid "
            f"WHERE GREATEST(b9.created_at, COALESCE(b9.updated_at, b9.created_at)) > "
            f"(SELECT r8.started_at FROM proposal_reviews r8 WHERE r8.id = {f}.review_id))")


def moved_issue(i):
    """판정할 지적 i 에 들어 있는 리뷰 지적 가운데 자리 절이 회차 시작 뒤 바뀐 것이 있다. 지남은 판정할 지적 단위다(BIZ-145)"""
    return f"EXISTS (SELECT 1 FROM proposal_review_findings f8 WHERE f8.issue_id = {i}.id AND {moved('f8')})"


def stale_bid(extra=''):
    """끝난 지금 회차에 지남으로 보이는 처리 전 판정할 지적이 있는 건. 리뷰 알림의 지남 수는 문제 아님을 세지 않는다"""
    return (f"SELECT HEX(br.id) AS hex, {uuid_of('br.id')} AS id FROM bid_requests br {QA174} {extra} "
            f"AND EXISTS (SELECT 1 FROM proposal_review_issues i JOIN proposal_reviews r ON r.id = i.review_id "
            f"WHERE r.id = {latest_round('br.id')} AND r.status = 'DONE' AND i.status = 'OPEN' "
            f"AND COALESCE(i.verdict, '') <> 'NOT_VALID' AND {moved_issue('i')}) "
            f"ORDER BY br.id LIMIT 1")


# 회차를 열 건. 반영한 지적이나 지남 지적이 있는 지금 회차는 반영과 지남 판정의 재료라 덮지 않는다
START_BID = (f"SELECT HEX(br.id) AS hex, {uuid_of('br.id')} AS id, "
             f"(SELECT COUNT(*) FROM proposal_reviews r1 WHERE r1.bid_request_id = br.id) AS rounds "
             f"FROM bid_requests br {QA174} AND br.state = 'REVIEW' AND (SELECT COUNT(*) FROM {bid_sections('br.id')}) > 0 "
             f"AND {busy('br.id')} = 0 "
             f"AND NOT EXISTS (SELECT 1 FROM proposal_reviews r2 WHERE r2.bid_request_id = br.id AND r2.status = 'RUNNING') "
             f"AND NOT EXISTS (SELECT 1 FROM proposal_review_issues i2 WHERE i2.review_id = {latest_round('br.id')} "
             f"AND (i2.status = 'APPLIED' OR (i2.status = 'OPEN' AND {moved_issue('i2')}))) "
             f"ORDER BY rounds, br.id LIMIT 1")
LAST_ROUND = (f"SELECT r.status, r.finding_count, "
              f"(SELECT COUNT(*) FROM proposal_review_findings f WHERE f.review_id = r.id) AS n "
              f"FROM proposal_reviews r JOIN bid_requests br ON br.id = r.bid_request_id {QA174} ORDER BY r.started_at DESC LIMIT 1")
# 두 검토관 회차만 본다. phase 가 빈 회차는 CR-212 전 회차다(V74)
DONE_ROUND = (f"SELECT HEX(r.id) AS hex, {uuid_of('r.bid_request_id')} AS id, "
              f"(SELECT COUNT(*) FROM proposal_block b7 JOIN proposal_section s7 ON s7.id = b7.section_id "
              f"JOIN proposal_chapter c7 ON c7.id = s7.chapter_id JOIN bid_documents d7 ON d7.id = c7.document_id "
              f"WHERE d7.bid_request_id = r.bid_request_id AND b7.content_json LIKE '%[Client data required:%') AS ph "
              f"FROM proposal_reviews r JOIN bid_requests br ON br.id = r.bid_request_id {QA174} AND r.status = 'DONE' "
              f"AND r.phase IS NOT NULL ORDER BY r.finished_at DESC LIMIT 1")
ROUND_COUNTS = ("SELECT (SELECT COUNT(*) FROM proposal_reviews WHERE bid_request_id = UNHEX('{val:0:hex}')) AS a, "
                "(SELECT COUNT(*) FROM proposal_reviews WHERE bid_request_id = UNHEX('{val:1:hex}')) AS b")
RUN_COUNTS = ("SELECT (SELECT COUNT(*) FROM proposal_review_runs u JOIN proposal_reviews r ON r.id = u.review_id "
              "WHERE r.bid_request_id = UNHEX('{val:0:hex}')) AS a, "
              "(SELECT COUNT(*) FROM proposal_review_runs u JOIN proposal_reviews r ON r.id = u.review_id "
              "WHERE r.bid_request_id = UNHEX('{val:1:hex}')) AS b")
ISSUE_ROW = ("SELECT status, decline_reason, HEX(decided_by) AS decided, decided_at FROM proposal_review_issues "
             "WHERE id = UNHEX('{val:0:hex}')")


def open_issue(n):
    """끝난 두 검토관 지금 회차에 판정이 문제 맞음이나 판단 필요인 처리 전 판정할 지적이 n 개 이상인 건의 가장 뒤 순위
    처리 전 판정할 지적. 회차를 가장 늦게 시작한 건이 먼저다. 앞 순위 지적은 반영 시험(IT-10-127)이 쓰므로 남긴다"""
    ok = "{a}.status = 'OPEN' AND {a}.verdict IN ('VALID', 'NEEDS_DECISION')"
    return (f"SELECT HEX(i.id) AS hex, {uuid_of('i.id')} AS iid, {uuid_of('br.id')} AS bid FROM proposal_review_issues i "
            f"JOIN proposal_reviews r ON r.id = i.review_id JOIN bid_requests br ON br.id = r.bid_request_id {QA174} "
            f"AND r.status = 'DONE' AND r.phase IS NOT NULL AND r.id = {latest_round('br.id')} AND {ok.format(a='i')} "
            f"AND (SELECT COUNT(*) FROM proposal_review_issues i2 WHERE i2.review_id = r.id AND {ok.format(a='i2')}) >= {n} "
            f"ORDER BY r.started_at DESC, COALESCE(i.critical, 0), i.order_no DESC LIMIT 1")


# 두 검토관 회차의 마지막 반영 한 번. 반영은 선택한 판정할 지적에 같은 시각을 적는다(ProposalReviewService.apply)
APPLIED_BATCH = (f"SELECT HEX(r.id) AS rhex, {uuid_of('r.id')} AS rid, HEX(r.bid_request_id) AS bhex, MAX(i.decided_at) AS at "
                 f"FROM proposal_review_issues i JOIN proposal_reviews r ON r.id = i.review_id "
                 f"JOIN bid_requests br ON br.id = r.bid_request_id {QA174} AND r.phase IS NOT NULL AND i.status = 'APPLIED' "
                 f"GROUP BY r.id, r.bid_request_id ORDER BY at DESC LIMIT 1")
# 고칠 것은 판정관이 선택한 리뷰 지적이고 선택이 없으면 들어 있는 리뷰 지적 전부다(ProposalReviewService.fixFindings)
IN_BATCH = ("f.issue_id IN (SELECT i5.id FROM proposal_review_issues i5 WHERE i5.review_id = UNHEX('{val:0:rhex}') "
            "AND i5.status = 'APPLIED' AND i5.decided_at = '{val:0:at}') "
            "AND (f.selected OR NOT EXISTS (SELECT 1 FROM proposal_review_findings f6 WHERE f6.issue_id = f.issue_id AND f6.selected))")
BATCH_SIDS = f"(SELECT jt.sid FROM proposal_review_findings f, {loc_table('f')} WHERE {IN_BATCH})"
BATCH_PROBLEMS = (f"SELECT jt.sid, f.problem, {uuid_of('f.issue_id')} AS iid FROM proposal_review_findings f, {loc_table('f')} "
                  f"WHERE {IN_BATCH}")
BATCH_SECTIONS = (f"SELECT {uuid_of('s.id')} AS sid, HEX(c.document_id) AS doc, s.fix_notes_json AS fx, "
                  f"(SELECT MIN(g.created_at) FROM generation_log g WHERE g.target_type = 'WRITE_SECTION' AND g.target_id = s.id "
                  f"AND g.created_at > '{{val:0:at}}') AS w, "
                  f"(SELECT MIN(v.verified_at) FROM verification_log v WHERE v.target_type = 'PROPOSAL_SECTION' AND v.method = 'LLM' "
                  f"AND v.target_id = s.id AND v.verified_at > '{{val:0:at}}') AS v, "
                  f"(SELECT COUNT(*) FROM verification_log v WHERE v.target_type = 'PROPOSAL_SECTION' AND v.method = 'LLM' "
                  f"AND v.target_id = s.id AND v.verified_at > '{{val:0:at}}' AND v.verified_at <= "
                  f"(SELECT MIN(dv.created_at) FROM bid_document_versions dv WHERE dv.document_id = c.document_id "
                  f"AND dv.created_at > '{{val:0:at}}')) AS n "
                  f"FROM proposal_section s JOIN proposal_chapter c ON c.id = s.chapter_id WHERE {uuid_of('s.id')} IN {BATCH_SIDS}")
BATCH_DOCS = (f"SELECT HEX(dv.document_id) AS doc, "
              f"MAX(CASE WHEN dv.created_at <= '{{val:0:at}}' THEN dv.version_no END) AS before_no, "
              f"MIN(CASE WHEN dv.created_at > '{{val:0:at}}' THEN dv.version_no END) AS after_no, "
              f"MIN(CASE WHEN dv.created_at > '{{val:0:at}}' THEN dv.created_at END) AS after_at FROM bid_document_versions dv "
              f"WHERE dv.document_id IN (SELECT c.document_id FROM proposal_section s JOIN proposal_chapter c ON c.id = s.chapter_id "
              f"WHERE {uuid_of('s.id')} IN {BATCH_SIDS}) GROUP BY dv.document_id")
BATCH_END = f"SELECT MAX(x.after_at) AS end_at FROM ({BATCH_DOCS}) x"
OTHER_BLOCKS = (f"SELECT COUNT(*) AS n FROM proposal_block b JOIN proposal_section s ON s.id = b.section_id "
                f"JOIN proposal_chapter c ON c.id = s.chapter_id JOIN bid_documents d ON d.id = c.document_id "
                f"WHERE d.bid_request_id = UNHEX('{{val:0:bhex}}') AND {uuid_of('s.id')} NOT IN {BATCH_SIDS} "
                f"AND GREATEST(b.created_at, COALESCE(b.updated_at, b.created_at)) > '{{val:0:at}}' "
                f"AND GREATEST(b.created_at, COALESCE(b.updated_at, b.created_at)) <= '{{val:1:end_at}}'")
# 다시 쓰기가 검증 FAIL 로 한 번 더 돌면 고칠 것이 VERIFY 로 바뀌고 반영 지적은 reviewItems 로 남는다(AIWorkflowService.verifyFixNotes)
FIX_NOTES_MATCH = (
    "all((lambda n, its: (n['source'] == 'REVIEW' and n.get('reviewId') == r[0][0]['rid'] or n['source'] == 'VERIFY') "
    "and len(its) > 0 and all(i.get('issueId') in [y['iid'] for y in r[2]] for i in its) "
    "and sorted(set(i['problem'] for i in its)) == sorted(set(y['problem'] for y in r[2] if y['sid'] == x['sid'])))"
    "(loads(x['fx']), (lambda n: (n.get('items') or []) if n['source'] == 'REVIEW' else (n.get('reviewItems') or []))"
    "(loads(x['fx']))) for x in r[1])")
STALE_ISSUES = (f"SELECT {uuid_of('i.id')} AS id FROM proposal_review_issues i WHERE i.review_id = {latest_round(THIS_BID)} "
                f"AND i.status = 'OPEN' AND {moved_issue('i')}")
WITH_NO_FINDING = f"SELECT JSON_ARRAYAGG(x.id) AS ids FROM ({STALE_ISSUES} UNION ALL SELECT '{NO_FINDING}' AS id) x"
STALE_GUARDED = [('sql', stale_bid(f"AND br.state = 'REVIEW' AND {busy('br.id')} = 0")), ('sql', STALE_ISSUES),
                 ('sql', WITH_NO_FINDING), ('api', ADMIN, 'POST', APPLY_API, {'issueIds': '{json:2:ids}'})]
# CR-212 두 검토관 회차의 실행 줄. 실행은 seq_no 순으로 하나씩 돈다(ProposalReviewRunner.run)
CR212 = f"FROM proposal_reviews r JOIN bid_requests br ON br.id = r.bid_request_id {QA174} AND r.phase IS NOT NULL"
LAST_REVIEW_ROUND = f"SELECT HEX(r.id) AS hex, r.status {CR212} ORDER BY r.started_at DESC LIMIT 1"


def round_runs(i=0):
    return ("SELECT role, round_no, seq_no, status, started_at, finished_at, failure_code, workflow_run_id "
            f"FROM proposal_review_runs WHERE review_id = UNHEX('{{val:{i}:hex}}') ORDER BY seq_no")


ROUND_RUNS = round_runs()
# 검토관 워크플로우 호출 실패로 끝난 회차. 구독 한도와 시한은 Aimbase 가 알려 주는 다른 사유라 뺀다
CLAUDE_FAILED_ROUND = (f"SELECT HEX(r.id) AS hex {CR212} AND r.status = 'FAILED' AND EXISTS (SELECT 1 FROM proposal_review_runs u "
                       f"WHERE u.review_id = r.id AND u.role = 'REVIEWER_CLAUDE' AND u.status = 'FAILED' "
                       f"AND COALESCE(u.failure_code, '') NOT IN ('USAGE_LIMIT', 'TIMEOUT')) ORDER BY r.started_at DESC LIMIT 1")
AFTER_FAILED_ROUND = (f"SELECT HEX(r.id) AS hex {CR212} AND (SELECT p.status FROM proposal_reviews p WHERE p.bid_request_id = r.bid_request_id "
                      f"AND p.started_at < r.started_at ORDER BY p.started_at DESC LIMIT 1) = 'FAILED' ORDER BY r.started_at DESC LIMIT 1")
DONE_ISSUES = f"JOIN proposal_reviews r ON r.id = i.review_id JOIN bid_requests br ON br.id = r.bid_request_id {QA174} AND r.status = 'DONE' AND r.phase IS NOT NULL"
# 일치 규칙(같은 자리, 같은 유형, 둘 다 치명 아님)에 맞는 두 검토관 지적. 판정은 서버가 정한 kind 로 보지 않고 들어 있는 지적으로 고른다
MATCH_RULE_ISSUE = (f"SELECT HEX(i.id) AS hex, i.kind, i.verdict, i.verdict_source FROM proposal_review_issues i {DONE_ISSUES} "
                    f"AND (SELECT COUNT(*) FROM proposal_review_findings f WHERE f.issue_id = i.id) = 2 "
                    f"AND (SELECT COUNT(DISTINCT f.reviewer) FROM proposal_review_findings f WHERE f.issue_id = i.id) = 2 "
                    f"AND (SELECT COUNT(DISTINCT f.finding_type) FROM proposal_review_findings f WHERE f.issue_id = i.id) = 1 "
                    f"AND NOT EXISTS (SELECT 1 FROM proposal_review_findings f WHERE f.issue_id = i.id AND f.critical) "
                    f"ORDER BY r.started_at DESC, i.order_no LIMIT 1")
AGREED_ISSUE = f"SELECT HEX(i.id) AS hex FROM proposal_review_issues i {DONE_ISSUES} AND i.kind = 'AGREED' ORDER BY r.started_at DESC, i.order_no LIMIT 1"
ISSUE_MEMBERS = ("SELECT reviewer, finding_type, critical, JSON_EXTRACT(locations_json, '$[*].sectionId') AS sids "
                 "FROM proposal_review_findings WHERE issue_id = UNHEX('{val:0:hex}')")
# 토론에서 바꾸겠다는 심사위원이 나온 회차. 15개 실행을 다 거친다
DEBATED_ROUND = (f"SELECT HEX(r.id) AS hex {CR212} AND r.status = 'DONE' AND EXISTS (SELECT 1 FROM proposal_review_judgments j "
                 f"JOIN proposal_review_issues i ON i.id = j.issue_id WHERE i.review_id = r.id AND j.round_no = 2 AND j.will_change) "
                 f"ORDER BY r.started_at DESC LIMIT 1")
FULL_RUNS = ([('REVIEWER_CLAUDE', 1), ('REVIEWER_GPT', 1)]
             + [(j, n) for n in (1, 2, 3) for j in ('JUDGE_C1', 'JUDGE_G1', 'JUDGE_C2', 'JUDGE_G2')] + [('ARBITER', 1)])
ROUND_JUDGMENTS = ("SELECT j.judge, j.round_no, j.verdict, j.will_change, j.changed, JSON_LENGTH(j.quotes_json) AS q "
                   "FROM proposal_review_judgments j JOIN proposal_review_issues i ON i.id = j.issue_id "
                   "WHERE i.review_id = UNHEX('{val:0:hex}')")
REJUDGED = ("SELECT j3.changed, j3.verdict AS v3, j1.verdict AS v1 FROM proposal_review_judgments j3 "
            "JOIN proposal_review_issues i ON i.id = j3.issue_id LEFT JOIN proposal_review_judgments j1 "
            "ON j1.issue_id = j3.issue_id AND j1.judge = j3.judge AND j1.round_no = 1 "
            "WHERE i.review_id = UNHEX('{val:0:hex}') AND j3.round_no = 3")
ROUND_ISSUES = ("SELECT i.verdict, i.verdict_source, i.finding_type, i.critical, i.arbiter_reason, "
                "(SELECT COUNT(*) FROM proposal_review_findings f WHERE f.issue_id = i.id AND f.selected) AS sel "
                "FROM proposal_review_issues i WHERE i.review_id = UNHEX('{val:0:hex}')")
# CR-212 전 회차가 지금 회차인 건. 읽기만 하므로 시험 고객 건으로 좁히지 않는다
LEGACY_ROUND = (f"SELECT HEX(r.id) AS hex, {uuid_of('r.bid_request_id')} AS id FROM proposal_reviews r WHERE r.phase IS NULL "
                f"AND r.status = 'DONE' AND r.id = {latest_round('r.bid_request_id')} "
                f"AND EXISTS (SELECT 1 FROM proposal_review_issues i WHERE i.review_id = r.id) ORDER BY r.finished_at DESC LIMIT 1")
BURST_REASON = '발주사 양식이 이 문장을 정합니다(동시 요청)'
# 받지 않음으로 둔 판정할 지적. 반영 거부가 공통 사유(검토 상태 아님, 리뷰 중, 작성 중)로 끝나지 않게 고른다
DECLINED_ISSUE = (f"SELECT HEX(i.id) AS hex, {uuid_of('i.id')} AS iid, {uuid_of('br.id')} AS bid, {uuid_of('br.id')} AS id, "
                  f"JSON_ARRAY({uuid_of('i.id')}, '{NO_FINDING}') AS ids FROM proposal_review_issues i "
                  f"JOIN proposal_reviews r ON r.id = i.review_id JOIN bid_requests br ON br.id = r.bid_request_id {QA174} "
                  f"AND br.state = 'REVIEW' AND {busy('br.id')} = 0 AND r.phase IS NOT NULL AND r.status = 'DONE' "
                  f"AND r.id = {latest_round('br.id')} AND i.status = 'DECLINED' ORDER BY i.decided_at DESC LIMIT 1")
MOST_SECTIONS_BID = f"SELECT HEX(br.id) AS hex FROM bid_requests br {QA174} ORDER BY (SELECT COUNT(*) FROM {bid_sections('br.id')}) DESC, br.id LIMIT 1"
LAST_ROUND_OF_BID = ("SELECT HEX(id) AS hex FROM proposal_reviews WHERE bid_request_id = UNHEX('{val:0:hex}') AND phase IS NOT NULL "
                     "AND status <> 'RUNNING' ORDER BY started_at DESC LIMIT 1")
# 심사 판정의 근거 인용과 그 블록. 판정 뒤 다시 쓰여 바뀐 블록은 판정 때 글을 알 수 없어 뺀다
QUOTE_BLOCKS = (f"SELECT jt.quote, b.content_json AS body, "
                f"(GREATEST(b.created_at, COALESCE(b.updated_at, b.created_at)) > j.updated_at) AS moved "
                f"FROM proposal_review_judgments j JOIN proposal_review_issues i ON i.id = j.issue_id "
                f"CROSS JOIN JSON_TABLE(j.quotes_json, '$[*]' COLUMNS (blk VARCHAR(36) PATH '$.blockId', quote LONGTEXT PATH '$.quote')) jt "
                f"LEFT JOIN proposal_block b ON {uuid_of('b.id')} = jt.blk WHERE i.review_id = UNHEX('{{val:0:hex}}')")
# 블록 글은 서버와 같이 글 조각을 잇고 줄바꿈과 문단 끝에 줄을 바꾼 뒤 공백을 하나로 줄여 견준다(ReviewPlaces.blockText, normalize)
BLOCK_TEXT = ("(lambda f, n: (n.get('text') or '') if n.get('type') == 'text' else '\\n' if n.get('type') == 'hardBreak' "
              "else ''.join([f(f, c) for c in (n.get('content') or [])]) + '\\n')")
QUOTE_IN_BLOCK = (f"all(' '.join(x['quote'].split()) in ' '.join({BLOCK_TEXT}({BLOCK_TEXT}, loads(x['body'])).split()) "
                  f"for x in r[1] if x['body'] is not None and int(x['moved']) == 0)")
QUOTES_READY = "len([x for x in r[1] if x['body'] is not None and int(x['moved']) == 0]) > 0"


LATEST_CHECKED_BID = (f"SELECT {uuid_of('br.id')} AS id FROM final_file_checks fc JOIN bid_requests br ON br.id = fc.bid_request_id "
                      f"{QA174} ORDER BY fc.checked_at DESC LIMIT 1")
CHANGED_AFTER_CHECK_BID = (f"SELECT {uuid_of('br.id')} AS id FROM bid_requests br {QA174} "
                           f"AND EXISTS (SELECT 1 FROM bid_document_versions dv JOIN bid_documents d ON d.id = dv.document_id "
                           f"WHERE d.bid_request_id = br.id AND dv.created_at > "
                           f"(SELECT MAX(fc.checked_at) FROM final_file_checks fc WHERE fc.bid_request_id = br.id)) "
                           f"ORDER BY br.id LIMIT 1")
CHECK_COUNT = "SELECT COUNT(*) AS n FROM final_file_checks WHERE bid_request_id = UNHEX('{val:0:hex}')"
FINAL_SUMS = ("(lambda files, got: all(int(got.get(c, 0)) == sum([int((f.get('counts') or {}).get(c) or 0) for f in files]) "
              "for c in set(sum([[k for k in (f.get('counts') or {})] for f in files], []) + [k for k in got])))"
              "(r[1]['body']['finalCheck']['files'] or [], {b['code']: b['count'] for b in r[1]['body']['blockers'] "
              "if b['code'].startswith('FINAL_') and b['code'] not in ('FINAL_STALE', 'FINAL_FAILED')})")
# 고칠 것이 남은 절을 먼저 집어 비워지는지 본다. 지금 회차에서 반영한 절은 반영 판정(IT-10-127)의 재료라 건드리지 않는다.
# 양식 원문이 있는 절은 충실성 검증을 부르지 않아(BIZ-132) 검증 뒤 묶기를 볼 수 없다
REGEN_SECTION = (f"SELECT {uuid_of('d.id')} AS doc, HEX(d.id) AS dhex, {uuid_of('s.id')} AS id, HEX(s.id) AS hex, "
                 f"(SELECT MAX(dv.version_no) FROM bid_document_versions dv WHERE dv.document_id = d.id) AS before_no "
                 f"FROM proposal_section s JOIN proposal_chapter c ON c.id = s.chapter_id JOIN bid_documents d ON d.id = c.document_id "
                 f"JOIN bid_requests br ON br.id = d.bid_request_id {QA174} AND br.state = 'REVIEW' "
                 f"AND d.document_type = 'TECHNICAL_PROPOSAL' AND s.status = 'DRAFTED' AND s.form_source_json IS NULL "
                 f"AND {busy('br.id')} = 0 "
                 f"AND NOT EXISTS (SELECT 1 FROM proposal_reviews r2 WHERE r2.bid_request_id = br.id AND r2.status = 'RUNNING') "
                 f"AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(s.fix_notes_json, '$.reviewId')), '') <> "
                 f"COALESCE({latest_round('br.id', uuid_of('r9.id'))}, '-') "
                 f"ORDER BY s.fix_notes_json IS NULL, s.min_words, s.id LIMIT 1")
# 절 상태는 작성이 끝나면 바로 작성 끝이 되고 검증과 문서 묶기는 그 뒤에 돈다. 검증이 실패하면 한 번 더 쓰므로
# 작성 끝을 본 뒤 4분 기다려 다시 작성 끝을 기다리고 2분 더 둔다. 다음 조회가 AI 작업을 겹쳐 부르지 않게 한다
REGEN_DONE = [('poll', ADMIN, SECTION_API, ENDED, 1800, 20), ('poll', ADMIN, SECTION_API, 'False', 240, 30),
              ('poll', ADMIN, SECTION_API, ENDED, 1800, 20), ('poll', ADMIN, SECTION_API, 'False', 120, 30)]
LAST_WRITTEN = (f"SELECT HEX(s.id) AS hex, HEX(c.document_id) AS dhex, s.status FROM generation_log g "
                f"JOIN proposal_section s ON s.id = g.target_id JOIN proposal_chapter c ON c.id = s.chapter_id "
                f"JOIN bid_documents d ON d.id = c.document_id JOIN bid_requests br ON br.id = d.bid_request_id {QA174} "
                f"AND g.target_type = 'WRITE_SECTION' AND s.form_source_json IS NULL ORDER BY g.created_at DESC LIMIT 1")
VERSION_AFTER_VERIFY = ("SELECT (SELECT MAX(created_at) FROM bid_document_versions WHERE document_id = UNHEX('{val:0:dhex}')) AS ver_at, "
                        "(SELECT MAX(verified_at) FROM verification_log WHERE target_type = 'PROPOSAL_SECTION' AND method = 'LLM' "
                        "AND target_id = UNHEX('{val:0:hex}')) AS v_at")
VERIFY_NOTES = (f"SELECT HEX(s.id) AS hex, s.fix_notes_json AS fx FROM proposal_section s JOIN proposal_chapter c ON c.id = s.chapter_id "
                f"JOIN bid_documents d ON d.id = c.document_id JOIN bid_requests br ON br.id = d.bid_request_id {QA174} "
                f"AND JSON_UNQUOTE(JSON_EXTRACT(s.fix_notes_json, '$.source')) = 'VERIFY' ORDER BY s.updated_at DESC LIMIT 1")
FAILED_VERIFIES = ("SELECT hallucinations AS h FROM verification_log WHERE target_type = 'PROPOSAL_SECTION' AND method = 'LLM' "
                   "AND verdict = 'FAIL' AND target_id = UNHEX('{val:0:hex}') ORDER BY verified_at DESC")

P174 = {
    'IT-10-123': {
        2: dict(steps=[('sql', START_BID), ('api', ADMIN, 'POST', REVIEW_API, {}), ('api', ADMIN, 'POST', REVIEW_API, {}),
                       ('poll', ADMIN, REVIEW_API, "x['status'] != 200 or x['body']['review'] is None "
                                                   "or x['body']['review']['status'] != 'RUNNING'", 2400, 15)],
                check="r[1]['status'] == 200 and " + refused(2, 'REVIEW_NOT_STARTABLE', 'REVIEW_RUNNING')),
        4: dict(steps=[('sql', LAST_ROUND)],
                need="r[0][0]['status'] != 'RUNNING'",
                check="r[0][0]['status'] == 'DONE' and int(r[0][0]['finding_count'] or -1) == int(r[0][0]['n'])"),
        8: dict(steps=[('sql', LAST_REVIEW_ROUND), ('sql', ROUND_RUNS)],
                need="r[0][0]['status'] == 'DONE'",
                check="[x['role'] for x in r[1][:2]] == ['REVIEWER_CLAUDE', 'REVIEWER_GPT'] "
                      "and all(x['status'] == 'DONE' for x in r[1][:2]) "
                      "and r[1][0]['finished_at'] is not None and r[1][1]['started_at'] > r[1][0]['finished_at']"),
    },
    'IT-10-124': {
        2: dict(steps=[('sql', DONE_ROUND), ('sql', "SELECT finding_type FROM proposal_review_findings WHERE review_id = UNHEX('{val:0:hex}')")],
                need='len(r[1]) > 0',
                check=f"all(x['finding_type'] in {FINDING_TYPES!r} for x in r[1])"),
        3: dict(steps=[('sql', DONE_ROUND),
                       ('sql', f"SELECT jt.quote FROM proposal_review_findings f, {loc_table('f')} WHERE f.review_id = UNHEX('{{val:0:hex}}')")],
                need="int(r[0][0]['ph']) > 0 and len(r[1]) > 0",
                check="not any((x['quote'] or '').startswith('[Client data required:') for x in r[1])"),
        5: dict(steps=[('sql', DONE_ROUND), ('api', ADMIN, 'GET', REVIEW_API)],
                need="r[1]['status'] == 200 and r[1]['body']['review'] is not None "
                     "and r[1]['body']['review']['reviewId'].replace('-', '').upper() == r[0][0]['hex'] "
                     "and any(i['verdict'] in ('VALID', 'NEEDS_DECISION') for i in r[1]['body']['issues'])",
                check=f"all(i['type'] in {FINDING_TYPES!r} for i in r[1]['body']['issues'] if i['verdict'] in ('VALID', 'NEEDS_DECISION'))"),
    },
    'IT-10-125': {
        2: dict(steps=[('key', '10.b125_a_bid'), ('api', ADMIN, 'POST', REVIEW_API, {})],
                check=refused(1, 'REVIEW_NOT_STARTABLE', 'REVIEW_NOT_IN_REVIEW')),
        4: dict(steps=[('key', '10.b125_b_bid'), ('api', ADMIN, 'POST', REVIEW_API, {})],
                check=refused(1, 'REVIEW_NOT_STARTABLE', 'REVIEW_SECTION_DRAFTING')),
        5: dict(steps=[('key', '10.b125_a_bid'), ('key', '10.b125_b_bid'), ('sql', ROUND_COUNTS),
                       ('api', ADMIN, 'POST', REVIEW_API, {}), ('api', ADMIN, 'POST', '/api/admin/bid-requests/{val:1:id}/review', {}),
                       ('sql', ROUND_COUNTS)],
                check="r[5][0]['a'] == r[2][0]['a'] and r[5][0]['b'] == r[2][0]['b']"),
        6: dict(steps=[('key', '10.b125_a_bid'), ('key', '10.b125_b_bid'), ('sql', RUN_COUNTS),
                       ('api', ADMIN, 'POST', REVIEW_API, {}), ('api', ADMIN, 'POST', '/api/admin/bid-requests/{val:1:id}/review', {}),
                       ('sql', RUN_COUNTS)],
                check="r[5][0]['a'] == r[2][0]['a'] and r[5][0]['b'] == r[2][0]['b']"),
    },
    'IT-10-126': {
        5: dict(steps=[('sql', open_issue(2)), ('sql', ADMIN_ID), ('api', ADMIN, 'POST', DECLINE_API, {'reason': DECLINE_REASON}),
                       ('sql', ISSUE_ROW)],
                check=f"r[2]['status'] == 200 and r[3][0]['status'] == 'DECLINED' and r[3][0]['decline_reason'] == {DECLINE_REASON!r} "
                      f"and r[3][0]['decided'] == r[1][0]['hex']"),
        6: dict(steps=[('sql', open_issue(1)), ('api', ADMIN, 'POST', DECLINE_API, {'reason': ''}), ('sql', ISSUE_ROW)],
                check="r[1]['status'] == 400 and r[2][0]['status'] == 'OPEN'"),
    },
    'IT-10-127': {
        3: dict(steps=[('sql', APPLIED_BATCH), ('sql', BATCH_SECTIONS), ('sql', BATCH_PROBLEMS)],
                need="len(r[1]) > 0 and all(x['fx'] for x in r[1])",
                check=FIX_NOTES_MATCH),
        4: dict(steps=[('sql', APPLIED_BATCH), ('sql', BATCH_SECTIONS)],
                need='len(r[1]) >= 2',
                check="all(x['w'] and x['v'] for x in r[1]) and all(a['v'] < b['w'] for a in r[1] for b in r[1] if a['w'] < b['w'])"),
        5: dict(steps=[('sql', APPLIED_BATCH), ('sql', BATCH_SECTIONS)],
                need='len(r[1]) > 0',
                check="all(int(x['n']) == 1 for x in r[1])"),
        6: dict(steps=[('sql', APPLIED_BATCH), ('sql', BATCH_SECTIONS), ('sql', BATCH_DOCS)],
                need='len(r[1]) > 0',
                check="len(r[2]) > 0 and all(d['before_no'] is not None and d['after_no'] is not None "
                      "and int(d['after_no']) == int(d['before_no']) + 1 "
                      "and all(x['v'] is not None and x['v'] < d['after_at'] for x in r[1] if x['doc'] == d['doc']) for d in r[2])"),
        7: dict(steps=[('sql', APPLIED_BATCH), ('sql', BATCH_END), ('sql', OTHER_BLOCKS)],
                need="r[1][0]['end_at'] is not None",
                check="int(r[2][0]['n']) == 0"),
    },
    'IT-10-128': {
        6: dict(steps=STALE_GUARDED,
                need='len(r[1]) > 0',
                check=refused(3, 'REVIEW_NOT_APPLICABLE') + " and all(any(j['issueId'] == x['id'] and j['reason'] == 'STALE' "
                                                             "for j in r[3]['body']['rejected']) for x in r[1])"),
        7: dict(steps=STALE_GUARDED + [('sql', f"SELECT status FROM proposal_review_issues "
                                                f"WHERE JSON_CONTAINS('{{val:2:ids}}', JSON_QUOTE({uuid_of('id')}))")],
                need='len(r[1]) > 0',
                check="len(r[4]) == len(r[1]) and all(x['status'] == 'OPEN' for x in r[4])"),
    },
    'IT-10-130': {
        4: dict(steps=[('sql', "SELECT status, failure_reason FROM proposal_reviews WHERE status = 'FAILED' ORDER BY started_at DESC LIMIT 1")],
                need='len(r[0]) > 0',
                check="(r[0][0]['failure_reason'] or '').strip() != ''"),
        5: dict(steps=[('sql', CLAUDE_FAILED_ROUND), ('sql', ROUND_RUNS)],
                check="[(x['role'], x['status'], x['failure_code']) for x in r[1]] == [('REVIEWER_CLAUDE', 'FAILED', 'WORKFLOW_ERROR')]"),
        7: dict(steps=[('sql', AFTER_FAILED_ROUND), ('sql', ROUND_RUNS)],
                need='len(r[1]) > 0',
                check="r[1][0]['role'] == 'REVIEWER_CLAUDE' and int(r[1][0]['seq_no']) == 1"),
    },
    'IT-10-131': {
        7: dict(steps=[('sql', LATEST_CHECKED_BID), ('api', ADMIN, 'GET', CHECK_API)],
                need="r[1]['status'] == 200 and r[1]['body'].get('finalCheck') is not None and not r[1]['body']['finalCheck']['stale']",
                check=FINAL_SUMS),
    },
    'IT-10-132': {
        3: dict(steps=[('sql', CHANGED_AFTER_CHECK_BID), ('api', ADMIN, 'GET', CHECK_API)],
                need="r[1]['status'] == 200 and r[1]['body'].get('finalCheck') is not None and r[1]['body']['finalCheck']['stale']",
                check="r[1]['body']['submittable'] is False and any(b['code'] == 'FINAL_STALE' for b in r[1]['body']['blockers'])"),
    },
    'IT-10-133': {
        2: dict(steps=[('key', '10.b133_bid'), ('api', ADMIN, 'POST', FINAL_API, {})],
                check="r[1]['status'] == 409"),
        3: dict(steps=[('key', '10.b133_bid'), ('sql', CHECK_COUNT), ('api', ADMIN, 'POST', FINAL_API, {}), ('sql', CHECK_COUNT)],
                check="r[3][0]['n'] == r[1][0]['n']"),
    },
    'IT-10-135': {
        4: dict(steps=[('sql', stale_bid()), ('api', ADMIN, 'GET', CHECK_API), ('api', ADMIN, 'GET', REVIEW_API)],
                need="r[2]['status'] == 200 and r[2]['body']['summary']['open'] > 0 and r[2]['body']['summary']['stale'] > 0",
                check="r[1]['status'] == 200 and not any(b['code'].startswith('REVIEW') for b in r[1]['body']['blockers']) "
                      "and r[1]['body']['review']['open'] == r[2]['body']['summary']['open']"),
    },
    'IT-10-136': {
        1: dict(steps=[('sql', REGEN_SECTION), ('api', ADMIN, 'POST', REGEN_API, {}), ('poll', ADMIN, SECTION_API, STARTED, 120, 2),
                       ('sql', "SELECT fix_notes_json AS fx FROM proposal_section WHERE id = UNHEX('{val:0:hex}')")] + REGEN_DONE,
                check="r[1]['status'] == 202 and r[2]['body']['status'] == 'DRAFTING' and r[3][0]['fx'] in (None, 'null')"),
        2: dict(steps=[('sql', REGEN_SECTION), ('api', ADMIN, 'POST', REGEN_API, {}), ('poll', ADMIN, SECTION_API, STARTED, 120, 2)]
                + REGEN_DONE + [('sql', "SELECT MAX(version_no) AS max_no FROM bid_document_versions WHERE document_id = UNHEX('{val:0:dhex}')")],
                check="r[1]['status'] == 202 and r[2]['body']['status'] == 'DRAFTING' "
                      "and int(r[7][0]['max_no']) == int(r[0][0]['before_no']) + 1"),
        3: dict(steps=[('sql', LAST_WRITTEN), ('sql', VERSION_AFTER_VERIFY)],
                need="r[0][0]['status'] != 'DRAFTING' and r[1][0]['v_at'] is not None",
                check="r[1][0]['ver_at'] is not None and r[1][0]['ver_at'] > r[1][0]['v_at']"),
    },
    'IT-10-137': {
        1: dict(steps=[('sql', VERIFY_NOTES), ('sql', FAILED_VERIFIES)],
                need='len(r[1]) > 0',
                check="loads(r[0][0]['fx'])['source'] == 'VERIFY' and any(sorted([(i.get('sentence') or '') for i in loads(r[0][0]['fx'])['items']]) "
                      "== sorted([(h.get('sentence') or '') for h in loads(v['h'] or '[]')]) for v in r[1])"),
    },
}


# CR-173 4회차 문서 서식. 목차 설계가 4회차 판으로 돈 건(기술 문서 서식 칸이 채워진 건) 중 공고 사실에 쪽수와 글자 크기 지시가 있는
# 건을 고른다. 서식 값이 들어갔는지는 판정할 것이라 고르는 조건에 넣지 않는다. 공고는 목차 설계가 읽는 것과 같은 마지막 공개 공고다
def latest_notice(bid):
    return (f"(SELECT n9.id FROM notices n9 JOIN bid_requests b9 ON b9.opportunity_id = n9.opportunity_id WHERE b9.id = {bid} "
            f"AND n9.visibility = 'VISIBLE' ORDER BY n9.analyzed_at DESC LIMIT 1)")


def notice_facts_match(bid, pattern):
    return f"(SELECT n8.extracted_facts_json FROM notices n8 WHERE n8.id = {latest_notice(bid)}) REGEXP '{pattern}'"


FMT_BID = (f"SELECT {uuid_of('br.id')} AS id, HEX(br.id) AS hex, HEX({latest_notice('br.id')}) AS nhex FROM bid_requests br {QA174} "
           f"AND EXISTS (SELECT 1 FROM bid_documents d8 WHERE d8.bid_request_id = br.id "
           f"AND d8.document_type = 'TECHNICAL_PROPOSAL' AND d8.submission_format_json IS NOT NULL) "
           f"AND {notice_facts_match('br.id', '[0-9]+ ?(쪽|페이지|[Pp]ages?)')} "
           f"AND {notice_facts_match('br.id', '[0-9]+ ?([Pp][Tt]|포인트|[Pp]oints?)')} ORDER BY br.created_at DESC LIMIT 1")
FACT_ROWS = "JSON_TABLE(n.extracted_facts_json, '$[*]' COLUMNS (k VARCHAR(500) PATH '$.key', v LONGTEXT PATH '$.value')) jt"
TECH_LIMIT_IN_FACT = ("SELECT JSON_VALUE(d.submission_format_json, '$.pageLimit') AS pl, "
                      f"(SELECT COUNT(*) FROM notices n, {FACT_ROWS} WHERE n.id = UNHEX('{{val:0:nhex}}') "
                      "AND jt.k = JSON_VALUE(d.submission_format_json, '$.sources.pageLimit') "
                      "AND jt.v REGEXP CONCAT('(^|[^0-9])', JSON_VALUE(d.submission_format_json, '$.pageLimit'), '([^0-9]|$)')) AS hit "
                      "FROM bid_documents d WHERE d.bid_request_id = UNHEX('{val:0:hex}') AND d.document_type = 'TECHNICAL_PROPOSAL'")
FMT_DOCS = ("SELECT d.document_type AS t, d.submission_format_json AS f FROM bid_documents d "
            "WHERE d.bid_request_id = UNHEX('{val:0:hex}') AND d.submission_format_json IS NOT NULL")
FACT_KEYS = f"SELECT jt.k FROM notices n, {FACT_ROWS} WHERE n.id = UNHEX('{{val:0:nhex}}')"
# 쪽수 제한이 있는 기술 문서를 둔 검토 건의 마지막 검사. 지난 검사(문서 판이나 서식이 바뀐 뒤)는 다시 검사할 것이라 재료가 아니다.
# 문서 PDF 쪽 수는 DB 에 남지 않아 쪽 수가 제한 이하라는 앞조건은 IT-10-140 합동에서 사람이 센 건으로 맞춘다
LIMITED_CHECKED_BID = (f"SELECT {uuid_of('br.id')} AS id, HEX(br.id) AS hex FROM bid_requests br {QA174} AND br.state = 'REVIEW' "
                       f"AND EXISTS (SELECT 1 FROM bid_documents d8 WHERE d8.bid_request_id = br.id "
                       f"AND d8.document_type = 'TECHNICAL_PROPOSAL' AND JSON_VALUE(d8.submission_format_json, '$.pageLimit') IS NOT NULL) "
                       f"AND EXISTS (SELECT 1 FROM final_file_checks fc WHERE fc.bid_request_id = br.id) ORDER BY br.created_at DESC LIMIT 1")
LAST_CHECK_RESULT = ("SELECT fc.status AS st, fc.result_json AS rj FROM final_file_checks fc "
                     "WHERE fc.bid_request_id = UNHEX('{val:0:hex}') ORDER BY fc.checked_at DESC LIMIT 1")
TECH_PDF_FILES = ("[f for f in loads(r[2][0]['rj'])['files'] "
                  "if f.get('fileKind') == 'DOCUMENT_PDF' and f.get('documentType') == 'TECHNICAL_PROPOSAL']")
# 회원 자기 건의 문서도 받지 못해야 한다. 남의 건이 아니라 자기 건이라야 권한 거절이 소유 검사에 가려지지 않는다
MEMBER_DOC = (f"SELECT {uuid_of('d.id')} AS id FROM bid_documents d JOIN bid_requests br ON br.id = d.bid_request_id {QA_BIDS} "
              f"ORDER BY d.created_at DESC LIMIT 1")


# CR-212 새 항목. 일치 지적과 토론 회차는 실제 전체 리뷰가 낸 회차에서 고르고, 받지 않음 동시 요청은 같은 이유를 두 번 보낸다(burst 는 같은 본문만 보낸다)
P212 = {
    'IT-10-171': {
        3: dict(steps=[('sql', MATCH_RULE_ISSUE)],
                need='len(r[0]) > 0',
                check="r[0][0]['kind'] == 'AGREED' and r[0][0]['verdict'] == 'VALID' and r[0][0]['verdict_source'] == 'MATCH'"),
        4: dict(steps=[('sql', AGREED_ISSUE), ('sql', ISSUE_MEMBERS)],
                check="sorted([x['reviewer'] for x in r[1]]) == ['CLAUDE', 'GPT'] and len(set([x['finding_type'] for x in r[1]])) == 1 "
                      "and all(int(x['critical']) == 0 for x in r[1]) "
                      "and len(set(loads(r[1][0]['sids'])) & set(loads(r[1][1]['sids']))) > 0"),
        5: dict(steps=[('sql', AGREED_ISSUE),
                       ('sql', "SELECT COUNT(*) AS n FROM proposal_review_judgments WHERE issue_id = UNHEX('{val:0:hex}')")],
                check="int(r[1][0]['n']) == 0"),
    },
    'IT-10-172': {
        1: dict(steps=[('sql', DEBATED_ROUND), ('sql', ROUND_RUNS)],
                check=f"[(x['role'], int(x['round_no'])) for x in r[1]] == {FULL_RUNS!r} and all(x['status'] == 'DONE' for x in r[1])"),
        2: dict(steps=[('sql', DEBATED_ROUND), ('sql', ROUND_RUNS)],
                need='len(r[1]) > 1',
                check="len([1 for a in r[1] for b in r[1] if int(b['seq_no']) == int(a['seq_no']) + 1 "
                      "and a['finished_at'] is not None and b['started_at'] > a['finished_at']]) == len(r[1]) - 1"),
        5: dict(steps=[('sql', DEBATED_ROUND), ('sql', ROUND_JUDGMENTS)],
                need='len(r[1]) > 0',
                check="all(int(x['q'] or 0) >= 1 for x in r[1] if int(x['round_no']) in (1, 3) and x['verdict'] in ('VALID', 'NOT_VALID')) "
                      "and all(x['verdict'] is None and x['will_change'] is not None for x in r[1] if int(x['round_no']) == 2)"),
        6: dict(steps=[('sql', DEBATED_ROUND), ('sql', REJUDGED)],
                need='len(r[1]) > 0',
                check="all((int(x['changed'] or 0) == 1) == (x['v3'] != x['v1']) for x in r[1])"),
        7: dict(steps=[('sql', DEBATED_ROUND), ('sql', ROUND_ISSUES)],
                need="any(x['arbiter_reason'] is not None for x in r[1])",
                check="all(x['verdict_source'] == 'ARBITER' for x in r[1] if x['arbiter_reason'] is not None) "
                      "and all(x['finding_type'] is not None and x['critical'] is not None and int(x['sel']) >= 1 "
                      "for x in r[1] if x['arbiter_reason'] is not None and x['verdict'] in ('VALID', 'NEEDS_DECISION'))"),
    },
    'IT-10-175': {
        3: dict(steps=[('sql', LEGACY_ROUND), ('api', ADMIN, 'GET', REVIEW_API)],
                need="r[1]['status'] == 200 and r[1]['body']['review'] is not None "
                     "and r[1]['body']['review']['reviewId'].replace('-', '').upper() == r[0][0]['hex'] and len(r[1]['body']['issues']) > 0",
                check="r[1]['body']['review']['legacy'] is True "
                      "and all(i['kind'] == 'LEGACY' and i['verdict'] is None for i in r[1]['body']['issues'])"),
        4: dict(steps=[('sql', LEGACY_ROUND), ('sql', "SELECT reviewer FROM proposal_review_findings WHERE review_id = UNHEX('{val:0:hex}')")],
                need='len(r[1]) > 0',
                check="all(x['reviewer'] == 'CLAUDE' for x in r[1])"),
    },
    'IT-10-176': {
        1: dict(steps=[('sql', open_issue(2)), ('burst', ADMIN, 'POST', DECLINE_API, 2, {'reason': BURST_REASON})],
                check="sorted([x['status'] for x in r[1]]) == [200, 409]"),
        2: dict(steps=[('sql', open_issue(2)), ('burst', ADMIN, 'POST', DECLINE_API, 2, {'reason': BURST_REASON}), ('sql', ISSUE_ROW)],
                need="[x['status'] for x in r[1]].count(200) == 1",
                check=f"r[2][0]['status'] == 'DECLINED' and r[2][0]['decline_reason'] == {BURST_REASON!r}"),
        3: dict(steps=[('sql', DECLINED_ISSUE), ('api', ADMIN, 'POST', DECLINE_API, {'reason': DECLINE_REASON})],
                check="r[1]['status'] == 409"),
        4: dict(steps=[('sql', DECLINED_ISSUE), ('api', ADMIN, 'POST', APPLY_API, {'issueIds': '{json:0:ids}'})],
                check="r[1]['status'] == 409 and any(j['issueId'] == r[0][0]['iid'] and j['reason'] == 'NOT_OPEN' "
                      "for j in r[1]['body'].get('rejected') or [])"),
        5: dict(steps=[('sql', DECLINED_ISSUE), ('sql', ISSUE_ROW), ('api', ADMIN, 'POST', APPLY_API, {'issueIds': '{json:0:ids}'}),
                       ('sql', ISSUE_ROW)],
                need="r[2]['status'] == 409",
                check="r[3] == r[1]"),
    },
    'IT-10-179': {
        3: dict(steps=[('sql', MOST_SECTIONS_BID), ('sql', LAST_ROUND_OF_BID), ('sql', round_runs(1))],
                need='len(r[2]) > 0',
                check="sorted([x['role'] for x in r[2] if x['role'].startswith('REVIEWER_') and x['status'] == 'DONE']) "
                      "== ['REVIEWER_CLAUDE', 'REVIEWER_GPT']"),
        4: dict(steps=[('sql', MOST_SECTIONS_BID), ('sql', LAST_ROUND_OF_BID), ('sql', round_runs(1))],
                need="any(x['role'] in ('REVIEWER_GPT', 'JUDGE_G1', 'JUDGE_G2') for x in r[2])",
                check="all((x['workflow_run_id'] or '').strip() != '' for x in r[2] if x['role'] in ('REVIEWER_GPT', 'JUDGE_G1', 'JUDGE_G2'))"),
    },
    'IT-10-180': {
        4: dict(steps=[('sql', LAST_REVIEW_ROUND), ('sql', QUOTE_BLOCKS)],
                need=QUOTES_READY,
                check=QUOTE_IN_BLOCK),
    },
}

P1734 = {
    'IT-10-138': {
        1: dict(steps=[('sql', FMT_BID), ('sql', TECH_LIMIT_IN_FACT)],
                check="r[1][0]['pl'] is not None and int(r[1][0]['hit']) > 0"),
        2: dict(steps=[('sql', FMT_BID), ('sql', FMT_DOCS)],
                need='len(r[1]) > 0',
                check="all(k in (loads(x['f']).get('sources') or {}) for x in r[1] "
                      "for k, v in loads(x['f']).items() if k != 'sources' and v is not None and v != [])"),
        3: dict(steps=[('sql', FMT_BID), ('sql', FMT_DOCS), ('sql', FACT_KEYS)],
                need="len(r[1]) > 0 and any(loads(x['f']).get('sources') for x in r[1])",
                check="all(s in [y['k'] for y in r[2]] for x in r[1] for s in (loads(x['f']).get('sources') or {}).values())"),
    },
    'IT-10-143': {
        1: dict(steps=[('sql', MEMBER_DOC), ('api', USER, 'GET', '/api/bid-documents/{val:0:id}/export/docx')],
                check="r[1]['status'] == 403 and not str(r[1]['body']).startswith('PK')"),
        2: dict(steps=[('sql', MEMBER_DOC), ('api', USER, 'GET', '/api/bid-documents/{val:0:id}/export/pdf')],
                check="r[1]['status'] == 403 and not str(r[1]['body']).startswith('%PDF')"),
    },
    'IT-10-145': {
        2: dict(steps=[('sql', LIMITED_CHECKED_BID), ('api', ADMIN, 'GET', CHECK_API), ('sql', LAST_CHECK_RESULT)],
                need="r[1]['status'] == 200 and r[1]['body'].get('finalCheck') is not None "
                     "and not r[1]['body']['finalCheck']['stale'] and r[2][0]['st'] == 'DONE'",
                check=f"len({TECH_PDF_FILES}) > 0 and all('FINAL_PAGE_LIMIT' not in (f.get('counts') or {{}}) for f in {TECH_PDF_FILES})"),
    },
}


# CR-215 한글 번역(BID-EDIT-004). 번역을 시작하는 호출은 시험 고객 세 계정의 문서에만 건다. 상용 Aimbase 번역이 실제로 돌므로
# 새 번역을 시작하는 조회는 보낼 글이 있는 문서 가운데 본문이 가장 짧은 것을 고른다
TR_API = '/api/bid-documents/{val:0:doc}/translation'
QA_DOCS = (f"FROM bid_documents d JOIN bid_document_versions v ON v.document_id = d.id AND v.version_no = d.current_version_no "
           f"JOIN bid_requests br ON br.id = d.bid_request_id {QA174}")
# 판에 글 칸(type text)이 하나라도 있으면 보낼 글이 있다(TranslationSegments.collect)
HAS_TEXT = "JSON_SEARCH(v.content_json, 'one', 'text', NULL, '$**.type') IS NOT NULL"
NO_TEXT = "JSON_SEARCH(v.content_json, 'one', 'text', NULL, '$**.type') IS NULL"
DOC_COLS = f"{uuid_of('d.id')} AS doc, HEX(d.id) AS hex, d.current_version_no AS cur, d.document_type AS dtype"


def translated_doc(extra='', head=''):
    """지금 판이 번역 끝인 시험 고객 문서. untouched 는 판이 번역을 시작한 뒤 고쳐지지 않았는지다"""
    return (f"SELECT {head}{DOC_COLS}, HEX(t.id) AS tid, v.updated_at <= t.started_at AS untouched "
            f"FROM bid_documents d JOIN bid_document_versions v ON v.document_id = d.id AND v.version_no = d.current_version_no "
            f"JOIN bid_document_translations t ON t.document_id = d.id AND t.version_no = d.current_version_no AND t.status = 'DONE' "
            f"JOIN bid_requests br ON br.id = d.bid_request_id {QA174} {extra} ORDER BY t.finished_at DESC LIMIT 1")


def outside_hangul(col):
    """짝이 맞는 괄호 안(원문 표기)을 빼고도 한글이 남는지(SectionBodyCheck.outsideHangul, BIZ-139). 겹친 괄호는 두 번 벗긴다"""
    s = col
    for _ in range(2):
        s = f"REGEXP_REPLACE(REGEXP_REPLACE({s}, '[(][^()]*[)]', ''), '（[^（）]*）', '')"
    return f"({s} REGEXP '[가-힣]')"


def fresh_doc(status="'DRAFT'"):
    """번역 줄이 하나도 없고 보낼 글이 있는 시험 고객 문서 가운데 본문이 가장 짧은 것"""
    return (f"SELECT {DOC_COLS} {QA_DOCS} AND d.status IN ({status}) AND {HAS_TEXT} "
            f"AND NOT EXISTS (SELECT 1 FROM bid_document_translations t WHERE t.document_id = d.id) "
            f"ORDER BY LENGTH(v.content_json) LIMIT 1")


def tr_rows(i):
    return (f"SELECT HEX(id) AS hex, version_no, status FROM bid_document_translations "
            f"WHERE document_id = UNHEX('{{val:{i}:hex}}')")


def tr_api(i):
    return f'/api/bid-documents/{{val:{i}:doc}}/translation'


def ver_api(i):
    return f'/api/bid-documents/{{val:{i}:doc}}/versions/{{val:{i}:cur}}'


# 번역 조회가 번역 중이 아닐 때까지. 6조각 문서가 2분 31초 걸렸다(12/04 상용)
TR_SETTLED = "x['status'] == 200 and (x['body'].get('current') or {}).get('status') != 'RUNNING'"
def hangul_in(expr):
    return f"any('\\uac00' <= ch <= '\\ud7a3' for ch in str({expr}))"
# 입찰 요청 관리 메뉴가 없는 관리자 시험 계정. 상용에 아직 없어 그 줄은 재료 없음으로 남는다
NO_MENU_EMAIL = 'seed.10-19.cs@example.com'
NO_MENU = f'admin:{NO_MENU_EMAIL}'
NO_MENU_DOC = (f"SELECT {DOC_COLS} {QA_DOCS} AND EXISTS (SELECT 1 FROM members a WHERE a.email = '{NO_MENU_EMAIL}' "
               f"AND a.role = 'ADMIN' AND a.admin_grade_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM admin_grade_menus gm "
               f"WHERE gm.grade_id = a.admin_grade_id AND gm.menu = 'BID_REQUESTS')) LIMIT 1")
ANY_DOC = f"SELECT {DOC_COLS} {QA_DOCS} ORDER BY d.updated_at DESC LIMIT 1"
TR_COUNT = "SELECT COUNT(*) AS n FROM bid_document_translations WHERE document_id = UNHEX('{val:0:hex}')"

P215 = {
    'IT-10-192': {
        8: dict(steps=[('sql', translated_doc()), ('api', ADMIN, 'GET', TR_API)],
                check="r[1]['status'] == 200 and r[1]['body']['current']['versionNo'] == int(r[0][0]['cur']) "
                      "and r[1]['body']['current']['status'] == 'DONE' "
                      "and r[1]['body']['current']['chunkDone'] == r[1]['body']['current']['chunkTotal']"),
    },
    'IT-10-194': {
        # 영문을 고쳐 다시 번역한 문서다. 앞 판에도 번역 끝 줄이 있어야 한다
        5: dict(steps=[('sql', translated_doc("AND EXISTS (SELECT 1 FROM bid_document_translations p WHERE p.document_id = d.id "
                                              "AND p.version_no < d.current_version_no AND p.status = 'DONE')")),
                       ('api', ADMIN, 'GET', TR_API)],
                check="r[1]['status'] == 200 and r[1]['body']['current']['versionNo'] == int(r[0][0]['cur']) "
                      "and r[1]['body']['current']['status'] == 'DONE' and r[1]['body']['previous'] is None"),
    },
    'IT-10-198': {
        2: dict(steps=[('sql', fresh_doc("'LOCKED'")), ('sql', fresh_doc("'ARCHIVED'")),
                       ('api', ADMIN, 'POST', tr_api(0), {}), ('api', ADMIN, 'POST', tr_api(1), {}),
                       ('poll', ADMIN, tr_api(0), TR_SETTLED, 1200, 15), ('poll', ADMIN, tr_api(1), TR_SETTLED, 1200, 15)],
                check="r[2]['status'] == 202 and r[3]['status'] == 202 "
                      "and r[4]['body']['current']['status'] == 'DONE' and r[5]['body']['current']['status'] == 'DONE'"),
        3: dict(steps=[('sql', f"SELECT {DOC_COLS} {QA_DOCS} AND d.status = 'LOCKED' AND {HAS_TEXT} LIMIT 1"),
                       ('sql', f"SELECT {DOC_COLS} {QA_DOCS} AND d.status = 'ARCHIVED' AND {HAS_TEXT} LIMIT 1"),
                       ('api', ADMIN, 'GET', ver_api(0)), ('api', ADMIN, 'GET', ver_api(1)),
                       ('api', ADMIN, 'POST', tr_api(0), {}), ('api', ADMIN, 'POST', tr_api(1), {}),
                       ('poll', ADMIN, tr_api(0), TR_SETTLED, 1200, 15), ('poll', ADMIN, tr_api(1), TR_SETTLED, 1200, 15),
                       ('api', ADMIN, 'GET', ver_api(0)), ('api', ADMIN, 'GET', ver_api(1))],
                need="r[6]['body']['current'] is not None and r[7]['body']['current'] is not None",
                check="r[8]['body']['contentJson'] == r[2]['body']['contentJson'] and r[9]['body']['contentJson'] == r[3]['body']['contentJson']"),
        4: dict(steps=[('sql', "SELECT * FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE() "
                               "AND CONSTRAINT_NAME = 'fk_bid_document_translations_document'")],
                check="len(r[0]) == 1 and r[0][0]['DELETE_RULE'] == 'CASCADE' and r[0][0]['REFERENCED_TABLE_NAME'] == 'bid_documents'"),
    },
    'IT-10-199': {
        1: dict(steps=[('sql', f"SELECT {DOC_COLS} {QA_DOCS} AND {NO_TEXT} LIMIT 1"),
                       ('api', ADMIN, 'POST', TR_API, {'versionNo': '{val:0:cur}'})],
                check=refused(1, 'NOTHING_TO_TRANSLATE')),
        2: dict(steps=[('sql', f"SELECT {DOC_COLS} {QA_DOCS} AND {NO_TEXT} LIMIT 1"),
                       ('api', ADMIN, 'POST', TR_API, {'versionNo': '{val:0:cur}'}),
                       ('sql', TR_COUNT + " AND version_no = {val:0:cur}")],
                need="r[1]['status'] == 409",
                check="int(r[2][0]['n']) == 0"),
        # 판 번호를 주지 않는 조회는 글 칸과 무관하다. 붙임 칸만 든 문서가 없으면 다른 시험 고객 문서로 본다
        4: dict(steps=[('sql', f"SELECT {DOC_COLS} {QA_DOCS} ORDER BY {NO_TEXT} DESC, d.updated_at DESC LIMIT 1"),
                       ('api', ADMIN, 'GET', TR_API)],
                check="r[1]['status'] == 200 and r[1]['body']['versionNo'] == int(r[0][0]['cur'])"),
    },
    'IT-10-200': {
        1: dict(steps=[('sql', fresh_doc()), ('burst', ADMIN, 'POST', TR_API, 2, {})],
                check="all(200 <= x['status'] < 300 for x in r[1])"),
        2: dict(steps=[('sql', fresh_doc()), ('burst', ADMIN, 'POST', TR_API, 2, {}), ('sql', TR_COUNT)],
                check="int(r[2][0]['n']) == 1"),
        3: dict(steps=[('sql', fresh_doc()), ('api', ADMIN, 'POST', TR_API, {}), ('sql', tr_rows(0)),
                       ('api', ADMIN, 'POST', TR_API, {}), ('sql', tr_rows(0))],
                need="r[1]['status'] == 202 and len(r[2]) == 1 and r[2][0]['status'] == 'RUNNING'",
                check="r[3]['status'] == 200 and len(r[4]) == 1 and r[4][0]['hex'] == r[2][0]['hex']"),
    },
    'IT-10-202': {
        1: dict(steps=[('sql', translated_doc(head=f"{outside_hangul('v.content_json')} AS outside_hangul, ")),
                       ('api', ADMIN, 'GET', ver_api(0))],
                check="r[1]['status'] == 200 and int(r[0][0]['outside_hangul']) == 0 and int(r[0][0]['untouched']) == 1"),
        4: dict(steps=[('sql', translated_doc("AND br.state = 'REVIEW'", head=f"{uuid_of('br.id')} AS id, ")),
                       ('api', ADMIN, 'POST', FINAL_API, {}), ('api', ADMIN, 'GET', CHECK_API)],
                wait=300,
                need="r[1]['status'] == 200 and r[2]['status'] == 200 and r[2]['body'].get('finalCheck') is not None "
                     "and any(f['fileKind'] == 'DOCUMENT_PDF' and f['documentType'] == r[0][0]['dtype'] and f.get('fileName') "
                     "for f in r[2]['body']['finalCheck']['files'])",
                check="not any(h.get('code') == 'FINAL_MARKER' and "
                      + hangul_in("h.get('quote')")
                      + " for f in r[2]['body']['finalCheck']['files'] "
                        "if f['fileKind'] == 'DOCUMENT_PDF' and f['documentType'] == r[0][0]['dtype'] for h in (f.get('hits') or []))"),
    },
    'IT-10-205': {
        1: dict(steps=[('sql', ANY_DOC), ('api', USER, 'GET', TR_API)],
                check="r[1]['status'] == 403"),
        2: dict(steps=[('sql', ANY_DOC), ('sql', TR_COUNT), ('api', USER, 'POST', TR_API, {}), ('sql', TR_COUNT)],
                check="r[2]['status'] == 403 and r[3][0]['n'] == r[1][0]['n']"),
        3: dict(steps=[('sql', NO_MENU_DOC), ('api', NO_MENU, 'GET', TR_API)],
                check="r[1]['status'] == 403"),
        4: dict(steps=[('sql', NO_MENU_DOC), ('sql', TR_COUNT), ('api', NO_MENU, 'POST', TR_API, {}), ('sql', TR_COUNT)],
                check="r[2]['status'] == 403 and r[3][0]['n'] == r[1][0]['n']"),
    },
}


ITEMS = [

dict(id='IT-10-001', flow='제안서 자동 작성', kind='정상', title='공고 유형에 맞는 성공 제안서가 있는 입찰 건의 제안서를 AI 가 작성한다',
     pre='관리자 계정, 사전 분석 COMPLETED 이고 industry_type 이 있으며 그 유형에 성공 제안서 1건 이상이 있는 공고의 입찰 건(ANALYZING, 고객 서류 접수 완료, 고객 서류 읽기가 끝나 읽음 서류가 있음, 입찰 분석의 관리자 결정이 Go, 수주 전략 승인됨), Aimbase 문서 생성 워크플로우가 도는 상태',
     steps='1. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세를 연다\n2. [상태 전환] 에서 GENERATING 을 골라 전환한다\n3. 생성이 끝날 때까지 기다린 뒤 화면을 새로고침한다\n4. 생성 문서의 [편집] 으로 본문을 연다',
     expect='1. 입찰 건 상태가 GENERATING 을 거쳐 REVIEW 가 되고 상태 이력에 GENERATING, REVIEW 두 줄이 더해진다\n'
            '2. 그 입찰 건에 입찰 문서(bid_documents) 행이 상태 DRAFT 로 생기고 현재 버전의 content_json 이 본문이 든 TipTap JSON 이다. 버전 1 은 설계 단계가 만든 빈 문서다\n'
            '3. 입찰 상세 관리 생성 문서 목록에 그 문서가 문서 유형과 상태 초안으로 보인다\n'
            '4. 제안서의 회사명, 실적, 인력, 장비가 고객이 낸 서류의 내용이고 성공 제안서 원본의 회사명이나 실적이 섞이지 않는다\n'
            '5. 제안서 구성과 서술 방식이 그 공고 유형의 성공 제안서 가이드를 따른다\n'
            '6. 제안서가 공고 사전 분석의 문서 양식과 필요 서류를 반영한다',
     judge=['서버', '서버', '가상', '합동', '합동', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={1: dict(steps=[('key', '10.b001_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-001 서버 판정'}),
                           ('poll', ADMIN, '/api/admin/bid-requests/{val:0:id}', "x['body']['state'] != 'GENERATING'", 3600, 30),
                           ('sql', f"SELECT state, JSON_LENGTH(state_history) AS hist, "
                                   f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last-1].toState')) AS prev_state, "
                                   f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].toState')) AS to_state FROM bid_requests WHERE id = {THIS_BID}")],
                    need="r[0][0]['state'] == 'ANALYZING'",
                    check="r[1]['status'] == 200 and r[3][0]['state'] == 'REVIEW' and int(r[3][0]['hist']) == int(r[0][0]['hist']) + 2 "
                          "and r[3][0]['prev_state'] == 'GENERATING' and r[3][0]['to_state'] == 'REVIEW'"),
            2: dict(steps=[('key', '10.b001_bid'),
                           ('sql', f"SELECT bd.status, JSON_UNQUOTE(JSON_EXTRACT(v.content_json, '$.type')) AS t, "
                                   f"JSON_LENGTH(v.content_json, '$.content') AS n FROM bid_documents bd "
                                   f"LEFT JOIN bid_document_versions v ON v.document_id = bd.id AND v.version_no = bd.current_version_no "
                                   f"WHERE bd.bid_request_id = {THIS_BID}")],
                    need="r[0][0]['state'] != 'ANALYZING'",
                    check="len(r[1]) > 0 and all(x['status'] == 'DRAFT' and x['t'] == 'doc' and int(x['n'] or 0) > 0 for x in r[1])")},
     issue='T1-1 은 "고객이 필요 문서를 제출하면" 자동 작성이라 하고 T1-5 는 CR-141 뒤 ANALYZING 다음 상태로 관리자가 전환한다고 해 생성이 시작되는 때가 어긋난다. Aimbase 가 만드는 최종 Word, PDF 를 어디서 받는지 T3-2, T3-3 에 없다'),

dict(id='IT-10-002', flow='제안서 자동 작성', kind='정상', title='미분류 공고의 입찰 건은 성공 제안서 자산 없이 제안서를 작성한다',
     pre='관리자 계정, 사전 분석 COMPLETED 이고 industry_type 이 NULL 인 공고의 입찰 건(ANALYZING, 입찰 분석의 관리자 결정이 Go, 수주 전략 승인됨), Aimbase 문서 생성 워크플로우가 도는 상태',
     steps='1. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세를 연다\n2. [상태 전환] 에서 GENERATING 을 골라 전환한다\n3. 생성이 끝날 때까지 기다린다',
     expect='1. 입찰 건 상태가 REVIEW 가 되고 입찰 문서 행이 상태 DRAFT 로 생긴다\n'
            '2. 문서 생성 워크플로우 입력의 successGuide 와 referenceSamples 가 비어 있다\n'
            '3. 제안서에 성공 제안서 원본의 내용이 섞이지 않는다',
     judge=['서버', '단위', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-003', flow='제안서 자동 작성', kind='예외', title='사전 분석이 COMPLETED 가 아닌 공고의 입찰 건은 제안서를 작성하지 않는다',
     pre='관리자 계정, 사전 분석이 FAILED 인 공고의 입찰 건(ANALYZING, 입찰 분석의 관리자 결정이 Go, 수주 전략 승인됨)',
     steps='1. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세를 연다\n2. [상태 전환] 에서 GENERATING 을 골라 전환한다\n3. 몇 분 기다린 뒤 그 입찰 건의 입찰 문서를 조회한다',
     expect='1. 그 입찰 건에 입찰 문서 행이 생기지 않는다\n'
            '2. 입찰 건 상태가 REVIEW 로 넘어가지 않는다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='사전 분석이 COMPLETED 가 아닐 때 GENERATING 전환을 막는지, 전환은 되고 생성만 하지 않는지 설계서가 적지 않는다'),

dict(id='IT-10-004', flow='제안서 자동 작성', kind='예외', title='제안서 생성이 실패하면 관리자에게 알린다',
     pre='관리자 계정, 문서 생성 워크플로우가 실패하도록 막은 환경, GENERATING 으로 들어가는 입찰 건 1건',
     steps='1. 그 입찰 건의 제안서 생성을 시작한다',
     expect='1. 알림 이력에 notification_type AI_WORKFLOW_FAILED 인 관리자 알림 행이 1건 더해진다',
     judge=['단위'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-005', flow='제안서 설계와 REQ', kind='정상', title='제안서 설계 저장이 절마다 매트릭스의 REQ ID 를 받고 어느 절에도 없는 REQ ID 를 돌려준다',
     pre='관리자 계정과 MCP 열쇠, Shall 이면서 플랫폼 생성인 매트릭스 줄 REQ-001, REQ-002, REQ-003 이 있는 공고의 기술 제안서 문서 1건',
     steps='1. MCP save_proposal_structure 를 그 문서 id 와 장 1개, 절 2개(절 A 는 REQ-001, 절 B 는 REQ-002)로 부른다\n2. 관리자 토큰으로 GET /admin/bid-documents/{documentId}/chapters 를 부른다\n3. 관리자 화면 /documents/{documentId}/sections 를 열어 절 A 를 고른다',
     expect='1. 저장이 받아들여지고 응답의 unassignedReqIds 에 REQ-003 만 있다\n'
            '2. 장과 절 트리 응답에서 절 A 의 requirementRefs 가 REQ-001, 절 B 의 requirementRefs 가 REQ-002 이다\n'
            '3. 우측 절 상세의 대응 REQ ID 에 REQ-001 이 보인다',
     judge=['서버', '서버', '가상'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-006', flow='제안서 설계와 REQ', kind='예외', title='매트릭스에 없는 REQ ID 를 든 제안서 설계는 전체가 저장되지 않는다',
     pre='관리자 계정과 MCP 열쇠, 매트릭스 줄 REQ-001 부터 REQ-003 이 있는 공고의 기술 제안서 문서 1건(IT-10-005 로 저장한 트리가 있음)',
     steps='1. 장과 절 트리를 조회해 적어 둔다\n2. MCP save_proposal_structure 를 절 2개(절 A 는 REQ-001, 절 B 는 REQ-999)로 부른다\n3. 장과 절 트리를 다시 조회한다',
     expect='1. 저장이 거부되고 응답에 매트릭스에 없는 ID 로 REQ-999 가 들어 있다\n'
            '2. 3단계의 장과 절 트리가 1단계와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-007', flow='제안서 설계와 REQ', kind='정상', title='매트릭스가 없는 공고의 제안서 설계는 REQ ID 검사 없이 저장된다',
     pre='관리자 계정과 MCP 열쇠, 매트릭스 줄이 없는 공고의 기술 제안서 문서 1건',
     steps='1. MCP save_proposal_structure 를 절 1개(requirementRefs 에 REQ-001)로 부른다\n2. 장과 절 트리를 조회한다',
     expect='1. 저장이 받아들여진다\n'
            '2. 장과 절 트리에 1단계에서 보낸 절이 들어 있다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-008', flow='제안서 설계와 REQ', kind='정상', title='제안서 설계, 절 작성, 절 검증 입력에 대응 REQ 의 원문, 번역, 요구 동사, 평가항목이 들어 있다',
     pre='관리자 계정과 MCP 열쇠, IT-10-005 로 절 A(REQ-001)가 저장된 기술 제안서 문서',
     steps='1. MCP get_proposal_design_input 을 그 문서 id 로 부른다\n2. MCP get_section_context 를 절 A id 로 부른다\n3. MCP get_section_verify_input 을 절 A id 로 부른다',
     expect='1. 제안서 설계 입력의 complianceMatrix 에 매트릭스 줄마다 reqId, level, text, verb, fulfillmentParty, factorId, factorTitle 이 들어 있다\n'
            '2. 절 작성 입력의 requirements 에 REQ-001 한 줄이 reqId, text, translation, verb, level, factorId, factorTitle 과 함께 들어 있다\n'
            '3. 절 검증 입력의 requirements 가 2단계의 requirements 와 같다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-009', flow='제안서 절 관리', kind='정상', title='제안서 Section 관리에서 장과 절 트리와 절 상세를 본다',
     pre='관리자 계정, 장과 절 트리와 절 본문이 저장된 제안서 문서 1건',
     steps='1. 관리자 화면 문서 편집에서 [Section 관리] 를 눌러 /documents/{documentId}/sections 를 연다\n2. 좌측 트리에서 절 하나를 고른다',
     expect='1. 좌측 트리에 장(평가 항목) 이름 아래 그 장의 절 제목이 저장된 순서대로 보인다\n'
            '2. 트리의 절마다 그 절의 상태와 잠금 여부가 보인다\n'
            '3. 우측 절 상세에 고른 절의 제목, 범위, 대응 REQ ID, 본문 블록, 검증 결과가 보인다',
     judge=['가상', '가상', '가상'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-010', flow='제안서 절 관리', kind='정상', title='절 하나만 다시 작성한다',
     pre='관리자 계정, 잠기지 않은 절이 둘 이상인 제안서 문서 1건, Aimbase 절 작성 워크플로우가 도는 상태',
     steps='1. 관리자 화면 /documents/{documentId}/sections 에서 절 A 를 고르고 본문 블록을 적어 둔다\n2. 절 B 의 본문 블록도 적어 둔다\n3. 절 A 에서 [다시 작성] 을 누르고 끝날 때까지 기다린다',
     expect='1. 절 A 의 본문 블록이 1단계와 다른 새 본문으로 바뀐다\n'
            '2. 절 B 의 본문 블록은 2단계와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-011', flow='제안서 절 관리', kind='정상', title='절 본문은 두고 검증만 다시 한다',
     pre='관리자 계정, 본문과 검증 결과가 있는 절이 있는 제안서 문서 1건, Aimbase 절 검증 워크플로우가 도는 상태',
     steps='1. 관리자 화면 /documents/{documentId}/sections 에서 그 절을 고르고 본문 블록과 검증 결과를 적어 둔다\n2. [다시 검증] 을 누르고 끝날 때까지 기다린 뒤 절 검증 결과(GET .../sections/{sectionId}/verification)를 부른다',
     expect='1. 그 절의 본문 블록이 1단계와 같다\n'
            '2. 절 검증 결과 응답이 1단계 뒤에 만든 새 검증 결과 1건이다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-012', flow='제안서 절 관리', kind='정상', title='절을 잠그고 잠금을 푼다',
     pre='관리자 계정, 잠기지 않은 절이 있는 제안서 문서 1건',
     steps='1. 관리자 화면 /documents/{documentId}/sections 에서 그 절을 고른다\n2. [잠금] 을 누른다\n3. [잠금 해제] 를 누른다',
     expect='1. 2단계 뒤 좌측 트리의 그 절에 잠금 표시가 붙는다\n'
            '2. 3단계 뒤 좌측 트리의 그 절에서 잠금 표시가 사라진다\n'
            '3. 3단계 뒤 그 절에 다시 작성 요청이 받아들여진다',
     judge=['가상', '가상', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-013', flow='제안서 절 관리', kind='예외', title='잠긴 절은 다시 작성되지 않는다',
     pre='관리자 계정, 잠긴 절이 있는 제안서 문서 1건',
     steps='1. 그 절의 본문 블록을 적어 둔다\n2. 관리자 토큰으로 POST /admin/bid-documents/{documentId}/sections/{sectionId}/regenerate 를 부른다',
     expect='1. 다시 작성 요청이 거부된다(2xx 가 아니다)\n'
            '2. 그 절의 본문 블록이 1단계와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-014', flow='생성 완료 알림', kind='정상', title='제안서 생성이 끝나면 관리자에게 완료 메일이 간다',
     pre='관리자 계정과 관리자 메일함, IT-10-001 과 같은 조건의 입찰 건(ANALYZING, 입찰 분석의 관리자 결정이 Go, 수주 전략 승인됨), Aimbase 문서 생성 워크플로우가 도는 상태',
     steps='1. 관리자 화면에서 그 입찰 건을 GENERATING 으로 전환하고 생성이 끝날 때까지 기다린다\n2. 관리자 메일함을 연다\n3. 메일의 바로가기 링크를 누른다',
     expect='1. 관리자 메일함에 문서 생성 완료 메일이 묶인 문서마다 1통씩 온다(문서가 둘이면 2통)\n'
            '2. 메일에 생성된 문서 유형과 그 입찰 건의 공고 제목이 있다\n'
            '3. 바로가기 링크를 누르면 관리자 화면에서 그 입찰 건이나 그 문서가 열린다\n'
            '4. 알림 이력에 notification_type DOCUMENT_GENERATED, success true 인 행이 그 입찰 건을 참조로 관리자 메일 주소마다 묶인 문서 수만큼 더해진다',
     judge=['합동', '합동', '합동', '서버'],
     req=['BID-DOC-002'], fc=['BID-DOC-002'], screen='', pri='High',
     probe={4: dict(steps=[('key', '10.b001_bid'),
                           ('sql', f"SELECT (SELECT COUNT(*) FROM members WHERE role = 'ADMIN') AS admins, "
                                   f"(SELECT COUNT(*) FROM bid_documents WHERE bid_request_id = {THIS_BID}) AS docs, "
                                   f"COUNT(*) AS n, COUNT(DISTINCT n.recipient_email) AS emails FROM notification_logs n "
                                   f"WHERE n.reference_id = {THIS_BID} AND n.notification_type = 'DOCUMENT_GENERATED' AND n.success = 1 "
                                   f"AND n.created_at >= (SELECT MIN(v.created_at) FROM bid_documents bd JOIN bid_document_versions v "
                                   f"ON v.document_id = bd.id AND v.version_no = bd.current_version_no WHERE bd.bid_request_id = {THIS_BID})")],
                    need="r[0][0]['state'] != 'ANALYZING'",
                    check="int(r[1][0]['admins']) > 0 and int(r[1][0]['docs']) > 0 "
                          "and int(r[1][0]['n']) == int(r[1][0]['admins']) * int(r[1][0]['docs']) "
                          "and int(r[1][0]['emails']) == int(r[1][0]['admins'])")}),

dict(id='IT-10-015', flow='문서 편집', kind='정상', title='관리자가 초안 문서를 고쳐 저장하면 새 버전이 생긴다',
     pre='관리자 계정, REVIEW 상태 입찰 건의 DRAFT 문서 1건(버전 1)',
     steps='1. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세를 열고 생성 문서의 [편집] 을 누른다\n2. 에디터에서 문단 하나를 고친다\n3. [저장] 을 누른다\n4. 변경 요약에 "문단 수정" 을 넣고 확인한다',
     expect='1. 고치기 전에는 [저장] 이 꺼져 있고 2단계에서 고치면 켜진다\n'
            '2. [저장] 을 누르면 변경 요약을 넣는 입력 칸이 있는 확인 창이 뜬다\n'
            '3. 확인 뒤 "v2 저장되었습니다" 알림이 뜬다\n'
            '4. 버전 사이드바에 v2 가 "문단 수정" 변경 요약과 함께 더해진다\n'
            '5. bid_document_versions 에 version_no 2 행이 생기고 content_json 이 고친 본문, edited_by 가 그 관리자이며 문서의 current_version_no 가 2 이다\n'
            '6. 버전 1 행의 content_json 은 고치기 전 본문 그대로이다',
     judge=['가상', '가상', '가상', '가상', '서버', '서버'],
     req=['BID-EDIT-001', 'BID-DOC-003'], fc=['BID-EDIT-001', 'BID-DOC-003'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High',
     issue='화면 소스의 문서 편집 경로는 /documents/{id}/edit 이고, 변경 요약은 창이 아닌 입력 칸, 저장 알림은 "저장되었습니다." 로 설계와 다르다(소스 기준)'),

dict(id='IT-10-016', flow='문서 편집', kind='정상', title='잠긴 문서는 읽기 전용으로 열리고 잠금 해제와 PDF 만 켜져 있다',
     pre='관리자 계정, CONFIRMED 상태 입찰 건의 LOCKED 문서 1건',
     steps='1. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세를 열고 생성 문서의 문서 편집으로 들어간다\n2. 에디터 본문을 고치려 해 본다',
     expect='1. 에디터가 읽기 전용이라 본문 글자가 바뀌지 않는다\n'
            '2. [저장] 이 꺼져 있다\n'
            '3. [확정] 이 없다\n'
            '4. [잠금 해제] 와 [PDF] 가 켜져 있다',
     judge=['가상', '가상', '가상', '가상'],
     req=['BID-EDIT-001', 'BID-EDIT-002'], fc=['BID-EDIT-001', 'BID-EDIT-002'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High',
     issue='T3-4 문서 편집 진입 조건은 BidRequest REVIEW, BidDocument DRAFT 인데 같은 절의 상태별 UI 분기는 LOCKED, ARCHIVED 화면을 적어 서로 어긋난다'),

dict(id='IT-10-017', flow='문서 편집', kind='정상', title='보관된 문서는 읽기 전용이고 PDF 만 켜져 있다',
     pre='관리자 계정, SUBMITTED 상태 입찰 건의 ARCHIVED 문서 1건',
     steps='1. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세를 열고 생성 문서의 문서 편집으로 들어간다',
     expect='1. 에디터가 읽기 전용이라 본문 글자가 바뀌지 않는다\n'
            '2. [저장] 이 꺼져 있다\n'
            '3. [확정] 과 [잠금 해제] 가 없다\n'
            '4. [PDF] 가 켜져 있다',
     judge=['가상', '가상', '가상', '가상'],
     req=['BID-EDIT-001'], fc=['BID-EDIT-001'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High'),

dict(id='IT-10-018', flow='문서 편집', kind='예외', title='잠긴 문서에 새 버전 저장 요청은 거부된다',
     pre='관리자 계정, LOCKED 문서 1건',
     steps='1. 그 문서의 버전 수를 적어 둔다\n2. 관리자 토큰으로 POST /bid-documents/{id}/versions 에 고친 본문을 실어 부른다',
     expect='1. 저장 요청이 거부된다(2xx 가 아니다)\n'
            '2. 그 문서의 버전 수와 current_version_no 가 1단계와 같다',
     judge=['서버', '서버'],
     req=['BID-EDIT-001'], fc=['BID-EDIT-001'], screen='', pri='High'),

dict(id='IT-10-019', flow='문서 편집', kind='예외', title='입찰 건이 REVIEW 가 아니면 문서 편집에 들어가지 못하고 입찰 상세로 돌아간다',
     pre='관리자 계정, GENERATING 상태 입찰 건의 DRAFT 문서 1건',
     steps='1. 관리자 화면 주소창에 그 문서의 문서 편집 주소를 넣어 연다',
     expect='1. 문서를 편집할 수 없다는 오류 안내가 뜬다\n'
            '2. 그 입찰 건의 입찰 상세 관리(/bid-requests/{id}) 화면이 열린다',
     judge=['가상', '가상'],
     req=['BID-EDIT-001'], fc=['BID-EDIT-001'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High'),

dict(id='IT-10-020', flow='문서 편집', kind='예외', title='문서를 불러오지 못하면 입찰 상세로 돌아간다',
     pre='관리자 계정, REVIEW 입찰 건의 DRAFT 문서 1건, 문서 조회 요청이 실패하도록 막은 브라우저',
     steps='1. 관리자 화면 입찰 상세 관리에서 생성 문서의 [편집] 을 누른다',
     expect='1. 문서를 불러오지 못했다는 오류 안내가 뜬다\n'
            '2. 그 입찰 건의 입찰 상세 관리(/bid-requests/{id}) 화면이 열린다',
     judge=['가상', '가상'],
     req=['BID-EDIT-001'], fc=['BID-EDIT-001'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High'),

dict(id='IT-10-021', flow='문서 편집', kind='예외', title='버전 목록을 불러오지 못하면 버전 사이드바가 빈 상태다',
     pre='관리자 계정, REVIEW 입찰 건의 DRAFT 문서 1건, 버전 목록 조회 요청만 실패하도록 막은 브라우저',
     steps='1. 관리자 화면 입찰 상세 관리에서 생성 문서의 [편집] 을 누른다',
     expect='1. 에디터에 그 문서의 현재 본문이 열린다\n'
            '2. 버전 사이드바에 버전 줄이 하나도 없다',
     judge=['가상', '가상'],
     req=['BID-EDIT-001', 'BID-DOC-003'], fc=['BID-EDIT-001', 'BID-DOC-003'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High'),

dict(id='IT-10-022', flow='문서 편집', kind='예외', title='관리자가 아니면 문서를 열거나 저장할 수 없다',
     pre='회원 계정 로그인 토큰, DRAFT 문서 1건',
     steps='1. 회원 토큰으로 GET /bid-documents/{id} 를 부른다\n2. 회원 토큰으로 POST /bid-documents/{id}/versions 에 본문을 실어 부른다',
     expect='1. 문서 조회가 403 으로 거부되고 본문이 응답에 없다\n'
            '2. 저장 요청이 403 으로 거부되고 그 문서의 버전 수가 늘지 않는다',
     judge=['서버', '서버'],
     req=['BID-EDIT-001'], fc=['BID-EDIT-001'], screen='', pri='High'),

dict(id='IT-10-023', flow='문서 잠금', kind='정상', title='관리자가 초안 문서를 확정해 잠근다',
     pre='관리자 계정, REVIEW 상태 입찰 건의 DRAFT 문서 1건',
     steps='1. 관리자 화면 입찰 상세 관리에서 그 문서의 문서 편집으로 들어간다\n2. [확정] 을 누른다\n3. 확인 창에서 확인을 누른다\n4. 입찰 상세 관리로 돌아간다',
     expect='1. 확인 창에 "확정 후 편집이 불가합니다. 확정하시겠습니까?" 가 보인다\n'
            '2. 문서 상태가 LOCKED 로 바뀐다\n'
            '3. 에디터가 읽기 전용이 되어 본문 글자가 바뀌지 않는다\n'
            '4. [확정] 자리에 [잠금 해제] 가 보인다\n'
            '5. 입찰 상세 관리 생성 문서 목록의 그 문서 상태가 잠김으로 보인다',
     judge=['가상', '서버', '가상', '가상', '가상'],
     req=['BID-EDIT-002'], fc=['BID-EDIT-002'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High',
     issue='화면 소스의 단추 이름은 [확정] 이 아닌 [잠금] 이고 확인 창이 없다(소스 기준)'),

dict(id='IT-10-024', flow='문서 잠금', kind='정상', title='관리자가 잠긴 문서의 잠금을 풀면 문서는 초안, 입찰 건은 REVIEW 로 돌아간다',
     pre='관리자 계정, CONFIRMED 상태 입찰 건의 LOCKED 문서 1건',
     steps='1. 관리자 화면 입찰 상세 관리에서 그 문서의 문서 편집으로 들어간다\n2. [잠금 해제] 를 누른다\n3. 확인 창에서 확인을 누른다',
     expect='1. [잠금 해제] 를 누르면 잠금 해제를 묻는 확인 창이 뜬다\n'
            '2. 문서 상태가 DRAFT 로 바뀐다\n'
            '3. 입찰 건 상태가 REVIEW 로 바뀌고 상태 이력에 REVIEW 한 줄이 더해진다\n'
            '4. 에디터가 편집 상태로 돌아와 [저장] 과 [확정] 이 다시 보인다',
     judge=['가상', '서버', '서버', '가상'],
     req=['BID-EDIT-002'], fc=['BID-EDIT-002'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High'),

dict(id='IT-10-025', flow='문서 잠금', kind='예외', title='이미 잠긴 문서와 보관된 문서는 다시 잠기지 않는다',
     pre='관리자 계정, LOCKED 문서 1건, ARCHIVED 문서 1건',
     steps='1. 관리자 토큰으로 LOCKED 문서에 POST /bid-documents/{id}/lock 을 부른다\n2. 관리자 토큰으로 ARCHIVED 문서에 POST /bid-documents/{id}/lock 을 부른다',
     expect='1. LOCKED 문서의 잠금 요청이 거부되고 상태가 LOCKED 그대로이다\n'
            '2. ARCHIVED 문서의 잠금 요청이 거부되고 상태가 ARCHIVED 그대로이다',
     judge=['서버', '서버'],
     req=['BID-EDIT-002'], fc=['BID-EDIT-002'], screen='', pri='High'),

dict(id='IT-10-026', flow='문서 잠금', kind='예외', title='보관된 문서는 잠금을 풀 수 없다',
     pre='관리자 계정, SUBMITTED 입찰 건의 ARCHIVED 문서 1건',
     steps='1. 관리자 토큰으로 POST /bid-documents/{id}/unlock 을 부른다',
     expect='1. 잠금 해제 요청이 거부된다(2xx 가 아니다)\n'
            '2. 문서 상태가 ARCHIVED 그대로이고 입찰 건 상태가 SUBMITTED 그대로이다',
     judge=['서버', '서버'],
     req=['BID-EDIT-002'], fc=['BID-EDIT-002'], screen='', pri='High'),

dict(id='IT-10-027', flow='문서 잠금', kind='예외', title='관리자가 아니면 문서를 잠그거나 풀 수 없다',
     pre='회원 계정 로그인 토큰, DRAFT 문서 1건과 LOCKED 문서 1건',
     steps='1. 회원 토큰으로 DRAFT 문서에 POST /bid-documents/{id}/lock 을 부른다\n2. 회원 토큰으로 LOCKED 문서에 POST /bid-documents/{id}/unlock 을 부른다',
     expect='1. 잠금 요청이 403 으로 거부되고 문서 상태가 DRAFT 그대로이다\n'
            '2. 잠금 해제 요청이 403 으로 거부되고 문서 상태가 LOCKED 그대로이다',
     judge=['서버', '서버'],
     req=['BID-EDIT-002'], fc=['BID-EDIT-002'], screen='', pri='High'),

dict(id='IT-10-028', flow='PDF 내보내기', kind='정상', title='문서를 PDF 로 내려받으면 기본 문서 서식의 Letter 용지에 표와 쪽 번호가 살아 있다',
     pre='관리자 계정, 제목, 목록, 표가 들어 있는 DRAFT 문서 1건(문서 서식이 비어 있음)',
     steps='1. 관리자 화면 입찰 상세 관리에서 그 문서의 문서 편집으로 들어간다\n2. [PDF] 를 누른다\n3. 내려받은 파일을 연다',
     expect='1. 확장자가 pdf 인 파일 하나가 내려받아진다\n'
            '2. PDF 에 에디터의 현재 본문과 같은 글이 제목, 목록 서식대로 들어 있다\n'
            '3. PDF 의 모든 쪽이 Letter(8.5 x 11인치) 크기다\n'
            '4. 에디터의 표가 PDF 에서 같은 줄 수와 칸 수의 테두리 있는 표로 나온다\n'
            '5. PDF 표의 머리 줄이 회색 바탕에 굵은 글자다\n'
            '6. 표지와 간지를 뺀 쪽마다 바닥 가운데에 "Page N of M" 이 있고 M 이 PDF 의 전체 쪽 수다',
     judge=['가상', '합동', '합동', '합동', '합동', '합동'],
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='Medium'),

dict(id='IT-10-029', flow='문서 버전', kind='정상', title='버전 이력과 이전 버전 본문을 본다',
     pre='관리자 계정, 버전이 3개 있는 DRAFT 문서 1건',
     steps='1. 관리자 화면 입찰 상세 관리에서 그 문서의 문서 편집으로 들어간다\n2. 버전 사이드바에서 버전 1 을 누른다\n3. 관리자 토큰으로 GET /bid-documents/{id}/versions 를 부른다',
     expect='1. 버전 사이드바에 버전 3줄이 있고 줄마다 버전 번호, 편집자, 편집 시각, 변경 요약이 보인다\n'
            '2. 버전 1 을 누르면 그 버전의 content_json 본문이 보인다\n'
            '3. 버전 목록 응답이 bid_document_versions 의 그 문서 행 3개와 버전 번호, 편집자, 시각, 변경 요약이 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-DOC-003'], fc=['BID-DOC-003'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='Medium',
     issue='T1-1 의 이전 버전 비교가 T3-2, T3-3, T3-4 에 없다'),

dict(id='IT-10-030', flow='문서 버전', kind='예외', title='만들어진 버전은 고치거나 지울 수 없다',
     pre='관리자 계정, 버전이 2개 있는 DRAFT 문서 1건',
     steps='1. 버전 1 행의 content_json 과 change_summary 를 적어 둔다\n2. 관리자 토큰으로 PUT, PATCH /bid-documents/{id}/versions/1 에 다른 본문을 실어 부른다\n3. 관리자 토큰으로 DELETE /bid-documents/{id}/versions/1 을 부른다',
     expect='1. 세 요청 모두 받아들여지지 않는다(2xx 가 아니다)\n'
            '2. 버전 1 행이 남아 있고 content_json 과 change_summary 가 1단계와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-003'], fc=['BID-DOC-003'], screen='', pri='Medium'),

dict(id='IT-10-031', flow='템플릿 등록', kind='정상', title='관리자가 새 템플릿을 등록한다',
     pre='관리자 계정, 쓰지 않은 템플릿 이름 하나와 TipTap JSON 본문',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 을 연다\n2. [새 템플릿 등록] 을 누른다\n3. 템플릿 이름, 문서 타입 기술 제안서, TipTap JSON 을 넣고 [저장] 을 누른다',
     expect='1. 양식 목록에 넣은 템플릿 이름이 문서 유형 기술 제안서, 버전 1, 활성 상태로 한 줄 더해진다\n'
            '2. document_templates 에 그 이름, document_type TECHNICAL_PROPOSAL, 넣은 content_json, active true 인 행이 생긴다',
     judge=['가상', '서버'],
     req=['BID-TPL-001'], fc=['BID-TPL-001'], screen='관리자 /templates', pri='High',
     issue='T1-1 입력의 태그/분류와 마크다운 본문이 T3-3 양식 등록 칸과 T3-1 문서 양식 표에 없다'),

dict(id='IT-10-032', flow='템플릿 등록', kind='정상', title='같은 문서 유형에 템플릿을 여러 개 등록한다',
     pre='관리자 계정, 기술 제안서 유형 템플릿이 1개 있는 서버',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 에서 [새 템플릿 등록] 을 누른다\n2. 다른 이름, 문서 타입 기술 제안서로 저장한다\n3. 관리자 토큰으로 GET /admin/document-templates/TECHNICAL_PROPOSAL 을 부른다',
     expect='1. 양식 목록에 기술 제안서 유형 템플릿 두 줄이 각각의 이름으로 보인다\n'
            '2. 문서 유형별 조회 응답에 두 템플릿이 모두 들어 있다',
     judge=['가상', '서버'],
     req=['BID-TPL-001'], fc=['BID-TPL-001'], screen='관리자 /templates', pri='High'),

dict(id='IT-10-033', flow='템플릿 등록', kind='예외', title='같은 이름의 템플릿은 등록되지 않는다',
     pre='관리자 계정, 이미 등록된 템플릿 1개',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 에서 [새 템플릿 등록] 을 누른다\n2. 이미 있는 템플릿과 같은 이름을 넣고 [저장] 을 누른다',
     expect='1. 양식 목록에 그 이름의 줄이 더해지지 않고 줄 수가 그대로이다\n'
            '2. document_templates 에 그 이름의 행이 하나뿐이다',
     judge=['가상', '서버'],
     req=['BID-TPL-001'], fc=['BID-TPL-001'], screen='관리자 /templates', pri='High'),

dict(id='IT-10-034', flow='템플릿 등록', kind='예외', title='관리자가 아니면 템플릿을 등록할 수 없다',
     pre='회원 계정 로그인 토큰',
     steps='1. 회원 토큰으로 POST /admin/document-templates 에 새 이름의 템플릿을 실어 부른다',
     expect='1. 요청이 403 으로 거부된다\n'
            '2. document_templates 에 그 이름의 행이 없다',
     judge=['서버', '서버'],
     req=['BID-TPL-001'], fc=['BID-TPL-001'], screen='', pri='High'),

dict(id='IT-10-035', flow='템플릿 조회', kind='정상', title='템플릿 목록과 문서 유형별 템플릿을 본다',
     pre='관리자 계정, 문서 유형이 다른 활성 템플릿 3개 이상',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 을 연다\n2. 관리자 토큰으로 GET /admin/document-templates/COVER_LETTER 를 부른다',
     expect='1. 양식 목록 줄마다 양식명, 문서 유형, 버전, 활성 상태가 보인다\n'
            '2. document_templates 의 활성 템플릿이 모두 양식 목록에 있다\n'
            '3. 문서 유형별 조회 응답에 문서 유형이 COVER_LETTER 인 템플릿만 있다',
     judge=['가상', '가상', '서버'],
     req=['BID-TPL-002'], fc=['BID-TPL-002'], screen='관리자 /templates', pri='High',
     issue='T1-1 입력의 태그 필터와 페이지 정보가 T3-2 템플릿 목록 조회와 T3-3 에 없다'),

dict(id='IT-10-036', flow='템플릿 조회', kind='정상', title='템플릿 하나의 내용을 연다',
     pre='관리자 계정, TipTap JSON 이 저장된 템플릿 1개',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 에서 그 템플릿 줄의 [편집] 을 누른다',
     expect='1. 열린 창에 그 템플릿의 양식명, 문서 유형, 저장된 TipTap JSON 이 채워져 있다',
     judge=['가상'],
     req=['BID-TPL-002'], fc=['BID-TPL-002'], screen='관리자 /templates', pri='High'),

dict(id='IT-10-037', flow='템플릿 수정', kind='정상', title='관리자가 템플릿 내용을 고친다',
     pre='관리자 계정, 활성 템플릿 1개',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 에서 그 템플릿 줄의 [편집] 을 누른다\n2. TipTap JSON 의 문구 하나를 바꾸고 [저장] 을 누른다\n3. 관리자 토큰으로 그 문서 유형의 템플릿 조회(GET /admin/document-templates/{documentType})를 부른다\n4. 다시 [편집] 을 누른다',
     expect='1. 문서 유형별 조회 응답의 그 템플릿 content_json 에 2단계에서 바꾼 문구가 들어 있다\n'
            '2. 다시 연 창의 TipTap JSON 에 2단계에서 바꾼 문구가 들어 있다',
     judge=['서버', '가상'],
     req=['BID-TPL-003'], fc=['BID-TPL-003'], screen='관리자 /templates', pri='Medium'),

dict(id='IT-10-038', flow='템플릿 수정', kind='정상', title='관리자가 템플릿을 비활성화한다',
     pre='관리자 계정, 어느 입찰 문서도 쓰지 않는 활성 템플릿 1개',
     steps='1. 관리자 화면 메뉴 [문서 템플릿] 에서 그 템플릿 줄의 [비활성화] 를 누르고 확인한다',
     expect='1. 그 템플릿 줄의 활성 상태가 비활성으로 보인다\n'
            '2. document_templates 의 그 행이 남아 있고 active 가 false 이다',
     judge=['가상', '서버'],
     req=['BID-TPL-003'], fc=['BID-TPL-003'], screen='관리자 /templates', pri='Medium'),

dict(id='IT-10-039', flow='템플릿 수정', kind='예외', title='입찰 문서가 쓰는 템플릿은 지워지지 않고 비활성화만 된다',
     pre='관리자 계정, 입찰 문서의 template_id 가 가리키는 활성 템플릿 1개',
     steps='1. 관리자 토큰으로 DELETE /admin/document-templates/{id} 를 부른다\n2. 그 템플릿 행과 그 템플릿을 쓰는 입찰 문서 행을 조회한다',
     expect='1. document_templates 의 그 행이 지워지지 않고 남아 있으며 active 가 false 이다\n'
            '2. 그 템플릿을 쓰는 입찰 문서의 template_id 가 그대로이다',
     judge=['서버', '서버'],
     req=['BID-TPL-003'], fc=['BID-TPL-003'], screen='', pri='Medium',
     issue='T3-2 의 DELETE 는 늘 비활성화라 쓰지 않는 템플릿을 지우는 길이 설계에 없다'),

dict(id='IT-10-040', flow='템플릿 수정', kind='예외', title='관리자가 아니면 템플릿을 고치거나 비활성화할 수 없다',
     pre='회원 계정 로그인 토큰, 활성 템플릿 1개',
     steps='1. 회원 토큰으로 PATCH /admin/document-templates/{id} 에 다른 내용을 실어 부른다\n2. 회원 토큰으로 DELETE /admin/document-templates/{id} 를 부른다',
     expect='1. 수정 요청이 403 으로 거부되고 그 템플릿 content_json 이 그대로이다\n'
            '2. 비활성화 요청이 403 으로 거부되고 그 템플릿 active 가 true 그대로이다',
     judge=['서버', '서버'],
     req=['BID-TPL-003'], fc=['BID-TPL-003'], screen='', pri='Medium'),

dict(id='IT-10-041', flow='고객 서류 읽기', kind='정상', title='분석 단계로 전환하면 공고별 서류와 서류함 서류를 읽어 회사 사실을 남긴다',
     pre='관리자 계정, 상태 DOCS_RECEIVED 입찰 건 1건(공고별 서류로 글자 층이 있는 실적 증명서 PDF 1개를 올림), 그 회원 공통 서류함에 만료일 없는 사업자등록증 PDF 1개와 만료일이 어제인 보험증권 PDF 1개, Aimbase 고객 서류 읽기 워크플로우가 도는 상태',
     steps='1. 관리자 화면 [입찰 요청 관리] 에서 그 입찰 건의 입찰 상세 관리를 연다\n2. 다음 상태 ANALYZING 으로 전환한다\n'
           '3. 고객 서류 읽기 영역을 본다\n4. 읽기가 끝날 때까지 기다린다\n5. 실적 증명서 줄을 누른다',
     expect='1. 3단계에서 고객 서류 읽기 영역에 실적 증명서(출처 공고별 서류)와 사업자등록증(출처 공통 서류함) 두 줄이 읽는 중으로 보인다\n'
            '2. 3단계에서 만료일이 지난 보험증권 줄은 영역에 없다\n'
            '3. 4단계 뒤 두 줄의 상태가 읽음이고 사실 수가 1 이상이다\n'
            '4. document_readings 에 두 파일의 content_sha256 줄이 status DONE 으로 있고 fact_count 가 화면의 사실 수와 같다\n'
            '5. 5단계에서 펼친 사실 목록에 실적 증명서에 적힌 사업명, 발주처, 계약 금액이 원문 값 그대로 쪽 번호와 함께 보인다',
     judge=['가상', '가상', '가상', '서버', '합동'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={4: dict(steps=[('key', '10.b041_done_bid'),
                           ('api', ADMIN, 'GET', READINGS),
                           ('sql', f"SELECT {uuid_of('dr.id')} AS id, dr.status, dr.fact_count FROM document_readings dr "
                                   f"WHERE dr.content_sha256 IN {candidate_shas(THIS_BID)}")],
                    need="r[1]['status'] == 200 and any(i['status'] == 'DONE' for i in r[1]['body']['items'])",
                    check="all(any(d['id'] == i['readingId'] and d['status'] == 'DONE' and int(d['fact_count']) == i['factCount'] "
                          "for d in r[2]) for i in r[1]['body']['items'] if i['status'] == 'DONE')")}),

dict(id='IT-10-042', flow='고객 서류 읽기', kind='정상', title='같은 내용의 서류는 한 번만 읽고 다른 입찰 건에서도 그 결과를 쓴다',
     pre='관리자 계정, IT-10-041 을 마친 회원의 두 번째 입찰 건(DOCS_RECEIVED, 서류함의 사업자등록증을 그 건의 요구 항목에 넣어 공고별 서류로 복사됨), Aimbase 고객 서류 읽기 워크플로우가 도는 상태',
     steps='1. document_readings 의 줄 수를 적어 둔다\n2. 그 입찰 건의 입찰 상세 관리에서 다음 상태 ANALYZING 으로 전환한다\n'
           '3. 고객 서류 읽기 영역을 본다\n4. document_readings 의 줄 수를 다시 센다',
     expect='1. 3단계 영역에 사업자등록증 줄이 하나만 있고 출처가 공고별 서류다\n'
            '2. 3단계에서 그 줄의 상태가 읽는 중을 거치지 않고 바로 읽음이며 사실 수가 IT-10-041 의 사업자등록증 줄과 같다\n'
            '3. 4단계 줄 수가 1단계와 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={3: dict(steps=[('key', '10.b042_server_bid'),
                           ('sql', f"SELECT COUNT(*) AS n FROM document_readings WHERE content_sha256 IN {candidate_shas(THIS_BID)}"),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-10-042 서버 판정'}),
                           ('sql', f"SELECT COUNT(*) AS n FROM document_readings WHERE content_sha256 IN {candidate_shas(THIS_BID)}")],
                    check="r[2]['status'] == 200 and int(r[3][0]['n']) == int(r[1][0]['n'])")}),

dict(id='IT-10-043', flow='고객 서류 읽기', kind='정상', title='글자 층이 없는 스캔 서류는 글자 인식으로 읽는다',
     pre='관리자 계정, 상태 DOCS_RECEIVED 입찰 건 1건(공고별 서류로 글자 층이 없는 스캔 PDF 면허증 1개를 올림), Aimbase 고객 서류 읽기 워크플로우가 도는 상태',
     steps='1. 그 입찰 건의 입찰 상세 관리에서 다음 상태 ANALYZING 으로 전환한다\n2. 읽기가 끝날 때까지 기다린다\n3. 면허증 줄을 누른다',
     expect='1. 면허증 줄의 상태가 "읽음(글자 인식)" 이다\n'
            '2. 3단계 사실 목록에 면허증의 면허 종류와 면허 번호가 스캔 원본에 적힌 값 그대로 보인다\n'
            '3. document_readings 그 줄의 vision_used 가 true 이고 facts_json 에 readMode VISION 인 사실이 있다',
     judge=['가상', '합동', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={3: dict(steps=[('sql', "SELECT HEX(id) AS hex, file_name, "
                                   "(JSON_SEARCH(facts_json, 'one', 'VISION', NULL, '$[*].readMode') IS NOT NULL) AS has_vision "
                                   "FROM document_readings WHERE status = 'DONE' AND vision_used = 1")],
                    need="len(r[0]) > 0",
                    check="all(x['has_vision'] == '1' for x in r[0])")}),

dict(id='IT-10-044', flow='고객 서류 읽기', kind='정상', title='그림, 엑셀, 워드, 한글 파일 서류도 읽는다',
     pre='관리자 계정, 상태 DOCS_RECEIVED 입찰 건 1건(공고별 서류로 인력 현황 JPG 1개, 장비 목록 XLSX 1개, 회사 소개 DOCX 1개, 회사 소개 HWP 1개를 올림), Aimbase 고객 서류 읽기 워크플로우가 도는 상태',
     steps='1. 그 입찰 건의 입찰 상세 관리에서 다음 상태 ANALYZING 으로 전환한다\n2. 읽기가 끝날 때까지 기다린다\n3. 네 줄을 하나씩 눌러 사실 목록을 본다',
     expect='1. JPG 줄의 사실 목록에 그림 속 인력 현황의 직책과 인원이 원본 값 그대로 있다\n'
            '2. XLSX 줄의 사실 목록에 장비 목록 표의 장비 종류와 수량이 원본 값 그대로 있다\n'
            '3. DOCX 줄의 사실 목록에 회사 소개의 상호와 설립일이 원본 값 그대로 있다\n'
            '4. HWP 줄의 사실 목록에 회사 소개의 상호와 설립일이 원본 값 그대로 있다',
     judge=['합동', '합동', '합동', '합동'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-045', flow='고객 서류 읽기', kind='예외', title='읽을 수 없는 형식은 읽지 않고 표시하며 문서 작성 중 전환을 막지 않는다',
     pre='관리자 계정, 상태 DOCS_RECEIVED 입찰 건 1건(공고별 서류로 옛 워드 DOC 1개와 글자 층이 있는 PDF 1개를 올림), Aimbase 고객 서류 읽기, 입찰 분석, 수주 전략 워크플로우가 도는 상태',
     steps='1. 그 입찰 건의 입찰 상세 관리에서 다음 상태 ANALYZING 으로 전환한다\n2. PDF 줄이 읽음이 될 때까지 기다린다\n'
           '3. 입찰 분석 영역이 분석 완료가 될 때까지 기다린 뒤 관리자 결정에서 Go 를 선택하고 [저장] 을 누른다\n'
           '4. 수주 전략 영역이 작성 완료가 될 때까지 기다린 뒤 평가 방식이 미상이면 미상인 채 진행을 사유와 함께 저장하고 [승인] 을 누른다\n5. 다음 상태 GENERATING 으로 전환한다',
     expect='1. 2단계에서 DOC 줄의 상태가 "읽을 수 없는 형식" 이다\n'
            '2. document_readings 의 DOC 줄이 status UNSUPPORTED, read_as NONE 이다\n'
            '3. 5단계 전환이 거부되지 않고 state 가 GENERATING 이 된다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='Medium',
     probe={2: dict(steps=[('key', '10.b045_server2_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-10-045 서버 판정'}),
                           ('sql', "SELECT status, read_as FROM document_readings WHERE content_sha256 = '{val:0:doc_sha}'")],
                    check="r[1]['status'] == 200 and len(r[2]) == 1 and r[2][0]['status'] == 'UNSUPPORTED' and r[2][0]['read_as'] == 'NONE'"),
            3: dict(steps=[('key', '10.b045_server3_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-10-045 서버 판정'}),
                           ('poll', ADMIN, ANALYSIS, "x['status'] == 200 and x['body']['analysis'] is not None "
                                                     "and x['body']['analysis']['status'] != 'RUNNING' and not x['body']['readingInProgress']", 1800, 20),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'GO', 'note': None}),
                           ('poll', ADMIN, STRATEGY, "x['status'] == 200 and x['body']['strategy'] is not None "
                                                     "and x['body']['strategy']['status'] != 'RUNNING'", 1800, 20),
                           ('api', ADMIN, 'POST', STRATEGY + '/method', {'choice': 'PROCEED_UNKNOWN', 'reason': 'IT-10-045 서버 판정'}),
                           ('api', ADMIN, 'POST', STRATEGY + '/approve', {'note': None}),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-045 서버 판정'}),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}")],
                    check="r[1]['status'] == 200 and r[3]['status'] == 200 and r[6]['status'] == 200 and r[7]['status'] == 200 "
                          "and r[8][0]['state'] == 'GENERATING'")}),

dict(id='IT-10-046', flow='고객 서류 읽기', kind='예외', title='고객 서류를 읽는 중이면 문서 작성 중으로 전환되지 않는다',
     pre='관리자 계정, 상태 ANALYZING 이고 후보 서류 한 줄이 READING 이며 상태가 바뀐 지 5분이 안 된 입찰 건(입찰 분석 회차가 없어 관리자 결정도 없음)',
     steps='1. 그 입찰 건의 입찰 상세 관리를 연다\n2. 상태 패널의 다음 상태 GENERATING 을 본다\n'
           '3. 관리자 토큰으로 POST /admin/bid-requests/{id}/transition 에 GENERATING 을 실어 부른다\n4. 그 입찰 건의 state 와 state_history 를 조회한다',
     expect='1. 2단계에서 GENERATING 전환이 눌리지 않고 "고객 서류를 읽는 중입니다" 가 보인다\n'
            '2. 3단계 응답이 409 이고 코드가 DOCUMENT_READING_IN_PROGRESS 이다\n'
            '3. 4단계에서 state 가 ANALYZING 그대로이고 state_history 에 줄이 더해지지 않았다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b046_server2_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-046 서버 판정'})],
                    check="r[1]['status'] == 409 and r[1]['body'].get('error') == 'DOCUMENT_READING_IN_PROGRESS'"),
            3: dict(steps=[('key', '10.b046_server3_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-046 서버 판정'}),
                           ('sql', f"SELECT state, JSON_LENGTH(state_history) AS hist FROM bid_requests WHERE id = {THIS_BID}")],
                    check="r[2][0]['state'] == 'ANALYZING' and r[2][0]['hist'] == r[0][0]['hist']")}),

dict(id='IT-10-047', flow='고객 서류 읽기', kind='예외', title='읽기가 워크플로우 대기 한도를 넘게 끝나지 않은 서류는 읽지 못함이 되어 전환을 막지 않는다',
     pre='관리자 계정, 상태 ANALYZING 이고 후보 서류 한 줄이 READING 이며 status_at 이 워크플로우 대기 한도(설정 app.aimbase.polling 간격과 횟수, 10/25 상용 60분)보다 오래 전이고 입찰 분석의 관리자 결정이 Go 이고 수주 전략이 승인된 입찰 건',
     steps='1. 그 입찰 건의 입찰 상세 관리를 연다\n2. 다음 상태 GENERATING 으로 전환한다',
     expect='1. 1단계에서 그 줄의 상태가 "읽지 못함" 이고 사유 "읽기 시간 초과" 가 보인다\n'
            '2. 2단계 전환이 거부되지 않고 state 가 GENERATING 이 된다',
     judge=['가상', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='Medium',
     probe={2: dict(steps=[('key', '10.b047_server_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-047 서버 판정'}),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}")],
                    check="r[1]['status'] == 200 and r[2][0]['state'] == 'GENERATING'")}),

dict(id='IT-10-048', flow='고객 서류 읽기', kind='정상', title='읽지 못한 서류를 다시 읽는다',
     pre='관리자 계정, 상태 ANALYZING 이고 후보 서류가 읽지 못함 1줄(글자 층이 있는 PDF)과 읽음 1줄인 입찰 건, Aimbase 고객 서류 읽기 워크플로우가 도는 상태',
     steps='1. 읽음 줄의 document_readings read_at 을 적어 둔다\n2. 그 입찰 건의 입찰 상세 관리 고객 서류 읽기 영역에서 [다시 읽기] 를 누른다\n3. 읽기가 끝날 때까지 기다린다',
     expect='1. 읽지 못함이던 줄이 읽는 중을 거쳐 읽음이 되고 사실 수가 1 이상이다\n'
            '2. 읽음이던 줄의 read_at 이 1단계와 같다',
     judge=['가상', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='Medium',
     probe={2: dict(steps=[('key', '10.b048_server_bid'),
                           ('sql', f"SELECT HEX(dr.id) AS hex, dr.read_at FROM document_readings dr WHERE dr.status = 'DONE' "
                                   f"AND dr.content_sha256 IN {candidate_shas(THIS_BID)} ORDER BY dr.id"),
                           ('api', ADMIN, 'POST', READINGS + '/run', {'readingIds': None}),
                           ('poll', ADMIN, READINGS, "x['status'] == 200 and not x['body']['inProgress']", 1800, 20),
                           ('sql', f"SELECT HEX(dr.id) AS hex, dr.read_at FROM document_readings dr "
                                   f"WHERE dr.content_sha256 IN {candidate_shas(THIS_BID)} ORDER BY dr.id")],
                    check="r[2]['status'] == 200 and [x for x in r[4] if x['hex'] in [y['hex'] for y in r[1]]] == r[1]")}),

dict(id='IT-10-049', flow='고객 서류 읽기', kind='예외', title='분석 단계가 아닌 입찰 건은 다시 읽기를 할 수 없다',
     pre='관리자 계정, 상태 GENERATING 이고 후보 서류에 읽지 못함 1줄이 있는 입찰 건',
     steps='1. 그 입찰 건의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 POST /admin/bid-requests/{id}/document-readings/run 을 부른다',
     expect='1. 1단계 고객 서류 읽기 영역에 [다시 읽기] 단추가 없다\n'
            '2. 2단계 응답이 409 이고 코드가 NOT_ANALYZING 이다\n'
            '3. 2단계 뒤 그 줄의 status 가 FAILED 그대로다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='Medium',
     probe={2: dict(steps=[('key', '10.b049_bid'),
            ('sql', reading_rows(THIS_BID)),
            ('api', ADMIN, 'POST', READINGS + '/run', {'readingIds': None}),
            ('sql', reading_rows(THIS_BID))],
                    check="r[2]['status'] == 409 and r[2]['body'].get('error') == 'NOT_ANALYZING'"),
            3: dict(steps=[('key', '10.b049_bid'),
            ('sql', reading_rows(THIS_BID)),
            ('api', ADMIN, 'POST', READINGS + '/run', {'readingIds': None}),
            ('sql', reading_rows(THIS_BID))],
                    check="r[3] == r[1] and all(x['status'] == 'FAILED' for x in r[3] if x['hex'] in [y['hex'] for y in r[1] if y['status'] == 'FAILED'])")}),

dict(id='IT-10-050', flow='절별 근거 서류', kind='정상', title='제안서 설계가 읽은 고객 서류를 절마다 근거 서류로 받는다',
     pre='관리자 계정과 MCP 열쇠, 고객 서류 읽기가 끝난 입찰 건의 제안서 문서(읽음 서류 A 는 요구 항목 1개에 충족 매핑된 실적 증명서, 읽음 서류 B, 읽지 못함 서류 C)',
     steps='1. MCP get_proposal_design_input 을 그 문서 id 로 부른다\n2. MCP save_proposal_structure 를 절 1 의 sourceReadingIds [A] 로 부른다\n'
           '3. 관리자 화면 /documents/{documentId}/sections 에서 절 1 을 고른다',
     expect='1. 1단계 clientDocuments 에 A, B, C 세 줄이 status DONE, DONE, FAILED 로 있다\n'
            '2. 1단계 A 줄의 fulfills 에 A 가 충족하는 요구 항목 이름이 있다\n'
            '3. 2단계 저장이 되고 응답의 unusedReadingIds 가 [B] 이다\n'
            '4. proposal_section 절 1 의 source_reading_ids 가 [A] 이다\n'
            '5. 3단계 우측 절 상세의 근거 서류에 A 의 파일 이름 꼬리표가 A 의 사실 수와 함께 보인다',
     judge=['서버', '서버', '서버', '서버', '가상'],
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='관리자 /documents/{id}/sections', pri='High',
     probe={1: dict(steps=[('key', '10.b050_doc'), mcp('get_proposal_design_input', {'documentId': '{val:0:id}'})],
                    check=f"len({mcp_json(1)}['clientDocuments']) == 3 and "
                          f"{{(d['readingId'], d['status']) for d in {mcp_json(1)}['clientDocuments']}} == "
                          "{(r[0][0]['a'], 'DONE'), (r[0][0]['b'], 'DONE'), (r[0][0]['c'], 'FAILED')}"),
            2: dict(steps=[('key', '10.b050_doc'), mcp('get_proposal_design_input', {'documentId': '{val:0:id}'})],
                    check=f"any(f['requirementTitle'] == r[0][0]['req'] for d in {mcp_json(1)}['clientDocuments'] "
                          "if d['readingId'] == r[0][0]['a'] for f in d['fulfills'])"),
            3: dict(steps=[('key', '10.b050_doc'), save_structure(['a'])],
                    check=f"not r[1]['body']['result'].get('isError') and {mcp_json(1)}['unusedReadingIds'] == [r[0][0]['b']]"),
            4: dict(steps=[('key', '10.b050_doc'), save_structure(['a']), ('sql', SECTION_SOURCES)],
                    check="len(r[2]) == 1 and loads(r[2][0]['source_reading_ids']) == [r[0][0]['a']]")}),

dict(id='IT-10-051', flow='절별 근거 서류', kind='예외', title='읽음이 아니거나 다른 입찰 건의 서류를 근거로 든 제안서 설계는 저장되지 않는다',
     pre='관리자 계정과 MCP 열쇠, IT-10-050 을 마친 제안서 문서, 다른 입찰 건의 읽음 서류 D',
     steps='1. 그 문서의 장과 절을 적어 둔다\n2. MCP save_proposal_structure 를 절 1 의 sourceReadingIds [A, C] 로 부른다\n'
           '3. MCP save_proposal_structure 를 절 1 의 sourceReadingIds [D] 로 부른다\n4. 그 문서의 장과 절을 다시 조회한다',
     expect='1. 2단계 응답이 거부이고 unknownReadingIds 가 [C] 이다\n'
            '2. 3단계 응답이 거부이고 unknownReadingIds 가 [D] 이다\n'
            '3. 4단계 장과 절이 1단계와 같다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='', pri='High',
     probe={1: dict(steps=[('key', '10.b051_doc'), save_structure(['a', 'c'])],
                    check=mcp_rejected(1, 'c')),
            2: dict(steps=[('key', '10.b051_doc'), save_structure(['d'])],
                    check=mcp_rejected(1, 'd')),
            3: dict(steps=[('key', '10.b051_doc'), ('sql', STRUCTURE), save_structure(['a', 'c']), save_structure(['d']), ('sql', STRUCTURE)],
                    check="len(r[1]) > 0 and r[4] == r[1]")}),

dict(id='IT-10-052', flow='절별 근거 서류', kind='정상', title='절 작성과 절 검증 입력에 근거 서류의 사실이 들어 있다',
     pre='관리자 계정과 MCP 열쇠, IT-10-050 으로 절 1 의 근거 서류가 [A] 인 제안서 문서',
     steps='1. MCP get_section_context 를 절 1 id 로 부른다\n2. MCP get_section_verify_input 을 절 1 id 로 부른다',
     expect='1. 1단계 sourceDocuments 에 A 한 줄이 있고 facts 수가 document_readings A 줄의 fact_count 와 같다\n'
            '2. 1단계 facts 줄마다 category, key, value, page, anchor, confidence, readMode 칸이 있다\n'
            '3. 2단계 sourceDocuments 가 1단계 sourceDocuments 와 같다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='', pri='High',
     probe={1: dict(steps=[('key', '10.b052_section'), SAVE_E_FACTS, mcp('get_section_context', {'sectionId': '{val:0:id}'}),
                           ('sql', "SELECT fact_count FROM document_readings WHERE id = UNHEX('{val:0:e_hex}')")],
                    check=f"len({mcp_json(2)}['sourceDocuments']) == 1 and {mcp_json(2)}['sourceDocuments'][0]['readingId'] == r[0][0]['e'] "
                          f"and int(r[3][0]['fact_count']) > 0 and len({mcp_json(2)}['sourceDocuments'][0]['facts']) == int(r[3][0]['fact_count'])"),
            2: dict(steps=[('key', '10.b052_section'), SAVE_E_FACTS, mcp('get_section_context', {'sectionId': '{val:0:id}'})],
                    check=f"len({mcp_json(2)}['sourceDocuments']) > 0 and "
                          f"all(d['facts'] and all({FACT_FIELDS} <= set(f) for f in d['facts']) for d in {mcp_json(2)}['sourceDocuments'])"),
            3: dict(steps=[('key', '10.b052_section'), SAVE_E_FACTS, mcp('get_section_context', {'sectionId': '{val:0:id}'}),
                           mcp('get_section_verify_input', {'sectionId': '{val:0:id}'})],
                    check=f"len({mcp_json(2)}['sourceDocuments']) > 0 and {mcp_json(3)}['sourceDocuments'] == {mcp_json(2)}['sourceDocuments']")}),

dict(id='IT-10-053', flow='절별 근거 서류', kind='정상', title='제안서 본문의 회사 사실은 근거 서류에서 오고 근거가 없으면 자리표시가 들어간다',
     pre='관리자 계정, 고객 서류 읽기가 끝난 ANALYZING 입찰 건(실적 증명서는 읽음, 인력 서류는 내지 않음, 공고 평가 항목에 수행 실적과 인력이 있음, 입찰 분석의 관리자 결정이 Go, 수주 전략 승인됨), Aimbase 제안서 워크플로우가 도는 상태',
     steps='1. 그 입찰 건의 입찰 상세 관리에서 다음 상태 GENERATING 으로 전환한다\n2. 생성이 끝날 때까지 기다린다\n'
           '3. 그 제안서의 /documents/{documentId}/sections 에서 수행 실적 절과 인력 절을 차례로 고른다',
     expect='1. 수행 실적 절의 근거 서류에 실적 증명서가 걸려 있다\n'
            '2. 수행 실적 절 본문의 사업명, 발주처, 계약 금액이 실적 증명서 사실 목록의 값과 같다\n'
            '3. 인력 절 본문에 지어낸 인원이나 자격 대신 "[Client data required:" 로 시작하는 자리표시가 있다\n'
            '4. 인력 절 검증 결과의 지어낸 말 목록에 자리표시가 들어 있지 않다',
     judge=['가상', '합동', '합동', '합동'],
     req=['BID-DOC-005', 'BID-DOC-001'], fc=['BID-DOC-005', 'BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-054', flow='고객 서류 읽기', kind='예외', title='관리자가 아니면 고객 서류 읽기 결과를 보거나 다시 읽힐 수 없고 서명 없는 서류 내려받기는 막힌다',
     pre='회원 계정 로그인 토큰, 읽음 줄이 있는 ANALYZING 입찰 건',
     steps='1. 회원 토큰으로 GET /admin/bid-requests/{id}/document-readings 를 부른다\n2. 회원 토큰으로 POST /admin/bid-requests/{id}/document-readings/run 을 부른다\n'
           '3. X-API-Key 머리글과 sig 없이 GET /mcp/document-readings/{readingId}/download 를 부른다',
     expect='1. 1단계 응답이 403 이다\n'
            '2. 2단계 응답이 403 이고 document_readings 줄들의 status 가 부르기 전과 같다\n'
            '3. 3단계 응답이 401 이고 본문이 비어 있다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-004'], fc=['BID-DOC-004'], screen='', pri='High',
     probe={1: dict(steps=[('key', '10.b041_done_bid'),
                           ('api', USER, 'GET', '/api/admin/bid-requests/{val:0:id}/document-readings')],
                    check="r[1]['status'] == 403"),
            2: dict(steps=[('key', '10.b041_done_bid'),
                           ('sql', reading_rows(THIS_BID)),
                           ('api', USER, 'POST', '/api/admin/bid-requests/{val:0:id}/document-readings/run', {'readingIds': None}),
                           ('sql', reading_rows(THIS_BID))],
                    check="r[2]['status'] == 403 and r[3] == r[1]"),
            3: dict(steps=[('key', '10.b054_reading'),
                           ('api', 'guest', 'GET', '/api/mcp/document-readings/{val:0:id}/download')],
                    check="r[1]['status'] == 401 and not r[1]['body']")}),

dict(id='IT-10-055', flow='입찰 분석', kind='정상', title='고객 서류를 다 읽으면 입찰 분석이 돌아 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정이 차례로 채워진다',
     pre='관리자 계정, 공고 분석이 COMPLETED 인 공고의 상태 DOCS_RECEIVED 입찰 건 1건(공고별 서류로 글자 층이 있는 실적 증명서 PDF 1개를 올림), 그 공고 NAICS 의 미 연방 계약이 federal_contracts 에 있음, Aimbase 고객 서류 읽기와 입찰 분석 워크플로우가 도는 상태',
     steps='1. 관리자 화면 [입찰 요청 관리] 에서 그 입찰 건의 입찰 상세 관리를 열고 다음 상태 ANALYZING 으로 전환한다\n'
           '2. 고객 서류 읽기 영역의 실적 증명서 줄이 읽음이 될 때까지 기다리며 입찰 분석 영역을 본다\n'
           '3. 입찰 분석 영역 머리가 분석 완료가 될 때까지 기다린다\n'
           '4. 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정 탭을 차례로 연다',
     expect='1. 2단계에서 서류를 읽는 동안 입찰 분석 영역에 "고객 서류를 다 읽으면 입찰 분석을 시작합니다" 가 보인다\n'
            '2. 실적 증명서 줄이 읽음이 된 뒤 bid_analyses 에 그 입찰 건의 status RUNNING 줄이 1줄 생긴다\n'
            '3. 3단계 뒤 그 줄의 status 가 DONE 이고 report_json, capture_plan_json, decision_json, finished_at 이 모두 채워져 있다\n'
            '4. 3단계 뒤 머리에 Pwin(%)과 판정(Strong Go, 조건부 Go, Weak, No-Go 가운데 하나)과 판정 이유가 보인다\n'
            '5. 종합 분석 리포트 탭의 사업명, 발주처, 마감이 그 공고의 값과 같고 발주 이력 표에 그 공고 NAICS 의 미 연방 계약이 계약번호와 수주사로 들어 있다\n'
            '6. 캡처플랜 탭에 양식 1장부터 5장까지가 차례로 있고 2장 이슈 정리에 핵심이슈 순위 표가 있다\n'
            '7. Bid/No-Bid 결정 탭의 스코어카드에 자사와 경쟁사마다 일곱 팩터(고객 관계, 솔루션 적합도, 경쟁 환경, 가격 경쟁력, 과거 실적, 참여 인력, 환경 요인)의 점수와 근거, 가중 점수가 있다\n'
            '8. 종합 분석 리포트의 자사 실적(사업명, 발주처)이 실적 증명서의 값이고 다른 회사의 실적이 섞이지 않는다',
     judge=['가상', '서버', '서버', '가상', '합동', '합동', '합동', '합동'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b055_server_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-10-055 서버 판정'}),
                           ('poll', ADMIN, ANALYSIS, "x['status'] != 200 or x['body']['analysis'] is not None", 1800, 20),
                           ('sql', reading_rows(THIS_BID)),
                           ('sql', analysis_rows())],
                    need="r[1]['status'] == 200 and len(r[3]) > 0 and all(x['status'] == 'DONE' for x in r[3])",
                    check="len(r[4]) == 1 and r[4][0]['status'] == 'RUNNING' and r[4][0]['started_at'] >= max(x['read_at'] for x in r[3])"),
            3: dict(steps=[('key', '10.b055_server_bid'),
                           ('poll', ADMIN, ANALYSIS, NOT_RUNNING, 3600, 30),
                           ('sql', analysis_rows())],
                    need="len(r[2]) > 0 and r[2][-1]['workflow_run_id']",
                    check="r[2][-1]['status'] == 'DONE' and int(r[2][-1]['has_report']) == 1 and int(r[2][-1]['has_plan']) == 1 "
                          "and int(r[2][-1]['has_decision']) == 1 and r[2][-1]['finished_at'] is not None")}),

dict(id='IT-10-056', flow='입찰 분석', kind='정상', title='읽을 서류가 없는 입찰 건은 분석 단계로 전환하자마자 입찰 분석이 시작된다',
     pre='관리자 계정, 공고에 필수 서류 칸이 없어 공고별 서류도 만료되지 않은 서류함 서류도 없이 DOCS_RECEIVED 가 된 입찰 건, Aimbase 입찰 분석 워크플로우가 도는 상태',
     steps='1. 관리자 화면에서 그 입찰 건의 입찰 상세 관리를 연다\n2. 다음 상태 ANALYZING 으로 전환한다\n3. 입찰 분석 영역을 본다',
     expect='1. 1단계에서 입찰 상세 관리에 입찰 분석 영역이 없다\n'
            '2. 2단계 직후 bid_analyses 에 그 입찰 건의 status RUNNING 줄이 1줄 있고 started_at 이 전환 시각이다\n'
            '3. 3단계에서 입찰 분석 영역 머리가 분석 중이고 [다시 분석] 과 관리자 결정 [저장] 이 꺼져 있다',
     judge=['가상', '서버', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b056_server_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-10-056 서버 판정'}),
                           ('sql', last_entered_gap())],
                    need=f"len(r[2]) != 1 or {ran(2)}",
                    check="r[1]['status'] == 200 and len(r[2]) == 1 and r[2][0]['status'] == 'RUNNING' and abs(int(r[2][0]['gap_us'])) < 5000000")}),

dict(id='IT-10-057', flow='입찰 분석', kind='정상', title='다른 입찰 건이 같은 내용의 서류를 읽어 끝나도 그 건의 입찰 분석이 시작된다',
     pre='관리자 계정, 같은 회원의 상태 ANALYZING 입찰 건 A 와 DOCS_RECEIVED 입찰 건 B(둘 다 같은 내용의 실적 증명서 PDF 를 공고별 서류로 올림), A 의 그 서류를 읽는 중',
     steps='1. B 를 다음 상태 ANALYZING 으로 전환한다\n2. A 의 읽기 회차가 끝날 때까지 기다린다\n3. A 와 B 의 입찰 상세 관리에서 입찰 분석 영역을 본다',
     expect='1. 1단계 직후 B 의 bid_analyses 줄이 없다\n'
            '2. 2단계 뒤 A 와 B 에 bid_analyses status RUNNING 줄이 각 1줄 생긴다\n'
            '3. 3단계에서 두 건의 입찰 분석 영역 머리가 분석 중이다',
     judge=['서버', '서버', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={1: dict(steps=[('key', '10.b057_server'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-10-057 서버 판정 A'}),
                           ('api', ADMIN, 'POST', bid_api('b', '/transition'), {'toState': 'ANALYZING', 'notes': 'IT-10-057 서버 판정 B'}),
                           ('sql', "SELECT status FROM document_readings WHERE content_sha256 = '{val:0:sha}'"),
                           ('sql', analysis_rows(bid_of('b_hex')))],
                    need="r[1]['status'] == 200 and len(r[3]) == 1 and r[3][0]['status'] == 'READING'",
                    check="r[2]['status'] == 200 and len(r[4]) == 0"),
            2: dict(steps=[('key', '10.b057_server'),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}"),
                           ('poll', ADMIN, ANALYSIS, "x['status'] != 200 or x['body']['analysis'] is not None", 1800, 20),
                           ('poll', ADMIN, bid_api('b', '/bid-analysis'), "x['status'] != 200 or x['body']['analysis'] is not None", 120, 10),
                           ('sql', "SELECT status FROM document_readings WHERE content_sha256 = '{val:0:sha}'"),
                           ('sql', analysis_rows()),
                           ('sql', analysis_rows(bid_of('b_hex')))],
                    need="r[1][0]['state'] == 'ANALYZING' and len(r[4]) == 1 and r[4][0]['status'] == 'DONE'",
                    check="len(r[5]) == 1 and r[5][0]['status'] == 'RUNNING' and len(r[6]) == 1 and r[6][0]['status'] == 'RUNNING'")}),

dict(id='IT-10-058', flow='입찰 분석', kind='정상', title='입찰 분석 회차가 이미 있는 건은 서류를 다시 읽어도 입찰 분석이 자동으로 다시 돌지 않는다',
     pre='관리자 계정, 상태 ANALYZING 이고 입찰 분석이 분석 완료이며 후보 서류에 읽지 못함 1줄이 있는 입찰 건',
     steps='1. 그 입찰 건의 입찰 상세 관리에서 고객 서류 읽기 영역의 [다시 읽기] 를 누른다\n2. 그 줄을 다시 읽어 끝날 때까지 기다린다\n3. 입찰 분석 영역을 본다',
     expect='1. 2단계 뒤 bid_analyses 의 그 입찰 건 줄 수가 1단계 전과 같다\n'
            '2. 3단계에서 머리가 분석 완료 그대로이고 [다시 분석] 이 살아 있다',
     judge=['서버', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={1: dict(steps=[('key', '10.b058_server_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', READINGS + '/run', {'readingIds': None}),
                           ('poll', ADMIN, READINGS, "x['status'] == 200 and not x['body']['inProgress']", 1800, 20),
                           wait(60),
                           ('sql', analysis_rows())],
                    check="r[2]['status'] == 200 and len(r[5]) == len(r[1])")}),

dict(id='IT-10-059', flow='입찰 분석', kind='정상', title='조사한 값마다 확신도와 출처가 붙고 웹 자료가 필요한 칸은 미상으로 확인 필요에 오른다',
     pre='관리자 계정, 입찰 분석이 분석 완료인 ANALYZING 입찰 건',
     steps='1. 입찰 분석 영역의 종합 분석 리포트 탭을 연다\n2. 발주처 칸과 발주 이력 표를 본다\n3. 확인 필요 목록을 본다',
     expect='1. 1단계에서 근거 값마다 확정, 추정, 미상 가운데 하나의 확신도 꼬리표와 출처가 함께 보인다\n'
            '2. report_json, capture_plan_json, decision_json 의 근거 값마다 confidence 가 CONFIRMED, ESTIMATED, UNKNOWN 가운데 하나이고 source 가 비어 있지 않다\n'
            '3. 세 산출물에서 source 가 "웹 자료 미사용" 인 근거 값은 모두 confidence 가 UNKNOWN 이다\n'
            '4. 3단계 확인 필요 목록에 source 가 "웹 자료 미사용" 인 칸마다 그 칸을 묻는 줄이 있다\n'
            '5. 3단계 확인 필요 목록이 고객에게 물을 것과 관리자가 볼 것 두 묶음으로 나뉘어 있고 줄마다 질문과 이유가 있다\n'
            '6. 리포트의 고객 회사 사실은 출처가 고객 회사 칸, 고객 서류 사실, 참가 자격 답 가운데 하나이고 참가 자격 답에서 온 값의 출처에 고객이 스스로 답한 것이라는 말이 있다',
     judge=['가상', '서버', '서버', '합동', '가상', '합동'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='참가 자격 답에서 온 값을 고객이 스스로 답한 것으로 표시하는 문구가 설계서(T3-4)에 없다',
     probe={2: dict(steps=[('key', '10.b055_server_bid'), ('sql', LATEST)],
                    need="len(r[1]) == 1 and r[1][0]['status'] == 'DONE' and r[1][0]['workflow_run_id']",
                    check="(lambda E: len(E) > 0 and all(e.get('confidence') in ('CONFIRMED', 'ESTIMATED', 'UNKNOWN') "
                          "and str(e.get('source') or '').strip() != '' for e in E))"
                          f"([e for c in {OUTPUTS} for e in {evidences('loads(r[1][0][c])')}])"),
            3: dict(steps=[('key', '10.b055_server_bid'), ('sql', LATEST)],
                    need="len(r[1]) == 1 and r[1][0]['status'] == 'DONE' and r[1][0]['workflow_run_id']",
                    check=f"all(e.get('confidence') == 'UNKNOWN' for c in {OUTPUTS} for e in {evidences('loads(r[1][0][c])')} "
                          f"if e.get('source') == {NO_WEB!r})")}),

dict(id='IT-10-060', flow='입찰 분석', kind='정상', title='Pwin, 판정, 강점과 약점, 핵심이슈 순위는 서버가 점수로 계산한 값이다',
     pre='관리자 계정, 입찰 분석이 분석 완료인 ANALYZING 입찰 건, system_settings BID_PWIN_WEIGHTS 와 BID_PWIN_THRESHOLDS 가 초기값',
     steps='1. 입찰 분석 영역 머리와 Bid/No-Bid 결정 탭의 스코어카드를 본다\n2. 캡처플랜 탭의 핵심이슈 순위 표를 본다\n'
           '3. 관리자 토큰으로 GET /admin/bid-requests/{id}/bid-analysis 를 부른다',
     expect='1. 3단계 응답의 pwinPercent 가 scorecard 의 OUR_COMPANY 일곱 팩터 점수에 초기 가중치를 곱해 더하고 5 로 나눈 값(소수 첫째 자리)과 같다\n'
            '2. 3단계 응답의 qualification 에 resolvable false 가 없으면 aiVerdict 가 pwinPercent 70 이상 STRONG_GO, 50 이상 CONDITIONAL_GO, 30 이상 WEAK, 그 아래 NO_GO 와 맞다\n'
            '3. 3단계 응답의 strengths 와 weaknesses 가 BCC 테마마다 자사 점수에서 경쟁사 최고점을 뺀 값이 +1 이상인 테마, -1 이하인 테마와 같다\n'
            '4. 3단계 응답의 issueRanking 이 묶은 이슈마다 속한 관련자 이슈의 영향력 x 중요도를 합한 값의 높은 순이다\n'
            '5. 1단계 머리의 Pwin 과 판정이 3단계 응답의 pwinPercent, aiVerdict 와 같다\n'
            '6. 2단계 순위 표의 차례가 3단계 응답의 issueRanking 과 같다\n'
            '7. 해결할 수 없는 자격 미달이 한 줄이라도 있으면 Pwin 이 70 이상이어도 판정이 NO_GO 이고 판정 이유에 그 항목이 있다',
     judge=['서버', '서버', '서버', '서버', '가상', '가상', '단위'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={1: dict(steps=[('key', '10.b060_server_bid')] + saved_all(), need=SAVED,
                    check=f"(lambda o: abs(float({A4}['pwinPercent']) - int(sum(o[f]['score'] * w for f, w in {PWIN_WEIGHTS!r}.items()) * 2 + 0.5) / 10) < 0.001)"
                          f"([s['scores'] for s in {A4}['decision']['scorecard'] if s['company'] == 'OUR_COMPANY'][0])"),
            2: dict(steps=[('key', '10.b060_server_bid')] + saved_all(),
                    need=SAVED + f" and not any(q.get('resolvable') is False for q in {A4}['decision'].get('qualification') or [])",
                    check=f"{A4}['aiVerdict'] == (lambda p: 'STRONG_GO' if p >= 70 else 'CONDITIONAL_GO' if p >= 50 else 'WEAK' if p >= 30 "
                          f"else 'NO_GO')(float({A4}['pwinPercent']))"),
            3: dict(steps=[('key', '10.b060_server_bid')] + saved_all(), need=SAVED,
                    check=f"(lambda b: (lambda d: sorted(x['theme'] for x in {A4}['strengths']) == sorted(t for t in b['themes'] if d(t) >= 1) "
                          f"and sorted(x['theme'] for x in {A4}['weaknesses']) == sorted(t for t in b['themes'] if d(t) <= -1))"
                          "(lambda t: b['scores']['OUR_COMPANY'][t] - max(v[t] for k, v in b['scores'].items() if k != 'OUR_COMPANY')))"
                          f"({A4}['report']['competitors']['bcc'])"),
            4: dict(steps=[('key', '10.b060_server_bid')] + saved_all(), need=SAVED,
                    check=f"(lambda c: (lambda s: [(x['issue'], x['score']) for x in {A4}['issueRanking']] == "
                          "sorted([(g['issue'], sum(s[i] for i in g['memberIssues'])) for g in c['groupedIssues']], key=lambda y: -y[1]))"
                          "({i['id']: i['influence'] * i['importance'] for i in c['stakeholderIssues']}))"
                          f"({A4}['capturePlan']['issues'])")}),

dict(id='IT-10-061', flow='입찰 분석', kind='정상', title='Pwin 가중치를 바꾸면 다음 계산부터 맞고 이미 계산한 회차는 그대로다',
     pre='관리자 계정, 입찰 분석이 분석 완료인 ANALYZING 입찰 건(읽는 중인 서류 없음), system_settings BID_PWIN_WEIGHTS 가 초기값',
     steps='1. 그 회차의 pwin_percent 를 적어 둔다\n'
           '2. system_settings 의 BID_PWIN_WEIGHTS 를 합 100 인 다른 값(CUSTOMER_RELATION:40,SOLUTION_FIT:10,COMPETITION:10,PRICE:10,PAST_PERFORMANCE:10,PERSONNEL:10,ENVIRONMENT:10)으로 바꾼다\n'
           '3. 입찰 분석 영역의 [다시 분석] 으로 신규 회차를 돌려 분석 완료가 될 때까지 기다린다\n'
           '4. BID_PWIN_WEIGHTS 를 초기값으로 되돌린다',
     expect='1. 3단계 뒤 앞 회차의 pwin_percent 가 1단계에 적은 값 그대로다\n'
            '2. 신규 회차의 pwin_percent 가 2단계에서 바꾼 가중치로 계산한 값이다\n'
            '3. BID_PWIN_WEIGHTS 의 합이 100 이 아니거나 팩터가 빠지면 초기 가중치로 계산하고 경고 로그가 1줄 남는다',
     judge=['단위', '단위', '단위'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='', pri='High'),

dict(id='IT-10-062', flow='입찰 분석', kind='정상', title='다시 분석하면 신규 회차가 지금 분석이 되고 앞 회차의 결정은 이어지지 않는다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 Go 인 ANALYZING 입찰 건(읽는 중인 서류 없음), Aimbase 입찰 분석 워크플로우가 도는 상태',
     steps='1. 입찰 분석 영역의 [다시 분석] 을 누른다\n2. 확인 창에서 확인을 누른다\n3. 분석 완료가 될 때까지 기다린다\n'
           '4. 관리자 토큰으로 POST /admin/bid-requests/{id}/transition 에 GENERATING 을 실어 부른다',
     expect='1. 1단계에서 "다시 분석하면 지금 결정은 이어지지 않습니다" 확인 창이 뜬다\n'
            '2. 2단계 뒤 bid_analyses 에 그 입찰 건 줄이 하나 늘고 늘어난 줄이 status RUNNING, admin_decision 빈 값, started_by 그 관리자다\n'
            '3. 3단계 뒤 머리의 관리자 결정이 비어 있고 상태 패널의 GENERATING 전환이 막혀 있다\n'
            '4. 4단계 응답이 409 이고 코드가 BID_DECISION_REQUIRED 이며 state 가 ANALYZING 그대로다',
     judge=['가상', '서버', '가상', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006', 'BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b062_server_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', RERUN),
                           ('sql', analysis_rows()),
                           ('sql', ADMIN_ID)],
                    need=f"len(r[3]) <= len(r[1]) or {ran(3)}",
                    check="r[2]['status'] == 200 and len(r[3]) == len(r[1]) + 1 and r[3][-1]['status'] == 'RUNNING' "
                          "and r[3][-1]['admin_decision'] is None and r[3][-1]['started_by'] == r[4][0]['hex']"),
            4: dict(steps=[('key', '10.b062_server_bid'),
                           ('poll', ADMIN, ANALYSIS, NOT_RUNNING, 1800, 20),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-062 서버 판정'}),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}")],
                    need="len(r[2]) >= 2",
                    check=refused(3, 'BID_DECISION_REQUIRED') + " and r[4][0]['state'] == 'ANALYZING'")}),

dict(id='IT-10-063', flow='입찰 분석 도구', kind='정상', title='get_bid_analysis_input 은 단계마다 정해진 자료를 돌려보낸다',
     pre='서버 열쇠(MCP_API_KEY)를 아는 호출자, 입찰 분석이 분석 완료인 ANALYZING 입찰 건(그 공고번호의 정정 공고 1건, 같은 기관 공고 21건 이상, 값이 300자를 넘는 고객 서류 사실 1개 이상)',
     steps='1. POST /mcp 에 tools/call 본문(name get_bid_analysis_input, bidRequestId 그 건, analysisId 그 회차, step REPORT)을 보낸다\n'
           '2. 같은 본문을 step CAPTURE_PLAN 으로 보낸다\n3. 같은 본문을 step DECISION 으로 보낸다',
     expect='1. 1단계 결과에 같은 공고번호의 다른 공고 1건과 같은 기관 최근 공고 20건이 있다\n'
            '2. 1단계 결과의 고객 서류 사실 값이 모두 300자 이하다\n'
            '3. 2단계 결과에 그 회차의 종합 분석 리포트가 있다\n'
            '4. 3단계 결과에 그 회차의 종합 분석 리포트와 캡처플랜, BID_PWIN_WEIGHTS 의 가중치가 있다',
     judge=['서버', '서버', '서버', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='', pri='High',
     probe={1: dict(steps=[('key', '10.b063_bid'),
                           mcp('get_bid_analysis_input', {'bidRequestId': '{val:0:id}', 'analysisId': '{val:0:analysis}', 'step': 'REPORT'})],
                    check=f"len({mcp_json(1)}['sameSolicitationNotices']) == 1 and len({mcp_json(1)}['agencyRecentNotices']) == 20"),
            2: dict(steps=[('key', '10.b063_bid'),
                           mcp('get_bid_analysis_input', {'bidRequestId': '{val:0:id}', 'analysisId': '{val:0:analysis}', 'step': 'REPORT'}),
                           ('sql', f"SELECT dr.facts_json FROM document_readings dr WHERE dr.status = 'DONE' AND dr.content_sha256 IN {candidate_shas(THIS_BID)}")],
                    need="any(len(str(f['value'])) > 300 for x in r[2] for f in loads(x['facts_json']))",
                    check=f"len([f for d in {mcp_json(1)}['clientDocuments'] for f in d.get('facts') or []]) > 0 and "
                          f"all(len(str(f['value'])) <= 300 for d in {mcp_json(1)}['clientDocuments'] for f in d.get('facts') or [])"),
            3: dict(steps=[('key', '10.b063_bid'),
                           mcp('get_bid_analysis_input', {'bidRequestId': '{val:0:id}', 'analysisId': '{val:0:analysis}', 'step': 'CAPTURE_PLAN'}),
                           ('sql', LATEST)],
                    check=f"{mcp_json(1)}['report'] is not None and {mcp_json(1)}['report'] == loads(r[2][0]['report_json'])"),
            4: dict(steps=[('key', '10.b063_bid'),
                           mcp('get_bid_analysis_input', {'bidRequestId': '{val:0:id}', 'analysisId': '{val:0:analysis}', 'step': 'DECISION'}),
                           ('sql', LATEST),
                           ('sql', "SELECT setting_value FROM system_settings WHERE setting_key = 'BID_PWIN_WEIGHTS'")],
                    check=f"{mcp_json(1)}['report'] is not None and all({mcp_json(1)}['report'][k] == loads(r[2][0]['report_json']).get(k) "
                          f"for k in {mcp_json(1)}['report']) and {mcp_json(1)}['capturePlan'] == loads(r[2][0]['capture_plan_json']) "
                          f"and {mcp_json(1)}['pwinPolicy']['weights'] == "
                          "{p.split(':')[0]: int(p.split(':')[1]) for p in r[3][0]['setting_value'].split(',')}")}),

dict(id='IT-10-064', flow='입찰 분석 도구', kind='정상', title='search_award_history 는 미 연방 계약과 낙찰 공고를 합쳐 출처를 달아 찾는다',
     pre='서버 열쇠(MCP_API_KEY)를 아는 호출자, federal_contracts 와 낙찰 공고에 모두 있는 NAICS 코드 하나(합쳐 51건 이상)',
     steps='1. POST /mcp 에 tools/call 본문(name search_award_history, naicsCodes 그 코드)을 보낸다\n2. 같은 본문에 limit 100 을 실어 보낸다',
     expect='1. 1단계 결과 줄마다 source 가 FEDERAL_CONTRACT 나 SAM_AWARD_NOTICE 이고 두 값이 모두 나온다\n'
            '2. 1단계 결과가 20줄이다\n'
            '3. 1단계 결과 줄에 원본 JSON 칸이 없다\n'
            '4. 2단계 결과가 50줄이다',
     judge=['서버', '서버', '서버', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='', pri='High',
     probe={1: dict(steps=[('key', '10.b064_naics'), mcp('search_award_history', {'naicsCodes': ['{val:0:naics}']})],
                    check=f"set(x['source'] for x in {mcp_json(1)}['rows']) == {{'FEDERAL_CONTRACT', 'SAM_AWARD_NOTICE'}}"),
            2: dict(steps=[('key', '10.b064_naics'), mcp('search_award_history', {'naicsCodes': ['{val:0:naics}']})],
                    check=f"len({mcp_json(1)}['rows']) == 20"),
            3: dict(steps=[('key', '10.b064_naics'), mcp('search_award_history', {'naicsCodes': ['{val:0:naics}']})],
                    check=f"len({mcp_json(1)}['rows']) > 0 and all('rawJson' not in x and 'raw_json' not in x for x in {mcp_json(1)}['rows'])"),
            4: dict(steps=[('key', '10.b064_naics'), mcp('search_award_history', {'naicsCodes': ['{val:0:naics}'], 'limit': 100})],
                    check=f"len({mcp_json(1)}['rows']) == 50")}),

dict(id='IT-10-065', flow='입찰 분석', kind='예외', title='분석 중이 워크플로우 대기 한도를 넘으면 분석 실패 "분석 시간 초과" 가 된다',
     pre='관리자 계정, 상태 ANALYZING 이고 입찰 분석 회차가 RUNNING 이며 started_at 이 워크플로우 대기 한도(설정 app.aimbase.polling 간격과 횟수, 10/25 상용 60분)보다 오래 전인 입찰 건',
     steps='1. 그 입찰 건의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 GET /admin/bid-requests/{id}/bid-analysis 를 부른다\n'
           '3. 입찰 분석 영역의 [다시 분석] 을 누르고 확인한다',
     expect='1. 1단계 입찰 분석 영역 머리가 분석 실패이고 사유 "분석 시간 초과" 가 보이며 [다시 분석] 이 살아 있다\n'
            '2. 2단계 응답의 analysis.status 가 FAILED 이고 failureReason 이 "분석 시간 초과" 다\n'
            '3. 3단계 뒤 bid_analyses 에 그 입찰 건의 status RUNNING 줄이 하나 늘어 있다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b065_server2_bid'), ('api', ADMIN, 'GET', ANALYSIS)],
                    check="r[1]['status'] == 200 and r[1]['body']['analysis']['status'] == 'FAILED' "
                          "and r[1]['body']['analysis']['failureReason'] == '분석 시간 초과'"),
            3: dict(steps=[('key', '10.b065_server3_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', RERUN),
                           ('sql', analysis_rows())],
                    need=f"len(r[3]) <= len(r[1]) or {ran(3)}",
                    check="r[2]['status'] == 200 and len(r[3]) == len(r[1]) + 1 and r[3][-1]['status'] == 'RUNNING'")}),

dict(id='IT-10-066', flow='입찰 분석', kind='예외', title='Bid/No-Bid 결정을 저장하지 못하고 끝난 입찰 분석은 분석 실패가 되고 앞 단계 탭은 남는다',
     pre='관리자 계정, 입찰 분석 워크플로우가 종합 분석 리포트와 캡처플랜만 저장하고 끝난 ANALYZING 입찰 건',
     steps='1. 워크플로우가 끝난 뒤 그 입찰 건의 입찰 상세 관리를 연다\n2. 종합 분석 리포트와 캡처플랜, Bid/No-Bid 결정 탭을 차례로 연다',
     expect='1. 그 회차의 status 가 FAILED 이고 failure_reason 이 "Bid/No-Bid 결정이 저장되지 않음" 이다\n'
            '2. 1단계 머리가 분석 실패이고 사유 "Bid/No-Bid 결정이 저장되지 않음" 이 보인다\n'
            '3. 2단계에서 종합 분석 리포트와 캡처플랜 탭에 저장된 내용이 보이고 Bid/No-Bid 결정 탭에는 스코어카드가 없다',
     judge=['단위', '가상', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-067', flow='입찰 분석', kind='예외', title='분석 중이거나 서류를 읽는 중이면 다시 분석이 막히고 분석 중이면 결정 저장도 막힌다',
     pre='관리자 계정, 입찰 분석 회차가 RUNNING(대기 한도 안)인 ANALYZING 입찰 건 A, 입찰 분석이 분석 완료이고 후보 서류 한 줄이 READING 인 ANALYZING 입찰 건 B',
     steps='1. A 의 입찰 상세 관리를 열어 입찰 분석 영역을 본다\n'
           '2. 관리자 토큰으로 A 에 POST /admin/bid-requests/{id}/bid-analysis/run 을 부른다\n'
           '3. 관리자 토큰으로 A 에 POST /admin/bid-requests/{id}/bid-analysis/decision 에 GO 를 실어 부른다\n'
           '4. B 의 입찰 상세 관리를 열어 입찰 분석 영역을 본다\n'
           '5. 관리자 토큰으로 B 에 POST /admin/bid-requests/{id}/bid-analysis/run 을 부른다',
     expect='1. 1단계에서 [다시 분석] 과 관리자 결정 [저장] 이 꺼져 있다\n'
            '2. 2단계 응답이 409 BID_ANALYSIS_NOT_ALLOWED 이고 사유가 ANALYSIS_RUNNING 이다\n'
            '3. 3단계 응답이 409 BID_ANALYSIS_NOT_ALLOWED 이고 A 의 bid_analyses 줄 수와 admin_decision 이 부르기 전과 같다\n'
            '4. 4단계에서 [다시 분석] 이 꺼져 있다\n'
            '5. 5단계 응답이 409 BID_ANALYSIS_NOT_ALLOWED 이고 사유가 READING_IN_PROGRESS 다',
     judge=['가상', '서버', '서버', '가상', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006', 'BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b067_a_bid'), ('api', ADMIN, 'POST', RERUN)],
                    check=refused(1, 'BID_ANALYSIS_NOT_ALLOWED', 'ANALYSIS_RUNNING')),
            3: dict(steps=[('key', '10.b067_a_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'GO', 'note': None}),
                           ('sql', analysis_rows())],
                    check=refused(2, 'BID_ANALYSIS_NOT_ALLOWED') + " and r[3] == r[1]"),
            5: dict(steps=[('key', '10.b067_b_bid'), ('api', ADMIN, 'POST', RERUN)],
                    check=refused(1, 'BID_ANALYSIS_NOT_ALLOWED', 'READING_IN_PROGRESS'))}),

dict(id='IT-10-068', flow='입찰 분석', kind='예외', title='분석 단계가 아닌 입찰 건은 다시 분석과 관리자 결정을 할 수 없다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 Go 인 채 GENERATING 으로 전환된 입찰 건',
     steps='1. 그 입찰 건의 입찰 상세 관리를 연다\n'
           '2. 관리자 토큰으로 POST /admin/bid-requests/{id}/bid-analysis/run 을 부른다\n'
           '3. 관리자 토큰으로 POST /admin/bid-requests/{id}/bid-analysis/decision 에 NO_GO 와 사유를 실어 부른다',
     expect='1. 1단계 입찰 분석 영역에 Pwin, 판정, 관리자 결정 Go 가 보이고 [다시 분석] 과 관리자 결정 폼이 없다\n'
            '2. 2단계 응답이 409 BID_ANALYSIS_NOT_ALLOWED 이고 사유가 NOT_ANALYZING 이다\n'
            '3. 3단계 응답이 409 BID_ANALYSIS_NOT_ALLOWED 이고 admin_decision 이 GO 그대로다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006', 'BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b068_bid'), ('api', ADMIN, 'POST', RERUN)],
                    check=refused(1, 'BID_ANALYSIS_NOT_ALLOWED', 'NOT_ANALYZING')),
            3: dict(steps=[('key', '10.b068_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': 'IT-10-068 서버 판정'}),
                           ('sql', analysis_rows())],
                    check=refused(1, 'BID_ANALYSIS_NOT_ALLOWED') + " and len(r[2]) > 0 and r[2][-1]['admin_decision'] == 'GO'")}),

dict(id='IT-10-069', flow='입찰 분석 도구', kind='예외', title='입찰 분석 저장과 낙찰 이력 찾기는 틀린 호출을 거부한다',
     pre='서버 열쇠(MCP_API_KEY)를 아는 호출자, 입찰 분석이 분석 완료인 입찰 건 A 의 회차, 회차가 RUNNING 이고 아무것도 저장하지 않은 입찰 건 B 의 회차',
     steps='1. POST /mcp 에 tools/call 본문(name save_bid_analysis, A 회차, part REPORT, 꼴이 맞는 본문)을 보낸다\n'
           '2. 같은 도구에 B 회차, part CAPTURE_PLAN 을 보낸다\n'
           '3. 같은 도구에 B 회차, part REPORT 이고 eligibility 첫 줄 evidence 에 confidence 가 없는 본문을 보낸다\n'
           '4. POST /mcp 에 tools/call 본문(name search_award_history, 인자 없음)을 보낸다',
     expect='1. 1단계 결과가 오류이고 A 회차의 report_json 이 부르기 전과 같다\n'
            '2. 2단계 결과가 오류이고 B 회차의 capture_plan_json 이 비어 있다\n'
            '3. 3단계 결과가 오류이고 틀린 곳 eligibility[0].evidence.confidence 가 담겨 있으며 B 회차의 report_json 이 비어 있다\n'
            '4. 4단계 결과가 오류다',
     judge=['서버', '서버', '서버', '서버'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='', pri='High',
     probe={1: dict(steps=[('key', '10.b069_a'), ('sql', analysis_rows()), save_analysis('REPORT', REPORT_BODY), ('sql', analysis_rows())],
                    check=f"{mcp_error(2)} and r[1][-1]['report_md5'] is not None and r[3][-1]['report_md5'] == r[1][-1]['report_md5']"),
            2: dict(steps=[('key', '10.b069_b'), save_analysis('CAPTURE_PLAN', CAPTURE_BODY), ('sql', analysis_rows())],
                    check=f"{mcp_error(1)} and int(r[2][-1]['has_plan']) == 0"),
            3: dict(steps=[('key', '10.b069_b'), save_analysis('REPORT', BAD_REPORT_BODY), ('sql', analysis_rows())],
                    check=f"{mcp_error(1)} and 'eligibility[0].evidence.confidence' in {mcp_out(1)} and int(r[2][-1]['has_report']) == 0"),
            4: dict(steps=[mcp('search_award_history', {})],
                    check=mcp_error(0))}),

dict(id='IT-10-070', flow='입찰 분석', kind='예외', title='관리자가 아니면 입찰 분석을 보거나 다시 분석하거나 결정할 수 없고 고객 화면에 입찰 분석이 없다',
     pre='회원 계정 로그인 토큰, 그 회원의 입찰 분석이 분석 완료인 ANALYZING 입찰 건',
     steps='1. 회원 토큰으로 GET /admin/bid-requests/{id}/bid-analysis 를 부른다\n'
           '2. 회원 토큰으로 POST /admin/bid-requests/{id}/bid-analysis/run 을 부른다\n'
           '3. 회원 토큰으로 POST /admin/bid-requests/{id}/bid-analysis/decision 에 GO 를 실어 부른다\n'
           '4. 회원 토큰으로 PATCH /bid-requests/{id}/state 에 CLOSED 를 실어 부른다\n'
           '5. 회원 토큰으로 GET /bid-requests/{id} 를 부른다\n'
           '6. 고객 화면에서 그 입찰 건의 입찰 상세를 연다',
     expect='1. 1단계 응답이 403 이다\n'
            '2. 2단계 응답이 403 이고 bid_analyses 의 그 입찰 건 줄 수가 부르기 전과 같다\n'
            '3. 3단계 응답이 403 이고 admin_decision 이 부르기 전과 같다\n'
            '4. 4단계 응답이 403 이고 코드가 CUSTOMER_TRANSITION_NOT_ALLOWED 이며 state 가 ANALYZING 그대로다\n'
            '5. 5단계 응답에 Pwin, 판정, 관리자 결정 칸이 없다\n'
            '6. 6단계 입찰 상세에 입찰 분석, Pwin, 판정, Bid/No-Bid 결정이 어디에도 없다',
     judge=['서버', '서버', '서버', '서버', '서버', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006', 'BID-DOC-007'], screen='고객 /bid-requests/{id}', pri='High',
     probe={1: dict(steps=[('key', '10.b070_bid'), ('api', USER, 'GET', ANALYSIS)],
                    check="r[1]['status'] == 403"),
            2: dict(steps=[('key', '10.b070_bid'), ('sql', analysis_rows()), ('api', USER, 'POST', RERUN), ('sql', analysis_rows())],
                    check="r[2]['status'] == 403 and len(r[3]) == len(r[1])"),
            3: dict(steps=[('key', '10.b070_bid'), ('sql', analysis_rows()),
                           ('api', USER, 'POST', DECISION, {'decision': 'GO', 'note': None}), ('sql', analysis_rows())],
                    check="r[2]['status'] == 403 and [x['admin_decision'] for x in r[3]] == [x['admin_decision'] for x in r[1]]"),
            4: dict(steps=[('key', '10.b070_bid'),
                           ('api', USER, 'PATCH', '/api/bid-requests/{val:0:id}/state', {'toState': 'CLOSED', 'notes': 'IT-10-070 서버 판정'}),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}")],
                    check="r[1]['status'] == 403 and r[1]['body'].get('error') == 'CUSTOMER_TRANSITION_NOT_ALLOWED' and r[2][0]['state'] == 'ANALYZING'"),
            5: dict(steps=[('key', '10.b070_bid'), ('api', USER, 'GET', '/api/bid-requests/{val:0:id}')],
                    check="r[1]['status'] == 200 and all(k not in str(r[1]['body']) for k in "
                          "('pwin', 'Pwin', 'aiVerdict', 'verdict', 'adminDecision', 'bidAnalysis', 'decidedBy'))")}),

dict(id='IT-10-071', flow='Bid/No-Bid 결정', kind='정상', title='Go 로 정하면 정한 사람과 시각이 남고 문서 작성 중으로 전환된다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 없는 ANALYZING 입찰 건(읽는 중인 서류 없음), Aimbase 제안서 워크플로우가 도는 상태',
     steps='1. 관리자 화면 [입찰 요청 관리] 에서 그 입찰 건의 입찰 상세 관리를 연다\n'
           '2. 상태 패널의 GENERATING 전환을 본다\n'
           '3. 입찰 분석 영역 관리자 결정에서 Go 를 선택하고 [저장] 을 누른다\n'
           '4. 상태 패널에서 GENERATING 으로 전환한다\n'
           '5. 화면을 새로고침한다',
     expect='1. 2단계에서 GENERATING 전환이 막혀 있고 "Bid/No-Bid 결정을 Go 나 조건부 Go 로 정해야 문서 작성으로 넘어갑니다" 가 보인다\n'
            '2. 3단계 뒤 머리에 관리자 결정 Go, 정한 관리자 이름, 저장 시각이 보이고 GENERATING 전환이 풀린다\n'
            '3. bid_analyses 지금 회차의 admin_decision 이 GO, decided_by 가 그 관리자, decided_at 이 저장 시각이다\n'
            '4. 4단계 뒤 state 가 GENERATING 이고 state_history 에 ANALYZING 에서 GENERATING 으로의 줄이 더해진다\n'
            '5. 5단계 뒤 입찰 분석 영역에 관리자 결정 Go 와 정한 관리자 이름이 그대로 보이고 관리자 결정 폼과 [다시 분석] 이 없다\n'
            '6. 3단계 결정 저장으로 notification_logs 에 줄이 생기지 않는다',
     judge=['합동', '합동', '서버', '서버', '가상', '서버'],
     req=['BID-DOC-007'], fc=['BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={3: dict(steps=[('key', '10.b071_server_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'GO', 'note': None}),
                           ('sql', analysis_rows()),
                           ('sql', ADMIN_ID)],
                    check="r[1]['status'] == 200 and r[2][-1]['admin_decision'] == 'GO' and r[2][-1]['decided_by'] == r[3][0]['hex'] "
                          "and r[2][-1]['decided_at'][:19] == r[1]['body']['analysis']['decidedAt'].replace('T', ' ')[:19]"),
            4: dict(steps=[('key', '10.b071_server_bid'),
                           ('sql', analysis_rows()),
                           ('sql', LAST_STEP),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-071 서버 판정'}),
                           ('sql', LAST_STEP)],
                    need="len(r[1]) > 0 and r[1][-1]['admin_decision'] == 'GO' and r[2][0]['state'] == 'ANALYZING'",
                    check="r[3]['status'] == 200 and r[4][0]['state'] == 'GENERATING' and int(r[4][0]['hist']) == int(r[2][0]['hist']) + 1 "
                          "and r[4][0]['from_state'] == 'ANALYZING' and r[4][0]['to_state'] == 'GENERATING'"),
            6: dict(steps=[('key', '10.b071_server6_bid'),
                           ('sql', notification_count('email')),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'GO', 'note': None}),
                           wait(15),
                           ('sql', notification_count('email'))],
                    check="r[2]['status'] == 200 and r[4][0]['n'] == r[1][0]['n']")}),

dict(id='IT-10-072', flow='Bid/No-Bid 결정', kind='정상', title='조건부 Go 로 조건을 기재해 정하면 문서 작성 중으로 전환된다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 없는 ANALYZING 입찰 건(읽는 중인 서류 없음)',
     steps='1. 관리자 결정에서 조건부 Go 를 선택하고 조건 "참여 인력 이력서를 고객에게 받는 조건" 을 기재해 [저장] 을 누른다\n'
           '2. 상태 패널에서 GENERATING 으로 전환한다',
     expect='1. 1단계 뒤 머리에 관리자 결정 조건부 Go 와 조건 "참여 인력 이력서를 고객에게 받는 조건" 이 보인다\n'
            '2. 지금 회차의 admin_decision 이 CONDITIONAL_GO 이고 admin_note 가 기재한 조건이다\n'
            '3. 2단계 전환이 거부되지 않고 state 가 GENERATING 이 된다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-007'], fc=['BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b072_server_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'CONDITIONAL_GO', 'note': '참여 인력 이력서를 고객에게 받는 조건'}),
                           ('sql', analysis_rows())],
                    check="r[1]['status'] == 200 and r[2][-1]['admin_decision'] == 'CONDITIONAL_GO' "
                          "and r[2][-1]['admin_note'] == '참여 인력 이력서를 고객에게 받는 조건'"),
            3: dict(steps=[('key', '10.b072_server_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-072 서버 판정'}),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}")],
                    need="len(r[1]) > 0 and r[1][-1]['admin_decision'] == 'CONDITIONAL_GO'",
                    check="r[2]['status'] == 200 and r[3][0]['state'] == 'GENERATING'")}),

dict(id='IT-10-073', flow='Bid/No-Bid 결정', kind='정상', title='No-Go 로 정하면 문서 작성 중은 막히고 종료해도 고객에게 알리지 않는다',
     pre='관리자 계정, 입찰 분석이 분석 완료인 ANALYZING 입찰 건, 그 고객의 메일 주소',
     steps='1. 관리자 결정에서 No-Go 를 선택하고 사유 "자격 미달" 을 기재해 [저장] 을 누른다\n'
           '2. 관리자 토큰으로 POST /admin/bid-requests/{id}/transition 에 GENERATING 을 실어 부른다\n'
           '3. 상태 패널에서 CLOSED 로 전환한다\n'
           '4. 입찰 상세 관리를 새로고침한다\n'
           '5. 관리자 토큰으로 GET /admin/bid-requests/{id}/document-readings 를 부른다',
     expect='1. 1단계 뒤 머리에 No-Go 와 사유 "자격 미달" 이 보이고 GENERATING 전환이 막혀 있다\n'
            '2. 2단계 응답이 409 이고 코드가 BID_DECISION_REQUIRED 다\n'
            '3. 3단계 뒤 state 가 CLOSED 이고 closed_at 이 채워지며 state_history 에 ANALYZING 에서 CLOSED 로의 줄이 더해진다\n'
            '4. 3단계 전환으로 notification_logs 에 그 고객 주소의 줄이 생기지 않는다\n'
            '5. 4단계에서 고객 서류 읽기 영역과 입찰 분석 영역이 그대로 보이고 [다시 읽기], [다시 분석], 관리자 결정 폼이 없다\n'
            '6. 5단계 응답의 readingStarted 가 true 다',
     judge=['가상', '서버', '서버', '서버', '가상', '서버'],
     req=['BID-DOC-007'], fc=['BID-DOC-007', 'BID-DOC-004'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b073_server2_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': '자격 미달'}),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-073 서버 판정'})],
                    check="r[1]['status'] == 200 and " + refused(2, 'BID_DECISION_REQUIRED')),
            3: dict(steps=[('key', '10.b073_server3_bid'),
                           ('sql', LAST_STEP),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': '자격 미달'}),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'CLOSED', 'notes': 'IT-10-073 서버 판정'}),
                           ('sql', CLOSE_STEP)],
                    need="r[1][0]['state'] == 'ANALYZING'",
                    check="r[2]['status'] == 200 and r[3]['status'] == 200 and r[4][0]['state'] == 'CLOSED' and r[4][0]['closed_at'] is not None "
                          "and int(r[4][0]['hist']) == int(r[1][0]['hist']) + 1 and r[4][0]['from_state'] == 'ANALYZING' "
                          "and r[4][0]['to_state'] == 'CLOSED'"),
            4: dict(steps=[('key', '10.b073_server4_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': '자격 미달'}),
                           ('sql', "SELECT COUNT(*) AS n FROM notification_logs WHERE recipient_email = '{val:0:email}'"),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'CLOSED', 'notes': 'IT-10-073 서버 판정'}),
                           wait(15),
                           ('sql', "SELECT COUNT(*) AS n FROM notification_logs WHERE recipient_email = '{val:0:email}'")],
                    check="r[1]['status'] == 200 and r[3]['status'] == 200 and r[5][0]['n'] == r[2][0]['n']"),
            6: dict(steps=[('key', '10.b073_server3_bid'),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}"),
                           ('api', ADMIN, 'GET', READINGS)],
                    need="r[1][0]['state'] == 'CLOSED'",
                    check="r[2]['status'] == 200 and r[2]['body']['readingStarted'] is True")}),

dict(id='IT-10-074', flow='Bid/No-Bid 결정', kind='정상', title='입찰 분석이 실패했거나 회차가 없는 건도 결정을 기록할 수 있다',
     pre='관리자 계정, 입찰 분석이 분석 실패인 ANALYZING 입찰 건 A, CR-170 배포 전에 분석 단계에 들어가 입찰 분석 회차가 없고 읽는 중인 서류도 없는 ANALYZING 입찰 건 B',
     steps='1. A 의 입찰 분석 영역 관리자 결정에서 Go 를 선택하고 [저장] 을 누른다\n'
           '2. B 의 입찰 상세 관리를 연다\n'
           '3. B 의 관리자 결정에서 Go 를 선택하고 [저장] 을 누른다',
     expect='1. 1단계 뒤 A 의 지금 회차 status 가 FAILED 그대로이고 admin_decision 이 GO 다\n'
            '2. 2단계에서 B 의 입찰 분석 영역에 "입찰 분석이 없습니다" 가 보이고 [다시 분석] 과 관리자 결정 [저장] 이 살아 있다\n'
            '3. 3단계 뒤 B 에 bid_analyses 줄이 1줄 생기고 status 가 DECISION_ONLY, admin_decision 이 GO 다\n'
            '4. 3단계 뒤 B 의 머리가 결정만이고 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정 탭이 없다',
     judge=['서버', '가상', '서버', '가상'],
     req=['BID-DOC-007'], fc=['BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={1: dict(steps=[('key', '10.b074_a_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'GO', 'note': None}),
                           ('sql', analysis_rows())],
                    check="r[1]['status'] == 200 and r[2][-1]['status'] == 'FAILED' and r[2][-1]['admin_decision'] == 'GO'"),
            3: dict(steps=[('key', '10.b074_b_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'GO', 'note': None}),
                           ('sql', analysis_rows())],
                    need="len(r[1]) == 0",
                    check="r[2]['status'] == 200 and len(r[3]) == 1 and r[3][0]['status'] == 'DECISION_ONLY' and r[3][0]['admin_decision'] == 'GO'")}),

dict(id='IT-10-075', flow='Bid/No-Bid 결정', kind='정상', title='결정을 다시 정하면 덮어쓰고 정한 시각이 바뀐다',
     pre='관리자 계정, 관리자 결정이 Go 인 ANALYZING 입찰 건(분석 중 아님)',
     steps='1. 관리자 결정에서 No-Go 를 선택하고 사유 "가격 경쟁력 부족" 을 기재해 [저장] 을 누른다\n'
           '2. 관리자 토큰으로 GET /admin/bid-requests/{id}/bid-analysis 를 부른다',
     expect='1. 1단계 뒤 머리의 관리자 결정이 No-Go 와 사유 "가격 경쟁력 부족" 으로 바뀐다\n'
            '2. 2단계 응답의 adminDecision 이 NO_GO, adminNote 가 "가격 경쟁력 부족" 이고 decidedAt 이 Go 로 정한 시각보다 뒤다\n'
            '3. 1단계 뒤 bid_analyses 의 그 입찰 건 줄 수가 1단계 전과 같다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-007'], fc=['BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b075_server2_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': '가격 경쟁력 부족'}),
                           ('api', ADMIN, 'GET', ANALYSIS)],
                    check="r[1]['status'] == 200 and r[2]['body']['analysis']['adminDecision'] == 'NO_GO' "
                          "and r[2]['body']['analysis']['adminNote'] == '가격 경쟁력 부족' "
                          "and r[2]['body']['analysis']['decidedAt'].replace('T', ' ') > r[0][0]['go_at']"),
            3: dict(steps=[('key', '10.b075_server3_bid'),
                           ('sql', analysis_rows()),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': '가격 경쟁력 부족'}),
                           ('sql', analysis_rows())],
                    check="r[2]['status'] == 200 and len(r[3]) == len(r[1])")}),

dict(id='IT-10-076', flow='Bid/No-Bid 결정', kind='예외', title='결정을 선택하지 않거나 조건부 Go 의 조건, No-Go 의 사유가 비면 결정이 저장되지 않는다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 없는 ANALYZING 입찰 건',
     steps='1. 관리자 결정에서 아무것도 선택하지 않고 [저장] 을 누른다\n'
           '2. 조건부 Go 를 선택하고 조건을 비운 채 [저장] 을 누른다\n'
           '3. No-Go 를 선택하고 사유를 비운 채 [저장] 을 누른다\n'
           '4. 관리자 토큰으로 POST /admin/bid-requests/{id}/bid-analysis/decision 에 CONDITIONAL_GO 와 빈 note 를 실어 부른다\n'
           '5. 같은 요청에 NO_GO 와 빈 note 를 실어 부른다',
     expect='1. 1단계에서 "결정을 선택하세요" 가 보이고 요청이 가지 않는다\n'
            '2. 2단계에서 저장 버튼 아래 "조건을 기재하세요" 가 보이고 요청이 가지 않는다\n'
            '3. 3단계에서 "사유를 기재하세요" 가 보이고 요청이 가지 않는다\n'
            '4. 4단계 응답이 400 이고 코드가 DECISION_NOTE_REQUIRED 다\n'
            '5. 5단계 응답이 400 이고 코드가 DECISION_NOTE_REQUIRED 이며 admin_decision 이 빈 값 그대로다',
     judge=['가상', '가상', '가상', '서버', '서버'],
     req=['BID-DOC-007'], fc=['BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={4: dict(steps=[('key', '10.b076_server_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'CONDITIONAL_GO', 'note': ''})],
                    check="r[1]['status'] == 400 and r[1]['body'].get('error') == 'DECISION_NOTE_REQUIRED'"),
            5: dict(steps=[('key', '10.b076_server_bid'),
                           ('api', ADMIN, 'POST', DECISION, {'decision': 'NO_GO', 'note': ''}),
                           ('sql', analysis_rows())],
                    check="r[1]['status'] == 400 and r[1]['body'].get('error') == 'DECISION_NOTE_REQUIRED' "
                          "and len(r[2]) > 0 and r[2][-1]['admin_decision'] is None")}),

dict(id='IT-10-077', flow='Bid/No-Bid 결정', kind='예외', title='관리자 결정이 없으면 문서 작성 중으로 전환되지 않는다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 없는 ANALYZING 입찰 건(읽는 중인 서류 없음)',
     steps='1. 그 입찰 건의 입찰 상세 관리에서 상태 패널의 GENERATING 전환을 본다\n'
           '2. 관리자 토큰으로 POST /admin/bid-requests/{id}/transition 에 GENERATING 을 실어 부른다\n'
           '3. 그 입찰 건의 state 와 state_history 를 조회한다',
     expect='1. 1단계에서 GENERATING 전환이 막혀 있고 "Bid/No-Bid 결정을 Go 나 조건부 Go 로 정해야 문서 작성으로 넘어갑니다" 가 보인다\n'
            '2. 2단계 응답이 409 이고 코드가 BID_DECISION_REQUIRED 다\n'
            '3. 3단계에서 state 가 ANALYZING 그대로이고 state_history 줄 수가 늘지 않았다',
     judge=['가상', '서버', '서버'],
     req=['BID-DOC-007'], fc=['BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '10.b077_server_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-077 서버 판정'})],
                    check=refused(1, 'BID_DECISION_REQUIRED')),
            3: dict(steps=[('key', '10.b077_server_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-10-077 서버 판정'}),
                           ('sql', LAST_STEP)],
                    check="r[2][0]['state'] == 'ANALYZING' and int(r[2][0]['hist']) == int(r[0][0]['hist'])")}),

dict(id='IT-10-078', flow='제안서 자동 작성', kind='정상', title='AI 문서 작성에서 커버레터는 1쪽 제출 편지로 쓰고 요구사항은 기술 제안서에만 걸린다',
     pre='관리자 계정, IT-10-001 로 문서 작성이 끝나 REVIEW 가 된 입찰 건(매트릭스 대상 줄이 있고 문서 구성이 없는 옛 공고, 평가 항목 구조에 문서 종류와 커버레터 요구 여부가 없음)',
     steps='1. 관리자 토큰으로 GET /admin/bid-documents/{커버레터 문서 id}/chapters 를 부르고, 그 입찰 건의 입찰 문서(bid_documents) 행을 조회한다\n'
           '2. 그 입찰 건의 요구사항 충족 기록(requirement_fulfillment_maps)을 조회한다\n'
           '3. 관리자 토큰으로 GET /admin/bid-documents/{기술 제안서 문서 id}/coverage 를 부른다\n'
           '4. 관리자 화면 문서 편집에서 커버레터 본문을 연다',
     expect='1. 커버레터의 장과 절이 장 1개, 절 1개이고 그 절의 requirementRefs 가 비어 있다\n'
            '2. 충족 기록 가운데 커버레터 문서의 것이 0건이다\n'
            '3. 기술 제안서 커버리지의 targetCount 가 그 공고 매트릭스의 대상(Shall, 플랫폼 생성) 줄 수와 같다\n'
            '4. 기술 제안서 커버리지의 missing 가운데 unmapped 가 true 인 줄이 0건이다\n'
            '5. 커버레터 본문이 1쪽을 넘지 않는 제출 편지이고 평가 항목별 장이 없다\n'
            '6. 그 입찰 건의 입찰 문서가 커버레터와 기술 제안서 2건이다',
     judge=['서버', '서버', '서버', '서버', '합동', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}/documents/{docId}', pri='High'),

dict(id='IT-10-079', flow='제안서 설계와 REQ', kind='정상', title='커버레터의 제안서 설계 입력에는 평가 항목과 매트릭스가 없고 기술 제안서에는 있다',
     pre='관리자 계정과 MCP 열쇠, 평가 항목 트리와 매트릭스 줄이 있는 공고의 입찰 건에 커버레터 문서와 기술 제안서 문서가 1건씩',
     steps='1. MCP get_proposal_design_input 을 커버레터 문서 id 로 부른다\n2. MCP get_proposal_design_input 을 기술 제안서 문서 id 로 부른다',
     expect='1. 1단계 응답의 evaluatedDocument 가 false 이고 factorTree, priceItems 가 null, complianceMatrix 가 빈 배열이다\n'
            '2. 2단계 응답의 evaluatedDocument 가 true 이고 complianceMatrix 줄 수가 그 공고 매트릭스 줄 수와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-080', flow='제안서 설계와 REQ', kind='예외', title='커버레터 설계에 대응 REQ ID 가 있으면 전체가 저장되지 않는다',
     pre='관리자 계정과 MCP 열쇠, 매트릭스 줄 REQ-001 부터 REQ-003 이 있는 공고의 커버레터 문서 1건',
     steps='1. 장과 절 트리를 조회해 적어 둔다\n2. MCP save_proposal_structure 를 그 커버레터 문서 id 와 장 1개, 절 1개(requirementRefs 에 REQ-001)로 부른다\n3. 장과 절 트리를 다시 조회한다',
     expect='1. 저장이 거부되고 오류 문구에 "평가받지 않는 문서" 와 REQ-001 이 들어 있다\n'
            '2. 3단계의 장과 절 트리가 1단계와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-081', flow='제안서 설계와 REQ', kind='정상', title='커버레터 설계는 대응 REQ ID 없이 저장되고 어느 절에도 없는 REQ 를 돌려주지 않는다',
     pre='관리자 계정과 MCP 열쇠, 매트릭스 줄 REQ-001 부터 REQ-003 이 있는 공고의 커버레터 문서 1건',
     steps='1. MCP save_proposal_structure 를 그 커버레터 문서 id 와 장 1개, 절 1개(requirementRefs 없음)로 부른다\n2. 장과 절 트리를 조회한다',
     expect='1. 저장이 받아들여지고 응답의 unassignedReqIds 가 빈 배열이다\n'
            '2. 장과 절 트리가 장 1개, 절 1개다',
     judge=['서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-082', flow='제안서 자동 작성', kind='정상', title='AI 문서 작성이 공고가 요구하는 문서 구성대로 문서를 만들고 문서마다 자기 평가 항목의 요구사항만 센다',
     pre='관리자 계정, IT-10-001 로 문서 작성이 끝나 REVIEW 가 된 입찰 건(IT-09-046 으로 문서 구성이 기술 제안서, 과거 수행 실적, 가격 요약이고 커버레터 요구가 없는 공고)',
     steps='1. 그 입찰 건의 입찰 문서(bid_documents) 행을 조회한다\n'
           '2. 관리자 토큰으로 문서마다 GET /admin/bid-documents/{documentId}/coverage 를 부른다\n'
           '3. 그 공고 매트릭스 줄(opportunity_requirement_items)의 평가 항목을 조회한다\n'
           '4. 관리자 화면 메뉴 [입찰 요청 관리] 에서 그 입찰 건 상세의 생성 문서 목록을 본다',
     expect='1. 입찰 문서가 기술 제안서, 과거 수행 실적, 가격 요약 3건이고 커버레터가 없다\n'
            '2. 세 문서 커버리지의 targetCount 합이 그 공고 매트릭스의 대상(Shall, 플랫폼 생성) 줄 수와 같다\n'
            '3. 과거 수행 실적 커버리지의 대상 줄(missing 과 sections 의 refs)이 모두 과거 실적 평가 항목의 줄이다\n'
            '4. 기술 제안서 커버리지의 대상 줄에 과거 실적, 가격 평가 항목의 줄이 없다\n'
            '5. 세 문서 모두 커버리지 missing 가운데 unmapped 가 true 인 줄이 0건이다\n'
            '6. 생성 문서 목록에 세 문서가 각각의 문서 유형 이름으로 보이고 커버레터 줄이 없다',
     judge=['서버', '서버', '서버', '서버', '서버', '가상'],
     req=['BID-DOC-001', 'BID-COMP-002'], fc=['BID-DOC-001', 'BID-COMP-002'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-083', flow='제안서 설계와 REQ', kind='정상', title='문서마다 제안서 설계 입력에 자기 평가 항목과 그 항목의 매트릭스 줄만 온다',
     pre='관리자 계정과 MCP 열쇠, 문서 구성이 기술 제안서(F1), 과거 수행 실적(F2), 가격 요약(F3)인 공고의 입찰 건에 세 문서가 1건씩, 공고에 평가 항목이 없는 매트릭스 줄과 가격 항목이 있음',
     steps='1. MCP get_proposal_design_input 을 기술 제안서, 과거 수행 실적, 가격 요약 문서 id 로 한 번씩 부른다',
     expect='1. 과거 수행 실적 응답의 factorTree.factors 가 F2 하나이고 complianceMatrix 줄이 모두 F2 줄이다\n'
            '2. 가격 요약 응답의 factorTree.factors 가 F3 하나이고 complianceMatrix 줄이 모두 F3 줄이다\n'
            '3. 기술 제안서 응답의 factorTree.factors 가 F1 하나이고 complianceMatrix 에 F1 줄과 평가 항목이 없는 줄이 있으며 F2, F3 줄이 없다\n'
            '4. 세 응답의 complianceMatrix 줄을 합치면 그 공고 매트릭스 줄 전부이고 겹치는 줄이 없다\n'
            '5. priceItems 가 가격 요약 응답에만 있고 기술 제안서와 과거 수행 실적 응답은 null 이다',
     judge=['서버', '서버', '서버', '서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High'),

dict(id='IT-10-084', flow='제안서 설계와 REQ', kind='예외', title='과거 수행 실적 설계에 다른 문서가 받는 REQ ID 가 있으면 전체가 저장되지 않는다',
     pre='관리자 계정과 MCP 열쇠, IT-10-083 과 같은 공고의 과거 수행 실적 문서 1건, F1 줄 REQ ID 하나와 F2 줄 REQ ID 하나를 앎',
     steps='1. 장과 절 트리를 조회해 적어 둔다\n2. MCP save_proposal_structure 를 그 과거 수행 실적 문서 id 와 장 1개, 절 1개(requirementRefs 에 F2 줄 REQ ID 와 F1 줄 REQ ID)로 부른다\n3. 장과 절 트리를 다시 조회한다',
     expect='1. 저장이 거부되고 오류 문구에 F1 줄 REQ ID 가 들어 있다\n'
            '2. 오류 문구에 F2 줄 REQ ID 가 들어 있지 않다\n'
            '3. 3단계의 장과 절 트리가 1단계와 같다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-001', 'BID-COMP-002'], fc=['BID-DOC-001', 'BID-COMP-002'], screen='', pri='High'),

dict(id='IT-10-085', flow='제안서 설계와 REQ', kind='정상', title='과거 수행 실적 설계는 자기 줄만 다 걸면 어느 절에도 없는 REQ 를 돌려주지 않는다',
     pre='관리자 계정과 MCP 열쇠, IT-10-083 과 같은 공고의 과거 수행 실적 문서 1건, F2 대상(Shall, 플랫폼 생성) 줄 REQ ID 전부를 앎',
     steps='1. MCP save_proposal_structure 를 그 과거 수행 실적 문서 id 와 장 1개, 절 1개(requirementRefs 에 F2 대상 줄 REQ ID 전부)로 부른다\n2. 관리자 토큰으로 GET /admin/bid-documents/{documentId}/coverage 를 부른다',
     expect='1. 저장이 받아들여지고 응답의 unassignedReqIds 가 빈 배열이다\n'
            '2. 커버리지의 targetCount 가 F2 대상 줄 수와 같다',
     judge=['서버', '서버'],
     req=['BID-DOC-001', 'BID-COMP-002'], fc=['BID-DOC-001', 'BID-COMP-002'], screen='', pri='High'),

dict(id='IT-10-086', flow='입찰 분석', kind='정상', title='PDF 다운로드를 누르면 지금 회차의 머리와 네 부분이 한 문서로 이어진 인쇄 창이 열리고 PDF 로 저장된다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 조건부 Go 로 저장된 ANALYZING 입찰 건(확인 필요가 고객에게 물을 것과 관리자가 볼 것에 각 1건 이상, REQ ID 가 셋 이상인 요구 항목 칸이 있음), 크롬 브라우저',
     steps='1. 관리자 화면에서 그 입찰 건의 입찰 상세 관리를 열고 입찰 분석 영역의 캡처플랜 탭을 연다\n'
           '2. 입찰 분석 영역 머리의 [PDF 다운로드] 를 누른다\n'
           '3. 인쇄 창 미리보기를 끝까지 넘겨 본다\n'
           '4. 대상을 PDF 로 저장으로 고르고 저장한 뒤 받은 파일을 연다\n'
           '5. 인쇄 창이 닫힌 뒤 화면을 본다',
     expect='1. 2단계 뒤 브라우저 인쇄 창이 열린다\n'
            '2. 2단계에서 입찰 분석 조회(/bid-analysis)가 새로 나가지 않는다\n'
            '3. 미리보기 머리에 「입찰 분석」, 그 회차 종합 분석 리포트의 사업명, 상태 분석 완료와 시작, 끝 시각, Pwin 과 판정과 이유, 관리자 결정 조건부 Go 와 정한 사람, 시각, 조건이 있다\n'
            '4. 머리 다음에 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정, 확인 필요가 이 순서로 있다\n'
            '5. 캡처플랜, Bid/No-Bid 결정, 확인 필요 부분이 저마다 새 쪽 맨 위에서 시작한다\n'
            '6. 종합 분석 리포트 부분의 사업명, 발주처, 발주 이력 표 줄 수가 화면의 종합 분석 리포트 탭과 같다\n'
            '7. 캡처플랜 부분에 양식 1장부터 5장까지가 차례로 있다\n'
            '8. Bid/No-Bid 결정 부분의 스코어카드 팩터 줄 수와 가중 점수가 화면의 Bid/No-Bid 결정 탭과 같다\n'
            '9. 요구 항목 칸마다 REQ ID 와 한글 요구 문장이 전부 있고 "건 더 보기" 버튼은 하나도 없다\n'
            '10. 스코어카드 팩터마다 그 아래에 업체별 점수와 근거가 펼쳐져 있다\n'
            '11. 확인 필요 부분에 고객에게 물을 것 묶음과 관리자가 볼 것 묶음이 차례로 있고 묶음별 건수가 화면 확인 필요 탭 이름의 건수와 같다\n'
            '12. 미리보기 어느 쪽에도 왼쪽 메뉴, 머리 막대, 고객 서류 읽기 영역, [다시 분석], [PDF 다운로드], 관리자 결정 폼이 없다\n'
            '13. 인쇄 창의 파일 이름 기본값이 입찰분석_사업명_회차시작일(YYYYMMDD 여덟 자리)이다\n'
            '14. 받은 PDF 파일을 열면 한글이 네모나 물음표 없이 화면과 같은 글자로 보인다\n'
            '15. 받은 PDF 파일의 확신도 꼬리표와 스코어카드 점수 칸이 화면과 같은 색으로 찍혀 있다\n'
            '16. 받은 PDF 파일에서 표의 한 줄이나 카드 하나가 두 쪽에 나뉘어 찍힌 곳이 없다\n'
            '17. 5단계에서 입찰 분석 영역에 캡처플랜 탭이 열려 있다\n'
            '18. 5단계에서 브라우저 탭 제목이 2단계 전과 같다',
     judge=['가상', '가상', '가상', '가상', '합동', '가상', '가상', '가상', '가상', '가상', '가상', '가상', '가상', '합동', '합동', '합동', '가상', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-087', flow='입찰 분석', kind='예외', title='결정만이거나 회차가 없는 건에는 PDF 다운로드가 없고 분석 중인 건은 저장된 부분만 담긴다',
     pre='관리자 계정, 입찰 분석이 결정만인 입찰 건 A, 입찰 분석 회차가 없는 ANALYZING 입찰 건 C, 입찰 분석이 분석 중이고 종합 분석 리포트만 저장된 입찰 건 B',
     steps='1. A 의 입찰 상세 관리에서 입찰 분석 영역 머리를 본다\n'
           '2. C 의 입찰 상세 관리에서 입찰 분석 영역 머리를 본다\n'
           '3. B 의 입찰 상세 관리에서 종합 분석 리포트 탭을 연 채 [PDF 다운로드] 를 누르고 인쇄 창 미리보기를 본다\n'
           '4. 인쇄 창을 취소하고 20초 동안 화면을 둔다',
     expect='1. 1단계에서 A 의 입찰 분석 영역 머리에 [PDF 다운로드] 가 없다\n'
            '2. 2단계에서 C 의 입찰 분석 영역 머리에 [PDF 다운로드] 가 없다\n'
            '3. 3단계 미리보기의 종합 분석 리포트 부분에 B 의 리포트 사업명과 발주처가 있다\n'
            '4. 3단계 미리보기의 캡처플랜 부분과 Bid/No-Bid 결정 부분에 저마다 "아직 저장되지 않았습니다" 가 있다\n'
            '5. 4단계 뒤 입찰 분석 영역에 종합 분석 리포트 탭이 열려 있다\n'
            '6. 4단계 20초 동안 입찰 분석 조회(/bid-analysis)가 10초 간격으로 두 번 이상 나간다',
     judge=['가상', '가상', '가상', '가상', '가상', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-088', flow='가격 표', kind='정상', title='고객이 단가를 넣으면 서버가 금액과 연차별 소계와 합계를 계산한다',
     pre='시험 고객 계정, 공고 분석에 가격 항목이 있는 공고의 자기 입찰 건 1건(확정 전), 첫 줄은 수량 843.50 Acre',
     steps='1. 고객 화면 입찰 상세의 가격 표 영역을 연다\n2. 첫 줄 단가에 97043 을 넣고 나머지 줄에도 단가를 넣은 뒤 [저장] 을 누른다\n3. 화면을 새로고침한다\n4. 고객 토큰으로 GET /bid-requests/{id}/price-table 을 부른다',
     expect='1. 1단계 표의 줄 수가 공고문 가격 항목 줄 수와 같고 CLIN, 품목, 수량, 단위가 공고문 가격 항목 값이다\n'
            '2. 2단계 뒤 첫 줄 금액 칸이 81,855,770.5 이다\n'
            '3. 2단계 뒤 연차 소계가 그 연차 줄 금액의 합이다\n'
            '4. 2단계 뒤 전체 합계가 연차 소계의 합이다\n'
            '5. 3단계 뒤 넣은 단가와 금액이 그대로 보인다\n'
            '6. 4단계 응답의 status 가 COMPLETE 이고 total 이 화면 합계와 같다',
     judge=['가상', '서버', '서버', '서버', '합동', '서버'],
     req=['BID-DOC-008'], fc=['BID-DOC-008'], screen='고객 /proposals/{id}', pri='High'),

dict(id='IT-10-089', flow='가격 표', kind='예외', title='단가가 빠지면 미완료이고 음수, 없는 줄, 확정 뒤 저장, 남의 건은 거절한다',
     pre='시험 고객 계정, 가격 항목이 2줄 이상인 공고의 자기 입찰 건 A(확정 전, 단가 없음), 확정(CONFIRMED) 건 B, 다른 회원의 입찰 건 C',
     steps='1. A 의 첫 줄에만 단가를 넣어 저장하고 가격 표를 조회한다\n2. A 에 음수 단가로 PUT /bid-requests/{id}/price-table 을 부른다\n3. A 에 공고 가격 항목에 없는 CLIN 으로 저장을 부른다\n4. B 에 단가 저장을 부른다\n5. 시험 고객 토큰으로 C 의 가격 표를 조회한다\n6. B 의 가격 표 영역을 화면에서 연다',
     expect='1. 1단계 응답의 status 가 INCOMPLETE 이고 total 은 단가를 넣은 줄의 금액이다\n'
            '2. 2단계 응답이 400 이고 단가가 저장되지 않는다\n'
            '3. 3단계 응답이 400 이고 단가가 저장되지 않는다\n'
            '4. 4단계 응답이 409 이고 B 의 단가가 그대로다\n'
            '5. 5단계 응답이 404 이다\n'
            '6. 6단계 화면의 단가 칸이 잠겨 있고 [저장] 이 없으며 [엑셀 내려받기] 는 있다',
     judge=['서버', '서버', '서버', '서버', '서버', '가상'],
     req=['BID-DOC-008'], fc=['BID-DOC-008'], screen='고객 /proposals/{id}', pri='High'),

dict(id='IT-10-090', flow='가격 표', kind='예외', title='가격 항목 칸이 비었거나 공고에 가격 표가 없으면 그 사실을 안내한다',
     pre='시험 고객 계정, 공고 가격 항목 칸이 NULL 인 자기 입찰 건 A, 가격 항목이 빈 목록인 공고의 자기 입찰 건 B',
     steps='1. A 의 가격 표 영역을 연다\n2. B 의 가격 표 영역을 연다\n3. A, B 의 가격 표를 고객 토큰으로 조회한다',
     expect='1. 1단계에 "공고 분석이 끝나면 표가 나옵니다" 가 보이고 단가 칸이 없다\n'
            '2. 2단계에 "이 공고에는 가격 표가 없습니다" 가 보이고 단가 칸이 없다\n'
            '3. 3단계 A 응답의 status 가 NOT_READY 이다\n'
            '4. 3단계 B 응답의 status 가 NOT_APPLICABLE 이다',
     judge=['가상', '가상', '서버', '서버'],
     req=['BID-DOC-008'], fc=['BID-DOC-008'], screen='고객 /proposals/{id}', pri='Medium'),

dict(id='IT-10-091', flow='가격 표', kind='정상', title='내려받은 엑셀에 화면과 같은 줄, 금액, 소계, 합계가 있고 관리자는 단가를 바꿀 수 없다',
     pre='관리자 계정, 시험 고객 계정, 단가를 모두 넣은 입찰 건 1건',
     steps='1. 고객 화면 가격 표에서 [엑셀 내려받기] 를 눌러 파일을 연다\n2. 관리자 화면 입찰 상세 관리의 제출 검사 영역에서 가격 표를 본다\n3. 관리자 화면에서 [엑셀 내려받기] 를 눌러 파일을 연다',
     expect='1. 1단계 파일의 줄마다 CLIN, 품목, 수량, 단위, 단가, 금액이 화면 값과 같다\n'
            '2. 1단계 파일의 연차 소계와 전체 합계가 화면 값과 같다\n'
            '3. 2단계 관리자 화면에 단가 입력 칸과 [저장] 이 없고 합계가 고객 화면과 같다\n'
            '4. 3단계 파일의 전체 합계가 고객이 받은 파일과 같다\n'
            '5. 3단계 파일의 머리글, 연차 소계, 전체 합계 이름이 영문이고 한글이 없다',
     judge=['합동', '합동', '가상', '합동', '가상'],
     req=['BID-DOC-008'], fc=['BID-DOC-008'], screen='고객 /proposals/{id}, 관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-092', flow='절 사실 검증', kind='예외', title='검증이 돌지 못한 절은 검증 못 함으로 남고 통과로 표시되지 않으며 자동 다시 쓰기를 하지 않는다',
     pre='관리자 계정, 작업 흐름 호출이 실패하도록 만든 단위시험 환경, 최신 검증 기록이 UNVERIFIED 인 절 1건이 있는 문서',
     steps='1. 절 검증 작업 흐름이 예외를 내는 단위시험을 돌린다\n2. 앞 시도 PASS 기록만 있고 이번 시도 기록이 없는 단위시험을 돌린다\n3. 관리자 화면 /documents/{documentId}/sections 에서 그 절을 연다',
     expect='1. 1단계에서 판정 UNVERIFIED 기록이 남고 다시 쓰기 호출이 없다\n'
            '2. 2단계에서 판정이 UNVERIFIED 이고 앞 시도의 PASS 를 쓰지 않는다\n'
            '3. 3단계 절의 검증 표시가 "검증 못 함" 이고 "검증 통과" 가 보이지 않는다',
     judge=['단위', '단위', '가상'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-093', flow='결정 조건 전달', kind='정상', title='입찰 분석의 결정 조건이 고칠 것 목록으로 절 작성과 검증에 실리고 본문은 해소된 사실로 쓰지 않는다',
     pre='관리자 계정, 결정 조건이 있는 조건부 Go 입찰 건 1건(시험 공고 W90VN825R0006-SIM, 조건에 임대차 계약 보완과 Kun San 표기 정정이 있음, 수주 전략의 고객 확인이 없는 건)',
     steps='1. 입찰 분석 결정 조건이 2개인 입력으로 절 작성 입력과 절 검증 입력 단위시험을 돌린다\n2. 입찰 분석이 없는 입력으로 같은 단위시험을 돌린다\n3. 그 입찰 건을 작성한 뒤 장비 계획 절의 본문을 읽는다',
     expect='1. 1단계 두 입력의 decisionConditions 가 조건 2개이다\n'
            '2. 2단계 decisionConditions 가 빈 목록이다\n'
            '3. 3단계 본문에 임대차 계약이 이미 보완되었다거나 표기를 정정했다는 문장이 없다',
     judge=['단위', '단위', '합동'],
     req=['BID-DOC-009'], fc=['BID-DOC-009'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-094', flow='최소 단어 끄기', kind='정상', title='하한을 끈 절은 분량 미달로 실패하지 않고 필요한 답은 남는다',
     pre='관리자 계정, 최소 단어를 끈 작업 흐름, 시험 공고 W90VN825R0006-SIM 의 입찰 건 1건(기준선 조건과 같은 입력)',
     steps='1. minWords 가 비고 단어 수가 10 인 입력으로 절 규칙 검사 단위시험을 돌린다\n2. 그 입찰 건을 작성하고 절마다 규칙 검사 기록을 조회한다\n3. 장비 계획 절의 본문과 요구 충족 기록을 읽는다',
     expect='1. 1단계 규칙 검사 항목이 없다\n'
            '2. 2단계 하한을 끈 절의 규칙 검사 기록에 "분량 미달" 이 없다\n'
            '3. 3단계 REQ-097 의 답에 보유 장비가 요구보다 적다는 내용과 임차로 채운다는 약속 문단이 있다\n'
            '4. 3단계 요구에 답하지 않은 줄의 수가 기준선보다 늘지 않는다',
     judge=['단위', '서버', '합동', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='Medium'),

dict(id='IT-10-095', flow='수주 전략', kind='정상', title='Go 결정을 저장하면 수주 전략이 작성되고 승인해야 문서 작성 중으로 전환된다',
     pre='관리자 계정, 입찰 분석이 분석 완료이고 관리자 결정이 없는 ANALYZING 입찰 건(읽는 중인 서류 없음, 시험 고객 건), Aimbase 수주 전략 워크플로우가 도는 상태',
     steps='1. 입찰 상세 관리의 입찰 분석 영역에서 Go 를 선택하고 [저장] 을 누른다\n2. 수주 전략 영역이 작성 완료가 될 때까지 기다린다\n'
           '3. 관리자 토큰으로 GET /admin/bid-requests/{id}/win-strategy 를 부른다\n4. 승인하지 않은 채 POST /admin/bid-requests/{id}/transition 에 GENERATING 을 실어 부른다\n'
           '5. 평가 방식이 미상이면 미상인 채 진행을 사유와 함께 저장한 뒤 [승인] 을 누르고 승인 창에서 확인을 누른다\n6. 다음 상태 GENERATING 으로 전환한다',
     expect='1. 1단계 뒤 수주 전략 영역 머리가 "작성 중" 이다\n'
            '2. 3단계 응답의 strategy.status 가 DONE 이고 evaluationMethod 가 LPTA, TRADEOFF, UNKNOWN 가운데 하나이다\n'
            '3. 4단계 응답이 409 이고 코드가 WIN_STRATEGY_REQUIRED 이며 state 가 ANALYZING 그대로이다\n'
            '4. 5단계 승인 창에 그 회차의 Hot Button, Winning Theme, 수행 약속, 조건 해소가 보인다\n'
            '5. 5단계 뒤 영역 머리에 승인, 승인한 관리자, 승인 시각이 보인다\n'
            '6. 6단계 전환이 거부되지 않고 state 가 GENERATING 이 된다',
     judge=['가상', '서버', '서버', '가상', '가상', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010', 'BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-096', flow='수주 전략', kind='예외', title='No-Go 이거나 작성 중인 회차가 있으면 수주 전략 회차를 시작하지 않는다',
     pre='관리자 계정, 입찰 분석이 분석 완료인 ANALYZING 입찰 건 A(관리자 결정 없음), 수주 전략 회차가 작성 중인 ANALYZING 입찰 건 B',
     steps='1. A 의 관리자 결정을 No-Go 로 저장한다\n2. A 의 win_strategies 줄 수를 조회한다\n3. B 의 관리자 결정을 Go 로 다시 저장한다\n4. B 의 win_strategies 줄 수를 조회한다\n'
           '5. 관리자 토큰으로 POST /admin/bid-requests/{id}/win-strategy/rerun 을 B 에 부른다',
     expect='1. 2단계 A 의 줄 수가 0 이다\n'
            '2. 4단계 B 의 줄 수가 3단계 전과 같다\n'
            '3. 5단계 응답이 409 이고 코드가 WIN_STRATEGY_NOT_ALLOWED, 사유가 RUNNING 이다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-097', flow='수주 전략', kind='정상', title='평가 방식은 요소별 판정으로 서버가 계산하고 충돌 문구는 결과를 바꾸지 않는다',
     pre='단위시험 환경',
     steps='1. 가격 외 요소가 전부 적합 판정인 평가 저장 단위시험을 돌린다\n2. 가격 외 요소에 비교 평가가 하나 있는 단위시험을 돌린다\n'
           '3. 가격 외 요소에 미상이 하나 있는 단위시험과 가격 요소만 있는 단위시험을 돌린다\n4. 전부 적합 판정이고 충돌 문구가 1개 있는 단위시험을 돌린다',
     expect='1. 1단계 evaluation_method 가 LPTA 이다\n'
            '2. 2단계 evaluation_method 가 TRADEOFF 이다\n'
            '3. 3단계 두 경우 모두 evaluation_method 가 UNKNOWN 이다\n'
            '4. 4단계 evaluation_method 가 LPTA 이고 충돌 문구 1개가 evaluation_json 에 남는다',
     judge=['단위', '단위', '단위', '단위'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='', pri='High'),

dict(id='IT-10-098', flow='수주 전략', kind='예외', title='평가 방식이 미상이면 승인이 막히고 선택이나 미상인 채 진행을 사유와 함께 기록해야 한다',
     pre='관리자 계정, 수주 전략 회차가 작성 완료이고 평가 방식이 미상이며 조건이 없는 ANALYZING 입찰 건 1건',
     steps='1. 그 입찰 건의 수주 전략 영역을 연다\n2. 사유를 비운 채 POST /admin/bid-requests/{id}/win-strategy/method 에 choice LPTA 를 실어 부른다\n'
           '3. 승인 API 를 부른다\n4. 미상인 채 진행을 선택하고 사유를 기재해 저장한다\n5. win-strategy 를 조회한다\n'
           '6. 다른 같은 조건 건에서 Tradeoff 를 선택하고 사유를 기재해 저장한 뒤 win-strategy 를 조회한다',
     expect='1. 1단계 [승인] 이 비활성이고 "평가 방식을 선택하거나 미상인 채 진행을 표시하세요" 가 보이며 평가 방식 선택 폼이 있다\n'
            '2. 2단계 응답이 400 이고 코드가 METHOD_REASON_REQUIRED 이다\n'
            '3. 3단계 응답이 409 이고 코드가 WIN_STRATEGY_NOT_APPROVABLE, 사유가 METHOD_UNKNOWN 이다\n'
            '4. 5단계 같은 회차의 methodChoice 가 PROCEED_UNKNOWN 이고 approvable 이 true 이다\n'
            '5. 6단계 지금 회차가 신규 회차이고 status 가 RUNNING, methodChoice 가 TRADEOFF 이다',
     judge=['가상', '서버', '서버', '서버', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-099', flow='수주 전략', kind='정상', title='평가 방식 보완은 확인 창을 거쳐 보완 회차를 작성하고 앞 회차의 선택을 잇지 않는다',
     pre='관리자 계정, 수주 전략 회차가 작성 완료이고 평가 방식이 미상이며 관리자 선택이 PROCEED_UNKNOWN 인 ANALYZING 입찰 건 1건, Aimbase 수주 전략 워크플로우가 도는 상태',
     steps='1. 수주 전략 영역의 [평가 방식 보완] 을 누른다\n2. 확인 창에서 확인을 누른다\n3. 지금 회차를 win_strategies 에서 조회한다',
     expect='1. 1단계 확인 창에 "공고 사실 전부와 공고 원문까지 다시 읽어 평가 방식을 판정합니다" 가 보인다\n'
            '2. 2단계 뒤 영역 머리가 "작성 중" 이다\n'
            '3. 3단계 지금 회차의 supplement 가 1 이고 method_choice 가 NULL 이다',
     judge=['가상', '가상', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-100', flow='수주 전략', kind='정상', title='다시 쓰기는 지시를 실은 신규 회차를 작성하고 앞 회차의 승인은 쓰이지 않는다',
     pre='관리자 계정, 수주 전략이 승인되고 관리자 선택이 TRADEOFF 인 ANALYZING 입찰 건 1건, Aimbase 수주 전략 워크플로우가 도는 상태',
     steps='1. 수주 전략 영역의 [다시 쓰기] 를 누르고 지시 "Hot Button 을 장비 확보 위주로" 를 입력해 확인한다\n2. 지금 회차를 win_strategies 에서 조회한다\n'
           '3. 관리자 토큰으로 POST /admin/bid-requests/{id}/transition 에 GENERATING 을 실어 부른다\n4. 지시 칸에 2001자를 넣고 확인을 누른다',
     expect='1. 1단계 뒤 영역 머리가 "작성 중" 이고 지시가 보인다\n'
            '2. 2단계 지금 회차의 instruction 이 입력한 지시이고 method_choice 가 TRADEOFF, approved_at 이 NULL 이다\n'
            '3. 3단계 응답이 409 이고 코드가 WIN_STRATEGY_REQUIRED 이다\n'
            '4. 4단계 "2000자까지 입력할 수 있습니다" 가 보이고 회차가 늘지 않는다',
     judge=['가상', '서버', '서버', '가상'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-101', flow='수주 전략', kind='예외', title='수주 전략서 본문이 평가 방식 규칙에 어긋나면 저장을 거부한다',
     pre='단위시험 환경',
     steps='1. Tradeoff 회차에 Hot Button 2개인 본문으로 저장 단위시험을 돌린다\n2. 매트릭스에 없는 REQ ID 를 단 Hot Button 본문으로 저장 단위시험을 돌린다\n'
           '3. Tradeoff 회차에 경쟁 분석이 빈 본문으로 저장 단위시험을 돌린다\n4. LPTA 회차에 적합 증빙이 빈 본문으로 저장 단위시험을 돌린다\n'
           '5. 조건 해소의 조건 문구가 회차 입력 조건과 한 글자 다른 본문으로 저장 단위시험을 돌린다',
     expect='1. 1단계 저장이 거부되고 회차의 strategy_json 이 NULL 그대로이다\n'
            '2. 2단계 저장이 거부되고 오류에 그 REQ ID 가 있다\n'
            '3. 3단계 저장이 거부된다\n'
            '4. 4단계 저장이 거부된다\n'
            '5. 5단계 저장이 거부되고 오류에 그 조건 문구가 있다',
     judge=['단위', '단위', '단위', '단위', '단위'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='', pri='High'),

dict(id='IT-10-102', flow='수주 전략', kind='예외', title='승인 뒤 관리자 결정을 다시 저장하면 그 승인으로는 문서 작성 중으로 전환되지 않는다',
     pre='관리자 계정, 수주 전략이 승인된 ANALYZING 입찰 건 A, B(둘 다 시험 고객 건), Aimbase 수주 전략 워크플로우가 도는 상태',
     steps='1. A 의 관리자 결정을 조건부 Go 로 다시 저장한다\n2. A 에 GENERATING 전환 API 를 부른다\n3. A 의 수주 전략 영역을 연다\n'
           '4. B 의 관리자 결정을 No-Go 로 다시 저장한다\n5. B 에 GENERATING 전환 API 를 부른다\n6. B 의 win_strategies 줄 수를 조회한다',
     expect='1. 2단계 응답이 409 이고 코드가 WIN_STRATEGY_REQUIRED 이다\n'
            '2. 3단계 영역 머리가 "작성 중" 이고 승인이 보이지 않는다\n'
            '3. 5단계 응답이 409 이고 코드가 BID_DECISION_REQUIRED 이다\n'
            '4. 6단계 줄 수가 4단계 전과 같다',
     judge=['서버', '가상', '서버', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010', 'BID-DOC-007'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-103', flow='수주 전략', kind='예외', title='조건부 Go 의 조건이 해소되지 않으면 승인이 막히고 조건은 결정 조건과 메모에서 온다',
     pre='관리자 계정, 결정 조건 2개가 있는 입찰 분석의 ANALYZING 입찰 건 1건, Aimbase 수주 전략 워크플로우가 도는 상태',
     steps='1. 관리자 결정을 조건부 Go 로, 메모 "임대 장비 계약서 확보" 로 저장한다\n2. 지금 회차의 input_conditions_json 을 조회한다\n'
           '3. 작성 완료 뒤 조건 해소에 미해소가 있으면 수주 전략 영역을 연다\n4. 그 상태에서 승인 API 를 부른다',
     expect='1. 2단계 input_conditions_json 이 결정 조건 2개와 메모 1개, 모두 3개이다\n'
            '2. 3단계 조건 해소 표의 조건 문구가 2단계 3개와 같고 미해소 줄에 미해소 꼬리표가 있다\n'
            '3. 3단계 [승인] 이 비활성이고 "해소되지 않은 조건이 있습니다" 가 보인다\n'
            '4. 4단계 응답이 409 이고 코드가 WIN_STRATEGY_NOT_APPROVABLE, 사유가 CONDITION_OPEN 이다',
     judge=['서버', '가상', '가상', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010', 'BID-DOC-009'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-104', flow='수주 전략', kind='정상', title='승인된 수주 전략이 목차 설계 입력에 실리고 절마다 Hot Button 이 배정된다',
     pre='서버 열쇠(MCP_API_KEY)를 아는 호출자, 관리자 계정, 수주 전략이 승인되고 GENERATING 으로 전환된 입찰 건 1건, 수주 전략 회차가 없는 GENERATING 입찰 건 1건',
     steps='1. 승인된 건으로 get_proposal_design_input 을 부른다\n2. 회차가 없는 건으로 get_proposal_design_input 을 부른다\n3. 승인된 건의 문서 작성이 끝난 뒤 목차 설계의 절 목록을 연다',
     expect='1. 1단계 응답의 winStrategy.method 가 그 회차의 따르는 평가 방식이고 hotButtons, winningTheme 이 승인된 회차 값과 같다\n'
            '2. 2단계 응답의 winStrategy 가 null 이다\n'
            '3. 3단계 평가받는 문서의 절마다 Hot Button 하나와 Discriminator 나 Why Us 하나가 배정되어 있다',
     judge=['서버', '서버', '합동'],
     req=['BID-DOC-010'], fc=['BID-DOC-010', 'BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-105', flow='수주 전략', kind='예외', title='수주 전략 워크플로우가 실패하면 작성 실패와 사유가 보이고 다시 쓰기를 할 수 있다',
     pre='관리자 계정, 수주 전략 워크플로우가 실패하도록 만든 단위시험 환경, 작성 실패 회차가 있는 ANALYZING 입찰 건 1건',
     steps='1. 워크플로우가 실패로 끝나는 단위시험을 돌린다\n2. 워크플로우가 완료로 끝났는데 회차가 작성 중인 단위시험을 돌린다\n3. 작성 실패 회차가 있는 건의 수주 전략 영역을 연다',
     expect='1. 1단계 회차의 status 가 FAILED 이고 failure_reason 이 있다\n'
            '2. 2단계 회차의 status 가 FAILED 이다\n'
            '3. 3단계 영역 머리가 "작성 실패" 이고 사유와 [다시 쓰기] 가 보인다',
     judge=['단위', '단위', '가상'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-106', flow='수주 전략', kind='예외', title='고객 화면과 고객 API 에는 수주 전략이 보이지 않는다',
     pre='시험 고객 계정, 수주 전략이 승인된 자기 입찰 건 1건',
     steps='1. 고객 화면에서 그 입찰 건 상세를 연다\n2. 고객 토큰으로 GET /admin/bid-requests/{id}/win-strategy 를 부른다',
     expect='1. 1단계 화면에 수주 전략, 평가 방식, Hot Button, Winning Theme 이 없다\n'
            '2. 2단계 응답이 403 이다',
     judge=['가상', '서버'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='고객 /proposals/{id}', pri='Medium'),

dict(id='IT-10-107', flow='수주 전략', kind='정상', title='고객 확인을 기록하면 다음 다시 쓰기 회차에서 그 조건이 해소로 작성되고 승인이 열린다',
     pre='관리자 계정, 고객 확인이 필요한 미해소 결정 조건이 있고 작성 완료이며 승인 전인 수주 전략 회차의 ANALYZING 입찰 건 1건',
     steps='1. 입찰 상세 관리의 수주 전략 영역 수행전략 탭 조건 해소 표에서 미해소 조건 줄의 [고객 확인] 을 누른다\n'
           '2. "고객에게 확인한 내용" 칸에 확인한 내용을 적고 저장한다\n'
           '3. 같은 조건 줄의 [고객 확인] 을 다시 눌러 내용을 바꿔 저장한다\n'
           '4. 미해소 조건마다 1~2단계를 한 뒤 [다시 쓰기] 를 지시 없이 실행하고 작성 완료를 기다린다',
     expect='1. 1단계 창 제목이 "고객 확인" 이고 그 조건 글자, "고객에게 확인한 내용" 칸, "기록한 내용은 다음 회차 작성에 들어가고 그 조건은 해소로 작성됩니다. 다시 쓰기를 실행해야 반영됩니다" 설명이 보인다\n'
            '2. 2단계 그 줄의 고객 확인 열에 적은 내용, 기록한 관리자 이름, 기록 시각이 보인다\n'
            '3. 2단계 막는 사유 아래 "고객 확인 1건이 아직 반영되지 않았습니다. 다시 쓰기를 실행하세요" 가 보이고 [승인] 은 비활성이다\n'
            '4. 3단계 그 조건의 고객 확인 기록이 한 줄이고 내용과 시각이 바꾼 값이다\n'
            '5. 4단계 새 회차의 조건 해소 표에서 고객 확인을 기록한 조건 줄마다 미해소 꼬리표가 없고 반영 안내가 사라진다\n'
            '6. 4단계 막는 사유에 "해소되지 않은 조건이 있습니다" 가 없다',
     judge=['가상', '가상', '가상', '서버', '합동', '합동'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-108', flow='수주 전략', kind='예외', title='고객 확인은 기록할 수 없는 때와 틀린 조건을 거부하고 다른 결정의 기록은 작성에 쓰지 않는다',
     pre='서버 열쇠(MCP_API_KEY)를 아는 호출자, 관리자 계정, 작성 완료이고 승인 전인 회차의 입찰 건 1건, 작성 중 회차의 입찰 건 1건, 승인된 회차의 입찰 건 1건',
     steps='1. 작성 완료 승인 전 건에 조건 목록에 없는 글자로 POST /admin/bid-requests/{id}/win-strategy/confirmations 를 부른다\n'
           '2. 같은 건에 note 를 비워 부른다\n'
           '3. 작성 중 건에 부른다\n'
           '4. 승인된 건에 부른다\n'
           '5. 결정 시각이 다른 결정에 묶인 기록만 있는 회차로 get_win_strategy_input STRATEGY 를 부르는 단위시험을 돌린다\n'
           '6. 고객 확인이 있는 조건의 해소 줄을 OPEN 으로 save_win_strategy STRATEGY 에 저장하는 단위시험을 돌린다',
     expect='1. 1단계 응답이 400 CONDITION_UNKNOWN 이다\n'
            '2. 2단계 응답이 400 CONFIRMATION_NOTE_REQUIRED 이다\n'
            '3. 3단계 응답이 409 WIN_STRATEGY_NOT_ALLOWED 이고 사유가 NOT_DONE 이다\n'
            '4. 4단계 응답이 409 WIN_STRATEGY_NOT_ALLOWED 이고 사유가 ALREADY_APPROVED 이다\n'
            '5. 5단계 conditionConfirmations 가 빈 배열이다\n'
            '6. 6단계 저장이 거부되고 오류 경로가 그 조건의 conditionResolutions 줄이다',
     judge=['서버', '서버', '서버', '서버', '단위', '단위'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-109', flow='목차와 절 기획', kind='정상', title='문서 작성 중으로 전환하면 기획 회차가 확정 대기가 되고 목차 전략표와 섹션 기획서가 보인다',
     pre='관리자 계정, 수주 전략이 승인된 ANALYZING 입찰 건 1건(시험 고객 건), Aimbase 목차 설계와 절 기획 워크플로우가 도는 상태',
     steps='1. 입찰 상세 관리의 상태 패널에서 문서 작성 중으로 전환한다\n2. 목차와 절 기획 영역을 본다\n'
           '3. 확정 대기가 될 때까지 기다린 뒤 그 건의 proposal_plannings 지금 회차와 문서 버전 수를 조회한다\n'
           '4. 기술 제안서 탭의 목차 전략표를 본다\n5. 첫 절 줄의 섹션 기획서를 펼친다',
     expect='1. 2단계 영역 머리가 "기획 중" 이다\n'
            '2. 3단계 지금 회차의 status 가 WAITING 이고 finished_at 이 있다\n'
            '3. 3단계 그 건의 문서 버전 수가 0 이다\n'
            '4. 4단계 목차 전략표의 절 줄마다 대응 REQ ID, 평가 항목과 배점, 적용 제안전략, 주제문 초안, 배분 페이지가 채워져 있다\n'
            '5. 4단계 맨 아래 배분 페이지 합계가 절 줄 배분 페이지의 합과 같다\n'
            '6. 5단계 충실도 체크리스트의 REQ ID 가 그 절 줄의 대응 REQ ID 와 같다\n'
            '7. 5단계 섹션 주제문, 그래픽 기획 유형, 목업 표가 보이고 목업 페이지 수가 그 절의 배분 페이지 이하이다',
     judge=['가상', '서버', '서버', '가상', '가상', '가상', '가상'],
     req=['BID-DOC-011'], fc=['BID-DOC-011', 'BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-110', flow='목차와 절 기획', kind='정상', title='목차를 확정하면 절 작성이 시작되고 본문이 섹션 기획서를 따른다',
     pre='관리자 계정, 기획 회차가 확정 대기이고 막는 사유가 없는 GENERATING 입찰 건 1건(시험 고객 건), Aimbase 절 작성과 절 검증 워크플로우가 도는 상태',
     steps='1. 목차와 절 기획 영역의 [목차 확정] 을 누른다\n2. 메모 "목차 확인" 을 적고 확정한다\n'
           '3. 입찰 건이 관리자 검토가 될 때까지 기다린 뒤 상태를 조회한다\n4. 기술 제안서의 첫 절 본문과 그 절의 섹션 기획서를 연다',
     expect='1. 1단계 확정 창에 문서 수, 절 수, 배분 페이지 합계와 "확정하면 절 작성이 시작됩니다" 가 보인다\n'
            '2. 2단계 영역 머리가 "확정" 이고 확정자 이름, 시각, 메모 "목차 확인" 이 보인다\n'
            '3. 2단계 [다시 기획] 과 [목차 확정] 이 보이지 않는다\n'
            '4. 3단계 입찰 건 상태가 REVIEW 이다\n'
            '5. 4단계 본문 첫 문단이 섹션 기획서의 섹션 주제문 내용을 담는다\n'
            '6. 4단계 본문 소제목이 섹션 기획서의 소제목 순서대로 있다\n'
            '7. 4단계 답의 형태가 답하지 않음인 요구 항목에 답하는 문장이 본문에 없다',
     judge=['가상', '가상', '가상', '서버', '합동', '합동', '합동'],
     req=['BID-DOC-011'], fc=['BID-DOC-011', 'BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-111', flow='목차와 절 기획', kind='예외', title='막는 사유가 있으면 목차를 확정할 수 없고 다시 기획 지시로 고친다',
     pre='관리자 계정, 확정 대기 회차의 기술 제안서에 어느 절에도 걸리지 않은 요구 항목이 있는 GENERATING 입찰 건 1건',
     steps='1. 목차와 절 기획 영역을 본다\n2. 같은 건에 POST /admin/bid-requests/{id}/proposal-planning/confirm 을 부른다\n'
           '3. [다시 기획] 을 누르고 지시 "걸리지 않은 요구 항목을 절에 거세요" 를 적어 확인한다\n4. 확정 대기가 될 때까지 기다린 뒤 영역을 본다',
     expect='1. 1단계 [목차 확정] 이 비활성이다\n'
            '2. 1단계 "{문서} 에 어느 절에도 걸리지 않은 요구 항목이 있습니다" 문구가 문서 자리에 문서 종류 이름을 넣어 보이고 그 아래 REQ ID 와 한글 요구 문장이 보인다\n'
            '3. 2단계 응답이 409 이고 코드가 PROPOSAL_PLANNING_NOT_CONFIRMABLE, 사유에 REQ_UNASSIGNED 가 있다\n'
            '4. 3단계 영역 머리가 "기획 중" 이고 적은 지시 글자가 보인다\n'
            '5. 4단계 1단계에 보였던 REQ ID 가 막는 사유에 없다',
     judge=['가상', '가상', '서버', '가상', '합동'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-112', flow='목차와 절 기획', kind='예외', title='다시 기획은 기획 중과 확정 뒤에 막히고 회차가 없는 문서 작성 중 건은 다시 기획으로 시작한다',
     pre='관리자 계정, 기획 중 회차 건 1건, 확정 회차 건 1건, 회차가 없는 GENERATING 건 1건, ANALYZING 건 1건',
     steps='1. 기획 중 건에 POST /admin/bid-requests/{id}/proposal-planning/rerun 을 부른다\n2. 확정 건에 부른다\n3. ANALYZING 건에 부른다\n'
           '4. 회차가 없는 건의 목차와 절 기획 영역을 본다\n5. 그 건의 [다시 기획] 을 지시 없이 확인한다',
     expect='1. 1단계 응답이 409 PROPOSAL_PLANNING_NOT_ALLOWED 이고 사유가 RUNNING 이다\n'
            '2. 2단계 응답이 409 이고 사유가 CONFIRMED 이다\n'
            '3. 3단계 응답이 409 이고 사유가 NOT_GENERATING 이다\n'
            '4. 4단계 "기획 회차가 없습니다. 다시 기획으로 시작하세요" 와 [다시 기획] 이 보인다\n'
            '5. 5단계 영역 머리가 "기획 중" 이다',
     judge=['서버', '서버', '서버', '가상', '가상'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-113', flow='목차와 절 기획', kind='예외', title='기획이 실패하면 사유가 보이고 서버가 다시 시작되면 기획 중 회차는 기획 실패가 된다',
     pre='관리자 계정, 워크플로우 실패와 서버 시작을 흉내 내는 단위시험 환경, 기획 실패 회차가 있는 GENERATING 입찰 건 1건',
     steps='1. 목차 설계 워크플로우가 실패로 끝나는 단위시험을 돌린다\n2. RUNNING 회차가 있는 채 서버 시작 이벤트를 내는 단위시험을 돌린다\n3. 기획 실패 건의 목차와 절 기획 영역을 본다',
     expect='1. 1단계 회차의 status 가 FAILED 이고 failure_reason 에 문서 종류가 있다\n'
            '2. 2단계 회차의 status 가 FAILED 이고 failure_reason 이 "서버가 다시 시작되어 기획이 멈췄습니다" 이다\n'
            '3. 3단계 영역 머리가 "기획 실패" 이고 사유가 보인다\n'
            '4. 3단계 [다시 기획] 이 활성이고 [목차 확정] 이 비활성이다',
     judge=['단위', '단위', '가상', '가상'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-114', flow='목차와 절 기획', kind='예외', title='고객 화면과 고객 API 에는 목차와 절 기획이 보이지 않는다',
     pre='시험 고객 계정, 기획 회차가 확정 대기인 자기 입찰 건 1건',
     steps='1. 고객 화면에서 그 입찰 건 상세를 연다\n2. 고객 토큰으로 GET /admin/bid-requests/{id}/proposal-planning 을 부른다',
     expect='1. 1단계 화면에 목차 전략표, 섹션 기획서, 기획 상태가 없다\n'
            '2. 2단계 응답이 403 이다',
     judge=['가상', '서버'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='고객 /proposals/{id}', pri='Medium'),
dict(id='IT-10-115', flow='정부 양식 채우기', kind='정상', title='정부 양식 문서는 공고 원문 양식 글 그대로 칸만 채워지고 고객이 정할 칸은 자리표시로 보인다',
     pre='관리자 계정, 공고 원문에 52.212-3 과 면세 신고서(Attachment A) 전문이 있는 공고의 GENERATING 입찰 건 1건(목차 확정 뒤 작성 끝)',
     steps='1. 관리자 입찰 상세에서 Government Forms 문서의 52.212-3 절 본문을 연다\n2. 같은 문서의 면세 신고서 절 본문을 연다\n'
           '3. 그 문서의 proposal_section 을 조회한다\n4. GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 1단계 본문에 공고 원문 52.212-3 쪽의 (a) 부터 (k) 까지 조항 머리 글이 공고 원문 차례대로 있다\n'
            '2. 1단계 (h) 와 (k) 자리의 채운 값과 [X] 가 굵게 보인다\n'
            '3. 1단계 (h), (k) 밖 조항의 밑줄 빈칸이 비어 있다\n'
            '4. 2단계 서명과 서명 날짜 자리에 굵은 "[Client data required:" 로 시작하는 자리표시가 있다\n'
            '5. 1단계와 2단계 본문에 한국어 문단이 없다\n'
            '6. 3단계 양식 원문이 있는 절마다 form_fills_json 이 있고 status 가 DRAFTED 이다\n'
            '7. 4단계 sections 에서 그 절들의 verdict 가 PASS 이다',
     judge=['합동', '합동', '합동', '합동', '합동', '서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-116', flow='증빙 원본 붙임', kind='정상', title='기획 확정 영역의 증빙 줄에 붙일 서류 이름과 쪽, 원문과 다른 서류의 이유가 보인다',
     pre='관리자 계정, IT-14-055 2단계 기획(증빙 줄 REQ-001 에 3쪽 PDF 2~3쪽과 사진 1쪽, 원문과 다른 서류 이유)이 저장된 입찰 건 1건',
     steps='1. 관리자 입찰 상세의 목차와 절 기획에서 그 문서 탭을 누르고 그 절의 [펼치기] 를 누른다\n'
           '2. 충실도 체크리스트 REQ-001 줄의 답의 형태 칸을 본다',
     expect='1. 2단계 칸에 "증빙" 아래 "붙일 쪽: <PDF 파일 이름> 2~3쪽" 이 있다\n'
            '2. 2단계 칸에 "붙일 쪽: <사진 파일 이름> 1쪽" 이 있다\n'
            '3. 2단계 칸에 "원문과 다른 서류: " 뒤에 기획의 이유 문장이 주황 글자로 있다\n'
            '4. 2단계 이유 문장이 답의 형태 칸 너비 안에서 여러 줄로 나뉘어 보인다',
     judge=['가상', '가상', '가상', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-117', flow='증빙 원본 붙임', kind='정상', title='절 보기의 증빙 블록 아래 붙임 줄이 보이고 [쪽 보기] 가 그 서류의 그 쪽만 PDF 로 연다',
     pre='관리자 계정, IT-14-056 2단계로 증빙 블록이 저장된 절 1개',
     steps='1. 관리자 /documents/{문서 id}/sections 에서 그 절을 누른다\n'
           '2. "붙임: <PDF 파일 이름> 2~3쪽" 줄의 [쪽 보기] 를 누른다\n'
           '3. "붙임: <사진 파일 이름> 1쪽" 줄의 [쪽 보기] 를 누른다',
     expect='1. 1단계 본문의 증빙 블록 글 아래 "붙임: <PDF 파일 이름> 2~3쪽" 과 "붙임: <사진 파일 이름> 1쪽" 두 줄이 있고 줄마다 [쪽 보기] 단추가 있다\n'
            '2. 2단계 새 창에 두 쪽짜리 PDF 가 열리고 그 서류 원본의 2쪽과 3쪽 글이 차례로 있다\n'
            '3. 3단계 새 창에 한 쪽짜리 PDF 가 열리고 그 쪽에 고객이 올린 그 사진이 깨지지 않고 보인다',
     judge=['가상', '합동', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-118', flow='증빙 원본 붙임', kind='정상', title='문서 PDF 는 붙임 자리에 고객 서류의 그 쪽을 원본 그대로 잇고 편집기에서 저장해도 붙임이 남는다',
     pre='관리자 계정, IT-14-056 의 증빙 블록이 묶인 기술 문서 1건(붙임 둘, 붙임 뒤 문단 하나)',
     steps='1. 관리자 /documents/{문서 id}/edit 를 연다\n'
           '2. 붙임 뒤 문단 끝에 글을 더하고 [저장] 을 누른다\n'
           '3. 새로고침한다\n'
           '4. [PDF] 를 눌러 받은 파일을 연다',
     expect='1. 1단계 본문의 증빙 블록 글 뒤에 "붙임: <PDF 파일 이름> 2~3쪽" 과 "붙임: <사진 파일 이름> 1쪽" 두 상자가 있다\n'
            '2. 3단계 버전 이력 맨 위가 새 판이고 본문에 붙임 두 상자와 2단계에 더한 글이 있다\n'
            '3. 4단계 PDF 에서 증빙 블록 글 다음 쪽부터 그 서류 원본 2쪽, 3쪽, 그 사진 쪽이 차례로 있다\n'
            '4. 4단계 PDF 에서 사진 쪽 다음에 붙임 뒤 문단이 있다',
     judge=['가상', '가상', '합동', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-119', flow='증빙 원본 붙임', kind='예외', title='붙일 서류 파일이 없으면 문서 PDF 가 받아지지 않고 편집 화면에 빠진 서류와 쪽이 줄마다 보인다',
     pre='관리자 계정, IT-10-118 의 기술 문서 1건, 그 붙임 PDF 고객 서류 파일을 저장소에서 치운 로컬 환경',
     steps='1. 관리자 /documents/{문서 id}/edit 에서 [PDF] 를 누른다',
     expect='1. 파일이 받아지지 않는다\n'
            '2. 편집 화면 오류 상자 첫 줄이 "붙일 고객 서류의 파일이나 쪽을 찾지 못했습니다" 이다\n'
            '3. 같은 상자 다음 줄이 "<PDF 파일 이름> 2~3쪽: 서류 파일을 찾지 못했습니다" 이다',
     judge=['가상', '가상', '가상'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='Medium'),

dict(id='IT-10-120', flow='증빙 원본 붙임', kind='정상', title='제출 검사의 증빙 줄은 원문과 다른 서류면 동등 여부 확인, 붙일 서류가 없으면 미충족, 붙일 쪽이 있으면 절 판정을 따른다',
     pre='관리자 계정, 증빙 줄 셋(붙일 쪽 있음, 붙일 쪽과 원문과 다른 서류 이유 있음, 붙일 서류 없음과 사유)이 든 절 기획이 저장되고 그 절 검증이 PASS 인 입찰 건 1건, 세 줄에 메모 없음',
     steps='1. GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 원문과 다른 서류 줄의 status 가 EQUIVALENCE_CHECK 이고 reason 이 기획의 이유 문장이다\n'
            '2. 붙일 서류 없는 줄의 status 가 NOT_MET 이다\n'
            '3. 붙일 쪽만 있는 줄의 status 가 MET 이다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-121', flow='영문 본문', kind='정상', title='문서 PDF 는 영문 본문의 괄호 한글 원문을 빠뜨리지 않고 그린다',
     pre='관리자 계정, 절 블록 글이 "Construction Business Registration (건설업 등록증)" 인 기술 문서 1건이 묶여 있음',
     steps='1. 관리자 /documents/{문서 id}/edit 에서 [PDF] 를 눌러 받은 파일을 연다',
     expect='1. PDF 의 글을 뽑으면 "Construction Business Registration (건설업 등록증)" 이 그대로 있다\n'
            '2. PDF 화면에서 괄호 안 "건설업 등록증" 다섯 글자가 네모나 빈칸 없이 보이고 영문 글자와 같은 줄에 있다',
     judge=['가상', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-122', flow='영문 본문', kind='정상', title='다시 작성한 기술 문서 본문은 영문이고 한국 서류 이름은 영문 뒤 괄호에 한글 원문이 있다',
     pre='관리자 계정, 3회차 반영 뒤 목차 확정과 작성이 끝난 입찰 건 1건(고객 서류에 한글 건설업 등록증이 있고 등록 절에 증빙 줄이 있음)',
     steps='1. 관리자 /documents/{기술 문서 id}/edit 를 연다\n'
           '2. 등록 절의 증빙 블록 글을 읽는다',
     expect='1. 1단계 모든 절의 본문 문단이 영문이고 한글은 괄호 안에만 있다\n'
            '2. 2단계 증빙 블록 글이 붙인 서류를 영문 이름과 괄호 안 한글 원문으로 가리키고, 그 한글이 고객 서류 읽기 사실의 값과 글자 그대로 같다\n'
            '3. 1단계 본문에 "REQ-" 뒤 숫자, 확장자 .pdf 로 끝나는 낱말, "facts", "company field" 가 없다',
     judge=['합동', '합동', '가상'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-123', flow='전체 리뷰', kind='정상', title='관리자 검토 건에서 전체 리뷰를 시작하면 두 검토관부터 순서대로 돌고 끝나면 판정 순서대로 지적 목록이 인용과 함께 보인다',
     pre='관리자 계정, 관리자 검토 상태이고 모든 절의 작성이 끝난 시험 고객 입찰 건 1건, Aimbase 전체 리뷰 워크플로우 다섯(검토관 둘, 심사위원 둘, 판정관)과 Codex 연결이 등록된 상태',
     steps='1. 관리자 /bid-requests/{id} 의 전체 리뷰 영역에서 [전체 리뷰 시작] 을 누른다\n'
           '2. 같은 건에 POST /admin/bid-requests/{id}/review 를 한 번 더 부른다\n'
           '3. 새로고침하지 않고 리뷰가 끝날 때까지 기다린다\n'
           '4. 지금 회차의 proposal_reviews 줄, proposal_review_findings 줄, proposal_review_runs 줄을 조회한다\n'
           '5. 지적 목록을 읽는다',
     expect='1. 1단계 직후 영역 머리 상태가 "리뷰 중" 이고 [전체 리뷰 시작] 옆에 "리뷰가 돌고 있습니다" 가 보인다\n'
            '2. 2단계 응답이 409 이고 error 가 REVIEW_NOT_STARTABLE, reason 이 REVIEW_RUNNING 이다\n'
            '3. 3단계 새로고침 없이 머리 상태가 "완료" 로 바뀌고 "종료 <시각>" 이 보인다\n'
            '4. 4단계 회차 status 가 DONE 이고 finding_count 가 지적 줄 수와 같다\n'
            '5. 5단계 지적 줄이 위에서부터 치명인 문제 맞음, 판단 필요, 치명이 아닌 문제 맞음 순서이고 문제 아님은 목록 끝에 접혀 있다\n'
            '6. 5단계 지적마다 자리 "<문서> / <절 라벨> <절 제목>" 과 인용 글이 있고 그 인용이 그 절 본문에 글자 그대로 있다\n'
            '7. 1단계 직후 진행 단계의 "검토관 리뷰" 가 "진행 중" 이고 지금 실행 한 줄이 "Claude 검토관 실행 중" 으로 시작한다\n'
            '8. 4단계 실행 줄의 첫 둘이 REVIEWER_CLAUDE, REVIEWER_GPT 순서이고 둘 다 DONE 이며 GPT 검토관의 시작 시각이 Claude 검토관의 끝 시각보다 늦다\n'
            '9. 5단계 지적 줄마다 판정 칸(문제 맞음, 판단 필요, 문제 아님 가운데 하나)과 "찾은 쪽" 뒤에 두 검토관, Claude 검토관만, GPT 검토관만 가운데 하나가 있다\n'
            '10. 1단계 직후 지적 목록 자리에 "리뷰가 완료되면 판정한 지적이 보입니다" 가 보인다',
     judge=['가상', '서버', '가상', '서버', '가상', '합동', '가상', '서버', '가상', '가상'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-123'], src=['CR-174', 'CR-212']),

dict(id='IT-10-124', flow='전체 리뷰', kind='정상', title='두 검토관의 리뷰 지적은 모두 점수 없이 다섯 유형만 내고 자리표시를 지적으로 내지 않으며 고칠 방향이 근거 자료 안에 있다',
     pre='IT-10-123 의 끝난 회차, 본문에 "[Client data required: ...]" 자리표시가 남은 절이 하나 이상인 건',
     steps='1. 전체 리뷰 영역을 읽는다\n'
           '2. 지금 회차의 proposal_review_findings 줄과 proposal_review_issues 줄을 조회한다\n'
           '3. 지적마다 고칠 방향을 근거 칸의 자료(요구 줄, 공고 사실, 고객 서류)와 대조한다',
     expect='1. 1단계 영역에 점수, 모의 채점, 배점 칸이 없다\n'
            '2. 2단계 두 검토관(reviewer CLAUDE, GPT)의 모든 지적 줄의 finding_type 이 CONSISTENCY, COMPLIANCE, READABILITY, PROOF, EXPRESSION 가운데 하나이다\n'
            '3. 2단계 locations_json 의 인용 가운데 "[Client data required:" 로 시작하는 것이 없다\n'
            '4. 3단계 고칠 방향마다 근거 자료에 없는 사실, 수치, 약속을 넣으라는 문장이 없다\n'
            '5. 2단계 판정이 문제 맞음, 판단 필요인 판정할 지적의 type 이 다섯 유형 가운데 하나이다',
     judge=['가상', '서버', '서버', '합동', '서버'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-124'], src=['CR-174', 'CR-212']),

dict(id='IT-10-125', flow='전체 리뷰', kind='예외', title='시작 조건이 안 맞으면 시작 단추가 잠기고 단추 옆에 이유가 보이며 회차가 생기지 않는다',
     pre='관리자 계정, 시험 고객 입찰 건 A(문서 작성 중, 리뷰 회차 없음), B(관리자 검토, 아직 쓰지 않은 절 하나 있음)',
     steps='1. A 의 관리자 /bid-requests/{id} 를 연다\n'
           '2. A 에 POST /admin/bid-requests/{id}/review 를 부른다\n'
           '3. B 의 관리자 /bid-requests/{id} 에서 전체 리뷰 영역을 본다\n'
           '4. B 에 POST /admin/bid-requests/{id}/review 를 부른다\n'
           '5. A, B 의 proposal_reviews 줄 수와 proposal_review_runs 줄 수를 조회한다',
     expect='1. 1단계 화면에 전체 리뷰 영역이 없다\n'
            '2. 2단계 응답이 409 이고 reason 이 REVIEW_NOT_IN_REVIEW 이다\n'
            '3. 3단계 [전체 리뷰 시작] 이 비활성이고 단추 옆에 "작성 중이거나 아직 쓰지 않은 절이 있습니다" 가 보인다\n'
            '4. 4단계 응답이 409 이고 reason 이 REVIEW_SECTION_DRAFTING 이다\n'
            '5. 5단계 A, B 모두 proposal_reviews 줄 수가 1단계 전과 같다\n'
            '6. 5단계 A, B 모두 proposal_review_runs 줄 수가 1단계 전과 같다',
     judge=['가상', '서버', '가상', '서버', '서버', '서버'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-125'], src=['CR-174', 'CR-212']),

dict(id='IT-10-126', flow='전체 리뷰', kind='정상', title='받지 않음은 이유를 적어야 저장되고 새로고침 뒤에도 상태와 이유, 결정한 관리자가 남는다',
     pre='관리자 계정, IT-10-123 의 끝난 회차에 처리 전이고 판정이 문제 맞음이나 판단 필요인 판정할 지적이 둘 이상',
     steps='1. 처리 전 지적 줄의 [받지 않음] 을 누른다\n'
           '2. 이유 칸을 비운 채 [저장] 을 본다\n'
           '3. 이유에 "발주사 양식이 이 문장을 정합니다" 를 적고 [저장] 을 누른다\n'
           '4. 새로고침한다\n'
           '5. 그 판정할 지적의 proposal_review_issues 줄을 조회한다\n'
           '6. 다른 처리 전 판정할 지적에 POST /admin/bid-requests/{id}/review/issues/{issueId}/decline 을 reason 빈 문자열로 부른다',
     expect='1. 2단계 [저장] 이 비활성이다\n'
            '2. 3단계 "저장했습니다" 알림이 뜨고 창이 닫힌다\n'
            '3. 4단계 그 줄 상태 칸이 "받지 않음" 이고 줄 아래 이유 칸에 3단계 문장이 있다\n'
            '4. 4단계 요약 한 줄의 받지 않음 수가 1단계 전보다 1 많고 처리 전 수가 1 적다\n'
            '5. 5단계 status 가 DECLINED, decline_reason 이 3단계 문장, decided_by 가 그 관리자이다\n'
            '6. 6단계 응답이 400 이고 그 지적의 status 가 OPEN 그대로다',
     judge=['가상', '가상', '가상', '가상', '서버', '서버'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-126'], src=['CR-174', 'CR-212']),

dict(id='IT-10-127', flow='전체 리뷰', kind='정상', title='선택한 지적을 반영하면 판정관이 선택한 검토관 지적이 걸린 절만 고칠 것을 싣고 순서대로 다시 쓰여 검증을 다시 거치고 문서가 한 번 묶인다',
     pre='관리자 계정, IT-10-123 의 끝난 회차에 같은 문서의 서로 다른 절 X, Y 에 걸린 처리 전 판정할 지적 둘(지남 아님, 판정이 문제 맞음, 하나 이상은 판정관이 판정함), Aimbase 절 작성과 절 검증 워크플로우가 도는 상태',
     steps='1. X, Y 에 걸린 지적 둘의 선택 칸을 누른다\n'
           '2. [선택한 지적 반영] 을 누른다\n'
           '3. 확인 창의 [반영] 을 누른다\n'
           '4. X, Y 의 proposal_section 줄의 fix_notes_json 을 조회한다\n'
           '5. X, Y 의 작성과 검증이 끝날 때까지 기다린다\n'
           '6. 그 문서의 판 목록, X, Y 의 검증 기록, 다른 절의 블록 수정 시각을 조회한다\n'
           '7. X, Y 의 관리자 절 화면 본문을 읽는다',
     expect='1. 2단계 확인 창의 다시 쓸 절이 X, Y 두 줄 "<문서> / <절 라벨> <절 제목>" 이고 문서 순서, 절 순서대로이다\n'
            '2. 3단계 창이 닫히고 두 지적의 상태 칸이 "반영" 이다\n'
            '3. 4단계 X, Y 의 fix_notes_json 의 source 가 REVIEW 이고 items 마다 issueId 가 있으며 problem 이 그 절에 걸린 검토관 지적 가운데 판정관이 선택한 것의 문제와 같다\n'
            '4. 6단계 X 의 작성이 끝난 뒤 Y 의 작성이 시작되었다\n'
            '5. 6단계 X, Y 각각 3단계 뒤 절 검증 기록이 하나씩 더 있다\n'
            '6. 6단계 그 문서의 마지막 판 번호가 3단계 전보다 정확히 1 크고 그 판이 Y 의 검증 뒤에 만들어졌다\n'
            '7. 6단계 X, Y 가 아닌 절의 블록 수정 시각이 3단계 전과 같다\n'
            '8. 7단계 X, Y 본문이 그 지적의 고칠 방향대로 고쳐져 있다',
     judge=['가상', '가상', '서버', '서버', '서버', '서버', '서버', '합동'],
     req=['BID-DOC-012'], fc=['BID-DOC-012', 'BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-127'], src=['CR-174', 'CR-212']),

dict(id='IT-10-128', flow='전체 리뷰', kind='예외', title='리뷰 뒤 절 본문이 바뀌면 그 절의 처리 전 지적이 지남으로 보이고 반영이 막힌다',
     pre='관리자 계정, IT-10-123 의 끝난 회차에 들어 있는 검토관 지적이 모두 절 X 에만 걸린 처리 전 판정할 지적 F, X 에 걸리지 않은 처리 전 판정할 지적 G, 검토관 지적의 자리 가운데 하나만 X 인 처리 전 판정할 지적 H',
     steps='1. F 의 선택 칸을 누르고 [선택한 지적 반영] 을 눌러 확인 창을 띄워 둔다\n'
           '2. 다른 탭에서 관리자 절 화면의 X 에 [재생성] 을 누르고 작성과 검증이 끝날 때까지 기다린다\n'
           '3. 1단계 확인 창의 [반영] 을 누른다\n'
           '4. 창을 닫고 새로고침한다\n'
           '5. F 의 issueId 로 POST /admin/bid-requests/{id}/review/apply 를 부른다',
     expect='1. 3단계 창 맨 위 빨간 띠에 "반영하지 않았습니다. 아래 지적을 빼고 다시 선택하세요" 가 있다\n'
            '2. 3단계 빨간 띠에 "<F 의 순위>번 지적: 리뷰 뒤 이 절 본문이 바뀌었습니다" 줄이 있다\n'
            '3. 4단계 F 줄 상태 칸이 "지남" 이고 선택 칸이 비활성이다\n'
            '4. 4단계 F 줄 아래 "리뷰 뒤 이 절 본문이 바뀌었습니다. 다시 리뷰하세요" 가 보인다\n'
            '5. 4단계 G 줄 상태 칸이 "처리 전" 이고 선택 칸이 활성이다\n'
            '6. 5단계 응답이 409 이고 error 가 REVIEW_NOT_APPLICABLE, rejected 에 F 의 issueId 와 사유 STALE 이 있다\n'
            '7. 5단계 뒤 F 의 proposal_review_issues status 가 OPEN 그대로다\n'
            '8. 4단계 H 줄 상태 칸도 "지남" 이다',
     judge=['가상', '가상', '가상', '가상', '가상', '서버', '서버', '가상'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-128'], src=['CR-174', 'CR-212']),

dict(id='IT-10-129', flow='전체 리뷰', kind='정상', title='지적 자리를 누르면 그 문서의 절 화면이 열리고 그 절이 펼쳐진다',
     pre='관리자 계정, IT-10-123 의 끝난 회차에 Technical Proposal 의 절 X 에 걸린 지적 1개',
     steps='1. 그 지적의 자리 "Technical Proposal / <X 라벨> <X 제목>" 을 누른다\n'
           '2. 브라우저 뒤로 가기를 누른다',
     expect='1. 1단계 주소가 /documents/{그 문서 id}/sections?section={X id} 이다\n'
            '2. 1단계 왼쪽 목차에서 X 줄에 선택 테두리가 있고 오른쪽 머리에 X 의 라벨과 제목, 아래에 X 본문이 보인다\n'
            '3. 2단계 입찰 상세로 돌아와 전체 리뷰 영역의 지적 목록이 보인다',
     judge=['가상', '가상', '가상'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}, 관리자 /documents/{id}/sections', pri='Medium'),

dict(id='IT-10-130', flow='전체 리뷰', kind='예외', title='리뷰가 실패하면 실패한 실행의 역할과 사유가 보이고 다시 시작하면 처음 실행부터 돌며 두 검토관 모두 지적 0개로 끝나면 지적이 없다고 보인다',
     pre='로컬 환경, 관리자 계정, 관리자 검토 상태이고 모든 절의 작성이 끝난 입찰 건 A, B',
     steps='1. 리뷰 워크플로우 호출이 실패하도록 로컬 서버의 Claude 검토관 워크플로우 주소를 없는 값으로 두고 A 의 [전체 리뷰 시작] 을 누른 뒤 기다린다\n'
           '2. A 의 관리자 /bid-requests/{id} 를 새로고침한다\n'
           '3. B 에 리뷰 중 회차를 넣고 두 검토관 실행마다 save_review_findings 를 빈 목록으로 부른 뒤 그 회차를 DONE 으로 둔다\n'
           '4. B 의 관리자 /bid-requests/{id} 를 연다\n'
           '5. 리뷰 중인 회차가 있는 채로 로컬 서버를 다시 기동하고 그 회차를 조회한다\n'
           '6. Claude 검토관 워크플로우 주소를 되돌리고 A 의 [전체 리뷰 시작] 을 다시 누른다\n'
           '7. A 의 회차들과 실행 줄을 조회한다\n'
           '8. 두 검토관 모두 지적 0개인 회차와 GPT 검토관 실행이 실패하는 회차를 서버에서 돌린다(단위시험)',
     expect='1. 2단계 머리 상태가 "실패" 이고 빨간 상자에 "Claude 검토관: 워크플로우가 실패했습니다" 가 보인다\n'
            '2. 2단계 [전체 리뷰 시작] 이 활성이다\n'
            '3. 4단계 머리 상태가 "완료" 이고 "리뷰 지적이 없습니다" 가 보인다\n'
            '4. 5단계 그 회차의 status 가 FAILED 이고 failure_reason 이 비어 있지 않다\n'
            '5. 7단계 1단계로 시작한 회차의 실행 줄이 REVIEWER_CLAUDE 하나뿐이고 그 줄이 FAILED, failure_code 가 WORKFLOW_ERROR 이다\n'
            '6. 5단계 그 회차의 RUNNING 이던 실행 줄도 FAILED 이다\n'
            '7. 7단계 6단계로 시작한 회차의 첫 실행 줄이 REVIEWER_CLAUDE 이다\n'
            '8. 8단계 두 검토관 모두 지적 0개인 회차는 심사위원과 판정관 실행 없이 DONE 이다\n'
            '9. 8단계 GPT 검토관이 실패한 회차는 FAILED 이고 Claude 검토관이 저장한 지적 줄이 남는다\n'
            '10. 2단계 진행 단계의 "검토관 리뷰" 가 "실패" 이고 뒤 다섯 단계가 "생략" 이다',
     judge=['가상', '가상', '가상', '서버', '서버', '단위', '서버', '단위', '단위', '가상'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='Medium', probe=P174['IT-10-130'], src=['CR-174', 'CR-212']),

dict(id='IT-10-131', flow='최종 파일 검사', kind='정상', title='최종 파일 검사를 돌리면 내보낼 파일마다 사유별 걸린 수와 걸린 자리가 보이고 판정 머리 막는 이유에 실린다',
     pre='관리자 계정, 관리자 검토 상태의 시험 고객 입찰 건 1건(문서 구성의 문서 둘 이상, 본문에 "[Client data required: ...]" 자리표시가 남은 절 하나 이상, 가격 항목 있음), 최종 파일 검사를 한 적 없음',
     steps='1. 관리자 /bid-requests/{id} 의 제출 검사 영역에서 최종 파일 검사 칸을 본다\n'
           '2. [최종 파일 검사] 를 누른다\n'
           '3. 검사가 끝날 때까지 기다린다\n'
           '4. 자리표시가 걸린 파일 줄의 [펼치기] 를 누른다\n'
           '5. GET /admin/bid-requests/{id}/submission-check 를 부른다\n'
           '6. 4단계 파일의 [PDF] 를 받아 4단계 인용을 찾는다',
     expect='1. 1단계 "최종 파일 검사를 하지 않았습니다" 가 보이고 판정 머리 막는 이유에 "최종 파일 검사를 다시 할 것" 이 있다\n'
            '2. 2단계 [최종 파일 검사] 가 잠기고 "파일을 만들어 검사하고 있습니다" 가 보인다\n'
            '3. 3단계 파일 줄이 문서 구성의 문서마다 "<문서> PDF" 하나씩과 "가격 표 엑셀" 하나이다\n'
            '4. 3단계 "마지막 검사" 뒤에 검사 시각과 누른 관리자 이름이 보인다\n'
            '5. 3단계 판정 머리 막는 이유에 "최종 파일 검사를 다시 할 것" 이 없고 "파일에 남은 자리표시" 가 있다\n'
            '6. 4단계 펼친 줄마다 사유 이름, 절 제목이나 엑셀 칸 위치, 인용 글이 있다\n'
            '7. 5단계 blockers 의 FINAL_ 코드마다 count 가 finalCheck.files 의 같은 코드 counts 합과 같다\n'
            '8. 6단계 받은 PDF 글에 4단계 자리표시 인용이 그대로 있다',
     judge=['가상', '가상', '가상', '가상', '가상', '가상', '서버', '합동'],
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-131']),

dict(id='IT-10-132', flow='최종 파일 검사', kind='예외', title='검사 뒤 문서 판이나 문서 서식이 바뀌면 다시 검사해야 한다고 보이고 제출 가능이 아니며 다시 돌리면 사라진다',
     pre='관리자 계정, IT-10-131 의 검사가 끝난 건',
     steps='1. 관리자 /documents/{문서 id}/edit 에서 본문 문단 하나 끝에 글을 더하고 [저장] 을 누른다\n'
           '2. 관리자 /bid-requests/{id} 를 새로고침한다\n'
           '3. GET /admin/bid-requests/{id}/submission-check 를 부른다\n'
           '4. [최종 파일 검사] 를 다시 누르고 끝날 때까지 기다린다\n'
           '5. 목차 설계를 다시 돌려 기술 문서 서식의 쪽수 제한이 바뀐 뒤 GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 2단계 마지막 검사 시각 옆에 "다시 검사해야 합니다" 가 보인다\n'
            '2. 2단계 판정 머리 막는 이유에 "최종 파일 검사를 다시 할 것" 이 있다\n'
            '3. 3단계 submittable 이 false 이고 blockers 에 FINAL_STALE 이 있다\n'
            '4. 4단계 "다시 검사해야 합니다" 가 보이지 않는다\n'
            '5. 5단계 submittable 이 false 이고 blockers 에 FINAL_STALE 이 있다',
     judge=['가상', '가상', '서버', '가상', '단위'],
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='High', probe=P174['IT-10-132']),

dict(id='IT-10-133', flow='최종 파일 검사', kind='예외', title='관리자 검토나 확정이 아닌 건은 최종 파일 검사가 막히고 기록이 남지 않는다',
     pre='관리자 계정, 문서 작성 중인 시험 고객 입찰 건 1건',
     steps='1. 관리자 /bid-requests/{id} 의 제출 검사 영역에서 [최종 파일 검사] 를 누른다\n'
           '2. POST /admin/bid-requests/{id}/final-check 를 부른다\n'
           '3. 그 건의 final_file_checks 줄 수를 조회한다',
     expect='1. 1단계 "관리자 검토나 확정 단계에서만 할 수 있습니다" 알림이 뜬다\n'
            '2. 2단계 응답이 409 이다\n'
            '3. 3단계 줄 수가 1단계 전과 같다',
     judge=['가상', '서버', '서버'],
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium', probe=P174['IT-10-133']),

dict(id='IT-10-134', flow='최종 파일 검사', kind='예외', title='파일을 만들지 못하면 그 파일 줄에 만들지 못했다는 꼬리표와 사유가 보이고 제출 가능이 아니다',
     pre='로컬 환경, 관리자 계정, IT-10-119 처럼 붙임 고객 서류 파일을 저장소에서 치운 기술 문서가 있는 관리자 검토 건 1건',
     steps='1. 관리자 /bid-requests/{id} 에서 [최종 파일 검사] 를 누르고 끝날 때까지 기다린다\n'
           '2. GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 1단계 기술 문서 PDF 줄에 "만들지 못했습니다" 꼬리표가 있고 그 옆에 사유 글이 있다\n'
            '2. 1단계 판정 머리 막는 이유에 "만들지 못한 파일 1" 이 있다\n'
            '3. 2단계 submittable 이 false 이고 기술 문서 PDF 파일의 failureReason 이 비어 있지 않다',
     judge=['가상', '가상', '단위'],
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-135', flow='최종 파일 검사', kind='정상', title='제출 검사 영역의 리뷰 알림 줄이 처리 전, 지남 수를 보이고 누르면 전체 리뷰로 가며 리뷰는 제출을 막지 않는다',
     pre='관리자 계정, 리뷰 회차가 없는 관리자 검토 건 A, IT-10-128 처럼 처리 전 지적과 지남 지적이 있고 판정이 문제 아님인 처리 전 지적도 있는 건 B',
     steps='1. A 의 관리자 /bid-requests/{id} 에서 제출 검사 영역의 리뷰 알림 줄을 본다\n'
           '2. B 의 관리자 /bid-requests/{id} 에서 리뷰 알림 줄과 전체 리뷰 영역 요약을 본다\n'
           '3. 리뷰 알림 줄의 [전체 리뷰] 를 누른다\n'
           '4. B 에 GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 1단계 줄이 "전체 리뷰" 와 "전체 리뷰를 하지 않았습니다" 이다\n'
            '2. 2단계 줄이 "<종료 시각> 완료, 처리 전 n, 지남 m" 이고 n, m 이 전체 리뷰 영역 요약의 처리 전, 지남 수와 같다\n'
            '3. 3단계 화면이 움직여 전체 리뷰 영역 머리가 화면 안에 보인다\n'
            '4. 4단계 blockers 에 리뷰 지적에서 온 코드가 없고 review.open 이 2단계 n 과 같다\n'
            '5. 4단계 review.open 에 판정이 문제 아님인 처리 전 판정할 지적이 들어가지 않는다',
     judge=['가상', '가상', '가상', '서버', '서버'],
     req=['BID-COMP-004'], fc=['BID-COMP-004', 'BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='Medium', probe=P174['IT-10-135'], src=['CR-174', 'CR-212']),

dict(id='IT-10-136', flow='절 다시 쓰기', kind='정상', title='관리자가 절 하나를 재생성하면 작성과 검증이 끝난 뒤 문서가 묶여 문서 PDF 에 고친 글이 나온다',
     pre='관리자 계정, 관리자 검토 상태의 시험 고객 입찰 건 1건, Aimbase 절 작성과 절 검증 워크플로우가 도는 상태',
     steps='1. 관리자 /documents/{문서 id}/sections 에서 절 X 의 [재생성] 을 누른다\n'
           '2. X 의 proposal_section 줄의 fix_notes_json 을 조회한다\n'
           '3. X 의 작성과 검증이 끝날 때까지 기다린다\n'
           '4. 그 문서의 판 목록과 X 의 검증 기록을 조회한다\n'
           '5. 관리자 /documents/{문서 id}/edit 에서 [PDF] 를 받아 X 의 글을 찾는다',
     expect='1. 2단계 fix_notes_json 이 비어 있다\n'
            '2. 4단계 그 문서의 마지막 판 번호가 1단계 전보다 1 크다\n'
            '3. 4단계 마지막 판이 X 의 마지막 검증 기록 뒤에 만들어졌다\n'
            '4. 5단계 PDF 의 X 글이 3단계 뒤 X 의 절 화면 본문과 같다',
     judge=['서버', '서버', '서버', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High', probe=P174['IT-10-136']),

dict(id='IT-10-137', flow='절 다시 쓰기', kind='정상', title='절 검증 FAIL 뒤 자동 다시 쓰기는 앞 검증이 근거 밖이라고 본 문장을 고칠 것으로 싣는다',
     pre='관리자 계정, 절 검증이 FAIL 이 되어 자동 다시 쓰기가 돈 절 X 가 있는 입찰 건 1건',
     steps='1. X 의 FAIL 검증 기록에서 근거 밖 문장을 조회한다\n'
           '2. 자동 다시 쓰기 시작 뒤 X 의 proposal_section 줄의 fix_notes_json 을 조회한다\n'
           '3. 자동 다시 쓰기가 끝난 뒤 X 의 절 화면 본문을 읽는다',
     expect='1. 2단계 fix_notes_json 의 source 가 VERIFY 이고 items 의 sentence 가 1단계 문장과 같다\n'
            '2. 3단계 본문에 1단계 문장이 그대로 남아 있지 않다',
     judge=['서버', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='Medium', probe=P174['IT-10-137']),

# CR-173 4회차 문서 서식(BIZ-152), 서식대로 그리기와 Word 파일(BIZ-153), 쪽수 제한 검사(BIZ-148). 서식 값을 고르는 일은
# 목차 설계 AI 가 하고 PDF 의 쪽 크기, 글꼴, 여백은 조회 실행기가 읽지 못해 사람이 보는 것은 합동, 수치는 단위로 본다
dict(id='IT-10-138', flow='문서 서식', kind='정상', title='공고에 서식 지시가 있으면 목차 설계가 문서마다 서식 값을 근거 사실 이름과 함께 남긴다',
     pre='관리자 계정, 공고 사실에 쪽수 제한과 글자 크기 지시가 있는 공고의 시험 고객 입찰 건 1건, 목차 설계가 끝나 확정 대기이거나 그 뒤 단계',
     steps='1. 그 건의 문서마다 bid_documents.submission_format_json 을 조회한다\n'
           '2. 그 공고의 notices.extracted_facts_json 에서 1단계 sources 의 사실 이름을 찾는다',
     expect='1. 1단계 기술 문서의 pageLimit 이 비어 있지 않고 그 숫자가 sources.pageLimit 이름의 공고 사실 글에 있다\n'
            '2. 1단계 모든 문서에서 값이 있는 칸마다 sources 에 같은 칸 이름의 근거 사실 이름이 있다\n'
            '3. 2단계 1단계 sources 의 사실 이름이 모두 그 공고의 공고 사실 이름에 있다',
     judge=['서버', '서버', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='', pri='High', probe=P1734['IT-10-138']),

dict(id='IT-10-139', flow='문서 서식', kind='예외', title='공고 사실에 없는 서식 값이나 허용 범위 밖 값은 그 값만 버리고 이유를 알리며 목차는 저장된다',
     pre='단위시험 환경, 공고 사실 "서식 규격" 글이 "Times New Roman 12pt, Letter (8.5x11), 1 inch margins" 인 입찰 건',
     steps='1. 목차 저장 도구에 장 하나 절 둘과 bodyFontPt 11, sources.bodyFontPt "서식 규격" 을 실어 부른다\n'
           '2. 사실 글을 "6pt" 로 바꾼 건에 목차 저장 도구를 bodyFontPt 6, sources.bodyFontPt "서식 규격" 으로 부른다\n'
           '3. 목차 저장 도구에 submissionFormat 을 객체가 아닌 JSON 글로 실어 부른다\n'
           '4. 1단계 문서를 PDF 로 그린다',
     expect='1. 1단계 응답 formatErrors 에 칸 bodyFontPt, 값 11, 이유 NOT_IN_FACT 한 줄이 있다\n'
            '2. 1단계 장 하나 절 둘이 저장된다\n'
            '3. 2단계 응답 formatErrors 의 이유가 OUT_OF_RANGE 이고 저장된 bodyFontPt 가 비어 있다\n'
            '4. 3단계 응답 formatErrors 가 비어 있고 JSON 글의 값이 저장된다\n'
            '5. 4단계 PDF 본문 글자 크기가 기본값 12pt 다',
     judge=['단위', '단위', '단위', '단위', '단위'],
     req=['BID-DOC-001'], fc=['BID-DOC-001', 'BID-EDIT-003'], screen='', pri='Medium'),

dict(id='IT-10-140', flow='문서 서식', kind='정상', title='문서 서식이 있는 문서의 PDF 는 그 서식의 용지, 여백, 글꼴, 글자 크기로 나온다',
     pre='관리자 계정, IT-10-138 의 건(기술 문서 서식에 용지, 여백, 본문 글꼴, 본문 크기, 표 글자 최소 크기가 있음)',
     steps='1. 기술 문서의 서식 값을 적어 둔다\n'
           '2. 관리자 /documents/{기술 문서 id}/edit 에서 [PDF] 를 눌러 받은 파일을 연다\n'
           '3. PDF 보기 프로그램의 문서 속성에서 쪽 크기와 글꼴 목록을 본다',
     expect='1. 3단계 쪽 크기가 1단계 용지 크기(LETTER 면 8.5 x 11인치, A4 면 210 x 297mm)다\n'
            '2. 3단계 글꼴 목록에 1단계 글꼴과 글자 폭이 같은 글꼴(Calibri 면 Carlito, Arial 이면 Liberation Sans, Times New Roman 이면 Liberation Serif)이 있다\n'
            '3. 2단계 PDF 의 본문 왼쪽 여백이 1단계 왼쪽 여백 값이다\n'
            '4. 2단계 PDF 의 본문 글자 크기가 1단계 본문 크기다\n'
            '5. 2단계 PDF 의 표 글자 크기가 본문 크기보다 2pt 작은 크기와 1단계 표 글자 최소 크기 가운데 큰 쪽이다',
     judge=['합동', '합동', '단위', '단위', '단위'],
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-141', flow='Word 파일', kind='정상', title='[Word] 로 받은 파일은 PDF 와 같은 판의 글을 같은 서식으로 담고 붙임 자리에 파일 이름과 쪽 한 줄이 있다',
     pre='관리자 계정, IT-10-138 의 기술 문서(문서 서식이 있고 증빙 붙임이 든 절 하나 이상)',
     steps='1. 관리자 /documents/{기술 문서 id}/edit 를 연다\n'
           '2. [Word] 를 누른다\n'
           '3. 받은 파일을 Word 로 연다\n'
           '4. 같은 화면에서 [PDF] 를 눌러 받은 파일을 연다',
     expect='1. 1단계 [PDF] 단추 바로 오른쪽에 [Word] 단추가 있다\n'
            '2. 2단계 이름이 "<문서 종류>_v<판 번호>.docx" 인 파일 하나가 내려받아진다\n'
            '3. 3단계 Word 의 용지 크기가 그 문서 서식의 용지다\n'
            '4. 3단계 Word 의 네 여백이 그 문서 서식의 여백 값이다\n'
            '5. 3단계 본문 글자의 글꼴 상자가 그 문서 서식의 글꼴 이름과 본문 크기(예: Calibri, 11)다\n'
            '6. 3단계 에디터의 표가 Word 에서 칸을 눌러 글을 고칠 수 있는 표로 들어 있다\n'
            '7. 3단계 붙임 자리마다 "Attachment: <파일 이름> (page n)" 이나 "(pages n-m)" 한 줄이 있고 고객 서류의 원본 쪽 그림은 없다\n'
            '8. 3단계 Word 의 장 제목과 절 제목이 4단계 PDF 의 장 제목, 절 제목과 같은 차례로 같다',
     judge=['가상', '가상', '합동', '합동', '합동', '합동', '합동', '합동'],
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-142', flow='Word 파일', kind='예외', title='붙일 서류 파일이 없으면 Word 파일도 받아지지 않고 편집 화면에 빠진 서류와 쪽이 줄마다 보인다',
     pre='로컬 환경, 관리자 계정, IT-10-119 의 기술 문서(붙임 PDF 고객 서류 파일을 저장소에서 치움)',
     steps='1. 관리자 /documents/{문서 id}/edit 에서 [Word] 를 누른다',
     expect='1. 파일이 받아지지 않는다\n'
            '2. 편집 화면 오류 상자 첫 줄이 "붙일 고객 서류의 파일이나 쪽을 찾지 못했습니다" 이다\n'
            '3. 같은 상자 다음 줄이 "<PDF 파일 이름> 2~3쪽: 서류 파일을 찾지 못했습니다" 이다',
     judge=['가상', '가상', '가상'],
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='Medium'),

dict(id='IT-10-143', flow='Word 파일', kind='예외', title='회원 토큰으로는 문서 Word 파일과 PDF 를 받을 수 없다',
     pre='회원 계정 로그인 토큰, 시험 고객 입찰 건의 문서 1건',
     steps='1. 회원 토큰으로 GET /api/bid-documents/{id}/export/docx 를 부른다\n'
           '2. 회원 토큰으로 GET /api/bid-documents/{id}/export/pdf 를 부른다',
     expect='1. 1단계 응답이 403 이고 파일이 오지 않는다\n'
            '2. 2단계 응답이 403 이고 파일이 오지 않는다',
     judge=['서버', '서버'],
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='', pri='High', probe=P1734['IT-10-143']),

dict(id='IT-10-144', flow='최종 파일 검사', kind='예외', title='쪽수 제한을 넘은 문서 PDF 는 최종 파일 검사에서 쪽수 제한을 넘은 파일로 걸리고 센 쪽수와 제한이 보이며 제출 가능이 아니다',
     pre='로컬 환경, 관리자 계정, 관리자 검토 상태의 입찰 건 1건(기술 문서 서식의 쪽수 제한이 그 문서 PDF 의 센 쪽수보다 작음)',
     steps='1. 관리자 /bid-requests/{id} 의 제출 검사 영역에서 [최종 파일 검사] 를 누르고 끝날 때까지 기다린다\n'
           '2. 기술 문서 PDF 줄의 [펼치기] 를 누른다\n'
           '3. GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 1단계 판정 머리 막는 이유에 "쪽수 제한을 넘은 파일" 이 있다\n'
            '2. 2단계 펼친 줄에 "쪽수 제한을 넘은 파일" 과 "<센 쪽수>쪽 / 제한 <쪽수 제한>쪽" 이 있다\n'
            '3. 2단계 센 쪽수가 PDF 전체 쪽 수에서 문서 서식의 쪽수에서 빼는 것(서버가 그린 표지, 고객 서류 붙임)에 적힌 쪽을 뺀 수다\n'
            '4. 3단계 submittable 이 false 이고 blockers 에 FINAL_PAGE_LIMIT 이 있다',
     judge=['가상', '가상', '단위', '단위'],
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-145', flow='최종 파일 검사', kind='정상', title='쪽수 제한 안의 문서는 쪽수 제한으로 걸리지 않고 빼는 것에 적힌 표지와 붙임 쪽은 세지 않는다',
     pre='관리자 계정, IT-10-138 의 건이 관리자 검토 상태(기술 문서 서식에 쪽수 제한이 있고 기술 문서 PDF 쪽 수가 그 제한 이하)',
     steps='1. 관리자 /bid-requests/{id} 에서 [최종 파일 검사] 를 누르고 끝날 때까지 기다린다\n'
           '2. 그 건의 마지막 final_file_checks 줄의 result_json 을 조회한다\n'
           '3. 표지 1쪽, 본문이 쪽수 제한과 같은 쪽 수, 붙임 2쪽이고 빼는 것에 표지와 붙임이 적힌 문서로 최종 파일 검사를 돌린다',
     expect='1. 1단계 판정 머리 막는 이유에 "쪽수 제한을 넘은 파일" 이 없다\n'
            '2. 2단계 기술 문서 PDF 파일의 counts 에 FINAL_PAGE_LIMIT 이 없다\n'
            '3. 3단계 전체 쪽 수가 쪽수 제한을 넘어도 FINAL_PAGE_LIMIT 이 없다',
     judge=['가상', '서버', '단위'],
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium', probe=P1734['IT-10-145']),

dict(id='IT-10-146', flow='결정 조건 전달', kind='정상', title='승인된 수주 전략의 고객 확인이 절 작성과 검증에 실리고 확인한 조건을 아직 할 일로 보고 환각으로 잡지 않는다',
     pre='관리자 계정, 결정 조건마다 고객 확인을 기록하고 다시 쓰기 회차를 승인한 조건부 Go 입찰 건 1건(자료실 풀셋트 두 번째 건), 서버 단위시험 환경',
     steps='1. 고객 확인 1건이 있는 입찰 건의 절로 절 작성 입력과 절 검증 입력 단위시험을 돌린다\n'
           '2. 그 입찰 건을 작성한 뒤 고객 확인이 있는 조건에 걸린 절의 마지막 사실 검증 기록을 조회한다\n'
           '3. 같은 절 본문에서 그 조건을 다룬 문장을 읽는다',
     expect='1. 1단계 두 입력의 conditionConfirmations 가 같은 1건이고 condition, note, confirmedAt 이 기록한 값이다\n'
            '2. 1단계 두 입력의 decisionConditions 가 입찰 분석의 결정 조건 글 그대로다\n'
            '3. 2단계 hallucinations 에 그 조건을 아직 확인할 것이라는 이유로 잡은 줄이 없다\n'
            '4. 3단계 그 조건의 문장에 나오는 수치, 이름, 날짜가 고객 확인 내용의 글자와 같다\n'
            '5. 3단계 고객 확인 내용과 고객 서류 어디에도 없는 회사 사실(서류마다 다른 표기를 하나로 맞췄다는 문장 등)이 그 문장에 없다',
     judge=['단위', '단위', '합동', '합동', '합동'],
     req=['BID-DOC-009'], fc=['BID-DOC-009'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-147', flow='결정 조건 전달', kind='예외', title='승인 전 회차, 다른 입찰 분석 회차, 회차 시작 뒤 기록, 지금 결정 조건에 없는 글의 고객 확인은 절 작성에 넘기지 않는다',
     pre='서버 단위시험 환경',
     steps='1. 지금 수주 전략 회차가 작성 완료이고 승인 전인 입력으로 고객 확인 목록 단위시험을 돌린다\n'
           '2. 기록이 앞 입찰 분석 회차에 묶이고 지금 입찰 분석은 결정을 다시 저장한 새 회차인 입력으로 돌린다\n'
           '3. 기록 시각이 지금 회차 시작보다 뒤인 입력으로 돌린다\n'
           '4. 기록의 조건 글이 지금 입찰 분석의 결정 조건에 없는 입력으로 돌린다',
     expect='1. 1단계 conditionConfirmations 가 빈 목록이다\n'
            '2. 2단계 conditionConfirmations 가 빈 목록이다\n'
            '3. 3단계 conditionConfirmations 가 빈 목록이다\n'
            '4. 4단계 conditionConfirmations 가 빈 목록이다',
     judge=['단위', '단위', '단위', '단위'],
     req=['BID-DOC-009'], fc=['BID-DOC-009'], screen='', pri='Medium'),

dict(id='IT-10-148', flow='목차와 절 기획', kind='정상', title='평가 항목이 없는 정부 양식 줄이 있는 공고도 기술 제안서에 양식 줄을 걸지 않고 목차를 확정한다',
     pre='관리자 계정, 시험 공고문 W91QVN21R0214-SIM(맡는 쪽 SYSTEM_FORM 인 매트릭스 줄 26개, 모두 평가 항목 없음)의 GENERATING 입찰 건 1건, '
         '기획 회차가 확정 전, Aimbase 목차 설계 워크플로우가 도는 상태',
     steps='1. 관리자 화면 메뉴 [입찰 요청] 에서 그 건을 열고 목차와 절 기획 영역의 [다시 기획] 을 지시 없이 확인한다\n'
           '2. 확정 대기가 되면 관리자 토큰으로 GET /admin/bid-requests/{id}/proposal-planning 을 부른다\n'
           '3. 목차와 절 기획 영역의 [목차 확정] 을 누른다',
     expect='1. 2단계 기술 제안서 문서의 절 requirementRefs 에 맡는 쪽이 SYSTEM_FORM 인 줄의 REQ ID 가 하나도 없다\n'
            '2. 2단계 정부 양식 문서의 절 requirementRefs 를 모으면 SYSTEM_FORM 줄 26개의 REQ ID 가 모두 있다\n'
            '3. 2단계 confirmBlockers 에 reason 이 REQ_UNASSIGNED 인 사유가 없다\n'
            '4. 3단계 뒤 영역 머리 상태가 "확정" 이다',
     judge=['서버', '서버', '서버', '가상'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-149', flow='목차와 절 기획', kind='정상', title='섹션 기획서가 근거로 적은 고객 서류는 그 절의 근거 서류가 되어 절 작성과 검증이 받는다',
     pre='관리자 계정, 고객 서류 7건을 모두 읽은 Rodriguez 시험 공고문 W91QVN21R0214-SIM 의 GENERATING 입찰 건 1건, 서버 단위시험 환경, Aimbase 절 기획 워크플로우가 도는 상태',
     steps='1. 근거 서류가 없는 절의 섹션 기획서 수행 내용 근거 서류에 그 건의 읽은 서류를 넣어 저장하는 단위시험을 돌린다\n'
           '2. 수행 내용 근거 서류에 읽는 중인 서류와 다른 입찰 건의 서류를 넣어 저장하는 단위시험을 돌린다\n'
           '3. 기획서 재료에 고객 서류 파일 이름만 적고 수행 내용 근거 서류는 비워 저장하는 단위시험을 돌린다\n'
           '4. 관리자 화면 메뉴 [입찰 요청] 에서 그 건을 열고 목차와 절 기획 영역의 [다시 기획] 을 지시 없이 확인한다\n'
           '5. 확정 대기가 되면 상용 DB 에서 그 건의 절마다 섹션 기획서 글과 근거 서류 목록을 조회한다',
     expect='1. 1단계 그 절이 저장되고 절의 근거 서류에 넣은 서류가 더해진다\n'
            '2. 2단계 두 경우 모두 "이 건의 읽은 고객 서류가 아닙니다" 와 그 서류 번호로 그 절이 거부되고 근거 서류는 그대로다\n'
            '3. 3단계 "고객 서류 <파일 이름> 을 적었지만" 사유로 그 절이 거부된다\n'
            '4. 5단계 섹션 기획서 글에 나오는 고객 서류 파일 이름마다 그 이름의 서류가 그 절의 근거 서류에 있다\n'
            '5. 5단계 가격 절의 섹션 기획서가 임시 보관 장소나 등록 차량을 적었으면 가격 절의 get_section_context 응답 sourceDocuments 나 clientDocuments 에 raw_2_trash_holding_area.pdf 와 raw_1_business_registration_permits.pdf 가 있다',
     judge=['단위', '단위', '단위', '서버', '서버'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-150', flow='AI 제안서 작성', kind='정상', title='절 검증은 수행 방법 약속을 환각으로 세지 않고 근거 없는 회사 사실만 환각으로 센다',
     pre='관리자 계정, IT-10-149 를 마치고 목차를 확정해 절 작성까지 끝난 Rodriguez 시험 입찰 건 1건, Aimbase 절 검증 워크플로우가 도는 상태',
     steps='1. 상용 DB 에서 그 건의 기술 제안서 인력 절(Personnel Qualification)의 마지막 사실 검증 기록을 조회한다\n'
           '2. 같은 절 본문에서 계약관리자의 출입증 확인, 대리 대응, 안전 교육 기록처럼 앞으로 하겠다는 수행 방법 문장을 읽는다\n'
           '3. 같은 건의 모든 절의 마지막 사실 검증 기록 hallucinations 를 모아 읽는다',
     expect='1. 1단계 hallucinations 에 수행 방법 약속이 출처에 없다는 이유만으로 잡은 줄이 없다\n'
            '2. 2단계 그 문장들에 근거 서류와 회원 회사 칸에 없는 인원 수, 이름, 자격, 보유 장비가 없다\n'
            '3. 3단계 이미 가지고 있다거나 이미 하고 있다고 쓴 회사 사실 가운데 근거 서류에 없는 것은 hallucinations 에 잡혀 있다',
     judge=['합동', '합동', '합동'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-151', flow='AI 제안서 작성', kind='정상', title='절 작성과 절 검증은 그 절 근거 서류 밖의 읽은 고객 서류 사실도 회사 사실의 근거로 받는다',
     pre='관리자 계정, 서버 단위시험 환경, 수주 전략부터 다시 돌려 절 작성과 검증까지 끝난 Rodriguez 시험 입찰 건 1건(가격 절이 임시 보관 장소와 등록 차량을 재료로 씀), Aimbase 절 작성과 절 검증 워크플로우가 도는 상태',
     steps='1. 근거 서류가 R1 인 절로 절 작성 입력과 절 검증 입력을 부르는 단위시험을 돌린다(그 건의 서류 R1, R2 읽음, R3 실패)\n'
           '2. 근거 서류가 없는 절을 검증한 뒤 그 입찰에 읽은 고객 서류 하나를 더하고 제출 검사를 부르는 단위시험을 돌린다\n'
           '3. 상용 DB 에서 그 건 가격 절의 마지막 사실 검증 기록과 절 상태를 조회한다',
     expect='1. 1단계 두 응답의 clientDocuments 에 R2 만 있고 사실마다 category, key, value, page 만 있다\n'
            '2. 2단계 그 절에 걸린 줄이 검증 못 함이다\n'
            '3. 3단계 hallucinations 에 15톤 임시보관장소와 수집·운반 차량 3대를 근거 없음으로 잡은 줄이 없다',
     judge=['단위', '단위', '서버'],
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-152', flow='입찰 분석', kind='정상', title='신청 뒤 공고문을 숨겨도 입찰 건은 분석이 끝난 그 공고문으로 진행한다',
     pre='관리자 계정, 서버 단위시험 환경, 공개 공고문으로 신청한 뒤 관리자가 그 공고문을 숨긴 입찰 건 1건(공고문 분석 완료, 정부 양식 줄 있음)',
     steps='1. 관리자 GET /admin/bid-requests/{id} 를 부른다\n'
           '2. 숨긴 공고문 건으로 입찰 분석 입력과 수주 전략 입력을 만드는 단위시험을 돌린다\n'
           '3. 숨긴 공고문 건으로 문서 구성을 만드는 단위시험을 돌린다\n'
           '4. 관리자 입찰 건 상세의 입찰 분석 영역에서 요구 항목 줄을 본다',
     expect='1. 1단계 응답의 noticeId 가 숨긴 그 공고문 번호다\n'
            '2. 2단계 두 입력에 그 공고문의 평가 항목 구조와 공고 사실이 실리고 빈 값이 아니다\n'
            '3. 3단계 문서 구성 끝에 정부 양식 문서가 있고 기본 구성(표지, 기술 제안서)이 아니다\n'
            '4. 4단계 요구 항목 줄마다 REQ ID 옆에 그 요구의 원문 문장이 보인다',
     judge=['서버', '단위', '단위', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High',
     # 원본 공고의 분석이 끝난 공고문 가운데 가장 늦은 것이 숨긴 공고문인 입찰 건. 읽기만 한다
     probe={1: dict(steps=[('sql', f"SELECT {uuid_of('br.id')} AS id, {uuid_of('n.id')} AS notice FROM bid_requests br "
                                   "JOIN notices n ON n.opportunity_id = br.opportunity_id "
                                   "WHERE n.visibility = 'HIDDEN' AND n.generation_status = 'COMPLETED' AND NOT EXISTS ("
                                   "SELECT 1 FROM notices n2 WHERE n2.opportunity_id = n.opportunity_id AND n2.generation_status = 'COMPLETED' "
                                   "AND n2.analyzed_at > n.analyzed_at) ORDER BY br.created_at DESC LIMIT 1"),
                           ('api', ADMIN, 'GET', '/api/admin/bid-requests/{val:0:id}')],
                    need="len(r[0]) > 0",
                    check="r[1]['status'] == 200 and r[1]['body'].get('noticeId') == r[0][0]['notice']")}),

dict(id='IT-10-153', flow='입찰 분석', kind='예외', title='분석이 끝난 공고문이 없으면 입찰 분석을 시작하지 않고 관리자 화면에 사유를 보인다',
     pre='서버 단위시험 환경, 분석 단계에 들어가는 입찰 건 1건(그 원본 공고의 공고문이 다시 분석 중), 관리자 화면 가상 시험 환경',
     steps='1. 그 건을 분석 단계로 넣는 단위시험을 돌린다(읽을 고객 서류 없음)\n'
           '2. 다시 분석을 두 번 요청하는 단위시험을 돌린다\n'
           '3. 입찰 분석 개요를 부르는 단위시험을 돌린다\n'
           '4. 관리자 입찰 건 상세의 입찰 분석 영역을 개요 noticeReady false, 회차 없음으로 그린다',
     expect='1. 1단계 뒤 그 건의 입찰 분석 회차가 없다\n'
            '2. 2단계 두 요청 모두 409 BID_ANALYSIS_NOT_ALLOWED, reason NOTICE_NOT_READY 이고 회차가 생기지 않는다\n'
            '3. 3단계 개요의 noticeReady 가 false 다\n'
            '4. 4단계 영역에 "공고 분석이 끝나야 입찰 분석을 시작합니다" 가 보이고 [다시 분석] 을 누를 수 없다',
     judge=['단위', '단위', '단위', '가상'],
     req=['BID-DOC-006'], fc=['BID-DOC-006'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-154', flow='수주 전략', kind='예외', title='분석이 끝난 공고문이 없으면 Go 결정을 저장해도 수주 전략을 시작하지 않고 작성 단추를 막는다',
     pre='서버 단위시험 환경, 분석 단계의 입찰 건 1건(입찰 분석 완료, 그 원본 공고에 공고문 없음), 관리자 화면 가상 시험 환경',
     steps='1. 관리자 결정을 Go 로 저장하는 단위시험을 돌린다\n'
           '2. 수주 전략 개요를 부르는 단위시험을 돌린다\n'
           '3. 수주 전략 다시 쓰기를 요청하는 단위시험을 돌린다\n'
           '4. 관리자 입찰 건 상세의 수주 전략 영역을 canStart false, startBlockers NOTICE_NOT_READY 로 그린다',
     expect='1. 1단계 결정은 저장되고 수주 전략 회차가 없다\n'
            '2. 2단계 개요의 canStart 가 false 이고 startBlockers 에 NOTICE_NOT_READY 가 있다\n'
            '3. 3단계 요청이 409 이고 사유가 NOTICE_NOT_READY 다\n'
            '4. 4단계 영역에 "공고 분석이 끝나야 수주 전략을 작성할 수 있습니다" 가 보이고 [작성] 이 없다',
     judge=['단위', '단위', '단위', '가상'],
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-155', flow='목차와 절 기획', kind='예외', title='분석이 끝난 공고문이 없으면 문서 작성 중 전환, 다시 기획, 목차 확정을 막는다',
     pre='서버 단위시험 환경, 분석 단계 가드(읽기, 결정, 전략)를 모두 통과한 입찰 건 1건과 확정 대기 기획 회차가 있는 문서 작성 중 건 1건(둘 다 공고문 다시 분석 실패), 관리자 화면 가상 시험 환경',
     steps='1. 분석 단계 건을 문서 작성 중으로 전환하는 단위시험을 돌린다\n'
           '2. 관리자 검토 건을 문서 작성 중으로 전환하는 단위시험을 돌린다\n'
           '3. 문서 작성 중 건의 목차 개요를 부르는 단위시험을 돌린다\n'
           '4. 관리자 입찰 건 상세에서 전환을 눌러 409 NOTICE_NOT_READY 를 받는다\n'
           '5. 목차 영역을 confirmBlockers NOTICE_NOT_READY 로 그린다',
     expect='1. 1단계 요청이 409 NOTICE_NOT_READY 이고 상태는 분석 중 그대로이며 기획 회차가 생기지 않는다\n'
            '2. 2단계 요청도 409 NOTICE_NOT_READY 이고 상태는 관리자 검토 그대로다\n'
            '3. 3단계 rerunBlockers 와 confirmBlockers 에 NOTICE_NOT_READY 가 있고 확정 요청은 거부되어 절 작성이 시작되지 않는다\n'
            '4. 4단계 "공고 분석이 끝나야 문서를 작성할 수 있습니다" 알림이 뜬다\n'
            '5. 5단계 목차 영역에 "공고 분석이 끝나야 기획하고 확정할 수 있습니다" 가 보이고 [확정] 을 누를 수 없다',
     judge=['단위', '단위', '단위', '가상', '가상'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-156', flow='제안서 절 관리', kind='예외', title='분석이 끝난 공고문이 없으면 절 다시 쓰기, 절 다시 검증, 문서 하나 다시 만들기를 막는다',
     pre='서버 단위시험 환경, 관리자 검토 단계의 입찰 건 1건(절과 문서 있음, 그 원본 공고의 공고문이 다시 분석 중), 관리자 화면 가상 시험 환경',
     steps='1. 절 다시 쓰기를 요청하는 단위시험을 돌린다\n'
           '2. 절 다시 검증을 요청하는 단위시험을 돌린다\n'
           '3. 문서 하나 다시 만들기를 요청하는 단위시험을 돌린다\n'
           '4. 관리자 화면에서 절 다시 쓰기를 눌러 409 NOTICE_NOT_READY 를 받는다',
     expect='1. 1단계 요청이 409 이고 error 가 NOTICE_NOT_READY 이며 절 작성 워크플로우를 부르지 않는다\n'
            '2. 2단계 요청이 409 이고 error 가 NOTICE_NOT_READY 이며 절 검증 워크플로우를 부르지 않는다\n'
            '3. 3단계 요청이 409 이고 error 가 NOTICE_NOT_READY 이며 문서 생성을 부르지 않는다\n'
            '4. 4단계 "공고 분석이 끝나야 문서를 작성할 수 있습니다" 알림이 뜬다',
     judge=['단위', '단위', '단위', '가상'],
     req=['BID-DOC-011'], fc=['BID-DOC-011'], screen='관리자 /documents/{id}/sections', pri='Medium'),

dict(id='IT-10-157', flow='전체 리뷰', kind='예외', title='분석이 끝난 공고문이 없으면 전체 리뷰 시작과 지적 반영을 막는다',
     pre='서버 단위시험 환경, 관리자 검토 단계의 입찰 건 1건(모든 절 작성 완료, 처리 전 지적이 있는 리뷰 회차, 그 원본 공고에 공고문 없음), 관리자 화면 가상 시험 환경',
     steps='1. 전체 리뷰 시작을 요청하는 단위시험을 돌린다\n'
           '2. 처리 전 지적 둘의 반영을 요청하는 단위시험을 돌린다\n'
           '3. 관리자 입찰 건 상세의 전체 리뷰 영역을 notStartableReason REVIEW_NOTICE_NOT_READY 로 그린다\n'
           '4. 같은 영역에서 반영을 눌러 지적마다 NOTICE_NOT_READY 거부를 받는다',
     expect='1. 1단계 요청이 409 REVIEW_NOT_STARTABLE, reason REVIEW_NOTICE_NOT_READY 이고 리뷰 회차가 생기지 않는다\n'
            '2. 2단계 두 지적 모두 사유 NOTICE_NOT_READY 로 거부되고 지적 상태와 절 상태가 그대로다\n'
            '3. 3단계 영역에 "공고 분석이 끝나야 리뷰할 수 있습니다" 가 보이고 [전체 리뷰] 를 누를 수 없다\n'
            '4. 4단계 지적마다 "공고 분석이 끝나야 반영할 수 있습니다" 가 보인다',
     judge=['단위', '단위', '가상', '가상'],
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-10-158', flow='증빙 원본 붙임', kind='정상', title='한 문서 PDF 에 같은 고객 서류 쪽은 한 번만 붙고 뒤 자리는 앞에 붙인 쪽을 가리킨다',
     pre='서버 단위시험 환경(증빙 붙임이 묶인 기술 문서, 고객 서류 PDF 둘), 관리자 계정, 상용 Casey 2회차 입찰 건(같은 고객 서류 쪽을 여러 증빙 자리가 쓰는 기술 제안서)',
     steps='1. 같은 고객 서류 2~3쪽을 붙인 붙임 자리 둘 사이와 뒤에 글 문단이 있는 문서의 PDF 를 만드는 단위시험을 돌린다\n'
           '2. 앞 붙임 자리가 2~3쪽, 뒤 붙임 자리가 같은 서류 2~4쪽인 문서의 PDF 를 만드는 단위시험을 돌린다\n'
           '3. 서로 다른 고객 서류 둘의 2쪽을 붙인 문서의 PDF 를 만드는 단위시험을 돌린다\n'
           '4. 관리자 문서 편집 화면에서 Casey 2회차 입찰 건 기술 제안서의 [PDF] 를 눌러 받은 파일을 연다',
     expect='1. 1단계 PDF 에 고객 서류 원본 2쪽과 3쪽이 첫 붙임 자리에만 한 번씩 있다\n'
            '2. 1단계 두 번째 붙임 자리에 "Attachment: reg.pdf (pages 2-3) is included on pages 2-3 of this document" 한 줄이 있고 그 뒤에 원본 쪽이 다시 나오지 않는다\n'
            '3. 2단계 뒤 자리에 2~3쪽을 가리키는 한 줄이 있고 그 뒤에 원본 4쪽만 이어진다\n'
            '4. 3단계 두 서류의 2쪽이 각각 원본으로 이어지고 가리키는 줄이 없다\n'
            '5. 4단계 PDF 에서 붙인 고객 서류 쪽이 쪽마다 한 번씩만 있고, 같은 쪽을 다시 쓰는 증빙 자리마다 앞에 붙인 쪽 번호를 적은 "Attachment: <파일 이름> (pages a-b) is included on pages x-y of this document" 줄이 있다',
     judge=['단위', '단위', '단위', '단위', '합동'],
     pair={1: [1], 2: [1], 3: [2], 4: [3], 5: [4]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-159', flow='증빙 원본 붙임', kind='정상', title='필수 서류 칸의 고객 서류는 문서 PDF 와 Word 의 처음 붙임 자리에 전체가 붙는다',
     pre='서버 단위시험 환경(필수 서류 칸이 있는 입찰 건, 고객 서류 PDF), 관리자 계정, 상용 Casey 2회차 입찰 건(필수 서류 4종을 인용한 기술 제안서)',
     steps='1. 필수 서류 칸의 5쪽 서류를 앞 붙임 2~3쪽, 뒤 붙임 4쪽으로 둔 문서의 PDF 를 만드는 단위시험을 돌린다\n'
           '2. 내용이 같은 필수 서류 둘을 앞뒤 붙임에 하나씩 둔 문서의 PDF 를 만드는 단위시험을 돌린다\n'
           '3. 필수 서류 칸에 없는 5쪽 서류 2~3쪽을 붙인 문서의 PDF 를 만드는 단위시험을 돌린다\n'
           '4. 1단계와 같은 문서의 Word 파일을 만드는 단위시험을 돌린다\n'
           '5. 관리자 문서 편집 화면에서 Casey 2회차 입찰 건 기술 제안서의 [PDF] 를 눌러 받은 파일을 연다',
     expect='1. 1단계 PDF 의 앞 붙임 자리에 원본 1~5쪽이 차례로 한 번씩 있고, 뒤 붙임 자리에는 4쪽을 가리키는 "Attachment: req.pdf (page 4) is included on page N of this document" 줄만 있다\n'
            '2. 2단계 PDF 에 원본 쪽이 앞 붙임 자리에만 있고 뒤 붙임 자리는 가리키는 줄이다\n'
            '3. 3단계 PDF 에 원본 2쪽과 3쪽만 붙는다\n'
            '4. 4단계 Word 파일의 앞 붙임 줄이 "Attachment: req.pdf (pages 1-5)" 다\n'
            '5. 5단계 PDF 에 사업자등록과 허가 서류 29쪽, 임시보관장소 서류 14쪽, 수행 경험 서류 13쪽, 계약관리자 이력서 7쪽이 모두 한 번씩 붙어 있다',
     judge=['단위', '단위', '단위', '단위', '합동'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-160', flow='최종 파일 검사', kind='예외', title='어느 문서에도 붙지 않은 필수 서류는 최종 파일 검사가 막는다',
     pre='서버 단위시험 환경(필수 서류 칸 셋인 입찰 건), 관리자 계정, 상용 Casey 2회차 입찰 건(관리자 검토, 필수 서류가 모두 기술 제안서에 붙음)',
     steps='1. 필수 서류 칸 셋 가운데 하나는 문서에 붙고, 하나는 같은 내용의 다른 올림이 붙고, 하나는 어디에도 붙지 않은 입찰 건으로 최종 파일 검사를 돌리는 단위시험을 돌린다\n'
           '2. 최종 파일 검사 뒤 필수 서류 칸의 서류를 바꾸고 마지막 검사 결과를 읽는 단위시험을 돌린다\n'
           '3. 관리자 입찰 상세 제출 검사 영역에서 Casey 2회차 입찰 건의 [최종 파일 검사] 를 누른다',
     expect='1. 1단계 결과의 필수 서류 줄에 FINAL_UNATTACHED 가 1건이고 걸린 자리가 어디에도 붙지 않은 서류의 파일 이름이다\n'
            '2. 2단계 막는 사유가 FINAL_STALE 하나다\n'
            '3. 3단계 뒤 파일 목록에 "필수 서류" 줄이 있고, 판정 머리 막는 이유에 "파일에 붙지 않은 필수 서류" 가 없다',
     judge=['단위', '단위', '합동'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-10-161', flow='절 작성', kind='정상', title='다시 쓴 절 본문에 우리 쪽 부족을 밝히는 문장이 없고 확인할 사실은 자리표시로만 있다',
     pre='관리자 계정, 상용 Casey 2회차 입찰 건(사업 허가 절에 기간이 끝난 위탁 계약 둘과 확인할 허가 사실이 있음), 9차 지시문 반영 뒤',
     steps='1. 관리자 문서 편집 화면에서 Casey 2회차 입찰 건 기술 제안서의 사업 허가 절을 다시 쓴다\n'
           '2. 다시 쓴 절의 본문과 표 제목을 읽는다\n'
           '3. 제출 검사 영역에서 [최종 파일 검사] 를 누르고 기술 제안서 PDF 줄을 펼친다',
     expect='1. 2단계 본문과 표 제목에 "we do not count", "Until these are provided", "Open items" 처럼 무엇을 세지 않는지, 무엇을 쓰지 않는지, 무엇이 모자란지 밝히는 문장이 없다\n'
            '2. 2단계 본문에서 확인이 필요한 허가 사실과 계약 갱신 여부는 그 사실이 들어갈 문장 안의 "[Client data required: ...]" 로만 있다\n'
            '3. 3단계 파일에 남은 자리표시 목록에 2단계의 자리표시가 사업 허가 절 제목과 함께 나온다',
     judge=['합동', '합동', '합동'],
     pair={1: [2], 2: [2], 3: [3]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='High'),

# CR-210 11차 평가받는 문서의 표지, 목차 쪽, 간지(BIZ-153), 쪽수에서 빼는 것의 목차 쪽과 간지(BIZ-148, BIZ-152)
dict(id='IT-10-162', flow='PDF 내보내기', kind='정상', title='평가받는 문서의 PDF 는 표지, 목차 쪽, 장마다 간지를 두고 목차 줄의 쪽 번호가 그 제목이 있는 쪽이다',
     pre='관리자 계정, 상용 Casey 2회차 입찰 건 기술 제안서(문서 서식의 쪽수 제한이 비어 있고 장이 둘 이상), 11차 배포 뒤',
     steps='1. 관리자 /documents/{기술 제안서 id}/edit 에서 [PDF] 를 눌러 받은 파일을 연다\n'
           '2. 첫 쪽과 둘째 쪽을 본다\n'
           '3. 목차 쪽에서 첫 장, 가운데 절, 마지막 장의 줄을 골라 줄마다 적힌 쪽 번호의 쪽으로 간다\n'
           '4. 장 제목이 있는 쪽마다 바로 앞 쪽을 본다',
     expect='1. 2단계 첫 쪽이 표지이고 "Technical Proposal", 공고 번호, 공고 제목, 회사 이름, 날짜가 있으며 바닥에 "Page N of M" 이 없다\n'
            '2. 2단계 둘째 쪽 맨 위에 "Table of Contents" 가 있고 PDF 본문의 장 제목과 절 제목이 본문과 같은 차례로 한 줄씩 있으며 절 제목은 들여 쓰여 있다\n'
            '3. 3단계에서 간 쪽마다 그 목차 줄의 장 제목이나 절 제목이 있고 그 쪽 바닥 "Page N of M" 의 N 이 목차 줄의 쪽 번호다\n'
            '4. 4단계 앞 쪽마다 간지이고 간지에 그 장 제목, 그 장의 절 제목, 공고 제목이 있으며 바닥에 "Page N of M" 이 없다\n'
            '5. 2단계 목차 쪽 바닥 가운데에 "Page N of M" 이 있다',
     judge=['합동', '합동', '합동', '합동', '합동'],
     pair={1: [2], 2: [2], 3: [3], 4: [4], 5: [2]},
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='High'),

dict(id='IT-10-163', flow='Word 파일', kind='정상', title='평가받는 문서의 Word 파일은 PDF 와 같은 표지, 목차, 간지를 두고 표지와 간지 쪽에는 바닥글이 없다',
     pre='관리자 계정, IT-10-162 의 기술 제안서',
     steps='1. 관리자 /documents/{기술 제안서 id}/edit 에서 [Word] 를 눌러 받은 파일을 Word 로 연다\n'
           '2. 같은 화면에서 [PDF] 를 눌러 받은 파일을 연다\n'
           '3. Word 에서 목차를 마우스 오른쪽 단추로 누르고 [필드 업데이트] 에서 [페이지 번호만 업데이트] 를 고른다',
     expect='1. 1단계 첫 쪽이 2단계 PDF 표지와 같은 글의 표지이고 바닥글이 비어 있다\n'
            '2. 1단계 둘째 쪽 목차의 줄과 쪽 번호가 2단계 PDF 목차 쪽의 줄과 쪽 번호와 같다\n'
            '3. 1단계 장 제목 쪽마다 바로 앞 쪽이 간지이고 간지 쪽 바닥글이 비어 있다\n'
            '4. 3단계 뒤 목차 줄의 장 제목과 절 제목은 그대로이고 쪽 번호가 Word 바닥글의 쪽 번호와 맞게 바뀐다',
     judge=['합동', '합동', '합동', '합동'],
     pair={1: [1, 2], 2: [1, 2], 3: [1], 4: [3]},
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='Medium'),

dict(id='IT-10-164', flow='문서 서식', kind='예외', title='쪽수 제한이 있는 문서는 공고가 쪽수에서 빼 준 목차 쪽과 간지만 두고 최종 파일 검사가 그 쪽을 빼고 센다',
     pre='관리자 계정, 상용 25쪽 제한 입찰 건(공고 사실 "제출서류 구조" 가 표지와 목차를 쪽수에서 뺌, 기술 문서 서식의 쪽수에서 빼는 것이 TITLE_PAGE, CLIENT_ATTACHMENTS), 11차 배포 뒤',
     steps='1. 그 건 기술 문서의 [PDF] 를 눌러 받은 파일을 연다\n'
           '2. 제출 검사 영역에서 [최종 파일 검사] 를 누르고 기술 문서 줄의 센 쪽수를 본다\n'
           '3. 그 건을 다시 기획해 목차 설계가 끝난 뒤 기술 문서의 문서 서식을 본다\n'
           '4. 기술 문서의 [PDF] 를 다시 받아 연다\n'
           '5. 쪽수에서 빼는 것에 표지, 목차 쪽, 간지가 있는 문서를 최종 파일 검사로 센다(단위시험)',
     expect='1. 1단계 PDF 첫 쪽이 표지이고 목차 쪽과 간지가 없다\n'
            '2. 2단계 센 쪽수가 1단계 PDF 전체 쪽 수에서 표지와 붙임 쪽을 뺀 값이다\n'
            '3. 3단계 쪽수에서 빼는 것에 TABLE_OF_CONTENTS 가 있고 DIVIDERS 는 없다\n'
            '4. 4단계 PDF 에 표지 다음 목차 쪽이 있고 간지는 없다\n'
            '5. 5단계 센 쪽수가 전체 쪽 수에서 표지, 목차 쪽, 간지를 뺀 값이고 쪽수에서 빼는 것에 없는 붙임 쪽은 센다',
     judge=['합동', '합동', '서버', '합동', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-EDIT-003', 'BID-DOC-001'], fc=['BID-EDIT-003', 'BID-DOC-001'], screen='관리자 /documents/{id}/edit', pri='Medium'),

dict(id='IT-10-165', flow='PDF 내보내기', kind='예외', title='평가받지 않는 문서는 지금처럼 표지, 목차 쪽, 간지가 없고 장이 적은 평가받는 문서는 간지나 목차 쪽이 빠진다',
     pre='관리자 계정, 상용 Casey 2회차 입찰 건의 정부 양식 문서(표지 요구 없음), 11차 배포 뒤',
     steps='1. 정부 양식 문서의 [PDF] 를 눌러 받은 파일을 연다\n'
           '2. 장 하나, 장 제목과 절 제목 없음, 첫 장 제목 앞 글이 있는 평가받는 문서를 PDF 로 그린다(단위시험)',
     expect='1. 1단계 첫 쪽이 본문 첫 양식이고 표지, 목차 쪽, 간지가 없다\n'
            '2. 2단계 장이 하나인 문서의 PDF 는 표지, 목차 쪽, 본문 차례이고 간지가 없다\n'
            '3. 2단계 장 제목과 절 제목이 없는 문서의 PDF 는 표지 다음 쪽이 본문이다\n'
            '4. 2단계 첫 장 제목 앞에 글이 있는 문서의 PDF 는 그 글이 목차 쪽 다음, 첫 간지 앞에 있다',
     judge=['합동', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [2], 4: [2]},
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='Medium'),
dict(id='IT-10-166', flow='PDF 내보내기', kind='예외', title='절 작성이 블록 안 제목을 절 제목과 같은 단계로 써도 목차와 간지에는 장 제목과 절 제목만 오른다',
     pre='관리자 계정, 상용 Casey 2회차 입찰 건 기술 제안서(블록 안 제목을 2단계로 쓴 절이 있음), 12차 배포 뒤 관리자가 다시 묶은 판',
     steps='1. 문서 편집 화면에서 [PDF] 를 눌러 받은 파일의 목차 쪽을 보고, 제안서 Section 관리 화면의 장 제목과 절 제목과 맞대 본다\n'
           '2. 같은 PDF 에서 첫 장 간지와 그 다음 쪽을 본다\n'
           '3. 블록 안 제목을 2단계와 3단계로 쓴 절과 단계 없이 쓴 절을 묶는다(단위시험)\n'
           '4. 블록 안 제목에 다른 속성이 있는 절을 묶는다(단위시험)',
     expect='1. 1단계 목차 줄이 Section 관리 화면의 장 제목과 절 제목뿐이고 "1. Holding Area Approval and the 140-Ton Minimum" 같은 본문 안 제목과 절 제목을 되풀이한 줄이 없다\n'
            '2. 2단계 첫 장 간지가 한 쪽이고 그 장의 절 제목만 있으며 바로 다음 쪽 맨 위가 그 장 제목이다\n'
            '3. 3단계 묶은 문서의 블록 안 제목은 모두 3단계 이하이고 절 안 제목끼리의 높낮이(2단계 아래 3단계)는 그대로이며 목차와 간지에 오르는 제목은 장 제목과 절 제목뿐이다\n'
            '4. 4단계 묶은 문서의 블록 안 제목은 단계만 바뀌고 다른 속성은 그대로이며 블록에 저장된 내용은 바뀌지 않는다',
     judge=['합동', '합동', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-EDIT-003'], fc=['BID-EDIT-003'], screen='관리자 /documents/{id}/edit', pri='Medium'),

dict(id='IT-10-167', flow='제안서 절 관리', kind='정상', title='제안서 Section 관리에서 다시 묶으면 AI 없이 지금 절 본문으로 새 문서 버전이 저장된다',
     pre='관리자 계정, 관리자 검토 중인 입찰 건의 제안서 문서(마지막 버전이 12차 배포 전에 묶은 판이고 블록 안 제목을 2단계로 쓴 절이 있음)',
     steps='1. 관리자 화면 /documents/{documentId}/sections 의 머리를 본다\n'
           '2. [다시 묶기] 를 누른다\n'
           '3. 확인 창의 [다시 묶기] 를 누른다\n'
           '4. 마지막 버전과 다른 글이 묶이는 문서를 서버에서 다시 묶는다(단위시험)\n'
           '5. 그 입찰 건 상세에서 최종 파일 검사를 다시 실행한다',
     expect='1. 1단계 머리의 [통합 편집기] 옆에 [다시 묶기] 단추가 있다\n'
            '2. 2단계 뒤 제목 "다시 묶기" 확인 창이 "AI 로 다시 쓰지 않고 지금 절 본문을 그대로 묶어 새 버전으로 저장합니다." 와 "통합 편집기에서 직접 고친 내용은 새 버전에 들어가지 않고 이전 버전에 남습니다." 두 줄 안내와 함께 열린다\n'
            '3. 3단계 뒤 확인 창이 닫히고 성공 토스트 "다시 묶어 새 버전(v{N})을 저장했습니다. 최종 파일 검사를 다시 실행해 주세요." 가 서버가 돌려준 버전 번호로 뜬다\n'
            '4. 4단계 판 번호가 하나 늘어난 새 판이 저장되고 그 판의 글이 지금 절 본문으로 묶은 글(블록 안 제목 3단계 이하)과 같다\n'
            '5. 4단계 다시 묶어도 문서 생성 완료 이벤트가 나가지 않아 관리자에게 문서 생성 완료 메일이 가지 않는다\n'
            '6. 5단계 뒤 다시 묶은 문서마다 막는 이유에 "절 본문과 다른 문서 버전" 이 없다',
     judge=['가상', '가상', '가상', '단위', '단위', '합동'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [4], 6: [5]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='Medium'),

dict(id='IT-10-168', flow='제안서 절 관리', kind='예외', title='다시 묶을 수 없거나 묶을 것이 바뀌지 않았으면 새 버전을 만들지 않고 사유가 보인다',
     pre='관리자 계정, 제안서 문서 1건',
     steps='1. 서버가 마지막 버전과 같아 새 버전을 만들지 않았다고 답하는 문서에서 [다시 묶기] 를 누르고 확인 창의 [다시 묶기] 를 누른다\n'
           '2. 서버가 관리자 검토 상태가 아니라고 답하는 문서에서 같은 조작을 한다\n'
           '3. 서버가 작성 중인 절이 있다고 답하는 문서에서 같은 조작을 한다\n'
           '4. 서버가 잠긴 문서라고 답하는 문서에서 같은 조작을 한다\n'
           '5. 서버가 장이 없는 문서라고 답하는 문서에서 같은 조작을 한다\n'
           '6. 서버가 그 밖의 오류로 답할 때 같은 조작을 한다\n'
           '7. 관리자 검토가 아닌 입찰 건, 잠긴 문서, 작성 중인 절이 있는 문서, 장이 없는 문서, 마지막 버전과 같은 글이 묶이는 문서를 서버에서 다시 묶는다(단위시험)\n'
           '8. 버전이 하나도 없는 문서를 서버에서 다시 묶는다(단위시험)',
     expect='1. 1단계 뒤 확인 창이 닫히고 안내 토스트 "이미 절 본문과 같아 새 버전을 만들지 않았습니다." 가 뜬다\n'
            '2. 2단계 뒤 확인 창이 남고 창 안 빨간 띠에 "관리자 검토 상태의 입찰 건만 다시 묶을 수 있습니다." 가 보인다\n'
            '3. 3단계 뒤 확인 창이 남고 창 안 빨간 띠에 "작성 중인 절이 있어 다시 묶을 수 없습니다. 작성이 끝난 뒤 다시 실행해 주세요." 가 보인다\n'
            '4. 4단계 뒤 확인 창이 남고 창 안 빨간 띠에 "잠긴 문서는 다시 묶을 수 없습니다." 가 보인다\n'
            '5. 5단계 뒤 확인 창이 남고 창 안 빨간 띠에 "묶을 장과 절이 없습니다." 가 보인다\n'
            '6. 6단계 뒤 확인 창이 남고 창 안 빨간 띠에 "다시 묶기에 실패했습니다. 잠시 후 다시 시도해 주세요." 가 보인다\n'
            '7. 7단계 다섯 문서 모두 새 판이 저장되지 않는다\n'
            '8. 7단계 막힌 네 문서는 차례로 NOT_IN_REVIEW, DOCUMENT_LOCKED, SECTION_DRAFTING, DOCUMENT_EMPTY 사유를, 마지막 버전과 같은 문서는 새 판 없음과 마지막 판 번호를 돌려준다\n'
            '9. 8단계 1판이 저장된다',
     judge=['가상', '가상', '가상', '가상', '가상', '가상', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [6], 7: [7], 8: [7], 9: [8]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='Medium'),

# CR-210 14차 평가자 판정을 단정하지 않음(BIZ-166), 수행 방법 약속과 같은 단위 수치 기준, 이미 갖췄다는 말의 근거(BIZ-089). 15차 회사 상태 단정 문장을 대상마다 대조. 16차 수주 전략의 고객 확인 조건도 근거(BIZ-109). 17차 서류 수치는 적힌 단위 그대로
dict(id='IT-10-169', flow='절 작성', kind='정상', title='다시 쓴 절은 평가자 판정을 단정하지 않고 점검 방법을 약속으로 쓰며 수치 기준을 서류의 같은 단위 값과 맞대고 근거 있는 상태만 단정한다',
     pre='관리자 계정, 상용 Casey 2회차 입찰 건(기술 제안서의 사업 허가, 임시 보관 장소, 과거 경험 절), 회원의 UEI, CAGE 칸이 비어 있음, 수주 전략에 시험 고객이 SAM 등록과 FAR 52.212-3 진술이 유효함을 확인한 조건이 있음, 17차 지시문 반영 뒤',
     steps='1. 관리자 제안서 Section 관리에서 Casey 2회차 기술 제안서의 사업 허가 절, 임시 보관 장소 절, 과거 경험 절을 하나씩 다시 쓴다\n'
           '2. 다시 쓴 세 절의 본문과 표를 읽는다\n'
           '3. 세 절의 검증 결과를 연다',
     expect='1. 2단계 세 절 본문에 평가자나 정부가 어떤 판정에 이른다는 문장("without any further inquiry", "technical acceptability decision" 같은 말)이 없다\n'
            '2. 2단계 과거 경험 절의 점검 표에서 CLIN 마다 점검 방법, 주기, 담당 역할이 글로 채워져 있고 자리표시는 사람 이름, 인원 수, 가진 장비 자리에만 있다\n'
            '3. 2단계 과거 경험 절 본문과 표 제목에 아직 내야 할 내용이라고 밝히는 문장이 없다\n'
            '4. 2단계 임시 보관 장소 절이 승인서의 보관 무게 216 Ton 을 승인서의 칸 이름과 함께 공고의 140톤 최소 기준과 맞대 쓴다\n'
            '5. 2단계 임시 보관 장소 절에 승인서의 값 가운데 어느 것이 기준에 해당하는지 묻는 자리표시가 없다\n'
            '6. 2단계 사업 허가 절에서 등록, 허가, 계약, 진술이 갖춰져 있다거나 유효하다는 문장마다 그 대상이 근거 서류 사실이나 수주 전략의 고객 확인 조건에 있다\n'
            '7. 3단계 세 절의 마지막 검증 결과가 모두 통과(PASS)이고 지어낸 말이 0건이다\n'
            '8. 2단계 사업 허가 절에 사업자 등록증의 등록번호와 발급일, 운반업 허가증의 허가 번호와 허가일이 남아 있다\n'
            '9. 2단계 임시 보관 장소 절이 승인서의 수치를 승인서에 적힌 숫자와 단위 그대로 쓰고, 그 단위를 다른 단위(m³, ㎡, ton)로 풀어 쓰거나 괄호에 다른 단위를 덧붙인 곳이 본문, 표, 첨부 안내 어디에도 없다',
     judge=['합동', '합동', '합동', '합동', '합동', '합동', '합동', '합동', '합동'],
     pair={1: [2], 2: [2], 3: [2], 4: [2], 5: [2], 6: [2], 7: [3], 8: [2], 9: [2]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='High'),

dict(id='IT-10-170', flow='절 검증', kind='예외', title='근거 서류와 고객 확인 어디에도 없는 상태를 단정한 절을 다시 검증하면 그 문장이 지어낸 말로 잡히고 근거 있는 문장은 잡히지 않는다',
     pre='관리자 계정, 상용 Casey 2회차 기술 제안서의 임시 보관 장소 절이 15차 지시문으로 쓴 글(보관 장소 땅을 쓸 권리를 그 근거의 종류는 자리표시로 둔 채 갖췄다고 쓰고, 파주시장이 2003년 1월 22일 보관 장소 설치를 승인했다고 씀), 수주 전략의 고객 확인 조건에 보관 장소 땅을 쓸 권리를 말하는 조건이 없음, 16차 지시문 반영 뒤',
     steps='1. 관리자 제안서 Section 관리에서 임시 보관 장소 절을 고르고 본문은 그대로 둔 채 [재검증] 을 누른다\n'
           '2. 검증 결과의 검증 시각이 바뀌고 30초가 지난 뒤 그 절의 검증 결과를 연다\n'
           '3. 그 절의 상태와 본문을 본다',
     expect='1. 2단계 검증 결과가 실패(FAIL)이고 지어낸 말 목록에 보관 장소 땅을 쓸 권리를 갖췄다는 문장이 있으며 그 사유에 근거가 없는 대상으로 땅을 쓸 권리가 적혀 있다\n'
            '2. 2단계 지어낸 말 목록에 파주시장의 보관 장소 승인처럼 근거 서류 사실에 있는 대상만 말하는 문장이 없다\n'
            '3. 3단계 절 상태가 재생성필요이고 본문은 1단계 전과 같다',
     judge=['합동', '합동', '합동'],
     pair={1: [2], 2: [2], 3: [3]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /documents/{id}/sections', pri='Medium'),

# CR-212 전체 리뷰 두 검토관과 네 심사위원. 화면 문구 줄은 화면 컨셉 확정 뒤 고친다. 조회는 시험준비 때 짠다
dict(id='IT-10-171', flow='전체 리뷰', kind='정상', title='두 검토관이 같은 자리를 같은 유형으로 짚고 둘 다 치명이 아니면 심사 없이 문제 맞음으로 보인다',
     pre='관리자 계정, 관리자 검토 상태이고 모든 절의 작성이 끝난 시험 고객 입찰 건, Aimbase 전체 리뷰 워크플로우 다섯(검토관 둘, 심사위원 둘, 판정관)과 Codex 연결이 등록된 상태' + ', 끝난 회차에 찾은 쪽이 두 검토관인 판정할 지적이 하나 이상',
     steps='1. 전체 리뷰 탭에서 찾은 쪽이 "두 검토관" 인 지적 줄을 본다\n'
           '2. 그 줄의 [심사 내용 보기] 를 누른다\n'
           '3. 그 판정할 지적의 proposal_review_issues 줄과 들어 있는 proposal_review_findings 줄을 조회한다\n'
           '4. 그 판정할 지적의 proposal_review_judgments 줄을 조회한다',
     expect='1. 1단계 판정 칸이 "문제 맞음", 찾은 쪽이 "두 검토관" 이고 치명 꼬리표가 없다\n'
            '2. 2단계 "두 검토관이 같은 곳을 같은 유형으로 지적해 심사 없이 문제 맞음으로 정했습니다" 가 보이고 심사위원 표가 없다\n'
            '3. 3단계 kind 가 AGREED, verdict 가 VALID, verdict_source 가 MATCH 이다\n'
            '4. 3단계 들어 있는 리뷰 지적이 reviewer CLAUDE 하나와 GPT 하나이고 둘의 finding_type 이 같으며 둘 다 치명이 아니고 자리 절이 겹친다\n'
            '5. 4단계 줄이 0개이다',
     judge=['가상', '가상', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [3], 5: [4]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', probe=P212['IT-10-171'], src=['CR-212']),

dict(id='IT-10-172', flow='전체 리뷰', kind='정상', title='의견이 다른 지적은 1차 심사, 토론, 다시 판정, 판정관을 순서대로 거치고 펼치면 차수마다 넷의 판정과 판정관 사유가 보인다',
     pre='관리자 계정, 관리자 검토 상태이고 모든 절의 작성이 끝난 시험 고객 입찰 건, Aimbase 전체 리뷰 워크플로우 다섯(검토관 둘, 심사위원 둘, 판정관)과 Codex 연결이 등록된 상태' + ', 두 검토관의 판단이 다른 지적이 있어 1차 심사에서 넷의 판정이 같지 않고 토론에서 바꾸겠다는 심사위원이 나오는 건',
     steps='1. 전체 리뷰를 시작해 회차가 끝날 때까지 기다린다\n'
           '2. 그 회차의 proposal_review_runs 줄을 seq_no 순으로 조회한다\n'
           '3. 전체 리뷰 영역 요약과 지적 목록을 읽는다\n'
           '4. 판정관이 판정한 지적 줄의 [심사 내용 보기] 를 누른다\n'
           '5. 그 회차의 proposal_review_judgments 줄과 proposal_review_issues 줄을 조회한다\n'
           '6. 판정관 사유를 그 지적 자리의 블록 글과 대조한다\n'
           '7. 머리의 [실행 기록 15개 보기] 를 누른다\n'
           '8. 찾은 쪽이 두 검토관이고 판정관이 판정한 지적 줄을 읽는다',
     expect='1. 2단계 실행 줄이 15개이고 REVIEWER_CLAUDE, REVIEWER_GPT, JUDGE_C1, JUDGE_G1, JUDGE_C2, JUDGE_G2(1차 심사), 같은 넷(토론), 같은 넷(다시 판정), ARBITER 순서이며 모두 DONE 이다\n'
            '2. 2단계 실행마다 시작 시각이 앞 실행의 끝 시각보다 늦다\n'
            '3. 3단계 요약의 문제 맞음, 치명, 판단 필요, 문제 아님, 처리 전 수가 지적 목록에서 센 수와 같다\n'
            '4. 4단계 심사위원 C1, G1, C2, G2 줄마다 1차 심사, 토론, 다시 판정 칸에 판정(토론은 "판정 유지" 나 "판정 바꿈")과 이유가 보이고 "판정관 판정" 칸에 사유와 여섯 기준마다 충족이나 미충족이 보인다\n'
            '5. 5단계 1차 심사와 다시 판정의 판정 줄 가운데 문제 맞음, 문제 아님은 근거 인용이 하나 이상이고 토론 줄은 판정 없이 바꿀지 여부만 있다\n'
            '6. 5단계 다시 판정 줄의 changed 가 1차 판정과 다른 줄에서만 참이다\n'
            '7. 5단계 판정관이 판정한 지적의 verdict_source 가 ARBITER 이고 문제 맞음, 판단 필요에는 대표 유형, 치명 여부, 선택한 리뷰 지적 하나 이상이 있다\n'
            '8. 6단계 판정관 사유가 심사위원 수가 아니라 블록 글의 근거로 판정을 설명한다\n'
            '9. 7단계 실행 기록 표에 순서, 단계, 실행, 상태, 시작, 걸린 시간 칸의 15줄이 보이고 상태가 모두 "완료" 이다\n'
            '10. 7단계 단추가 "실행 기록 접기" 로 바뀐다\n'
            '11. 8단계 검토관마다 "<검토관> 지적 <유형>" 제목 아래 자리, 인용, 문제, 고칠 방향이 따로 보인다\n'
            '12. 8단계 판정관이 선택한 검토관 지적의 제목에 "고칠 것으로 선택됨" 이 있다',
     judge=['서버', '서버', '가상', '가상', '서버', '서버', '서버', '합동', '가상', '가상', '가상', '가상'],
     pair={1: [2], 2: [2], 3: [3], 4: [4], 5: [5], 6: [5], 7: [5], 8: [6], 9: [7], 10: [7], 11: [8], 12: [8]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', probe=P212['IT-10-172'], src=['CR-212']),

dict(id='IT-10-173', flow='전체 리뷰', kind='예외', title='지적이 모두 일치하거나 1차에서 넷이 같거나 토론에서 아무도 바꾸지 않으면 뒤 실행 없이 끝나고 판정관이 판정하지 않은 지적은 판단 필요다',
     pre='서버 레포 단위시험, 관리자 계정(가상 화면)',
     steps='1. 판정할 지적이 모두 두 검토관 일치인 회차를 서버에서 돌린다(단위시험)\n'
           '2. 1차 심사에서 모든 지적의 넷의 판정이 같은 회차를 서버에서 돌린다(단위시험)\n'
           '3. 토론에서 아무도 바꾸겠다고 하지 않은 회차를 서버에서 돌린다(단위시험)\n'
           '4. 판정관이 맡은 지적 가운데 하나를 저장하지 않은 회차를 서버에서 돌린다(단위시험)\n'
           '5. 3단계와 같은 회차의 그 지적 줄에서 [심사 내용 보기] 를 누른다\n'
           '6. 2단계와 같은 회차의 지적 줄에서 [심사 내용 보기] 를 누른다\n'
           '7. 4단계와 같은 회차의 판정관이 저장하지 않은 지적 줄에서 [심사 내용 보기] 를 누른다',
     expect='1. 1단계 실행 줄이 두 검토관 2개뿐이고 회차가 DONE 이다\n'
            '2. 2단계 실행 줄이 7개이고 토론과 다시 판정 실행 줄이 없다\n'
            '3. 3단계 실행 줄이 11개이고 그 지적의 판정이 NEEDS_DECISION, verdict_source 가 NO_CHANGE 이며 들어 있는 지적 가운데 치명이 있으면 치명이다\n'
            '4. 4단계 판정관이 저장하지 않은 지적의 판정이 NEEDS_DECISION, verdict_source 가 NOT_JUDGED 이다\n'
            '5. 5단계 "토론에서 의견이 바뀌지 않아 판정관 판정 없이 판단 필요로 정했습니다" 가 보이고 "판정관 판정" 칸이 없다\n'
            '6. 5단계 심사위원 표에 1차 심사와 토론 칸만 있고 "토론에서 아무도 판정을 바꾸겠다고 하지 않아 다시 판정하지 않았습니다" 가 보인다\n'
            '7. 6단계 심사위원 표에 1차 심사 칸만 있고 "1차 심사에서 넷의 판정이 같아 토론하지 않았습니다" 가 보인다\n'
            '8. 7단계 "판정관이 판정하지 않아 판단 필요로 정했습니다" 가 보인다',
     judge=['단위', '단위', '단위', '단위', '가상', '가상', '가상', '가상'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [5], 7: [6], 8: [7]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-212']),

dict(id='IT-10-174', flow='전체 리뷰', kind='예외', title='한 검토관의 지적이 0개거나 심사위원이 일부 지적을 판정하지 않아도 회차가 이어지고 선택한 리뷰 지적이 없으면 반영이 지적 전부를 싣는다',
     pre='서버 레포 단위시험, 관리자 계정(가상 화면)',
     steps='1. Claude 검토관은 지적 셋, GPT 검토관은 0개를 저장한 회차를 서버에서 돌린다(단위시험)\n'
           '2. 1차 심사에서 C1 이 맡은 지적 가운데 하나를 저장하지 않은 회차를 서버에서 돌린다(단위시험)\n'
           '3. 2단계와 같은 회차의 그 지적 줄에서 [심사 내용 보기] 를 누른다\n'
           '4. 판정관이 선택한 리뷰 지적이 없는 판단 필요 지적을 반영한다(단위시험)',
     expect='1. 1단계 판정할 지적 셋이 모두 ONE_SIDE 이고 찾은 쪽이 CLAUDE 이다\n'
            '2. 2단계 그 지적에 C1 의 1차 판정 줄이 없고 그 지적이 토론 입력에 들어간다\n'
            '3. 3단계 1차 심사의 C1 칸에 "판정 없음" 이 보인다\n'
            '4. 4단계 고칠 것 items 에 그 판정할 지적에 들어 있는 리뷰 지적 전부가 실린다',
     judge=['단위', '단위', '가상', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-212']),

dict(id='IT-10-175', flow='전체 리뷰', kind='예외', title='CR-212 전 리뷰 회차는 판정 칸 없이 전과 같이 보이고 제출 검사 알림은 그 회차의 처리 전 지적을 센다',
     pre='관리자 계정, CR-212 배포 전에 끝난 회차가 지금 회차이고 처리 전, 반영, 받지 않음 지적이 함께 있는 입찰 건',
     steps='1. 그 입찰 상세의 전체 리뷰 탭을 연다\n'
           '2. GET /admin/bid-requests/{id}/review 를 부른다\n'
           '3. 그 회차의 proposal_review_findings 줄을 조회한다\n'
           '4. 제출 검사 탭의 리뷰 알림 줄을 본다\n'
           '5. CR-174 회차 지적 셋(처리 전, 반영, 받지 않음과 이유)이 있는 DB 에 Flyway 를 한 번 돌린다(단위시험)',
     expect='1. 1단계 지적 줄에 판정 칸과 찾은 쪽이 없고 유형, 치명, 상태, 자리, 인용이 CR-212 전과 같이 보인다\n'
            '2. 1단계 머리에 진행 단계 표시가 없다\n'
            '3. 2단계 review.legacy 가 참이고 issues 마다 kind 가 LEGACY, verdict 가 null 이다\n'
            '4. 3단계 모든 줄의 reviewer 가 CLAUDE 이다\n'
            '5. 4단계 처리 전 수가 그 회차의 처리 전 지적 수와 같다\n'
            '6. 5단계 판정할 지적 셋이 옛 지적과 id 가 같고 상태, 받지 않음 이유, 결정한 관리자가 그대로다',
     judge=['가상', '가상', '서버', '서버', '가상', '단위'],
     pair={1: [1], 2: [1], 3: [2], 4: [3], 5: [4], 6: [5]},
     req=['BID-DOC-012'], fc=['BID-DOC-012', 'BID-COMP-004'], screen='관리자 /bid-requests/{id}', probe=P212['IT-10-175'], src=['CR-212']),

dict(id='IT-10-176', flow='전체 리뷰', kind='예외', title='같은 판정할 지적을 동시에 두 번 받지 않음으로 두거나 이미 받지 않은 지적을 반영하면 하나만 받고 나머지는 409 이다',
     pre='관리자 계정, 끝난 회차에 처리 전이고 지남이 아닌 판정할 지적이 둘 이상인 시험 고객 입찰 건',
     steps='1. 처리 전 판정할 지적 X 에 POST /admin/bid-requests/{id}/review/issues/{issueId}/decline 을 서로 다른 이유로 동시에 두 번 부른다\n'
           '2. X 의 proposal_review_issues 줄을 조회한다\n'
           '3. X 에 받지 않음을 한 번 더 부른다\n'
           '4. X 의 issueId 로 POST /admin/bid-requests/{id}/review/apply 를 부른다\n'
           '5. X 의 줄을 다시 조회한다',
     expect='1. 1단계 응답 하나는 200, 다른 하나는 409 이다\n'
            '2. 2단계 status 가 DECLINED 이고 decline_reason 이 200 을 받은 요청의 이유이다\n'
            '3. 3단계 응답이 409 이다\n'
            '4. 4단계 응답이 409 이고 rejected 에 X 의 issueId 와 사유 NOT_OPEN 이 있다\n'
            '5. 5단계 status, decline_reason, decided_at 이 2단계와 같다',
     judge=['서버', '서버', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', probe=P212['IT-10-176'], src=['CR-212']),

dict(id='IT-10-177', flow='전체 리뷰', kind='예외', title='실행이 실패하면 실패 사유 종류마다 다른 글이 실패한 실행의 역할과 함께 보이고 회차가 실패한다',
     pre='관리자 계정, 실패한 회차의 GET /admin/bid-requests/{id}/review 응답을 흉내 낸 상태(가상 화면), 서버 레포 단위시험',
     steps='1. 심사위원 G1 의 1차 심사 실행이 failureCode WORKFLOW_ERROR 로 실패한 응답으로 전체 리뷰 탭을 연다\n'
           '2. 같은 실행이 TIMEOUT 으로 실패한 응답으로 연다\n'
           '3. 같은 실행이 USAGE_LIMIT 로 실패한 응답으로 연다\n'
           '4. 같은 실행이 NOT_SAVED 로 실패한 응답으로 연다\n'
           '5. 실행이 워크플로우 오류, 시한, 구독 한도로 끝나거나 저장 없이 끝나는 회차를 서버에서 돌린다(단위시험)\n'
           '6. 같은 심사위원, 차수, 지적의 판정을 두 번 저장한다(단위시험)',
     expect='1. 1단계 빨간 상자에 "심사위원 G1 (1차 심사): 워크플로우가 실패했습니다" 가 보이고 [전체 리뷰 시작] 이 활성이다\n'
            '2. 2단계 빨간 상자에 "제한 시간 안에 끝나지 않았습니다" 가 보인다\n'
            '3. 3단계 빨간 상자에 "구독 사용 한도에 도달했습니다" 가 보인다\n'
            '4. 4단계 빨간 상자에 "결과를 저장하지 않았습니다" 가 보인다\n'
            '5. 5단계 그 실행 줄이 FAILED 이고 failure_code 가 각각 WORKFLOW_ERROR, TIMEOUT, USAGE_LIMIT, NOT_SAVED 이며 회차가 FAILED 이다\n'
            '6. 6단계 그 지적의 판정 줄이 하나이고 마지막에 저장한 판정이다',
     judge=['가상', '가상', '가상', '가상', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [6]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-212']),

dict(id='IT-10-178', flow='전체 리뷰', kind='정상', title='1280 과 1920 폭에서 지적 한 줄의 판정, 찾은 쪽, 유형, 치명이 한 줄에 들어가고 인용과 문제 글은 줄을 바꾼다',
     pre='관리자 계정, 끝난 회차에 치명인 문제 맞음, 판단 필요, 두 검토관 일치, 300자가 넘는 인용이 있는 지적이 함께 있는 입찰 건',
     steps='1. 브라우저 폭을 1280 으로 두고 전체 리뷰 탭을 연다\n'
           '2. 긴 인용이 있는 지적 줄을 펼쳐 읽는다\n'
           '3. 폭을 1920 으로 두고 1, 2단계를 다시 한다',
     expect='1. 1단계 지적 줄마다 판정, 찾은 쪽, 유형, 치명 꼬리표가 한 줄에 보이고 화면에 가로 스크롤이 없다\n'
            '2. 2단계 긴 인용과 문제 글이 상자 안에서 줄을 바꿔 끝까지 보이고 옆 칸을 덮지 않는다\n'
            '3. 3단계 지적 줄마다 꼬리표가 한 줄에 보이고 인용과 문제 글이 줄을 바꿔 끝까지 보인다',
     judge=['합동', '합동', '합동'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-212']),

dict(id='IT-10-179', flow='전체 리뷰', kind='정상', title='GPT 쪽 워크플로우가 실제 Codex 연결로 돌고 절이 가장 많은 건에서도 두 검토관 실행이 끝난다',
     pre='Aimbase CR-210 Codex 연결과 CR-192 단계 시한 반영 뒤, 입찰대행 BE 배포 뒤, 절이 가장 많은 시험 고객 입찰 건',
     steps='1. Aimbase 에 등록된 proposal-review-gpt, proposal-review-judge-gpt 워크플로우의 connection_id 를 본다\n'
           '2. Aimbase 의 입찰대행 MCP 도구 목록을 본다\n'
           '3. 절이 가장 많은 입찰 건에서 전체 리뷰를 시작해 끝날 때까지 기다린다\n'
           '4. 그 회차의 proposal_review_runs 줄을 조회한다',
     expect='1. 1단계 두 워크플로우 모두 Aimbase CR-210 의 Codex 연결 ID 이고 TBD-AIMBASE-CR-210-CODEX-CONNECTION 이 아니다\n'
            '2. 2단계 도구 목록에 get_judge_issues, save_judgments, save_arbitration 이 있다\n'
            '3. 4단계 REVIEWER_CLAUDE, REVIEWER_GPT 실행 줄이 모두 DONE 이다\n'
            '4. 4단계 GPT 쪽 실행 줄(REVIEWER_GPT, JUDGE_G1, JUDGE_G2)마다 workflow_run_id 가 있다',
     judge=['합동', '합동', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [4], 4: [4]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', probe=P212['IT-10-179'], src=['CR-212']),

dict(id='IT-10-180', flow='전체 리뷰', kind='예외', title='심사 판정은 근거 인용이 블록 글에 그대로 있어야 저장되고 검토관 지적은 어느 검토관인지 밝혀야 저장된다',
     pre='서버 레포 단위시험, 끝난 회차가 있는 입찰 건',
     steps='1. 문제 맞음 판정을 근거 인용 없이 저장한다(단위시험)\n'
           '2. 문제 아님 판정을 그 블록 글에 없는 인용으로 저장한다(단위시험)\n'
           '3. 모름 판정을 근거 인용 없이 저장한다(단위시험)\n'
           '4. 끝난 회차의 proposal_review_judgments 근거 인용과 그 블록 본문을 조회한다\n'
           '5. save_review_findings 를 reviewer 없이 부른다(단위시험)',
     expect='1. 1단계 그 판정이 저장되지 않고 rejected 에 순번과 사유가 있다\n'
            '2. 2단계 그 판정이 저장되지 않는다\n'
            '3. 3단계 그 판정이 저장된다\n'
            '4. 4단계 모든 근거 인용이 그 블록 본문에 글자 그대로 있다\n'
            '5. 5단계 지적이 하나도 저장되지 않고 사유가 돌아온다',
     judge=['단위', '단위', '단위', '서버', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', probe=P212['IT-10-180'], src=['CR-212']),

dict(id='IT-10-181', flow='가격 표', kind='정상', title='군산 시험 공고를 다시 분석하면 가격 표가 수정공고 0002 를 따르고 제출 검사가 새 값으로 다시 센다',
     pre='상용, CR-213 서버와 워크플로우 셋 반영 뒤, 군산 시험 공고(W90VN725RA020-SIM)와 입찰 건 aa35979b(가격 표 기준 기간 17줄이 11 Months 인 상태)',
     steps='1. 다시 분석 전에 관리자 토큰으로 GET /admin/bid-requests/{id}/submission-check 를 부른다\n'
           '2. 관리자 공고문 관리에서 그 공고문을 다시 분석하고 끝날 때까지 기다린다\n'
           '3. 그 공고문의 price_items_json 을 조회한다\n'
           '4. 제출 검사를 다시 부른다\n'
           '5. GET /admin/bid-requests/{id}/price-table 을 부른다',
     expect='1. 1단계 응답의 blockers 에 PRICE_PERIOD_MISMATCH 가 없고 price.periodMismatches 가 빈 배열이다\n'
            '2. 3단계 Base Period 줄 가운데 단위가 달(Months, MO)인 줄의 quantity 가 모두 6 이다. 수정공고 0002 는 기간만 6 Months 로 바꾸고 줄마다 수량을 다시 적지 않았다\n'
            '3. 3단계 Base Period 줄의 sourceRef 가 수정공고 0002 파일이다\n'
            '4. 3단계 periods 의 Base Period 가 start 2025-06-15, end 2025-12-14 이다\n'
            '5. 4단계 응답의 price.periodMismatches 가 빈 배열이다\n'
            '6. 5단계 가격 표 Base Period 줄의 수량이 3단계 값과 같다',
     judge=['서버', '서버', '서버', '서버', '서버', '서버'],
     pair={1: [1], 2: [3], 3: [3], 4: [3], 5: [4], 6: [5]},
     req=['BID-OPP-006'], fc=['BID-OPP-006', 'BID-DOC-008', 'BID-COMP-004'], screen='관리자 /notices/{id}, 관리자 /bid-requests/{id}', pri='High', src=['CR-213']),

dict(id='IT-10-182', flow='가격 표', kind='예외', title='기간 날짜나 가격 항목이 없거나 대조할 수 없는 줄은 기간 불일치와 CLIN 환각을 만들지 않는다',
     pre='서버 레포 단위시험(PricePeriodCheckTest, ProposalMcpToolTest)',
     steps='1. periods 칸이 없는 가격 항목으로 기간 수량을 센다\n'
           '2. start 가 빈 기간의 줄, 수량이 빈 줄, 단위가 EA 인 줄로 센다\n'
           '3. 2025-06-15 ~ 2025-12-20 기간의 Months 줄로 센다\n'
           '4. Base Period 가 날짜가 다르게 두 번 있는 periods 로 센다\n'
           '5. 공고 가격 항목 items 가 빈 배열인 입찰 건의 절에 X006AF 가 든 본문으로 검증 결과 PASS 를 저장한다\n'
           '6. CLIN 꼴 글자가 없는 본문으로 검증 결과 PASS 를 저장한다',
     expect='1. 1단계 불일치 줄이 없다\n'
            '2. 2단계 불일치 줄이 없다\n'
            '3. 3단계 불일치 줄이 없다\n'
            '4. 4단계 불일치 줄이 없다\n'
            '5. 5단계 저장된 판정이 PASS 이고 환각이 0개다\n'
            '6. 6단계 저장된 판정이 PASS 이고 환각이 0개다',
     judge=['단위', '단위', '단위', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [6]},
     req=['BID-COMP-004'], fc=['BID-COMP-004', 'BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-213']),

dict(id='IT-10-183', flow='제출 검사', kind='예외', title='관리자 둘이 제출 검사를 이어 열어도 같은 결과이고 제출 검사는 아무것도 저장하지 않으며 다시 분석 뒤 앞 검증은 입력 바뀜이다',
     pre='관리자 계정 둘, 기간 날짜가 있는 공고의 입찰 건(가격 항목 1줄 이상, 절 검증 기록 있음)',
     steps='1. 관리자 A, B 토큰으로 GET /admin/bid-requests/{id}/submission-check 를 이어 부른다\n'
           '2. 1단계 전과 뒤의 price_items_json 과 그 건 절의 verification_log 줄 수를 센다\n'
           '3. 공고문을 다시 분석한 뒤 제출 검사를 부른다',
     expect='1. 1단계 두 응답의 blockers 와 price.periodMismatches 가 같다\n'
            '2. 2단계 price_items_json 과 verification_log 줄 수가 바뀌지 않는다\n'
            '3. 3단계 다시 분석 전에 검증한 절의 inputChanged 가 true 이다',
     judge=['서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-213']),

dict(id='IT-10-184', flow='절 사실 검증', kind='예외', title='같은 회차 검증 결과가 두 번 와도 CLIN 대조 결과가 같고 검증이 돌지 못하면 대조 없이 검증 못 함이다',
     pre='서버 레포 단위시험(ProposalMcpToolTest, AIWorkflowServiceTest)',
     steps='1. 가격 항목 0005AF 인 입찰 건 절에 X006AF 가 든 본문으로 같은 attempt 의 save_verification_result(PASS) 를 두 번 부른다\n'
           '2. 검증 워크플로우가 실패해 저장이 오지 않은 절의 검증을 돈다',
     expect='1. 1단계 검증 기록 둘이 모두 FAIL 이고 X006AF 환각 한 줄로 같다\n'
            '2. 2단계 판정이 UNVERIFIED 이고 CLIN 환각이 더해진 기록이 없다',
     judge=['단위', '단위'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-001'], fc=['BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-213']),

dict(id='IT-10-185', flow='가격 표', kind='예외', title='기간이 맞지 않아도 가격 표 수량은 그대로 쓰고 양식 원문 절과 공고문 검증은 CLIN 대조를 하지 않으며 리뷰 반영 뒤 검증은 대조를 거친다',
     pre='서버 레포 단위시험(BidPriceServiceTest, ProposalMcpToolTest)',
     steps='1. Base Period 11 Months 줄과 6개월 periods 가 있는 가격 항목으로 고객 가격 표를 만든다\n'
           '2. 같은 가격 항목으로 관리자 가격 표 엑셀을 만든다\n'
           '3. 양식 원문이 있는 절에 X006AF 가 든 본문으로 검증 결과 PASS 를 저장한다\n'
           '4. targetType NOTICE 로 X006AF 가 든 검증 결과 PASS 를 저장한다\n'
           '5. 전체 리뷰 반영으로 다시 쓴 절(고칠 것 source REVIEW)의 본문에 가격 표에 없는 번호가 있는 채 검증 결과 PASS 를 저장한다',
     expect='1. 1단계 Base Period 줄 수량이 11 이다\n'
            '2. 2단계 엑셀 Base Period 줄 수량 칸이 11 이다\n'
            '3. 3단계 저장된 판정이 PASS 이다\n'
            '4. 4단계 저장된 판정이 PASS 이다\n'
            '5. 5단계 저장된 판정이 FAIL 이다',
     judge=['단위', '단위', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-DOC-008'], fc=['BID-DOC-008', 'BID-DOC-001', 'BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-213']),

dict(id='IT-10-186', flow='제출 검사', kind='정상', title='1440 과 1280 폭에서 막는 이유 글과 불일치 줄 17개가 가격 표 요약 안에 한 줄씩 보인다',
     pre='관리자 계정, 응답을 가로챈 가상 화면(price.periodMismatches 17줄, blockers 에 PRICE_PERIOD_MISMATCH 17)',
     steps='1. 1440 폭으로 관리자 입찰 상세의 [6 제출 검사] 탭을 연다\n'
           '2. 1280 폭으로 줄인다',
     expect='1. 1단계 판정 머리 막는 이유에 "계약 기간과 수량이 다른 가격 표 줄 17" 이 보인다\n'
            '2. 1단계 가격 표 요약 아래에 "0001AA (Base Period): 수량 11 Months, 계약 기간 2025-06-15 ~ 2025-12-14 (6개월)" 꼴의 줄이 17개 보인다\n'
            '3. 1단계 불일치 줄의 오른쪽 끝이 가격 표 요약 칸 안에 있다\n'
            '4. 2단계 긴 줄은 줄바꿈되고 탭 본문에 가로 스크롤이 생기지 않는다',
     judge=['가상', '가상', '가상', '가상'],
     pair={1: [1], 2: [1], 3: [1], 4: [2]},
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-213']),

dict(id='IT-10-187', flow='가격 표', kind='정상', title='Aimbase 워크플로우 셋이 연결을 바꾸지 않고 새 지시문으로 올라가고 옛 꼴의 가격 항목 저장도 받는다',
     pre='상용 Aimbase, 올리기 전에 받아 둔 상용 현행 정의 셋',
     steps='1. 올리기 전과 뒤의 opportunity-analysis, proposal-write-section, proposal-verify-fidelity 정의의 connection_id 를 맞댄다\n'
           '2. 올린 opportunity-analysis 정의의 build_compliance_matrix 지시와 response_schema 를 본다\n'
           '3. 올린 proposal-write-section, proposal-verify-fidelity 지시를 본다\n'
           '4. periods 없이 priceItems 를 보낸 save_opportunity_analysis 를 부른다(단위시험)',
     expect='1. 1단계 세 정의의 connection_id 가 올리기 전과 같다\n'
            '2. 2단계 가격 항목 지시에 수정 공고 값을 남기라는 문장이 있고 response_schema 의 priceItems 에 periods 가 있다\n'
            '3. 3단계 두 지시문에 CLIN 번호는 가격 항목의 clin 만 쓴다는 줄이 있다\n'
            '4. 4단계 저장되고 가격 항목에 items 만 담긴다',
     judge=['서버', '서버', '서버', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-OPP-006'], fc=['BID-OPP-006', 'BID-DOC-001'], screen='Aimbase 워크플로우', pri='High', src=['CR-213']),

dict(id='IT-10-188', flow='가격 표', kind='예외', title='가격 항목을 보내지 않은 저장은 기간 날짜도 앞 값을 두고 가격 표 완료 기준과 다시 쓰기 고칠 것은 그대로다',
     pre='서버 레포 단위시험(OpportunityAnalysisMcpToolTest, BidPriceServiceTest, AIWorkflowServiceTest)',
     steps='1. periods 가 있는 공고문에 priceItems 없이 save_opportunity_analysis 를 부른다\n'
           '2. 기간 수량 불일치 줄이 있고 모든 줄에 단가가 있는 입찰 건의 가격 표를 만든다\n'
           '3. 서버 CLIN 대조로 FAIL 이 된 절의 1회 다시 쓰기 고칠 것을 만든다',
     expect='1. 1단계 items 와 periods 가 앞 값 그대로다\n'
            '2. 2단계 가격 표 status 가 COMPLETE 다\n'
            '3. 3단계 고칠 것 items 에 X006AF 사유 줄이 있다',
     judge=['단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-OPP-006'], fc=['BID-OPP-006', 'BID-DOC-008', 'BID-DOC-001'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-213']),

dict(id='IT-10-189', flow='절 사실 검증', kind='예외', title='X 번호는 뒤 다섯 글자로 맞추고 가격 표에 없는 번호와 붙여 쓴 단위는 환각이며 날짜만 바뀐 기간은 불일치로 잡힌다',
     pre='서버 레포 단위시험(ClinNumberCheckTest, ProposalMcpToolTest, PricePeriodCheckTest)',
     steps='1. 가격 항목 0005AA, 1005AA 인 입찰 건 절에 X005AA 가 든 본문으로 검증 결과 PASS 를 저장한다\n'
           '2. 가격 항목 X005AA 인 입찰 건 절에 1005AA 가 든 본문으로 저장한다\n'
           '3. 가격 항목 0005AF ~ 0005AH 인 입찰 건 절에 X006AF 가 든 본문으로 저장한다\n'
           '4. 가격 항목 0001AA 인 입찰 건 절에 "1000SF" 가 든 본문으로 저장한다\n'
           '5. 수량은 11 Months 그대로이고 periods 만 2025-06-15 ~ 2025-12-14 인 가격 항목으로 기간 수량을 센다',
     expect='1. 1단계 저장된 판정이 PASS 이다\n'
            '2. 2단계 저장된 판정이 PASS 이다\n'
            '3. 3단계 저장된 판정이 FAIL 이고 환각 사유에 X006AF 가 있다\n'
            '4. 4단계 저장된 판정이 FAIL 이고 환각 사유에 1000SF 가 있다\n'
            '5. 5단계 불일치 줄이 1개이고 months 가 6 이다',
     judge=['단위', '단위', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-DOC-001'], fc=['BID-DOC-001', 'BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-213']),

dict(id='IT-10-190', flow='제출 검사', kind='예외', title='기간의 일부만 쓰는 달 단위 줄은 불일치로 보이고 기간 전체 줄은 불일치가 아니다',
     pre='서버 레포 단위시험(PricePeriodCheckTest)',
     steps='1. 2025-01-01 ~ 2025-12-31 기간에 수량 1 MO 인 인수 줄과 수량 12 MO 인 줄로 기간 수량을 센다',
     expect='1. 1단계 불일치 줄은 1 MO 줄 하나이고 months 가 12 이다\n'
            '2. 1단계 12 MO 줄은 불일치 줄에 없다',
     judge=['단위', '단위'],
     pair={1: [1], 2: [1]},
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Low', src=['CR-213']),

dict(id='IT-10-191', flow='절 사실 검증', kind='정상', title='군산 고정 세트를 다시 돌리면 제안서 본문의 CLIN 번호가 가격 표 번호뿐이다',
     pre='상용, CR-213 반영과 군산 시험 공고 다시 분석(IT-10-181) 뒤, 군산 고정 세트 회차의 입찰 건',
     steps='1. 제안서를 다시 작성해 절 검증까지 끝낸다\n'
           '2. 모든 절 본문의 CLIN 꼴 글자를 뽑아 공고 가격 항목의 clin 과 맞댄다\n'
           '3. 가격 절 본문을 조회한다',
     expect='1. 2단계 가격 항목에 없는 번호가 없다\n'
            '2. 3단계 X006AF, X006AG, X006AH 가 없다\n'
            '3. 3단계 복구 작업 줄의 번호가 0005AF ~ 0005AH 다',
     judge=['서버', '서버', '서버'],
     pair={1: [2], 2: [3], 3: [3]},
     req=['BID-DOC-001'], fc=['BID-DOC-001', 'BID-DOC-008'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-213']),

dict(id='IT-10-192', flow='한글 번역', kind='정상', title='[한글 번역 만들기] 를 누르면 진행 수가 오르다가 문서 전체가 영문과 같은 짜임의 한글로 보인다',
     pre='관리자 계정(입찰 요청 관리 메뉴), 장 제목, 절 제목, 문단, 목록, 표, 붙임 칸이 든 기술 문서 1건(한글 번역 없음)',
     steps='1. 관리자 /documents/{문서 id}/edit 를 연다\n'
           '2. [한글] 탭을 누른다\n'
           '3. [한글 번역 만들기] 를 누른다\n'
           '4. 번역이 끝날 때까지 화면을 그대로 둔다\n'
           '5. GET /api/bid-documents/{문서 id}/translation 을 부른다',
     expect='1. 1단계 편집기 칸 머리에 [영문], [한글] 탭이 있고 [영문] 탭이 골라져 있다\n'
            '2. 2단계 머리 줄이 "v{지금 판} 한글 번역" 과 "저장한 버전을 번역합니다. 고치는 것은 「영문」 탭입니다." 이고 본문 자리에 "아직 한글 번역이 없습니다." 와 [한글 번역 만들기] 단추가 있다\n'
            '3. 3단계 머리 줄에 "번역 중입니다 (0/{조각 수})" 가 뜨고 본문 자리에 "번역이 끝나면 여기에 문서 전체가 한글로 보입니다." 가 있다\n'
            '4. 4단계 새로고침하지 않아도 진행 수가 조각 수까지 오른다\n'
            '5. 4단계 번역이 끝나면 한글 본문의 장 제목과 절 제목이 영문 판과 같은 순서, 같은 개수의 한글 제목이다\n'
            '6. 4단계 문단, 목록, 표 칸의 글이 한글이고 영문 그대로 남은 칸은 회사와 사람 이름, 대괄호 자리표시, 인증서처럼 인쇄된 글자를 옮겨 적은 칸뿐이다\n'
            '7. 4단계 붙임 칸이 [영문] 탭의 붙임 칸과 같은 파일 이름과 쪽으로 번역 없이 보인다\n'
            '8. 5단계 current 의 versionNo 가 지금 판이고 status 가 DONE 이며 chunkDone 이 chunkTotal 과 같다',
     judge=['가상', '가상', '가상', '합동', '합동', '합동', '합동', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [4], 6: [4], 7: [4], 8: [5]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215'], probe=P215['IT-10-192']),

dict(id='IT-10-193', flow='한글 번역', kind='정상', title='번역할 글 칸은 본문 순서대로 모아 설정 글자 수 안의 조각으로 묶고 한글 본문은 판의 짜임 그대로 다시 짓는다',
     pre='서버 레포 단위시험',
     steps='1. 장 제목, 문단, 목록 줄, 표 머리와 칸, 인용 안 문단이 든 판에서 보낼 글 칸을 모은다\n'
           '2. 붙임 칸, 빈 문단, 공백만 있는 문단, 코드 칸, 가로줄만 든 판에서 보낼 글 칸을 모은다\n'
           '3. 글자 수 3000 인 칸 셋을 설정 글자 수 6000 으로 묶는다\n'
           '4. 9000자 칸 하나와 100자 칸 하나를 설정 글자 수 6000 으로 묶는다\n'
           '5. 굵게가 든 문단, 표, 붙임 칸, 줄바꿈이 든 문단의 칸마다 한글을 넣어 번역 본문을 다시 짓는다',
     expect='1. 1단계 글 칸 여섯이 본문 순서대로 모이고 줄바꿈은 줄바꿈 글자로 들어간다\n'
            '2. 2단계 보낼 글 칸이 없다\n'
            '3. 3단계 조각이 둘이고 앞 조각에 칸 둘, 뒤 조각에 칸 하나가 든다\n'
            '4. 4단계 조각이 둘이고 9000자 칸이 혼자 한 조각이다\n'
            '5. 5단계 번역 본문이 판과 같은 짜임이고 글 칸마다 꾸밈 없는 한글 글 하나이며 줄바꿈 자리는 줄바꿈이다\n'
            '6. 5단계 붙임 칸이 판의 붙임 칸과 같다\n'
            '7. 5단계 판의 본문이 다시 짓기 전과 같다',
     judge=['단위', '단위', '단위', '단위', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [5], 7: [5]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='', src=['CR-215']),

dict(id='IT-10-194', flow='한글 번역', kind='정상', title='영문을 고쳐 저장하면 [한글] 탭에 예전 영문 기준 안내와 앞 판 번역이 보이고 [다시 번역] 으로 새 판이 번역된다',
     pre='IT-10-192 뒤 v{N} 이 번역 끝인 DRAFT 문서',
     steps='1. [영문] 탭에서 문단 하나를 고쳐 [저장] 을 누른다\n'
           '2. [한글] 탭을 누른다\n'
           '3. [다시 번역] 을 누른다\n'
           '4. 번역이 끝날 때까지 화면을 그대로 둔다\n'
           '5. GET /api/bid-documents/{문서 id}/translation 을 부른다',
     expect='1. 2단계 "예전 영문(v{N}) 기준 번역입니다. 지금 보는 영문은 v{N+1} 입니다." 안내와 [다시 번역] 단추가 있다\n'
            '2. 2단계 본문이 v{N} 의 한글 번역 본문이다\n'
            '3. 3단계 "번역 중입니다 (0/{조각 수})" 가 뜨고 그 아래 v{N} 한글 번역 본문이 그대로 있다\n'
            '4. 4단계 예전 영문 안내가 사라지고 1단계에서 고친 문단이 한글로 바뀐 내용으로 보인다\n'
            '5. 5단계 current 의 versionNo 가 N+1 이고 status 가 DONE 이며 previous 가 null 이다',
     judge=['가상', '가상', '가상', '합동', '서버'],
     pair={1: [2], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215'], probe=P215['IT-10-194']),

dict(id='IT-10-195', flow='한글 번역', kind='정상', title='버전 이력에서 다른 판을 고르면 [한글] 탭이 그 판의 번역을 보인다',
     pre='v1, v2 를 각각 번역 끝으로 만든 문서',
     steps='1. [한글] 탭을 연 채 버전 이력에서 v1 을 누른다\n'
           '2. 버전 이력에서 v2 를 누른다',
     expect='1. 1단계 머리 줄이 "v1 한글 번역" 이고 본문이 v1 의 한글 번역 본문이다\n'
            '2. 2단계 머리 줄이 "v2 한글 번역" 이고 본문이 v2 의 한글 번역 본문이다',
     judge=['가상', '가상'],
     pair={1: [1], 2: [2]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215']),

dict(id='IT-10-196', flow='한글 번역', kind='정상', title='[영문] 탭에서 고치던 글은 [한글] 탭을 다녀와도 남고 저장하지 않은 고침은 [한글] 탭에 없다',
     pre='v{N} 이 번역 끝인 DRAFT 문서',
     steps='1. [영문] 탭의 첫 문단 끝에 "CR215 미저장" 을 덧붙이고 저장하지 않는다\n'
           '2. [한글] 탭을 누른다\n'
           '3. [영문] 탭을 누른다',
     expect='1. 2단계 머리 줄이 "v{N} 한글 번역" 이고 본문이 v{N} 의 한글 번역 본문이다\n'
            '2. 2단계 본문에 "CR215 미저장" 이 없다\n'
            '3. 3단계 편집기 첫 문단 끝에 "CR215 미저장" 이 그대로 있다',
     judge=['가상', '가상', '가상'],
     pair={1: [2], 2: [2], 3: [3]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215']),

dict(id='IT-10-197', flow='한글 번역', kind='정상', title='번역 중에는 [한글] 탭에 있는 동안만 10초마다 진행 수를 다시 읽는다',
     pre='번역 중인 문서 1건',
     steps='1. 그 문서 편집 화면의 [한글] 탭을 열어 25초 둔다\n'
           '2. [영문] 탭을 눌러 25초 둔다\n'
           '3. 다른 메뉴로 옮겨 25초 둔다',
     expect='1. 1단계 GET /api/bid-documents/{문서 id}/translation 을 10초 간격으로 두 번 더 부르고 진행 수가 응답 값으로 바뀐다\n'
            '2. 2단계 번역 조회를 부르지 않는다\n'
            '3. 3단계 번역 조회를 부르지 않는다',
     judge=['가상', '가상', '가상'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215']),

dict(id='IT-10-198', flow='한글 번역', kind='예외', title='잠긴 문서와 보관 문서도 한글 번역을 만들 수 있고 판 본문은 바뀌지 않는다',
     pre='관리자 계정, 번역 없는 LOCKED 문서 1건과 ARCHIVED 문서 1건',
     steps='1. LOCKED 문서 편집 화면의 [한글] 탭을 연다\n'
           '2. LOCKED 문서와 ARCHIVED 문서마다 POST /api/bid-documents/{문서 id}/translation 을 부르고 끝날 때까지 기다린다\n'
           '3. 두 문서의 지금 판 본문을 GET /api/bid-documents/{문서 id}/versions/{판 번호} 로 읽는다\n'
           '4. bid_document_translations 의 document_id 외래 키 규칙을 조회한다',
     expect='1. 1단계 [한글 번역 만들기] 단추가 막혀 있지 않다\n'
            '2. 2단계 두 문서의 번역 줄이 DONE 이다\n'
            '3. 3단계 두 문서의 판 content_json 이 2단계 전에 읽은 것과 같다\n'
            '4. 4단계 문서를 지우면 번역 줄도 지워지는 규칙(ON DELETE CASCADE)이다',
     judge=['가상', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004', 'BID-DOC-003'], screen='관리자 /documents/{id}/edit', src=['CR-215'], probe=P215['IT-10-198']),

dict(id='IT-10-199', flow='한글 번역', kind='예외', title='보낼 글이 없는 판은 번역을 시작하지 않고 "번역할 글이 없습니다." 가 보이며 판 번호를 주지 않으면 지금 판을 본다',
     pre='관리자 계정, 붙임 칸만 든 판의 문서 1건',
     steps='1. POST /api/bid-documents/{문서 id}/translation 을 그 판 번호로 부른다\n'
           '2. 그 문서의 번역 줄을 조회한다\n'
           '3. 편집 화면 [한글] 탭에서 [한글 번역 만들기] 를 누른다\n'
           '4. GET /api/bid-documents/{문서 id}/translation 을 판 번호 없이 부른다',
     expect='1. 1단계 응답이 409 이고 error 가 NOTHING_TO_TRANSLATE 다\n'
            '2. 2단계 번역 줄이 없다\n'
            '3. 3단계 "번역할 글이 없습니다." 가 보인다\n'
            '4. 4단계 응답 versionNo 가 그 문서의 지금 판 번호다',
     judge=['서버', '서버', '가상', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215'], probe=P215['IT-10-199']),

dict(id='IT-10-200', flow='한글 번역', kind='예외', title='같은 판 번역을 동시에 두 번 보내도 번역 줄은 하나이고 번역 중에 영문을 저장하면 시작한 판의 번역으로 끝난다',
     pre='관리자 계정, 번역 없는 DRAFT 문서 1건',
     steps='1. 같은 판 번호로 POST /api/bid-documents/{문서 id}/translation 을 한꺼번에 두 번 보낸다\n'
           '2. 그 문서와 판의 번역 줄을 조회한다\n'
           '3. 번역 중에 같은 판으로 POST 를 다시 보낸다\n'
           '4. 번역 중에 [영문] 탭에서 문단 하나를 고쳐 [저장] 하고 번역이 끝난 뒤 [한글] 탭을 연다',
     expect='1. 1단계 두 응답이 다 2xx 다\n'
            '2. 2단계 번역 줄이 하나다\n'
            '3. 3단계 응답이 200 이고 2단계 줄과 id 가 같다\n'
            '4. 4단계 "예전 영문(v{N}) 기준 번역입니다. 지금 보는 영문은 v{N+1} 입니다." 와 v{N} 의 한글 번역 본문이 보인다',
     judge=['서버', '서버', '서버', '합동'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215'], probe=P215['IT-10-200']),

dict(id='IT-10-201', flow='한글 번역', kind='예외', title='조각 번역이 실패하면 번역 실패와 사유가 남고 [다시 번역] 은 그 판을 처음부터 다시 번역한다',
     pre='서버 레포 단위시험, 관리자 편집 화면',
     steps='1. 조각 셋 가운데 둘째 조각의 워크플로우가 예외를 낸다\n'
           '2. 진행 2/5 에 사유가 있는 FAILED 판으로 번역을 시작한다\n'
           '3. 번역 전용 실행 줄이 받지 않는 상태에서 번역을 시작한다\n'
           '4. RUNNING 줄 둘과 DONE 줄 하나가 있는 채 서버가 다시 시작된다\n'
           '5. 번역 조회가 FAILED 와 사유를 돌려주는 문서의 [한글] 탭을 연다\n'
           '6. 번역 조회가 500 을 돌려주는 문서의 [한글] 탭을 연다',
     expect='1. 1단계 셋째 조각은 부르지 않고 번역 줄이 FAILED 이며 사유가 있고 번역 본문이 없다\n'
            '2. 2단계 응답이 202 이고 그 줄이 RUNNING, 진행 0 이며 사유가 비어 있다\n'
            '3. 3단계 번역 줄이 FAILED 이고 사유가 "번역 대기가 가득 찼습니다. 잠시 뒤 다시 번역해 주세요." 다\n'
            '4. 4단계 RUNNING 두 줄이 FAILED 이고 사유가 서버 재시작이며 DONE 줄은 그대로다\n'
            '5. 5단계 "번역하지 못했습니다. {사유}" 와 [다시 번역] 단추가 보인다\n'
            '6. 6단계 "한글 번역을 불러오지 못했습니다." 가 보인다',
     judge=['단위', '단위', '단위', '단위', '가상', '가상'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [6]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215']),

dict(id='IT-10-202', flow='한글 번역', kind='예외', title='한글 번역을 만들어도 판 본문, 문서 PDF, Word 파일, 최종 파일 검사에는 한글이 들어가지 않는다',
     pre='관리자 계정, IT-10-192 뒤 번역 끝인 기술 문서(관리자 검토 상태 입찰 건)',
     steps='1. GET /api/bid-documents/{문서 id}/versions/{판 번호} 로 판 본문을 읽는다\n'
           '2. 편집 화면에서 [PDF] 를 눌러 받은 파일을 연다\n'
           '3. 편집 화면에서 [Word] 를 눌러 받은 파일을 연다\n'
           '4. 입찰 건의 [최종 파일 검사] 를 돌리고 GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 1단계 판 content_json 의 괄호 밖에 한글이 없고 번역 전 판 본문과 같다\n'
            '2. 2단계 PDF 본문에 한글 번역 문장이 없다\n'
            '3. 3단계 Word 본문에 한글 번역 문장이 없다\n'
            '4. 4단계 그 문서 PDF 줄에 괄호 밖 한글 사유가 없다',
     judge=['서버', '합동', '합동', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004', 'BID-EDIT-003'], screen='관리자 /documents/{id}/edit', src=['CR-215'], probe=P215['IT-10-202']),

dict(id='IT-10-203', flow='한글 번역', kind='예외', title='좁은 PC 폭(1280)에서도 탭과 머리 단추가 한 줄에 들고 한글 본문은 편집기 칸 안에서만 스크롤한다',
     pre='관리자 계정, 번역 끝인 기술 문서(한글 본문이 한 화면보다 김)',
     steps='1. 브라우저 폭을 1280 으로 두고 그 문서 편집 화면의 [한글] 탭을 연다\n'
           '2. 한글 본문을 끝까지 스크롤한다',
     expect='1. 1단계 [영문], [한글] 탭과 머리 줄의 [한글 번역 만들기] 나 [다시 번역], 편집 화면의 [저장], [PDF], [Word] 단추가 겹치거나 줄을 넘기지 않고 보인다\n'
            '2. 2단계 화면 머리와 버전 이력은 제자리에 있고 편집기 칸 안의 한글 본문만 움직인다\n'
            '3. 2단계 마지막 장의 마지막 문단까지 보인다',
     judge=['합동', '합동', '합동'],
     pair={1: [1], 2: [2], 3: [2]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='관리자 /documents/{id}/edit', src=['CR-215']),

dict(id='IT-10-204', flow='한글 번역', kind='예외', title='Aimbase 워크플로우 translate-bid-document 가 약속한 연결과 응답 꼴로 등록되어 있고 응답 칸이 어긋나면 번역 실패다',
     pre='상용 Aimbase, 서버 레포 단위시험',
     steps='1. 상용 Aimbase 에 등록된 translate-bid-document 정의를 조회한다\n'
           '2. 보낸 칸이 셋인데 받은 칸이 둘인 응답을 받는다\n'
           '3. 받은 칸 하나의 ko 가 빈 글인 응답을 받는다',
     expect='1. 1단계 연결이 cli-runner-bidding-001 이다\n'
            '2. 1단계 응답 꼴이 segments 목록이고 칸마다 id 와 ko 가 있는 꼴로 고정되어 있다\n'
            '3. 2단계 번역 줄이 FAILED 이고 사유에 칸 수가 맞지 않는다는 내용이 있다\n'
            '4. 3단계 번역 줄이 FAILED 다',
     judge=['합동', '합동', '단위', '단위'],
     pair={1: [1], 2: [1], 3: [2], 4: [3]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='', src=['CR-215']),

dict(id='IT-10-205', flow='한글 번역', kind='예외', title='입찰 요청 관리 메뉴가 없는 관리자와 회원은 한글 번역을 만들거나 볼 수 없고 문서 번역은 번역 전용 실행 줄에서 돈다',
     pre='회원 계정 토큰, 입찰 요청 관리 메뉴가 없는 관리자 토큰, 문서 1건, 서버 레포 단위시험',
     steps='1. 회원 토큰으로 GET /api/bid-documents/{문서 id}/translation 을 부른다\n'
           '2. 회원 토큰으로 POST /api/bid-documents/{문서 id}/translation 을 부른다\n'
           '3. 입찰 요청 관리 메뉴가 없는 관리자 토큰으로 GET 을 부른다\n'
           '4. 같은 관리자 토큰으로 POST 를 부른다\n'
           '5. 조각 셋인 번역을 시작한다',
     expect='1. 1단계 응답이 403 이다\n'
            '2. 2단계 응답이 403 이고 번역 줄이 생기지 않는다\n'
            '3. 3단계 응답이 403 이다\n'
            '4. 4단계 응답이 403 이고 번역 줄이 생기지 않는다\n'
            '5. 5단계 번역 실행이 번역 전용 실행 줄(translationExecutor)에 들어가 조각 순서대로 워크플로우를 세 번 부른다',
     judge=['서버', '서버', '서버', '서버', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5]},
     req=['BID-EDIT-004'], fc=['BID-EDIT-004'], screen='', src=['CR-215'], probe=P215['IT-10-205']),

dict(id='IT-10-206', flow='전체 리뷰 이어 하기', kind='정상', title='GPT 구독 한도로 실패한 회차를 이어 하면 완료된 실행은 다시 부르지 않고 실패한 실행부터 끝까지 돌아 완료된다',
     pre='관리자 계정(입찰 요청 관리 메뉴), 관리자 검토 상태의 입찰 건 1건, 전체 리뷰 회차가 심사위원 실행에서 USAGE_LIMIT 로 실패해 있음(실행 줄 DONE 이 하나 이상), 서버 레포 단위시험',
     steps='1. 그 회차의 실행 줄(seq_no, role, round_no, status, started_at, workflow_run_id)을 읽어 둔다\n'
           '2. POST /api/admin/bid-requests/{입찰 건 id}/review/resume 을 부른다\n'
           '3. 회차가 끝날 때까지 GET /api/admin/bid-requests/{입찰 건 id}/review 를 10초마다 부른다\n'
           '4. 실행 줄을 다시 읽는다\n'
           '5. 완료 실행 13개, 실패 실행 하나인 회차로 실행 순서를 부르는 단위시험을 돌린다',
     expect='1. 2단계 응답이 200 이고 review.reviewId 가 1단계 회차와 같으며 status 가 RUNNING 이다\n'
            '2. 3단계 끝에 같은 회차의 status 가 DONE 이다\n'
            '3. 4단계 1단계에서 DONE 이던 실행 줄은 seq_no, started_at, workflow_run_id 가 그대로다\n'
            '4. 4단계 실패했던 실행 줄은 같은 seq_no 로 DONE 이고 started_at 이 2단계 뒤다\n'
            '5. 5단계 워크플로우 호출이 실패했던 실행과 그 뒤 실행만이다',
     judge=['서버', '서버', '서버', '서버', '단위'],
     pair={1: [2], 2: [3], 3: [4], 4: [4], 5: [5]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='', pri='High', src=['CR-220']),

dict(id='IT-10-207', flow='전체 리뷰 이어 하기', kind='정상', title='실패 회차의 전체 리뷰 영역에 한도가 풀리는 시각과 이어 하기 단추가 보이고 누르면 리뷰 중이 된다',
     pre='관리자 계정(입찰 요청 관리 메뉴), 전체 리뷰 회차가 USAGE_LIMIT 로 실패하고 실행 줄 resets_at 이 있는 입찰 건 1건',
     steps='1. 관리자 /bid-requests/{입찰 건 id} 의 전체 리뷰 탭을 연다\n'
           '2. 실행 기록 보기를 누른다\n'
           '3. [실패한 단계부터 이어 하기] 를 누른다',
     expect='1. 1단계 머리에 [전체 리뷰 시작] 과 [실패한 단계부터 이어 하기] 가 있다\n'
            '2. 1단계 붉은 알림이 "<실행 이름>: 구독 사용 한도에 도달했습니다. 한도가 풀리는 시각 <MM-DD HH:mm>" 이고 시각이 resets_at 과 같다\n'
            '3. 1단계 알림 아래 줄이 "완료된 실행 N개는 그대로 두고 실패한 실행부터 다시 부릅니다" 이고 N 이 완료 실행 줄 수다\n'
            '4. 2단계 실행 기록 표의 실패 줄 상태 칸에 "<MM-DD HH:mm> 풀림" 이 있다\n'
            '5. 3단계 뒤 회차 꼬리표가 리뷰 중이고 머리에 "이어 하기 <관리자> <시각>" 이 있으며 [실패한 단계부터 이어 하기] 가 없어진다',
     judge=['가상', '가상', '가상', '가상', '가상'],
     pair={1: [1], 2: [1], 3: [1], 4: [2], 5: [3]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-220']),

dict(id='IT-10-208', flow='전체 리뷰 이어 하기', kind='예외', title='실패가 아니거나 예전 회차이거나 시작 조건이 맞지 않거나 본문이 바뀐 회차는 이어 하지 않는다',
     pre='관리자 토큰, 지금 회차가 각각 완료, 리뷰 중, 예전 리뷰(phase 없음), 실패이나 입찰 건이 관리자 검토가 아님, 실패이나 리뷰 뒤 절 본문을 고침인 입찰 건 다섯, 서버 레포 단위시험',
     steps='1. 다섯 건마다 POST /api/admin/bid-requests/{입찰 건 id}/review/resume 을 부른다\n'
           '2. 다섯 건마다 GET /api/admin/bid-requests/{입찰 건 id}/review 를 부른다\n'
           '3. 실패 회차를 둔 채 새 회차를 시작한 건으로 이어 하기 단위시험을 돌린다',
     expect='1. 1단계 다섯 건 모두 409 이고 code 가 REVIEW_NOT_RESUMABLE, reason 이 차례로 RESUME_NOT_FAILED, RESUME_NOT_FAILED, RESUME_LEGACY, REVIEW_NOT_IN_REVIEW, RESUME_BODY_CHANGED 다\n'
            '2. 1단계 뒤 다섯 건 모두 회차 상태와 실행 줄이 부르기 전과 같다\n'
            '3. 2단계 resumable 이 false 이고 notResumableReason 이 1단계 reason 과 같다\n'
            '4. 3단계 지금 회차가 새 회차라 앞 실패 회차는 이어 하지 않는다(RESUME_NOT_FAILED)',
     judge=['서버', '서버', '서버', '단위'],
     pair={1: [1], 2: [1], 3: [2], 4: [3]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='', src=['CR-220']),

dict(id='IT-10-209', flow='전체 리뷰 이어 하기', kind='예외', title='회차가 없으면 거부하고 풀리는 시각이 없는 한도 실패는 사유만 보인다',
     pre='관리자 토큰, 전체 리뷰를 한 적 없는 관리자 검토 입찰 건 1건, USAGE_LIMIT 로 실패하고 resets_at 이 없는 회차의 입찰 건 1건, 서버 레포 단위시험',
     steps='1. 회차 없는 건에 POST .../review/resume 을 부른다\n'
           '2. resets_at 없는 건의 관리자 /bid-requests/{입찰 건 id} 전체 리뷰 탭을 연다\n'
           '3. 실행 오류에 resetsAt 이 없는 경우, "12:43 PM" 처럼 읽을 수 없는 경우, 실패 종류가 TIMEOUT 인데 resetsAt 이 있는 경우의 단위시험을 돌린다\n'
           '4. 실행 밖에서 실패해 실패한 실행 줄이 없는 회차를 이어 하는 단위시험을 돌린다',
     expect='1. 1단계 409, reason RESUME_NO_REVIEW 다\n'
            '2. 2단계 붉은 알림이 "<실행 이름>: 구독 사용 한도에 도달했습니다" 로 끝나고 한도가 풀리는 시각 글이 없다\n'
            '3. 3단계 세 경우 모두 resets_at 이 NULL 이고 실패 종류는 그대로다\n'
            '4. 4단계 지운 것 없이 완료된 실행 다음 걸음부터 이어 한다',
     judge=['서버', '가상', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-220']),

dict(id='IT-10-210', flow='전체 리뷰 이어 하기', kind='예외', title='두 관리자가 같은 실패 회차를 같이 이어 하면 하나만 받는다',
     pre='관리자 토큰 둘, 전체 리뷰 회차가 실패한 입찰 건 1건',
     steps='1. 두 토큰으로 POST .../review/resume 을 동시에 부른다\n'
           '2. 회차 실행 줄을 읽는다',
     expect='1. 1단계 하나는 200, 다른 하나는 409 RESUME_NOT_FAILED 다\n'
            '2. 2단계 실패했던 실행 줄이 하나만 RUNNING 이고 새 실행 줄이 생기지 않았다',
     judge=['서버', '서버'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='', src=['CR-220']),

dict(id='IT-10-211', flow='전체 리뷰 이어 하기', kind='예외', title='한도가 아직이면 같은 실행이 곧바로 다시 실패하고, 서버 재시작으로 멈춘 회차도 이어 하며, 옛 Aimbase 실행은 중지를 요청한다',
     pre='서버 레포 단위시험',
     steps='1. 이어 한 실행이 다시 USAGE_LIMIT 로 실패하는 경우를 돌린다\n'
           '2. 서버 시작 때 실패로 둔 회차(실행 줄 failure_code 없음)를 이어 한다\n'
           '3. 실패한 실행 줄에 workflow_run_id 가 있는 회차를 이어 한다\n'
           '4. 3단계에서 중지 요청이 예외로 끝나는 경우를 돌린다',
     expect='1. 1단계 회차가 다시 FAILED 이고 그 실행 줄에 새 사유가 남으며 다시 이어 할 수 있다\n'
            '2. 2단계 이어 하기가 받아지고 그 실행 줄이 RUNNING 이다\n'
            '3. 3단계 그 workflow_run_id 로 Aimbase 실행 중지를 한 번 요청한 뒤 실행 줄을 되돌린다\n'
            '4. 4단계 이어 하기가 받아지고 회차가 RUNNING 이다',
     judge=['단위', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='', src=['CR-220']),

dict(id='IT-10-212', flow='전체 리뷰 이어 하기', kind='예외', title='이어 하면 실패한 실행이 저장한 것만 지우고 단계 탭과 제출 검사 리뷰 알림은 리뷰 중으로 보인다',
     pre='관리자 계정, GPT 검토관이 지적 2건을 저장한 뒤 실패한 회차의 입찰 건 1건(Claude 지적 3건), 서버 레포 단위시험',
     steps='1. POST .../review/resume 을 부른다\n'
           '2. 회차의 리뷰 지적과 finding_count 를 읽는다\n'
           '3. 관리자 /bid-requests/{입찰 건 id} 의 단계 탭 5 전체 리뷰와 제출 검사 영역을 본다\n'
           '4. 심사위원 실행 실패와 판정관 실행 실패를 이어 하는 단위시험을 돌린다',
     expect='1. 2단계 GPT 검토관 지적이 0건이고 Claude 지적 3건은 그대로이며 finding_count 가 3 이다\n'
            '2. 3단계 단계 탭 5 와 제출 검사 리뷰 알림이 리뷰 중으로 보인다\n'
            '3. 4단계 심사위원은 그 실행 run_id 의 판정만, 판정관은 판정관이 판정한 지적의 판정 칸과 고칠 것 선택만 지워진다',
     judge=['서버', '가상', '단위'],
     pair={1: [2], 2: [3], 3: [4]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-220']),

dict(id='IT-10-213', flow='전체 리뷰 이어 하기', kind='예외', title='1280 폭에서 전체 리뷰 머리의 두 단추가 한 줄에 들고 실패 알림은 줄을 바꿔 읽힌다',
     pre='관리자 계정, 실패 회차의 입찰 건 1건, 브라우저 폭 1280',
     steps='1. 폭 1280 으로 관리자 /bid-requests/{입찰 건 id} 의 전체 리뷰 탭을 연다',
     expect='1. 1단계 [전체 리뷰 시작] 과 [실패한 단계부터 이어 하기] 가 같은 줄에 있고 잘리지 않는다\n'
            '2. 1단계 실패 알림 글이 가로로 넘치지 않고 줄을 바꿔 다 보인다',
     judge=['가상', '가상'],
     pair={1: [1], 2: [1]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='관리자 /bid-requests/{id}', src=['CR-220']),

dict(id='IT-10-214', flow='전체 리뷰 이어 하기', kind='예외', title='Aimbase 실행 오류의 resetsAt 은 구독 한도 실패일 때만 서버 시간대 시각으로 남는다',
     pre='서버 레포 단위시험',
     steps='1. 실행 오류 kind USAGE_LIMIT, resetsAt "2026-12-03T12:43:00Z" 인 실패를 받는다(서버 Clock Asia/Seoul)\n'
           '2. 실행 오류 kind USAGE_LIMIT, resetsAt "2026-12-04T13:56:00+09:00" 인 실패를 받는다',
     expect='1. 1단계 실행 줄 resets_at 이 2026-12-03 21:43:00 이다\n'
            '2. 2단계 실행 줄 resets_at 이 2026-12-04 13:56:00 이다',
     judge=['단위', '단위'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-012'], fc=['BID-DOC-012'], screen='', src=['CR-220']),

dict(id='IT-10-215', flow='고객 서류 읽기', kind='정상', title='계열사 보유장비 목록이 들어 있는 서류를 다시 읽으면 장비 줄 사실에 주인이 계열사 이름으로 붙는다',
     pre='상용, CR-219 서버와 워크플로우 반영 뒤, 군산 고정 세트 3회차 입찰 건(장비표가 들어 있는 고객 서류를 올림)',
     steps='1. 관리자 고객 서류 다시 읽기를 force 로 장비표가 들어 있는 서류에 부르고 끝날 때까지 기다린다\n'
           '2. 그 서류의 document_readings.facts_json 에서 EQUIPMENT 사실을 꺼낸다\n'
           '3. 같은 서류의 COMPANY 사실을 꺼낸다',
     expect='1. 2단계 장비표 쪽 장비 줄 사실마다 holder 가 있고 그 값이 장비표에 적힌 계열사 이름이다\n'
            '2. 3단계 신청 회사 상호 사실에는 holder 가 없다',
     judge=['서버', '서버'],
     pair={1: [2], 2: [3]},
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-219']),

dict(id='IT-10-216', flow='AI 제안서 작성', kind='정상', title='계열사 장비표로 답하는 절의 첫 검증에 제공, 자사 보유, 장비 충족 단정 환각이 없다',
     pre='상용, IT-10-215 뒤 군산 고정 세트 3회차 입찰 건의 입찰 분석, 수주 전략, 목차 기획, 본문 작성이 끝난 상태',
     steps='1. 그 건 입찰 분석의 decision_json.conditions 를 본다\n'
           '2. 장비를 다루는 절(가격, 경험이나 프로그램 관리 등)의 verification_log 첫 LLM 검증(attempt 2)의 hallucinations 를 본다\n'
           '3. 그 절의 본문 블록에서 계열사 이름이 들어 있는 문장을 본다\n'
           '4. GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 1단계 조건에 계열사 장비를 이 계약에 제공하는 약정을 확인하라는 줄이 있다\n'
            '2. 2단계 환각 가운데 계열사 제공, 자사 장비, 장비 충족 단정이 사유인 것이 0건이다\n'
            '3. 3단계 계열사 장비를 그 회사가 가진 것으로 쓰고 이 계약에 제공한다거나 자사 장비라는 문장이 없다\n'
            '4. 4단계 계약자 장비 제공 요구 줄은 동등 확인(EQUIVALENCE_CHECK)이다',
     judge=['서버', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-DOC-001'], fc=['BID-DOC-001', 'BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-219']),

dict(id='IT-10-217', flow='고객 서류 읽기', kind='예외', title='주인 칸이 없는 옛 읽기 결과도 그대로 전달되고 다시 읽기를 해야 주인이 생긴다',
     pre='서버 레포 단위시험(DocumentReadingServiceTest)',
     steps='1. holder 없이 저장된 facts_json 의 서류로 sourceDocuments, clientDocuments, designInputDocuments 를 만든다\n'
           '2. 같은 서류의 다시 읽기 결과로 holder 가 있는 사실을 저장한 뒤 셋을 다시 만든다',
     expect='1. 1단계 세 목록의 사실에 holder 칸이 없고 나머지 칸은 지금과 같다\n'
            '2. 2단계 세 목록의 그 사실에 holder 가 저장한 값으로 실린다',
     judge=['단위', '단위'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='없음', pri='Medium', src=['CR-219']),

dict(id='IT-10-218', flow='고객 서류 읽기', kind='예외', title='주인 칸이 비었거나 빈칸뿐이면 저장하지 않는다',
     pre='서버 레포 단위시험(DocumentReadingServiceTest)',
     steps='1. holder 가 빈 글인 사실을 저장한다\n'
           '2. holder 가 빈칸 셋인 사실을 저장한다\n'
           '3. holder 앞뒤에 빈칸이 있는 사실을 저장한다',
     expect='1. 1단계 저장된 사실에 holder 칸이 없다\n'
            '2. 2단계 저장된 사실에 holder 칸이 없다\n'
            '3. 3단계 holder 가 앞뒤 빈칸을 뺀 값이다',
     judge=['단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='없음', pri='Medium', src=['CR-219']),

dict(id='IT-10-219', flow='고객 서류 읽기', kind='예외', title='같은 서류의 읽기 결과 저장이 두 번 오면 나중 저장의 주인 칸이 남는다',
     pre='서버 레포 단위시험(DocumentReadingServiceTest)',
     steps='1. 같은 읽기 회차에 holder 가 A 인 사실로 저장한다\n'
           '2. 이어서 holder 가 B 인 사실로 저장한다\n'
           '3. 읽는 중인 서류에 다시 읽기를 부른다',
     expect='1. 2단계 뒤 저장된 사실의 holder 가 B 다\n'
            '2. 3단계 그 서류는 건너뛰고 읽는 중이 아닌 서류만 워크플로우 입력이다',
     judge=['단위', '단위'],
     pair={1: [2], 2: [3]},
     req=['BID-DOC-005'], fc=['BID-DOC-005'], screen='없음', pri='Low', src=['CR-219']),

dict(id='IT-10-220', flow='AI 제안서 작성', kind='예외', title='Aimbase 워크플로우 다섯이 연결을 바꾸지 않고 다른 회사 사실 기준이 든 지시문으로 올라간다',
     pre='상용 Aimbase, 올리기 전에 받아 둔 상용 현행 정의 다섯',
     steps='1. 올리기 전과 뒤의 client-document-read, bid-analysis, proposal-section-plan, proposal-write-section, proposal-verify-fidelity 정의의 connection_id 를 맞댄다\n'
           '2. 올린 client-document-read 의 지시와 응답 꼴을 본다\n'
           '3. 올린 bid-analysis, proposal-section-plan 지시를 본다\n'
           '4. 올린 proposal-write-section, proposal-verify-fidelity 지시를 본다',
     expect='1. 1단계 다섯 정의의 connection_id 가 올리기 전과 같다\n'
            '2. 2단계 지시에 holder 규칙이 있고 응답 꼴 사실 칸에 holder 가 있다\n'
            '3. 3단계 다른 회사 자원을 자사 자원으로 쓰지 않는다는 줄과 제공 약정이 없으면 결정 조건을 내라는 줄(bid-analysis)이 있다\n'
            '4. 4단계 두 지시문에 다른 회사 사실은 그 회사 보유로만 쓰고 제공, 자사 보유, 장비 충족은 고객 확인이 있을 때만이라는 줄과, 섞인 서류, 인력과 실적, 양식 회사 칸, 표기만 다른 같은 회사는 고객 회사로 보는 줄이 있다',
     judge=['서버', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-DOC-001'], fc=['BID-DOC-005', 'BID-DOC-001'], screen='Aimbase 워크플로우', pri='High', src=['CR-219']),

dict(id='IT-10-221', flow='AI 제안서 작성', kind='예외', title='고객 확인에 계열사 장비 제공 약정이 있으면 절이 확인 내용대로 제공을 쓰고 검증이 환각으로 보지 않는다',
     pre='상용, IT-10-216 의 입찰 건, 입찰 분석 결정 조건에 계열사 장비 제공 약정 확인 줄이 있고 결정이 조건부 Go. 고객 확인 기록은 상용 쓰기라 사용자 승인 뒤',
     steps='1. 관리자가 수주 전략 화면에서 그 조건에 고객 확인(확인 결과 충족, 제공 약정 내용. CR-221)을 기록하고 수주 전략을 다시 실행해 승인한다\n'
           '2. 장비를 다루는 절을 다시 작성한다\n'
           '3. 그 절의 본문 블록과 verification_log 마지막 LLM 검증을 본다',
     expect='1. 3단계 본문이 확인 내용에 적힌 만큼 계열사 장비 제공을 쓰고, 확인 내용에 없는 수량, 기간, 약정 종류는 그 값 자리만 자리표시다\n'
            '2. 3단계 검증 환각 가운데 그 제공 문장이 사유인 것이 0건이다',
     judge=['서버', '서버'],
     pair={1: [3], 2: [3]},
     req=['BID-DOC-009'], fc=['BID-DOC-005', 'BID-DOC-009'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-219', 'CR-221']),

dict(id='IT-10-222', flow='수주 전략', kind='정상', title='고객 확인 창에서 미충족을 선택해 기록하면 결과가 보이고 다음 회차가 그 조건을 고객 충족으로 해소하지 않으며 고객에게 다시 묻지 않는다',
     pre='관리자 계정(입찰 요청 관리 메뉴), 분석 중이고 결정이 Go 나 조건부 Go 인 입찰 건 1건, 수주 전략 회차 작성 완료이고 승인 전, 조건 해소 표에 조건이 하나 이상, 화면 폭 1280',
     steps='1. 입찰 상세 수주 전략 영역 수행전략 탭 조건 해소 표의 한 조건 줄에서 「고객 확인」 을 누른다\n'
           '2. 확인 결과 「미충족」 을 선택하고 내용 "당사는 이 등록증을 보유하고 있지 않습니다" 를 적어 저장한다\n'
           '3. 다시 쓰기를 지시 없이 실행해 작성 완료를 기다린다\n'
           '4. 그 조건 줄과 확인 필요 목록, 승인 단추를 본다',
     expect='1. 1단계 창에 조건 글, 확인 결과 「충족」 「미충족」 둘 다 선택 없음, 저장 잠김이 한 화면에 보인다\n'
            '2. 2단계 「미충족」 선택 뒤 창 설명이 "미충족으로 기록한 조건은 해소로 작성되지 않고 승인이 막힙니다" 로 시작하고, 저장 뒤 그 줄 고객 확인 열에 「미충족」 꼬리표, 내용, 기록한 관리자, 시각이 보인다\n'
            '3. 4단계 그 조건 줄은 미해소 꼬리표이고 고객 확인 필요 꼬리표가 없으며, 확인 필요 목록에 그 조건을 묻는 줄이 없다\n'
            '4. 4단계 승인 단추가 잠기고 사유 "해소되지 않은 조건이 있습니다" 가 보인다',
     judge=['가상', '가상', '서버', '가상'],
     pair={1: [1], 2: [2], 3: [4], 4: [4]},
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-221']),

dict(id='IT-10-223', flow='수주 전략', kind='예외', title='확인 결과를 선택하지 않으면 고객 확인을 저장할 수 없고 서버도 결과 없는 기록을 받지 않는다',
     pre='IT-10-222 와 같은 입찰 건(작성 완료, 승인 전), 고객 확인을 기록하지 않은 조건 1개',
     steps='1. 그 조건 줄의 「고객 확인」 을 누르고 결과를 선택하지 않은 채 내용만 적는다\n'
           '2. POST /api/admin/bid-requests/{입찰 건 id}/win-strategy/confirmations 를 본문 {condition: 그 조건 글, note: "확인함"} 으로 부른다\n'
           '3. 같은 요청을 result "UNKNOWN" 으로 부른다\n'
           '4. GET /api/admin/bid-requests/{입찰 건 id}/win-strategy 를 부른다',
     expect='1. 1단계 저장 단추가 잠겨 있다\n'
            '2. 2단계, 3단계 응답이 400 이다\n'
            '3. 4단계 strategy.confirmations 에 그 조건 줄이 없다',
     judge=['가상', '서버', '서버'],
     pair={1: [1], 2: [2, 3], 3: [4]},
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-221']),

dict(id='IT-10-224', flow='수주 전략', kind='예외', title='같은 조건을 충족으로 기록한 뒤 미충족으로 다시 기록하면 한 줄로 결과가 바뀌고 반영 안내가 다시 보인다',
     pre='IT-10-222 와 같은 입찰 건(작성 완료, 승인 전), 고객 확인을 기록하지 않은 조건 1개',
     steps='1. 그 조건을 결과 「충족」, 내용 "보유 확인" 으로 기록한다\n'
           '2. 같은 조건의 「고객 확인」 을 다시 눌러 창을 본다\n'
           '3. 결과를 「미충족」 으로 바꾸고 내용 "보유하지 않음" 으로 저장한다\n'
           '4. GET /api/admin/bid-requests/{입찰 건 id}/win-strategy 를 부른다',
     expect='1. 2단계 창에 「충족」 이 선택되어 있고 내용 칸에 "보유 확인" 이 채워져 있다\n'
            '2. 3단계 뒤 그 줄 고객 확인 열이 「미충족」, "보유하지 않음" 이고 막는 사유 아래 반영 안내가 보인다\n'
            '3. 4단계 strategy.confirmations 에 그 조건이 한 줄이고 result 가 NOT_MET 이다',
     judge=['가상', '가상', '서버'],
     pair={1: [2], 2: [3], 3: [4]},
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-221']),

dict(id='IT-10-225', flow='제출 검사', kind='정상', title='미충족 확인만 있는 결정 조건은 제출 검사에서 미해결이고 해소 근거를 적으면 해소, 지우면 다시 미해결이다',
     pre='관리자 계정, 문서 작성 중이나 관리자 검토인 입찰 건 1건, 승인된 수주 전략에 결정 조건 하나의 미충족 고객 확인(회차 시작 전 기록)이 있고 그 조건에 관리자 해소 근거 없음',
     steps='1. 입찰 상세 제출 검사 영역의 결정 조건을 본다\n'
           '2. 그 조건의 「해소 근거 적기」 로 "협력사 등록증으로 수행합니다" 를 저장한다\n'
           '3. 그 조건의 「삭제」 를 누른다\n'
           '4. 각 단계 뒤 GET /api/admin/bid-requests/{입찰 건 id}/submission-check 의 그 조건 줄과 blockers 를 본다',
     expect='1. 1단계 그 조건이 미해결 꼬리표이고 "고객 확인(미충족): <확인 내용>" 과 "고객이 충족하지 못한다고 확인한 조건입니다. 해소 근거를 적어야 해소됩니다" 가 보인다\n'
            '2. 2단계 뒤 해소 꼬리표, "해소 근거: 협력사 등록증으로 수행합니다" 아래 고객 확인(미충족) 줄, 안내 줄 없음\n'
            '3. 3단계 뒤 다시 미해결 꼬리표와 안내 줄\n'
            '4. 4단계 resolved 가 false, true, false 로 바뀌고 confirmation.result 는 NOT_MET 그대로이며 CONDITION_UNRESOLVED 수가 그에 맞게 1 줄고 1 는다',
     judge=['가상', '가상', '가상', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-221']),

dict(id='IT-10-226', flow='제출 검사', kind='예외', title='결과 칸이 생기기 전에 남긴 고객 확인은 충족으로 보이고 제출 검사 해소가 그대로다',
     pre='V77 적용 전에 고객 확인을 남긴 입찰 건 1건(상용 시험 계정 건), 그 조건에 관리자 해소 근거 없음',
     steps='1. V77 적용 뒤 DB 의 win_strategy_confirmations 에서 result 별 줄 수를 센다\n'
           '2. 그 입찰 건 수주 전략 영역 조건 해소 표의 고객 확인 열을 본다\n'
           '3. GET /api/admin/bid-requests/{입찰 건 id}/submission-check 의 그 조건 줄을 본다',
     expect='1. 1단계 result 가 비어 있는 줄이 없고 적용 전 줄은 모두 MET 이다\n'
            '2. 2단계 고객 확인 열에 「충족」 꼬리표와 앞 내용\n'
            '3. 3단계 resolved true, confirmation.result MET',
     judge=['서버', '가상', '서버'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-DOC-010'], fc=['BID-DOC-010', 'BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-221']),

dict(id='IT-10-227', flow='AI 제안서 작성', kind='예외', title='절 작성과 절 검증 입력에는 충족 확인만 실리고 미충족 확인은 실리지 않는다',
     pre='승인된 수주 전략에 충족 확인 1건과 미충족 확인 1건(둘 다 회차 시작 전 기록)이 있는 입찰 건 1건, 그 입찰의 절 1개',
     steps='1. MCP get_section_context 를 그 절로 부른다\n'
           '2. MCP get_section_verify_input 을 그 절로 부른다',
     expect='1. 1단계 conditionConfirmations 가 충족 확인 한 줄이고 미충족 확인의 조건 글이 없다\n'
            '2. 2단계 conditionConfirmations 가 1단계와 같다',
     judge=['서버', '서버'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-009'], fc=['BID-DOC-010', 'BID-DOC-005'], screen='', pri='High', src=['CR-221']),

dict(id='IT-10-228', flow='AI 제안서 작성', kind='예외', title='Aimbase 워크플로우 win-strategy 가 연결을 바꾸지 않고 미충족 확인 규칙이 든 지시문으로 올라간다',
     pre='상용 Aimbase, 올리기 전에 받아 둔 상용 현행 win-strategy 정의',
     steps='1. 올리기 전과 뒤의 win-strategy 정의 connection_id 를 맞댄다\n'
           '2. 올린 지시문 1항과 9항을 본다',
     expect='1. 1단계 connection_id 가 올리기 전과 같다\n'
            '2. 2단계 1항 conditionConfirmations 설명에 result 가 있고, 9항에 result MET 은 RESOLVED, needsCustomer false, result NOT_MET 은 고객 충족으로 해소하지 않고 지시의 다른 해소 방법이 있을 때만 RESOLVED, 아니면 OPEN, 둘 다 needsCustomer false 이고 확인 필요를 올리지 않는다는 줄이 있다',
     judge=['서버', '서버'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-010'], fc=['BID-DOC-010'], screen='Aimbase 워크플로우', pri='High', src=['CR-221']),

dict(id='IT-10-229', flow='가격 표', kind='정상', title='원본 수정공고(그림 PDF)로 분석한 군산 공고의 가격 표가 실제 제출본과 같은 86줄이고 하위 CLIN 과 옵션 연도 수량이 원문 그대로다',
     pre='상용, CR-222 서버와 워크플로우 반영 뒤, 군산 RFP 와 원본 수정공고 IV.SF30_A0001.pdf, IV.SF30_A0002.pdf 로 새로 만든 시험 공고(91e7cd45 는 쓰지 않음)',
     steps='1. 관리자 공고문 관리에서 그 공고문을 분석하고 끝날 때까지 기다린다\n'
           '2. 그 공고문의 price_items_json 을 조회한다\n'
           '3. 그 공고로 입찰 건을 만들고 GET /admin/bid-requests/{id}/submission-check 를 부른다',
     expect='1. 2단계 items 가 86줄이다(기준 연도 18줄, 옵션 연도마다 17줄)\n'
            '2. 2단계 items 에 0001, 0002, 0003 과 1001 ~ 4003 의 머리 번호 줄과 x004 줄이 없고 0001AA, 0001AB, 0002AA, 0002AB, 0003AA, 0003AB, 0003AC 가 기간마다 있다\n'
            '3. 2단계 0003AD 2 Lot, 0003AE 1 Lot 이고 sourceRef 가 수정공고 0002 이며, 1003AD ~ 4003AD 는 4 Lot, 1003AE ~ 4003AE 는 2 Lot 이다\n'
            '4. 2단계 기준 연도 달 단위 줄 수량이 6 이고 periods 가 6개다\n'
            '5. 2단계 sources.lines 에 머리 줄 표시(header true)가 0001, 0002, 0003 과 옵션 연도 같은 번호에 있다\n'
            '6. 3단계 blockers 에 PRICE_HEADER_QUANTITY, PRICE_SOURCE_MISMATCH, PRICE_PERIOD_MISMATCH 가 없다',
     judge=['서버', '서버', '서버', '서버', '서버', '서버'],
     pair={1: [2], 2: [2], 3: [2], 4: [2], 5: [2], 6: [3]},
     req=['BID-OPP-006'], fc=['BID-OPP-006', 'BID-DOC-008', 'BID-COMP-004'], screen='관리자 /notices/{id}, 관리자 /bid-requests/{id}', pri='High', src=['CR-222']),

dict(id='IT-10-230', flow='가격 표', kind='정상', title='수정공고 OCR 판으로 분석해도 원본 수정공고와 같은 줄 수와 수량이다',
     pre='상용, CR-222 반영 뒤, 군산 RFP 와 수정공고 OCR 판(제출 업체의 한국어 OCR)으로 새로 만든 시험 공고, IT-10-229 의 결과',
     steps='1. 그 공고문을 분석하고 끝날 때까지 기다린다\n'
           '2. price_items_json 의 items 를 IT-10-229 2단계와 번호마다 맞댄다',
     expect='1. 2단계 줄 수가 86 으로 같다\n'
            '2. 2단계 번호마다 수량과 단위가 같다',
     judge=['서버', '서버'],
     pair={1: [2], 2: [2]},
     req=['BID-OPP-006'], fc=['BID-OPP-006', 'BID-DOC-008'], screen='관리자 /notices/{id}', pri='High', src=['CR-222']),

dict(id='IT-10-231', flow='제출 검사', kind='예외', title='하위 CLIN 이 머리 번호로 묶인 가격 표는 제출 검사에서 수량이 붙은 머리 줄과 공고 가격 표와 다른 줄로 막힌다',
     pre='로컬, CR-222 서버와 관리자 화면, 군산 3회차 가격 항목 66줄과 CR-222 읽기 단계가 옮긴 원문 줄을 넣은 공고문의 입찰 건',
     steps='1. GET /admin/bid-requests/{id}/submission-check 를 부른다\n'
           '2. 관리자 입찰 상세 제출 검사 탭을 연다',
     expect='1. 1단계 blockers 에 PRICE_HEADER_QUANTITY 15, PRICE_SOURCE_MISMATCH 43 이 있다\n'
            '2. 1단계 sourceMismatches 가 MISSING 35줄, QUANTITY 8줄(1003AD ~ 4003AE)이고 0003AD, 0003AE 는 없다\n'
            '3. 2단계 막는 이유에 「수량이 붙은 머리 줄 15」, 「공고 가격 표와 다른 가격 표 줄 43」\n'
            '4. 2단계 가격 표 요약 아래 「1003AD (Option Period 1): 수량 2 Lot, 공고 가격 표 4 Lot (...)」 꼴의 줄이 있다',
     judge=['서버', '서버', '가상', '가상'],
     pair={1: [1], 2: [1], 3: [2], 4: [2]},
     req=['BID-COMP-004'], fc=['BID-COMP-004', 'BID-DOC-008'], screen='관리자 /bid-requests/{id}', pri='High', src=['CR-222']),

dict(id='IT-10-232', flow='제출 검사', kind='예외', title='원문 줄이 없거나 대조할 수 없는 줄은 원문 대조 불일치를 만들지 않고 머리 줄 대조는 가격 항목만으로 한다',
     pre='서버 레포 단위시험(PriceSourceCheckTest, SubmissionCheckServiceTest, NoticeServiceTest)',
     steps='1. 원문 줄이 없는 가격 항목(0002 수량 6, 0002AA 수량 6)으로 센다\n'
           '2. 수정 공고가 지운 번호, 더한 번호, 수량 없는 원문 줄(0004, 1004)로 센다\n'
           '3. 이행 기간만 바뀐 달 단위 줄 6 Months(기간 6개월)와 Lot 줄로 센다\n'
           '4. 원문 줄이 있는 공고에 priceItems 없이 저장한다',
     expect='1. 1단계 머리 줄 1줄, 원문 대조 불일치 없음\n'
            '2. 2단계 불일치 없음\n'
            '3. 3단계 달 단위 줄은 불일치 없음, Lot 줄은 수량 다름 1줄\n'
            '4. 4단계 items, periods, sources 가 앞 값 그대로',
     judge=['단위', '단위', '단위', '단위'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-COMP-004'], fc=['BID-COMP-004', 'BID-OPP-006'], screen='', pri='Medium', src=['CR-222']),

dict(id='IT-10-233', flow='제출 검사', kind='예외', title='CR-222 전에 분석한 공고의 입찰 건은 원문 대조 없이 가격 항목의 하위 번호로만 머리 줄을 센다',
     pre='상용, CR-222 반영 뒤, 군산 3회차 공고문 91e7cd45 의 입찰 건(원문 줄 없음, 읽기만 함)',
     steps='1. GET /admin/bid-requests/{id}/submission-check 를 부른다\n'
           '2. 1단계 전과 뒤의 price_items_json 을 맞댄다',
     expect='1. 1단계 price.sourceMismatches 가 빈 배열이고 PRICE_SOURCE_MISMATCH 가 없다\n'
            '2. 1단계 headerMismatches 가 0003, 1003, 2003, 3003, 4003 다섯 줄이다(0001, 0002 는 가격 항목에 하위 번호가 없어 세지 않음)\n'
            '3. 2단계 price_items_json 이 바뀌지 않는다',
     judge=['서버', '서버', '서버'],
     pair={1: [1], 2: [1], 3: [2]},
     req=['BID-COMP-004'], fc=['BID-COMP-004'], screen='관리자 /bid-requests/{id}', pri='Medium', src=['CR-222']),

dict(id='IT-10-234', flow='공고 분석', kind='예외', title='Aimbase 워크플로우 opportunity-analysis 가 연결과 단계를 바꾸지 않고 가격 표 원문 옮김 지시와 저장 인자로 올라간다',
     pre='상용 Aimbase, 올리기 전에 받아 둔 상용 현행 opportunity-analysis 정의',
     steps='1. 올리기 전과 뒤의 정의에서 단계 이름과 순서, 단계마다 connection_id 를 맞댄다\n'
           '2. extract_facts 지시와 response_schema 를 본다\n'
           '3. build_compliance_matrix 지시 4-2 를 본다\n'
           '4. save 단계 인자를 본다',
     expect='1. 1단계 단계와 connection_id 가 같다\n'
            '2. 2단계 priceLines(header 포함)와 priceChanges(field 여섯) 지시와 응답 꼴이 있다\n'
            '3. 3단계 원천이 priceLines 이고, 요약 사실과 스크립트로 줄을 만들지 않고, 머리 줄과 안내 줄을 넣지 않고, 수정 공고는 적은 번호만 바꾼다는 줄이 있다\n'
            '4. 4단계 priceSources 가 {{extract_facts.structured_data}} 이다',
     judge=['서버', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-OPP-006'], fc=['BID-OPP-006'], screen='Aimbase 워크플로우', pri='High', src=['CR-222']),

dict(id='IT-10-235', flow='정부 양식 입력', kind='정상', title='고객이 정부 양식의 선택, 금액, 이름을 입력해 저장하면 문서의 다음 판 같은 자리에 값이 들어가고 최종 파일 검사의 정부 양식 자리표시가 없어진다',
     pre='CR-229 서버와 고객 화면, 시험 고객의 관리자 검토 입찰 건(선택, 밑줄 여럿, 밑줄 없는 칸과 서명 자리가 있는 정부 양식 절, 답 없음)',
     steps='1. 고객 포털 입찰 상세에서 정부 양식 탭을 연다\n'
           '2. 선택 항목에서 보기 하나, 금액 빈칸 셋, 이름 칸에 값을 넣고 나머지는 비워 둠으로 하고 저장을 누른다\n'
           '3. GET /bid-requests/{id}/form-inputs 를 부른다\n'
           '4. 관리자로 그 문서의 마지막 판 PDF 를 받는다\n'
           '5. 관리자로 최종 파일 검사를 돌린다',
     expect='1. 1단계 양식마다 이름과 파일 쪽, 항목마다 한글 이름이나 양식 원문이 보이고 서명 항목은 입력 칸 없이 출력한 뒤 적는 항목이라고 보인다\n'
            '2. 2단계 저장 안내가 나오고 답한 항목 수가 전체 수와 같다\n'
            '3. 3단계 status 가 COMPLETE 이고 넣은 값이 그대로 온다\n'
            '4. 4단계 판 번호가 하나 늘었고 선택한 보기에 [X], 금액과 이름이 양식의 그 자리에 있으며 서명 자리는 양식 원문의 빈칸이다\n'
            '5. 5단계 FINAL_PLACEHOLDER 에 정부 양식 절이 없다\n'
            '6. 3단계 다른 고객의 토큰으로 부르면 404 다',
     judge=['가상', '가상', '서버', '서버', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3], 4: [4], 5: [5], 6: [3]},
     req=['BID-DOC-013', 'BID-COMP-004'], fc=['BID-DOC-013', 'BID-COMP-004'], screen='고객 /proposals/{id}', pri='High', src=['CR-229']),

dict(id='IT-10-236', flow='정부 양식 입력', kind='예외', title='확정된 건의 정부 양식은 보기만 되고 확정을 풀면 다시 저장된다',
     pre='CR-229 서버와 고객 화면, 시험 고객의 입찰 건 하나(정부 양식 답 있음)를 관리자가 확정한 상태',
     steps='1. 고객 포털 입찰 상세에서 정부 양식 탭을 연다\n'
           '2. PUT /bid-requests/{id}/form-inputs 로 값을 보낸다\n'
           '3. 관리자가 그 건을 관리자 검토로 되돌린 뒤 같은 값을 다시 보낸다',
     expect='1. 1단계 넣은 값이 보이고 항목이 잠겨 있으며 저장 단추가 없다\n'
            '2. 2단계 409 와 FORM_INPUT_LOCKED, 저장된 값이 바뀌지 않는다\n'
            '3. 3단계 200 이고 값이 바뀐다',
     judge=['가상', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-DOC-013'], fc=['BID-DOC-013'], screen='고객 /proposals/{id}', pri='High', src=['CR-229']),

dict(id='IT-10-237', flow='정부 양식 입력', kind='예외', title='문서를 쓰기 전이거나 정부 양식이 없는 건은 입력 항목 대신 안내가 보인다',
     pre='CR-229 서버와 고객 화면, 시험 고객의 입찰 건 둘(문서 작성 전인 건, 정부 양식 절이 없는 관리자 검토 건)',
     steps='1. 문서 작성 전인 건의 정부 양식 탭을 연다\n'
           '2. 정부 양식 절이 없는 건의 정부 양식 탭을 연다',
     expect='1. 1단계 「문서 작성이 끝나면 양식이 나옵니다」 가 보이고 저장 단추가 없다\n'
            '2. 2단계 「입력할 정부 양식이 없습니다」 가 보이고 저장 단추가 없다',
     judge=['가상', '가상'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-013'], fc=['BID-DOC-013'], screen='고객 /proposals/{id}', pri='Medium', src=['CR-229']),

dict(id='IT-10-238', flow='정부 양식 입력', kind='예외', title='한글이나 긴 값은 저장되지 않고 저장이 실패하면 적은 값이 화면에 남는다',
     pre='CR-229 서버와 고객 화면, 시험 고객의 관리자 검토 입찰 건(정부 양식 빈칸 항목 있음)',
     steps='1. 빈칸에 한글을 넣는다\n'
           '2. 501자를 넣는다\n'
           '3. 영문 값을 넣고 연결이 끊긴 상태에서 저장을 누른다\n'
           '4. 연결을 되살리고 저장을 두 번 잇달아 누른다',
     expect='1. 1단계 그 칸 아래 「영문과 숫자로 입력하세요」, 저장 단추가 잠긴다\n'
            '2. 2단계 그 칸 아래 「500자까지 입력할 수 있습니다」, 저장 단추가 잠긴다\n'
            '3. 3단계 오류 안내가 보이고 넣은 값이 남아 있다\n'
            '4. 4단계 저장 요청이 한 번만 가고 문서의 판이 하나만 는다',
     judge=['가상', '가상', '가상', '가상'],
     pair={1: [1], 2: [2], 3: [3], 4: [4]},
     req=['BID-DOC-013'], fc=['BID-DOC-013'], screen='고객 /proposals/{id}', pri='Medium', src=['CR-229']),

dict(id='IT-10-239', flow='정부 양식 입력', kind='예외', title='휴대폰과 태블릿 폭에서 정부 양식 항목이 세로로 쌓이고 쪽 전체가 가로로 스크롤되지 않는다',
     pre='CR-229 고객 화면, 시험 고객의 관리자 검토 입찰 건(밑줄이 다섯 이상인 항목이 있는 정부 양식 절)',
     steps='1. 폭 360px 에서 정부 양식 탭을 연다\n'
           '2. 폭 768px 에서 정부 양식 탭을 연다',
     expect='1. 1단계 빈칸이 한 줄에 하나씩 쌓이고 쪽 가로 스크롤이 없으며 저장 단추가 화면 폭 안에 있다\n'
            '2. 2단계 쪽 가로 스크롤이 없고 항목 글이 잘리지 않는다',
     judge=['가상', '가상'],
     pair={1: [1], 2: [2]},
     req=['BID-DOC-013', 'BID-MOBILE-001'], fc=['BID-DOC-013', 'BID-MOBILE-001'], screen='고객 /proposals/{id}', pri='Medium', src=['CR-229']),

dict(id='IT-10-240', flow='절 다시 작성', kind='예외', title='회사 서류함 서류를 다른 파일로 바꾼 뒤 그 전에 쓴 절을 다시 작성하면 그 절만 지금 서류로 다시 기획되고 본문이 저장되어 검증까지 간다',
     pre="CR-233 서버, 상용 건 W90VN827RA002 의 절 「Prime Contractor's Registration and Certifications」(서류함 사업자등록증명과 SAM 등록 서류를 12/14 에 바꿈, 다시 작성 대상)",
     steps='1. 관리자 제안서 Section 관리에서 그 절을 다시 작성한다\n'
           '2. 작성이 끝난 뒤 그 절의 섹션 기획서와 근거 서류, 본문, 절 검증 기록을 본다\n'
           '3. 제출 검사를 다시 실행한다',
     expect='1. 1단계 절이 작성 중으로 바뀌고 작성이 끝날 때까지 작성 중이다\n'
            '2. 2단계 섹션 기획서의 붙일 서류가 지금 서류함 파일의 서류 읽기이고, 근거 서류에 바꾸기 전 서류 읽기 6aa1b493, 27ddcae5 가 없으며, 본문이 저장되고 절 검증 기록이 남는다\n'
            '3. 3단계 그 절에 묶인 요구 줄이 입력 바뀜으로 나오지 않는다',
     judge=['합동', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-DOC-005', 'BID-DOC-011'], fc=['BID-DOC-005', 'BID-DOC-011'], screen='관리자 제안서 Section 관리', pri='High', src=['CR-233']),

]
