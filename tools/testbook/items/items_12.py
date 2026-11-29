# 영역 12 관리자/상태 관리 시험항목. 근거는 T1-1 기능요구사항 명세서, T1-3 BIZ-072, T1-5 상태 정의, T3-1, T3-2, T3-3, T3-4 화면 설계다.

# 전이 시험은 회차마다 넣는 시딩 입찰 건에만 건다(tools/testbook/seed/12-*.sql). 실제 고객 건이 움직이지 않는다
ADMIN = 'admin:smoke-admin@example.com'
THIS_BID = "UNHEX('{val:0:hex}')"
TRANSITION = '/api/admin/bid-requests/{val:0:id}/transition'
LAST_STEP = (f"SELECT state, JSON_LENGTH(state_history) AS hist, "
             f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].fromState')) AS from_state, "
             f"JSON_UNQUOTE(JSON_EXTRACT(state_history, '$[last].toState')) AS to_state FROM bid_requests WHERE id = {THIS_BID}")

ITEMS = [

dict(id='IT-12-001', flow='대시보드', kind='정상', title='관리자가 대시보드 통계 카드에서 전체, 진행 중, 제출 완료 입찰 수를 본다',
     pre='관리자 계정, 상태가 서로 다른 입찰 요청 여러 건(CREATED, REVIEW, SUBMITTED 포함)',
     steps='1. 관리자 화면에 관리자 계정으로 로그인한다\n2. 왼쪽 메뉴 [대시보드] 를 누른다\n'
           '3. 왼쪽 메뉴 [입찰 요청 관리] 에서 상태 탭 [제출 완료] 를 고르고 건수를 센다',
     expect='1. 통계 카드 세 칸에 전체 입찰 요청, 진행 중, 제출 완료 수가 이름과 함께 보인다\n'
            '2. 통계 카드의 제출 완료 수가 입찰 요청 관리에서 제출 완료로 거른 건수와 같다\n'
            '3. 상태별 통계 응답(GET /api/admin/bid-requests/stats)의 상태별 수가 bid_requests 표의 상태별 건수와 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Medium'),

dict(id='IT-12-002', flow='대시보드', kind='정상', title='대시보드 최근 입찰 목록에서 입찰 상세로 간다',
     pre='관리자 계정, 입찰 요청 10건 이상, 회원 고객 계정',
     steps='1. 고객 화면에서 회원 계정으로 마감 전 공고 하나에 입찰을 신청한다\n2. 관리자 화면 [대시보드] 를 연다\n'
           '3. 최근 입찰 목록에서 방금 신청한 입찰 건을 누른다',
     expect='1. 최근 입찰 목록에 5~10건이 있고 방금 신청한 입찰 건의 공고 제목이 들어 있다\n'
            '2. 그 입찰 건의 입찰 상세 관리(/bid-requests/{id})가 열려 공고 정보에 같은 공고 제목이 보인다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Medium'),

dict(id='IT-12-003', flow='대시보드', kind='정상', title='대시보드 마감 임박 목록에 D-7 이내 입찰 건만 있다',
     pre='관리자 계정, 마감 5일 남은 입찰 요청 1건과 마감 10일 남은 입찰 요청 1건',
     steps='1. 관리자 화면 [대시보드] 를 연다\n2. 마감 임박 목록에서 마감 5일 남은 입찰 건을 누른다',
     expect='1. 마감 임박 목록에 마감 5일 남은 그 입찰 건이 들어 있다\n'
            '2. 마감 10일 남은 입찰 건은 마감 임박 목록에 없다\n'
            '3. 누른 입찰 건의 입찰 상세 관리(/bid-requests/{id})가 열려 공고 정보에 그 공고 제목이 보인다',
     judge=['가상', '가상', '가상'],
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Medium',
     issue='화면 소스 대시보드에 마감 임박 영역 문구가 없다'),

dict(id='IT-12-004', flow='대시보드', kind='정상', title='대시보드에서 최근 수집 현황과 문서 생성 상태를 본다',
     pre='관리자 계정, 수집 실행 이력 1건 이상, AI 생성 문서가 있는 입찰 요청 1건 이상',
     steps='1. 관리자 화면 [대시보드] 를 연다\n2. 왼쪽 메뉴 [SAM.gov 수집] 을 열어 마지막 수집 시간을 본다\n'
           '3. AI 생성 문서가 있는 입찰 건의 입찰 상세 관리에서 생성 문서 상태를 본다',
     expect='1. 대시보드에 최근 수집 현황이 있고 그 시각이 SAM.gov 수집 화면의 마지막 수집 시간과 같다\n'
            '2. 대시보드에 문서 생성 상태가 있고 그 값이 입찰 상세 관리의 생성 문서 상태와 같다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Medium',
     issue='T1-1 설명의 최근 수집 현황과 문서 생성 상태가 T3-3 대시보드 영역(통계 카드, 최근 입찰, 마감 임박)에 없다'),

dict(id='IT-12-005', flow='대시보드', kind='예외', title='고객 계정은 관리자 통계를 받지 못한다',
     pre='회원 고객 계정의 로그인 토큰',
     steps='1. 고객 계정 토큰으로 GET /api/admin/bid-requests/stats 를 부른다',
     expect='1. 요청이 권한 없음으로 거부되고 응답에 상태별 통계 값이 없다',
     judge=['서버'],
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='', pri='Medium'),

dict(id='IT-12-006', flow='회원 목록', kind='정상', title='회원 목록 줄마다 회원 여부와 지금 기간의 끝일이 보인다',
     pre='관리자 계정, 오늘을 품은 회원 기간이 있는 고객 A, 회원 기간이 없는 고객 B, 관리자 계정 C',
     steps='1. 관리자 화면 왼쪽 메뉴 [회원 관리] 를 누른다\n2. 고객 A, 고객 B, 관리자 C 의 줄을 찾는다',
     expect='1. 목록 줄마다 이메일, 회사, 담당자, 역할, 가입일, 마지막 로그인, 회원 칸이 있다\n'
            '2. 고객 A 줄 회원 칸이 "회원, YYYY.MM.DD 까지" 꼴로 그 기간의 끝일이다\n'
            '3. 고객 B 줄 회원 칸이 "무료회원" 이다\n'
            '4. 관리자 C 줄 회원 칸이 "관리자" 다\n'
            '5. 회원 목록 응답(GET /api/admin/members)에서 A 는 member true 와 membershipEndsOn 그 끝일, '
            'B 는 member false 와 membershipEndsOn null, C 는 member true 다',
     judge=['가상', '가상', '가상', '가상', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-007', flow='회원 목록', kind='정상', title='회원 목록 쪽을 넘긴다',
     pre='관리자 계정, 한 쪽 줄 수보다 많은 회원',
     steps='1. [회원 관리] 를 연다\n2. 목록 아래 [다음] 을 누른다\n3. [이전] 을 누른다',
     expect='1. [다음] 을 누르면 첫 쪽과 겹치지 않는 회원 줄이 보인다\n'
            '2. [이전] 을 누르면 첫 쪽과 같은 회원 줄이 같은 순서로 다시 보인다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-008', flow='회원 기간', kind='정상', title='관리자가 고객 하나에 회원 기간을 넣는다',
     pre='관리자 계정, 회원 기간이 없는 고객 A(무료회원)',
     steps='1. [회원 관리] 에서 고객 A 줄의 [회원 기간] 을 누른다\n'
           '2. 시작일 오늘, 끝일 오늘부터 30일 뒤, 메모 "입금 확인" 을 넣고 [넣기] 를 누른다\n'
           '3. 고객 A 계정으로 고객 화면에 로그인해 내 프로필(/profile)을 연다',
     expect='1. 회원 기간 창 위에 시작일, 끝일, 메모 칸과 [넣기] 가 있고 아래에 기간 이력 표가 있다\n'
            '2. 기간 이력 맨 위에 넣은 시작일, 끝일, 메모 "입금 확인", 넣은 관리자, 넣은 시각이 한 줄로 생긴다\n'
            '3. 새 줄에 지금 기간 표시가 붙는다\n'
            '4. 목록의 고객 A 줄 회원 칸이 "무료회원" 에서 "회원, {30일 뒤 날짜} 까지" 로 바뀐다\n'
            '5. member_memberships 에 고객 A 의 줄이 starts_on 오늘, ends_on 30일 뒤, memo "입금 확인", created_by 그 관리자로 1줄 생긴다\n'
            '6. 고객 A 의 내 프로필에 "회원, {30일 뒤 날짜} 까지" 가 보인다',
     judge=['가상', '가상', '가상', '가상', '서버', '가상'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-009', flow='회원 기간', kind='정상', title='기간 이력이 시작일 늦은 순이고 지금 기간이 표시된다',
     pre='관리자 계정, 고객 A 에 지난 기간(60일 전~30일 전), 지금 기간(오늘을 품음), 다음 기간(40일 뒤~70일 뒤) 세 줄',
     steps='1. [회원 관리] 에서 고객 A 줄의 [회원 기간] 을 누른다',
     expect='1. 기간 이력이 시작일 늦은 순으로 다음 기간, 지금 기간, 지난 기간 순서다\n'
            '2. 오늘을 품은 기간 줄에만 지금 기간 표시가 있다\n'
            '3. 기간 이력 응답(GET /api/admin/members/{memberId}/memberships)이 시작일 늦은 순이고 오늘을 품은 줄만 current true 다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-010', flow='회원 기간', kind='정상', title='기간이 겹치면 가장 늦은 끝일을 지금 기간의 끝일로 보인다',
     pre='관리자 계정, 고객 A 에 오늘을 품은 두 기간(10일 전~10일 뒤, 5일 전~50일 뒤)',
     steps='1. [회원 관리] 에서 고객 A 줄의 회원 칸을 본다',
     expect='1. 고객 A 회원 칸이 "회원, {50일 뒤 날짜} 까지" 다\n'
            '2. 회원 목록 응답의 고객 A membershipEndsOn 이 50일 뒤 날짜다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-011', flow='회원 기간', kind='정상', title='시작일과 끝일은 그날을 포함하고 서울 날짜로 가른다',
     pre='관리자 계정, 고객 A 에 시작일 오늘 끝일 오늘인 기간, 고객 B 에 끝일 어제인 기간, 고객 C 에 시작일 내일인 기간',
     steps='1. [회원 관리] 에서 고객 A, B, C 줄의 회원 칸을 본다',
     expect='1. 고객 A 회원 칸이 "회원, {오늘 날짜} 까지" 다\n'
            '2. 고객 B 회원 칸이 "무료회원" 이다\n'
            '3. 고객 C 회원 칸이 "무료회원" 이다\n'
            '4. 회원 목록 응답에서 A 는 member true, B 와 C 는 member false 다\n'
            '5. 서버 시간대가 UTC 여도 서울 날짜로 회원 여부를 가른다',
     judge=['가상', '가상', '가상', '서버', '단위'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-012', flow='회원 기간', kind='정상', title='잘못 넣은 회원 기간을 지운다',
     pre='관리자 계정, 고객 A 에 오늘을 품은 회원 기간 1줄만 있음',
     steps='1. [회원 관리] 에서 고객 A 줄의 [회원 기간] 을 누른다\n2. 그 이력 줄의 [삭제] 를 누른다\n3. 확인 창에서 삭제를 확인한다',
     expect='1. [삭제] 를 누르면 바로 삭제하지 않고 삭제할지 묻는 확인 창이 먼저 열린다\n'
            '2. 확인하면 기간 이력에서 그 줄이 빠진다\n'
            '3. 목록의 고객 A 줄 회원 칸이 "무료회원" 으로 바뀐다\n'
            '4. member_memberships 에서 그 줄이 지워진다',
     judge=['가상', '가상', '가상', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-013', flow='회원 기간', kind='예외', title='넣은 회원 기간은 고칠 수 없다',
     pre='관리자 계정, 고객 A 에 회원 기간 1줄',
     steps='1. [회원 관리] 에서 고객 A 줄의 [회원 기간] 을 누른다\n'
           '2. 관리자 토큰으로 PATCH /api/admin/members/{memberId}/memberships/{membershipId} 에 끝일을 바꿔 보낸다',
     expect='1. 기간 이력 줄에 시작일, 끝일, 메모를 고치는 단추나 입력 칸이 없고 [삭제] 만 있다\n'
            '2. member_memberships 의 그 줄 ends_on 이 보내기 전 값 그대로다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-014', flow='회원 기간', kind='예외', title='끝일이 시작일보다 앞인 기간은 받지 않는다',
     pre='관리자 계정, 고객 A',
     steps='1. [회원 관리] 에서 고객 A 줄의 [회원 기간] 을 누른다\n'
           '2. 시작일 10일 뒤, 끝일 오늘을 넣고 [넣기] 를 누른다\n'
           '3. 같은 값을 관리자 토큰으로 POST /api/admin/members/{memberId}/memberships 에 보낸다',
     expect='1. "끝일은 시작일과 같거나 뒤여야 합니다" 안내가 보인다\n'
            '2. 기간 이력에 새 줄이 생기지 않는다\n'
            '3. API 응답이 400 MEMBERSHIP_PERIOD_INVALID 이고 member_memberships 에 줄이 늘지 않는다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-015', flow='회원 기간', kind='예외', title='없는 회원에게는 회원 기간을 넣지 못한다',
     pre='관리자 계정, 어느 회원에게도 없는 회원 id',
     steps='1. 관리자 토큰으로 POST /api/admin/members/{없는 회원 id}/memberships 에 시작일 오늘, 끝일 30일 뒤를 보낸다',
     expect='1. 응답이 404 MEMBER_NOT_FOUND 다\n2. member_memberships 에 줄이 늘지 않는다',
     judge=['서버', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='', pri='Low'),

dict(id='IT-12-016', flow='회원 기간', kind='예외', title='다른 고객의 회원 기간은 지우지 못한다',
     pre='관리자 계정, 회원 기간이 있는 고객 A, 고객 B',
     steps='1. 관리자 토큰으로 DELETE /api/admin/members/{고객 B id}/memberships/{고객 A 의 기간 id} 를 보낸다',
     expect='1. 응답이 404 MEMBERSHIP_NOT_FOUND 다\n2. member_memberships 에 고객 A 의 그 기간 줄이 그대로 남는다',
     judge=['서버', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='', pri='Low'),

dict(id='IT-12-017', flow='회원 기간', kind='예외', title='고객 계정은 회원 목록과 회원 기간 넣기를 쓰지 못한다',
     pre='회원 고객 계정의 로그인 토큰, 고객 A',
     steps='1. 고객 토큰으로 GET /api/admin/members 를 부른다\n'
           '2. 같은 토큰으로 POST /api/admin/members/{고객 A id}/memberships 에 시작일 오늘, 끝일 30일 뒤를 보낸다',
     expect='1. 회원 목록 요청이 권한 없음으로 거부되고 응답에 회원 목록이 없다\n'
            '2. 회원 기간 넣기 요청이 거부되고 member_memberships 에 줄이 늘지 않는다',
     judge=['서버', '서버'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='', pri='Low'),

dict(id='IT-12-018', flow='회원 목록', kind='예외', title='회원 목록을 불러오지 못하면 다시 시도를 보인다',
     pre='관리자 계정, 회원 목록 응답이 실패하도록 막은 상태',
     steps='1. 회원 목록 요청이 실패하는 상태에서 [회원 관리] 를 연다\n2. 요청이 되도록 되돌린 뒤 [다시 시도] 를 누른다',
     expect='1. "불러오지 못했습니다" 와 [다시 시도] 가 보인다\n'
            '2. 다시 시도하면 회원 목록에 회원 줄이 이메일과 함께 보인다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-002'], fc=['BID-ADMIN-002'], screen='관리자 /members', pri='Low'),

dict(id='IT-12-019', flow='입찰 요청 목록', kind='정상', title='관리자가 모든 고객의 입찰 요청 목록을 본다',
     pre='관리자 계정, 서로 다른 고객 두 명의 입찰 요청 각 1건 이상',
     steps='1. 관리자 화면 왼쪽 메뉴 [입찰 요청 관리] 를 누른다',
     expect='1. 표 줄마다 고객명, 공고 제목, 상태, 서비스 레벨, 마감일이 있다\n'
            '2. 두 고객의 입찰 요청이 모두 목록에 들어 있다\n'
            '3. 전체 입찰 목록 응답(GET /api/admin/bid-requests)의 totalElements 가 bid_requests 전체 건수와 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests', pri='High',
     issue='화면 소스 표 칸은 공고 제목, 기관, 회원, 상태라 T3-3 의 서비스 레벨, 마감일이 없다'),

dict(id='IT-12-020', flow='입찰 요청 목록', kind='정상', title='상태 필터로 입찰 요청을 거른다',
     pre='관리자 계정, 상태 REVIEW 인 입찰 요청 1건 이상과 다른 상태 입찰 요청',
     steps='1. [입찰 요청 관리] 를 연다\n2. 상태 필터 탭에서 REVIEW 를 고른다',
     expect='1. 목록에 상태가 REVIEW 인 입찰 요청만 남는다\n'
            '2. 거른 목록 응답의 totalElements 가 bid_requests 의 REVIEW 건수와 같다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests', pri='High'),

dict(id='IT-12-021', flow='입찰 요청 목록', kind='정상', title='고객과 기간으로 입찰 요청을 거른다',
     pre='관리자 계정, 고객 A 와 고객 B 의 입찰 요청, 신청일이 서로 다른 입찰 요청',
     steps='1. [입찰 요청 관리] 를 연다\n2. 고객 필터에 고객 A 를 넣는다\n3. 고객 필터를 풀고 기간 필터에 지난 7일을 넣는다',
     expect='1. 고객 A 로 거르면 고객 A 의 입찰 요청만 남는다\n'
            '2. 지난 7일로 거르면 그 기간에 신청된 입찰 요청만 남는다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests', pri='High',
     issue='T1-1 입력의 고객, 기간 필터가 T3-3 입찰 관리 영역(상태 필터 탭만)과 T3-2 목록 API 설명에 없다'),

dict(id='IT-12-022', flow='입찰 요청 목록', kind='정상', title='입찰 요청 목록 쪽을 넘긴다',
     pre='관리자 계정, 한 쪽 줄 수보다 많은 입찰 요청',
     steps='1. [입찰 요청 관리] 를 연다\n2. 목록 아래 [다음] 을 누른다',
     expect='1. 페이지 표시에 현재 페이지와 전체 페이지가 숫자로 있다\n'
            '2. [다음] 을 누르면 첫 쪽과 겹치지 않는 입찰 요청 줄이 보인다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests', pri='High'),

dict(id='IT-12-023', flow='입찰 상세 관리', kind='정상', title='입찰 요청 줄을 눌러 입찰 상세 관리를 연다',
     pre='관리자 계정, 고객이 제출 문서 1건을 올린 상태 DOCS_RECEIVED 입찰 요청',
     steps='1. [입찰 요청 관리] 에서 그 입찰 요청 줄을 누른다',
     expect='1. 입찰 상세 관리(/bid-requests/{id})가 열려 공고 정보에 그 공고의 제목, 마감일, 요구사항 수가 보인다\n'
            '2. 고객 정보에 신청 고객의 회사명과 연락처가 보인다\n'
            '3. 상태 패널의 현재 상태가 DOCS_RECEIVED 다\n'
            '4. 제출 문서 목록에 고객이 올린 파일 이름이 보인다',
     judge=['가상', '가상', '가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-024', flow='입찰 상세 관리', kind='정상', title='입찰 상세 관리에서 고객 제출 문서를 내려받는다',
     pre='관리자 계정, 고객이 제출 문서 1건을 올린 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 제출 문서 목록에서 그 파일을 내려받는다',
     expect='1. 내려받은 파일의 이름, 크기, 내용이 고객이 올린 파일과 같다',
     judge=['서버'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-025', flow='입찰 상세 관리', kind='정상', title='REVIEW 상태 입찰 건에서 생성 문서를 열어 문서 편집으로 간다',
     pre='관리자 계정, AI 생성 문서가 1건 이상 있는 상태 REVIEW 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 생성 문서 목록에서 문서 편집 링크를 누른다',
     expect='1. 생성 문서 목록 줄마다 AI 생성 문서와 그 문서 상태가 있다\n'
            '2. REVIEW 상태라 문서 편집 링크가 켜져 있다\n'
            '3. 누르면 그 문서의 문서 편집(/bid-requests/{id}/documents/{docId})이 열려 그 문서 본문이 보인다',
     judge=['가상', '가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='화면 소스의 문서 편집 주소는 /documents/{id}/edit 로 T3-3 의 /bid-requests/{id}/documents/{docId} 와 다르다'),

dict(id='IT-12-026', flow='입찰 상세 관리', kind='정상', title='CREATED 입찰 건에 담당자를 배정한다',
     pre='관리자 계정 2개(관리자 1, 관리자 2), 상태 CREATED 입찰 요청',
     steps='1. 관리자 1 로 그 입찰 요청의 입찰 상세 관리를 연다\n2. 담당자 배정에서 관리자 2 를 고른다\n'
           '3. 관리자 2 토큰으로 GET /api/admin/bid-requests/assigned-to-me 를 부른다',
     expect='1. CREATED 상태라 담당자 배정이 켜져 있다\n'
            '2. bid_requests 의 그 줄 assigned_to 가 관리자 2 의 id 로 바뀐다\n'
            '3. 관리자 2 의 내 담당 입찰 목록 응답에 그 입찰 요청이 들어 있다',
     judge=['가상', '서버', '서버'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='화면 소스 입찰 상세에 담당자 배정 조작이 보이지 않는다'),

dict(id='IT-12-027', flow='입찰 상세 관리', kind='정상', title='ANALYZING 이후 상태에서는 담당자 배정이 꺼진다',
     pre='관리자 계정, 상태 ANALYZING 입찰 요청과 상태 REVIEW 입찰 요청',
     steps='1. ANALYZING 입찰 요청의 입찰 상세 관리를 연다\n2. REVIEW 입찰 요청의 입찰 상세 관리를 연다',
     expect='1. ANALYZING 건에서 담당자 배정이 꺼져 있어 고를 수 없다\n'
            '2. REVIEW 건에서 담당자 배정이 꺼져 있어 고를 수 없다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-028', flow='입찰 상세 관리', kind='예외', title='없는 입찰 건 주소를 열면 목록으로 돌아간다',
     pre='관리자 계정, 어느 입찰 요청에도 없는 id',
     steps='1. 관리자 화면 주소창에 /bid-requests/{없는 id} 를 넣는다',
     expect='1. 입찰 상세가 열리지 않고 입찰 요청 관리 목록(/bid-requests)으로 돌아간다',
     judge=['가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-029', flow='입찰 요청 목록', kind='예외', title='고객 계정은 관리자 입찰 요청 목록을 받지 못한다',
     pre='회원 고객 A 계정의 로그인 토큰, 다른 고객 B 의 입찰 요청',
     steps='1. 고객 A 토큰으로 GET /api/admin/bid-requests 를 부른다',
     expect='1. 요청이 권한 없음으로 거부되고 응답에 고객 B 의 입찰 요청이 없다',
     judge=['서버'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='', pri='High'),

dict(id='IT-12-030', flow='상태 전이', kind='정상', title='관리자가 입찰 상세에서 CREATED 를 DOCS_PENDING 으로 전이한다',
     pre='관리자 계정, 상태 CREATED 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 상태 패널에서 다음 상태 DOCS_PENDING 을 고른다\n'
           '3. 노트에 "필요 문서 안내 완료" 를 넣고 전이를 실행한다',
     expect='1. 다음 상태를 고르면 노트를 넣는 칸이 있는 창이 열린다\n'
            '2. 전이를 실행하면 상태 패널의 현재 상태가 DOCS_PENDING 으로 바뀐다\n'
            '3. 상태가 바뀌었다는 토스트 알림이 뜬다\n'
            '4. 상태 이력에 CREATED 에서 DOCS_PENDING 으로 바뀐 줄이 노트 "필요 문서 안내 완료" 와 함께 더해진다\n'
            '5. bid_requests 의 state 가 DOCS_PENDING 이고 state_history 에 fromState CREATED, toState DOCS_PENDING, '
            'userId 그 관리자, notes "필요 문서 안내 완료", automatic false 인 줄이 1개 더해진다',
     judge=['가상', '가상', '가상', '가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='화면 소스는 허용 상태마다 단추를 두지 않고 [상태 전환] 창에서 "전환할 상태" 를 골라 [전환] 을 누른다'),

dict(id='IT-12-031', flow='상태 전이', kind='정상', title='입찰 요청 관리 목록에서 DOCS_RECEIVED 를 ANALYZING 으로 전이한다',
     pre='관리자 계정, 상태 DOCS_RECEIVED 입찰 요청',
     steps='1. [입찰 요청 관리] 목록에서 그 입찰 요청의 상태 전이를 연다\n2. ANALYZING 을 고르고 전이를 실행한다\n'
           '3. 그 입찰 요청의 입찰 상세 관리를 연다\n4. 10분 기다린 뒤 상태를 다시 본다',
     expect='1. 목록 줄의 상태가 ANALYZING 으로 바뀐다\n'
            '2. 입찰 상세 관리 상태 패널의 현재 상태가 ANALYZING 이다\n'
            '3. state_history 에 DOCS_RECEIVED 에서 ANALYZING 으로의 줄이 더해진다\n'
            '4. ANALYZING 진입 때 고객 서류 읽기만 돌고 상태는 바꾸지 않아 10분 뒤에도 state 가 ANALYZING 그대로다',
     judge=['가상', '가상', '서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests', pri='High',
     probe={3: dict(steps=[('key', '12.b031_server3_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-12-031 서버 판정'}),
                           ('sql', LAST_STEP)],
                    check="r[1]['status'] == 200 and int(r[2][0]['hist']) == int(r[0][0]['hist']) + 1 "
                          "and r[2][0]['from_state'] == 'DOCS_RECEIVED' and r[2][0]['to_state'] == 'ANALYZING'"),
            4: dict(steps=[('key', '12.b031_server4_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'ANALYZING', 'notes': 'IT-12-031 서버 판정'}),
                           ('poll', ADMIN, '/api/admin/bid-requests/{val:0:id}', "x['body']['state'] != 'ANALYZING'", 600, 30),
                           ('sql', f"SELECT state FROM bid_requests WHERE id = {THIS_BID}")],
                    check="r[1]['status'] == 200 and r[3][0]['state'] == 'ANALYZING'")}),

dict(id='IT-12-032', flow='상태 전이', kind='정상', title='필수 요구 항목을 모두 채운 입찰 건을 DOCS_RECEIVED 로 전이한다',
     pre='관리자 계정, 상태 DOCS_PENDING 이고 공고의 필수 고객 올림 요구 항목을 모두 올린 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 DOCS_RECEIVED 로 전이를 실행한다',
     expect='1. 상태 패널의 현재 상태가 DOCS_RECEIVED 로 바뀐다\n'
            '2. state 가 DOCS_RECEIVED 이고 state_history 에 DOCS_PENDING 에서 DOCS_RECEIVED 로의 줄이 더해진다',
     judge=['가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-033', flow='상태 전이', kind='정상', title='요구 항목이 없는 공고의 입찰 건은 DOCS_RECEIVED 로 바로 넘어간다',
     pre='관리자 계정, 공고 분석에서 요구 항목이 하나도 없는 공고의 상태 DOCS_PENDING 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 DOCS_RECEIVED 로 전이를 실행한다',
     expect='1. 상태 패널의 현재 상태가 DOCS_RECEIVED 로 바뀐다\n'
            '2. state 가 DOCS_RECEIVED 이고 state_history 에 줄이 1개 더해진다',
     judge=['가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-034', flow='상태 전이', kind='정상', title='ANALYZING 을 GENERATING 으로 전이하면 AI 문서 생성이 시작된다',
     pre='관리자 계정, 상태 ANALYZING 이고 공고 사전 분석이 COMPLETED 이며 고객 서류 읽기가 끝나 읽는 중인 서류가 없고 입찰 분석의 관리자 결정이 Go 인 입찰 요청, Aimbase 에 닿는 배포 환경',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 GENERATING 으로 전이를 실행한다\n3. AI 문서 생성이 끝날 때까지 기다린다',
     expect='1. 상태 패널의 현재 상태가 GENERATING 으로 바뀐다\n'
            '2. state 가 GENERATING 이고 state_history 에 ANALYZING 에서 GENERATING 으로의 줄이 더해진다\n'
            '3. 생성이 끝나면 상태가 REVIEW 로 바뀌고 생성 문서 목록에 AI 가 그 공고에 맞춰 쓴 제안서가 생긴다',
     judge=['가상', '서버', '합동'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High',
     probe={2: dict(steps=[('key', '12.b034_server_bid'),
                           ('api', ADMIN, 'POST', TRANSITION, {'toState': 'GENERATING', 'notes': 'IT-12-034 서버 판정'}),
                           ('sql', LAST_STEP)],
                    check="r[1]['status'] == 200 and r[2][0]['state'] == 'GENERATING' and int(r[2][0]['hist']) == int(r[0][0]['hist']) + 1 "
                          "and r[2][0]['from_state'] == 'ANALYZING' and r[2][0]['to_state'] == 'GENERATING'")}),

dict(id='IT-12-035', flow='상태 전이', kind='정상', title='REVIEW 를 CONFIRMED 로 전이하면 문서가 잠긴다',
     pre='관리자 계정, 상태 REVIEW 이고 생성 문서가 DRAFT 인 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 CONFIRMED 로 전이를 실행한다',
     expect='1. 상태 패널의 현재 상태가 CONFIRMED 로 바뀐다\n'
            '2. 그 입찰 요청의 bid_documents status 가 LOCKED 로 바뀐다\n'
            '3. state_history 에 REVIEW 에서 CONFIRMED 로의 줄이 더해진다',
     judge=['가상', '서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-036', flow='상태 전이', kind='정상', title='REVIEW 에서 GENERATING, CONFIRMED 에서 REVIEW 로 되돌린다',
     pre='관리자 계정, 상태 REVIEW 입찰 요청 1건, 상태 CONFIRMED 입찰 요청 1건',
     steps='1. REVIEW 입찰 요청의 입찰 상세 관리에서 GENERATING 으로 전이를 실행한다\n'
           '2. CONFIRMED 입찰 요청의 입찰 상세 관리에서 REVIEW 로 전이를 실행한다',
     expect='1. REVIEW 였던 건의 현재 상태가 GENERATING 으로 바뀐다\n'
            '2. CONFIRMED 였던 건의 현재 상태가 REVIEW 로 바뀐다\n'
            '3. 두 건의 state_history 에 REVIEW 에서 GENERATING, CONFIRMED 에서 REVIEW 줄이 각각 더해진다',
     judge=['가상', '가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-037', flow='상태 전이', kind='정상', title='CONFIRMED 를 SUBMITTED 로 전이하면 제출 시각이 남는다',
     pre='관리자 계정, 상태 CONFIRMED 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 SUBMITTED 로 전이를 실행한다',
     expect='1. 상태 패널의 현재 상태가 SUBMITTED 로 바뀐다\n'
            '2. bid_requests 의 submitted_at 이 전이한 시각으로 채워진다\n'
            '3. state_history 에 CONFIRMED 에서 SUBMITTED 로의 줄이 더해진다',
     judge=['가상', '서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-038', flow='상태 전이', kind='정상', title='SUBMITTED 입찰 건을 낙찰과 탈락으로 전이한다',
     pre='관리자 계정, 상태 SUBMITTED 입찰 요청 2건',
     steps='1. 첫 입찰 요청의 입찰 상세 관리에서 AWARDED 로 전이를 실행한다\n'
           '2. 두 번째 입찰 요청의 입찰 상세 관리에서 NOT_AWARDED 로 전이를 실행한다',
     expect='1. 첫 건의 현재 상태가 AWARDED 로 바뀐다\n'
            '2. 두 번째 건의 현재 상태가 NOT_AWARDED 로 바뀐다\n'
            '3. 두 건의 state 가 AWARDED, NOT_AWARDED 이고 state_history 에 SUBMITTED 에서 각 상태로의 줄이 더해진다',
     judge=['가상', '가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='T3-4 상태별 UI 분기와 T3-1 BidRequestState 는 SUBMITTED 를 최종 상태로 적고 AWARDED, NOT_AWARDED 가 없다'),

dict(id='IT-12-039', flow='상태 전이', kind='정상', title='CREATED, DOCS_PENDING, DOCS_RECEIVED 입찰 건을 CLOSED 로 종료한다',
     pre='관리자 계정, 상태 CREATED, DOCS_PENDING, DOCS_RECEIVED 입찰 요청 각 1건',
     steps='1. 세 입찰 요청마다 입찰 상세 관리를 열어 노트 "고객 요청 취소" 로 CLOSED 전이를 실행한다',
     expect='1. 세 건 모두 상태 패널의 현재 상태가 CLOSED 로 바뀐다\n'
            '2. 세 건의 bid_requests closed_at 이 전이한 시각으로 채워진다\n'
            '3. 세 건의 state_history 에 각 상태에서 CLOSED 로의 줄이 노트 "고객 요청 취소" 와 함께 더해진다',
     judge=['가상', '서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-040', flow='상태 전이', kind='예외', title='허용 목록에 없는 전이는 거부된다',
     pre='관리자 계정, 상태 ANALYZING 입찰 요청 1건, 상태 SUBMITTED 입찰 요청 1건',
     steps='1. 관리자 토큰으로 POST /api/admin/bid-requests/{ANALYZING 건 id}/transition 에 목표 상태 REVIEW 를 보낸다\n'
           '2. 같은 방법으로 SUBMITTED 건에 목표 상태 REVIEW 를 보낸다',
     expect='1. 두 요청 모두 실패 응답으로 거부된다\n'
            '2. 두 건의 state 가 ANALYZING, SUBMITTED 그대로이고 state_history 줄 수가 늘지 않는다',
     judge=['서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='', pri='High'),

dict(id='IT-12-041', flow='상태 전이', kind='예외', title='다른 창에서 종료된 건을 전이하면 불가 안내가 뜬다',
     pre='관리자 계정, 상태 CREATED 입찰 요청, 관리자 화면 창 두 개',
     steps='1. 창 1 에서 그 입찰 요청의 입찰 상세 관리를 열어 둔다\n2. 창 2 에서 같은 건을 CLOSED 로 전이한다\n'
           '3. 창 1 에서 새로고침 없이 DOCS_PENDING 으로 전이를 실행한다',
     expect='1. 창 1 에 "현재 상태에서 해당 전이가 불가합니다" 토스트가 뜬다\n'
            '2. state 가 CLOSED 그대로이고 state_history 에 CLOSED 뒤의 줄이 더해지지 않는다',
     judge=['가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-042', flow='상태 전이', kind='예외', title='필수 요구 항목이 빠지면 DOCS_RECEIVED 전이가 막힌다',
     pre='관리자 계정, 상태 DOCS_PENDING 이고 필수 고객 올림 요구 항목 1개를 올리지 않은 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 DOCS_RECEIVED 로 전이를 실행한다',
     expect='1. 상태 패널의 현재 상태가 DOCS_PENDING 그대로다\n'
            '2. 전이 응답에 올리지 않은 그 요구 항목이 미충족 슬롯 목록으로 들어 있다\n'
            '3. state 가 DOCS_PENDING 그대로이고 state_history 줄 수가 늘지 않는다',
     judge=['가상', '서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High'),

dict(id='IT-12-043', flow='상태 전이', kind='예외', title='BLOCKER 요구사항이 미충족이면 CONFIRMED 전이가 막힌다',
     pre='관리자 계정, 상태 REVIEW 이고 BLOCKER 요구사항이 미충족인 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 다음 상태 CONFIRMED 로 전이를 실행한다',
     expect='1. "필수 요구사항이 미충족 상태입니다" 토스트가 뜬다\n'
            '2. state 가 REVIEW 그대로이고 state_history 줄 수가 늘지 않는다',
     judge=['가상', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='BLOCKER 가드 자리가 T3-4 는 CONFIRMED 전이, BIZ-007 은 없는 상태 READY_FOR_SUBMISSION 전이, T1-5 는 DOCS_RECEIVED 전이로 서로 다르다'),

dict(id='IT-12-044', flow='상태 전이', kind='예외', title='SUBMITTED 가 아닌 건은 낙찰로 전이하지 못한다',
     pre='관리자 계정, 상태 CONFIRMED 입찰 요청',
     steps='1. 관리자 토큰으로 POST /api/admin/bid-requests/{id}/transition 에 목표 상태 AWARDED 를 보낸다',
     expect='1. 요청이 실패 응답으로 거부되고 state 가 CONFIRMED 그대로다\n'
            '2. state_history 줄 수가 늘지 않는다',
     judge=['서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='', pri='High'),

dict(id='IT-12-045', flow='상태 전이', kind='예외', title='고객은 자기 입찰 건을 취소 말고는 전이하지 못한다',
     pre='회원 고객 계정, 그 고객의 상태 CREATED 입찰 요청',
     steps='1. 고객 토큰으로 PATCH /api/bid-requests/{id}/state 에 목표 상태 DOCS_PENDING 을 보낸다',
     expect='1. 응답이 403 이다\n2. state 가 CREATED 그대로이고 state_history 줄 수가 늘지 않는다',
     judge=['서버', '서버'],
     req=['BID-FSM-001'], fc=['BID-FSM-001'], screen='', pri='High'),

dict(id='IT-12-046', flow='상태 이력', kind='정상', title='입찰 상세 관리에서 상태 변경 타임라인을 본다',
     pre='관리자 계정, CREATED 에서 DOCS_PENDING, DOCS_PENDING 에서 DOCS_RECEIVED 로 노트를 넣어 두 번 전이한 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 상태 이력 영역을 본다\n3. 관리자 토큰으로 GET /api/bid-requests/{id}/history 를 부른다',
     expect='1. 상태 이력에 CREATED 에서 DOCS_PENDING, DOCS_PENDING 에서 DOCS_RECEIVED 두 줄이 있다\n'
            '2. 줄마다 전이 시각, 변경자, 이전 상태, 다음 상태, 메모가 있다\n'
            '3. 이력 응답의 줄이 bid_requests state_history 와 같은 수, 같은 값이다',
     judge=['가상', '가상', '서버'],
     req=['BID-FSM-002'], fc=['BID-FSM-002'], screen='관리자 /bid-requests/{id}', pri='Medium',
     issue='화면 소스 입찰 상세에 상태 이력 영역 문구가 보이지 않는다'),

dict(id='IT-12-047', flow='상태 이력', kind='예외', title='상태 이력을 불러오지 못하면 이력만 비운다',
     pre='관리자 계정, 전이 이력이 있는 입찰 요청, 이력 응답이 실패하도록 막은 상태',
     steps='1. 이력 요청이 실패하는 상태에서 그 입찰 요청의 입찰 상세 관리를 연다',
     expect='1. 상태 이력 영역의 이력 줄이 0개다\n'
            '2. 상태 패널에는 그 건의 현재 상태가 보이고 공고 정보에 그 공고 제목이 보인다',
     judge=['가상', '가상'],
     req=['BID-FSM-002'], fc=['BID-FSM-002'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-12-048', flow='상태 이력', kind='예외', title='다른 고객의 입찰 건 상태 이력은 받지 못한다',
     pre='회원 고객 A 계정의 로그인 토큰, 고객 B 의 입찰 요청',
     steps='1. 고객 A 토큰으로 GET /api/bid-requests/{고객 B 건 id}/history 를 부른다',
     expect='1. 응답이 404 "입찰 건을 찾을 수 없습니다" 다\n2. 응답에 고객 B 건의 상태 이력이 없다',
     judge=['서버', '서버'],
     req=['BID-FSM-002'], fc=['BID-FSM-002'], screen='', pri='Medium'),

dict(id='IT-12-049', flow='다음 가능 상태', kind='정상', title='CREATED 입찰 건의 허용 다음 상태를 본다',
     pre='관리자 계정, 상태 CREATED 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 GET /api/bid-requests/{id}/next-states 를 부른다',
     expect='1. 상태 패널의 허용 다음 상태가 DOCS_PENDING, CLOSED 둘이다\n'
            '2. 문서 편집 링크가 꺼져 있다\n'
            '3. 다음 상태 응답이 DOCS_PENDING, CLOSED 둘이다',
     judge=['가상', '가상', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-12-050', flow='다음 가능 상태', kind='정상', title='REVIEW 입찰 건의 허용 다음 상태와 문서 편집 링크를 본다',
     pre='관리자 계정, 상태 REVIEW 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 GET /api/bid-requests/{id}/next-states 를 부른다',
     expect='1. 상태 패널의 허용 다음 상태가 CONFIRMED, GENERATING 둘이다\n'
            '2. 문서 편집 링크가 켜져 있다\n'
            '3. 다음 상태 응답이 CONFIRMED, GENERATING 둘이다',
     judge=['가상', '가상', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-12-051', flow='다음 가능 상태', kind='정상', title='ANALYZING 입찰 건의 허용 다음 상태는 GENERATING, CLOSED 둘이다',
     pre='관리자 계정, 상태 ANALYZING 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 GET /api/bid-requests/{id}/next-states 를 부른다',
     expect='1. 상태 패널의 허용 다음 상태가 GENERATING, CLOSED 둘이다\n'
            '2. 다음 상태 응답이 GENERATING, CLOSED 다',
     judge=['가상', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='관리자 /bid-requests/{id}', pri='Medium',
     probe={2: dict(steps=[('sql', "SELECT LOWER(CONCAT_WS('-', SUBSTR(HEX(id),1,8), SUBSTR(HEX(id),9,4), SUBSTR(HEX(id),13,4), "
                                  "SUBSTR(HEX(id),17,4), SUBSTR(HEX(id),21,12))) AS id FROM bid_requests "
                                  "WHERE state = 'ANALYZING' ORDER BY updated_at DESC LIMIT 1"),
                           ('api', ADMIN, 'GET', '/api/bid-requests/{val:0:id}/next-states')],
                    need="len(r[0]) == 1",
                    check="r[1]['status'] == 200 and sorted(r[1]['body']) == ['CLOSED', 'GENERATING']")}),

dict(id='IT-12-052', flow='다음 가능 상태', kind='정상', title='나머지 진행 상태의 허용 다음 상태가 설계표와 같다',
     pre='관리자 계정, 상태 DOCS_PENDING, DOCS_RECEIVED, GENERATING, CONFIRMED 입찰 요청 각 1건',
     steps='1. 네 입찰 요청마다 관리자 토큰으로 GET /api/bid-requests/{id}/next-states 를 부른다',
     expect='1. DOCS_PENDING 건의 응답이 DOCS_RECEIVED, CLOSED 다\n'
            '2. DOCS_RECEIVED 건의 응답이 ANALYZING, CLOSED 다\n'
            '3. GENERATING 건의 응답이 REVIEW 하나다\n'
            '4. CONFIRMED 건의 응답이 SUBMITTED, REVIEW 다',
     judge=['서버', '서버', '서버', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='', pri='Medium'),

dict(id='IT-12-053', flow='다음 가능 상태', kind='정상', title='SUBMITTED 입찰 건의 허용 다음 상태는 낙찰과 탈락이다',
     pre='관리자 계정, 상태 SUBMITTED 입찰 요청',
     steps='1. 그 입찰 요청의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 GET /api/bid-requests/{id}/next-states 를 부른다',
     expect='1. 상태 패널의 허용 다음 상태가 AWARDED, NOT_AWARDED 둘이다\n'
            '2. 다음 상태 응답이 AWARDED, NOT_AWARDED 둘이다',
     judge=['가상', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='관리자 /bid-requests/{id}', pri='Medium',
     issue='T1-5 는 SUBMITTED 다음에 AWARDED, NOT_AWARDED 를 두고 T3-4 상태별 UI 분기는 SUBMITTED 를 최종으로 적는다'),

dict(id='IT-12-054', flow='다음 가능 상태', kind='정상', title='CLOSED, AWARDED, NOT_AWARDED 입찰 건에는 허용 다음 상태가 없다',
     pre='관리자 계정, 상태 CLOSED, AWARDED, NOT_AWARDED 입찰 요청 각 1건',
     steps='1. CLOSED 입찰 요청의 입찰 상세 관리를 연다\n2. 관리자 토큰으로 세 건 각각 GET /api/bid-requests/{id}/next-states 를 부른다',
     expect='1. CLOSED 건 상태 패널에 전이를 실행할 다음 상태가 0개다\n'
            '2. CLOSED 건의 다음 상태 응답이 빈 목록이다\n'
            '3. AWARDED 건과 NOT_AWARDED 건의 다음 상태 응답도 빈 목록이다',
     judge=['가상', '서버', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-12-055', flow='다음 가능 상태', kind='예외', title='다음 상태를 불러오지 못하면 전이 단추가 꺼진다',
     pre='관리자 계정, 상태 CREATED 입찰 요청, 다음 상태 응답이 실패하도록 막은 상태',
     steps='1. 다음 상태 요청이 실패하는 상태에서 그 입찰 요청의 입찰 상세 관리를 연다',
     expect='1. 상태 패널의 상태 전이 단추가 꺼져 있어 누를 수 없다',
     judge=['가상'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='관리자 /bid-requests/{id}', pri='Medium',
     issue='화면 소스는 다음 상태를 서버에서 받지 않고 화면 안의 표로 정한다'),

dict(id='IT-12-056', flow='다음 가능 상태', kind='예외', title='다른 고객의 입찰 건 다음 상태는 받지 못한다',
     pre='회원 고객 A 계정의 로그인 토큰, 고객 B 의 입찰 요청',
     steps='1. 고객 A 토큰으로 GET /api/bid-requests/{고객 B 건 id}/next-states 를 부른다',
     expect='1. 응답이 404 "입찰 건을 찾을 수 없습니다" 다\n2. 응답에 고객 B 건의 다음 상태가 없다',
     judge=['서버', '서버'],
     req=['BID-FSM-003'], fc=['BID-FSM-003'], screen='', pri='Medium'),

dict(id='IT-12-057', flow='공고 관리', kind='정상', title='관리자 공고 목록에서 첨부파일 수, 분석 상태, 노출 상태를 본다',
     pre='관리자 계정, 첨부가 있는 공고와 첨부가 없는 공고',
     steps='1. 관리자 화면 왼쪽 메뉴 [원본 공고] 를 누른다\n2. 관리자 토큰으로 GET /api/admin/opportunities 를 부른다',
     expect='1. 목록 줄마다 첨부파일 수, 분석 상태, 노출 상태가 있다\n'
            '2. 첨부가 없는 공고 줄의 첨부파일 수가 0 이다\n'
            '3. 공고 목록 응답 줄마다 첨부파일 수, 분석 상태, 노출 상태 값이 있고 DB 의 그 공고 값과 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='High',
     issue='T3-3 에 관리자 공고 관리 화면 절이 없다. 화면 소스 원본 공고 목록 칸은 공고(원문), 공고유형, 공고일, 마감일, 첨부, 생성여부로 분석 상태와 노출 상태 칸이 없다'),

dict(id='IT-12-058', flow='공고 관리', kind='정상', title='첨부파일 유무로 공고를 거른다',
     pre='관리자 계정, 첨부가 있는 공고와 첨부가 없는 공고',
     steps='1. [원본 공고] 를 연다\n2. 첨부 필터에서 첨부 있음을 고른다\n3. 첨부 필터에서 첨부 없음을 고른다',
     expect='1. 첨부 있음으로 거르면 첨부파일 수가 1 이상인 공고만 남는다\n'
            '2. 첨부 없음으로 거르면 첨부파일 수가 0 인 공고만 남는다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='High'),

dict(id='IT-12-059', flow='공고 관리', kind='정상', title='분석 상태와 노출 상태로 공고를 거른다',
     pre='관리자 계정, 분석 상태와 노출 상태가 서로 다른 공고 여러 건',
     steps='1. [원본 공고] 를 연다\n2. 분석 상태 필터에서 COMPLETED 를 고른다\n3. 분석 상태 필터를 풀고 노출 상태 필터에서 VISIBLE 을 고른다',
     expect='1. 분석 상태 COMPLETED 로 거르면 분석 상태가 COMPLETED 인 공고만 남는다\n'
            '2. 노출 상태 VISIBLE 로 거르면 노출 상태가 VISIBLE 인 공고만 남는다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='High',
     issue='화면 소스에는 분석 상태, 노출 상태 필터가 없고 공고유형, 첨부, 생성여부 필터만 있다'),

dict(id='IT-12-060', flow='공고 관리', kind='정상', title='첨부파일 없는 공고에 첨부를 수동으로 올린다',
     pre='관리자 계정, 첨부파일이 없는 공고',
     steps='1. [원본 공고] 에서 그 공고를 눌러 상세(/opportunities/{id})를 연다\n2. [수동 업로드] 로 PDF 파일 1개를 올린다\n'
           '3. [원본 공고] 목록으로 돌아간다',
     expect='1. 상세 첨부파일 목록에 올린 파일 이름이 생긴다\n'
            '2. 목록의 그 공고 줄 첨부파일 수가 0 에서 1 로 바뀐다\n'
            '3. 그 공고의 첨부 줄이 downloadStatus SUCCESS 로 1줄 생긴다\n'
            '4. 그 공고의 사전 분석 상태가 PENDING 이 된다',
     judge=['가상', '가상', '서버', '서버'],
     req=['BID-ADMIN-004', 'BID-OPP-007'], fc=['BID-ADMIN-004', 'BID-OPP-007'], screen='관리자 /opportunities/{id}', pri='High'),

dict(id='IT-12-061', flow='공고 관리', kind='정상', title='가져와야 함 표식이 있는 첨부를 수동으로 올리면 그 줄이 채워진다',
     pre='관리자 계정, 첨부 중 MANUAL_FETCH_REQUIRED 줄이 1개 있는 공고, 그 첨부를 외부에서 받아 둔 파일',
     steps='1. 그 공고 상세(/opportunities/{id})를 연다\n2. [수동 업로드] 로 받아 둔 파일을 올린다',
     expect='1. 첨부 줄 수가 늘지 않고 그 MANUAL_FETCH_REQUIRED 줄이 downloadStatus SUCCESS 로 바뀐다\n'
            '2. 그 첨부 줄의 "가져와야 함" 표식이 사라진다',
     judge=['서버', '가상'],
     req=['BID-ADMIN-004', 'BID-OPP-007'], fc=['BID-ADMIN-004', 'BID-OPP-007'], screen='관리자 /opportunities/{id}', pri='High'),

dict(id='IT-12-062', flow='공고 관리', kind='정상', title='공고 상세에서 사전 분석 결과를 확인한다',
     pre='관리자 계정, 사전 분석이 COMPLETED 인 공고',
     steps='1. [원본 공고] 에서 그 공고를 눌러 상세를 연다\n2. 관리자 토큰으로 GET /api/admin/opportunities/{id}/analysis 를 부른다',
     expect='1. 분석 상태가 COMPLETED 로 보인다\n'
            '2. 사전 분석 결과에 요약·양식·필요서류가 보인다\n'
            '3. 화면의 요약, 양식, 필요서류가 분석 결과 응답의 값과 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities/{id}', pri='High'),

dict(id='IT-12-063', flow='공고 관리', kind='정상', title='사전 분석 결과를 관리자가 보정한다',
     pre='관리자 계정, 사전 분석이 COMPLETED 인 공고',
     steps='1. 그 공고 상세에서 분석 결과의 요약 끝에 "관리자 보정" 을 더해 저장한다\n2. 상세를 새로고침한다',
     expect='1. 새로고침해도 요약 끝에 "관리자 보정" 이 보인다\n'
            '2. 그 공고 사전 분석 결과의 요약이 "관리자 보정" 을 더한 값으로 저장된다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities/{id}', pri='High'),

dict(id='IT-12-064', flow='공고 관리', kind='정상', title='분석이 끝난 공고를 노출 승인하고 다시 해제한다',
     pre='관리자 계정, 사전 분석이 COMPLETED 이고 노출 상태 HIDDEN 인 공고',
     steps='1. 그 공고 상세에서 노출 승인을 한다\n2. 목록에서 그 공고의 노출 상태를 본다\n3. 같은 공고를 노출 해제한다',
     expect='1. 승인 뒤 목록의 그 공고 노출 상태가 VISIBLE 이다\n'
            '2. 승인 뒤 DB 의 그 공고 노출 상태가 VISIBLE 이다\n'
            '3. 해제 뒤 목록의 노출 상태가 HIDDEN 으로 바뀐다\n'
            '4. 해제 뒤 DB 의 노출 상태가 HIDDEN 이다',
     judge=['가상', '서버', '가상', '서버'],
     req=['BID-ADMIN-004', 'BID-OPP-008'], fc=['BID-ADMIN-004', 'BID-OPP-008'], screen='관리자 /opportunities/{id}', pri='High'),

dict(id='IT-12-065', flow='공고 관리', kind='예외', title='분석이 끝나지 않은 공고는 노출 승인되지 않는다',
     pre='관리자 계정, 사전 분석이 PENDING 이고 노출 상태 HIDDEN 인 공고',
     steps='1. 관리자 토큰으로 POST /api/admin/opportunities/{id}/approve 를 보낸다',
     expect='1. 요청이 실패 응답으로 거부된다\n2. 그 공고 노출 상태가 HIDDEN 그대로다',
     judge=['서버', '서버'],
     req=['BID-ADMIN-004', 'BID-OPP-008'], fc=['BID-ADMIN-004', 'BID-OPP-008'], screen='', pri='High'),

dict(id='IT-12-066', flow='공고 관리', kind='예외', title='고객 계정은 관리자 공고 목록을 받지 못한다',
     pre='회원 고객 계정의 로그인 토큰',
     steps='1. 고객 토큰으로 GET /api/admin/opportunities 를 부른다',
     expect='1. 요청이 권한 없음으로 거부되고 응답에 공고 목록이 없다',
     judge=['서버'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='', pri='High'),

dict(id='IT-12-067', flow='관리자 공통 틀', kind='정상', title='화면 이름은 위 머리줄에만 한 번 나오고 본문 제목과 설명 문구가 없다',
     pre='관리자 계정, 입찰 요청 1건 이상',
     steps='1. 관리자 화면에 로그인해 왼쪽 메뉴 [대시보드] 를 누른다\n2. 왼쪽 메뉴 [입찰 요청 관리] 를 누른다\n'
           '3. 표의 한 줄을 눌러 입찰 상세로 들어간다',
     expect='1. 위 머리줄에 "대시보드" 가 한 번 보이고 "Admin Console" 글자가 없다\n'
            '2. 대시보드 본문에 "대시보드" 제목과 "입찰 요청 현황을 한눈에 확인합니다." 문구가 없다\n'
            '3. 입찰 요청 관리 본문과 카드 머리에 "입찰 요청 관리" 제목과 "입찰 요청의 상태를 조회하고 전환합니다." 문구가 없다\n'
            '4. 입찰 상세의 위 머리줄에 "입찰 요청 관리" 가 보이고, 본문 머리에 그 건의 공고 제목, 상태 배지, 목록으로 돌아가기가 있다',
     judge=['가상', '가상', '가상', '가상'],
     pair={1: [1], 2: [1], 3: [2], 4: [3]},
     req=['BID-ADMIN-001', 'BID-ADMIN-003'], fc=['BID-ADMIN-001', 'BID-ADMIN-003'], screen='관리자 /', pri='Medium'),

dict(id='IT-12-068', flow='관리자 공통 틀', kind='정상', title='목록 화면이 카드 하나에 상태 탭, 표, 쪽 넘김으로 보이고 상태 배지 색이 상태를 가른다',
     pre='관리자 계정, 입찰 요청 21건 이상(신청 접수, 문서 대기, 분석 중, 제출 완료, 탈락 상태 포함)',
     steps='1. 왼쪽 메뉴 [입찰 요청 관리] 를 연다\n2. 왼쪽 메뉴 [회원 관리], [원본 공고], [공고문 관리], [기지 관리] 를 차례로 연다\n'
           '3. 입찰 요청 관리로 돌아와 상태 배지를 본다',
     expect='1. 입찰 요청 관리 본문이 카드 하나이고 카드 머리에 상태 탭, 카드 몸에 표, 카드 바닥에 쪽 넘김이 보인다\n'
            '2. 다른 네 목록 화면도 같은 카드 틀이고 표 머리 글자, 줄 높이, 선 색이 입찰 요청 관리와 같다\n'
            '3. 상태 배지가 신청 접수는 회색, 문서 대기는 주황, 분석 중은 파랑, 제출 완료는 초록, 탈락은 빨강이다',
     judge=['합동', '합동', '합동'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-ADMIN-003', 'BID-ADMIN-002', 'BID-ADMIN-004'], fc=['BID-ADMIN-003', 'BID-ADMIN-002', 'BID-ADMIN-004'], screen='관리자 /bid-requests', pri='Medium'),

dict(id='IT-12-069', flow='관리자 공통 틀', kind='정상', title='글꼴은 Pretendard 이고 아이콘은 Font Awesome 없이 보인다',
     pre='관리자 계정',
     steps='1. 브라우저 개발자 도구의 네트워크 탭을 연 채 관리자 화면에 로그인한다\n2. 왼쪽 메뉴 [대시보드] 를 열고 글자를 본다\n'
           '3. 왼쪽 메뉴와 화면 버튼의 아이콘을 본다',
     expect='1. 네트워크 요청에 Font Awesome 과 Inter 글꼴 요청이 없고 Pretendard 글꼴 요청이 있다\n'
            '2. 한글, 영문, 숫자가 Pretendard 로 보이고 본문 글자가 15px, 작은 글자가 13px 이다\n'
            '3. 왼쪽 메뉴 11개와 화면 버튼의 아이콘이 빈 네모나 빠진 자리 없이 보인다',
     judge=['합동', '합동', '합동'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Low'),

dict(id='IT-12-070', flow='관리자 공통 틀', kind='정상', title='왼쪽 메뉴 구성과 순서가 그대로이고 1:1 문의 미답변 수가 보인다',
     pre='관리자 계정, 답변하지 않은 1:1 문의 2건',
     steps='1. 관리자 화면에 로그인해 왼쪽 메뉴를 위에서부터 읽는다\n2. 1:1 문의 메뉴 옆 숫자를 본다\n'
           '3. 왼쪽 메뉴 [1:1 문의] 에서 그중 1건에 답변한 뒤 왼쪽 메뉴 [대시보드] 로 옮긴다',
     expect='1. 왼쪽 메뉴가 위에서부터 대시보드, 회원 관리, 입찰 요청 관리, 원본 공고, 공고문 관리, SAM.gov 수집, 기지 관리, 고객 화면 사진, 문서 템플릿, 성공 제안서 패턴, 1:1 문의 11개다\n'
            '2. 1:1 문의 메뉴 옆에 미답변 수 2 가 보인다\n'
            '3. 대시보드로 옮긴 뒤 1:1 문의 메뉴 옆 미답변 수가 1 이다',
     judge=['가상', '가상', '가상'],
     pair={1: [1], 2: [2], 3: [3]},
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Medium'),

dict(id='IT-12-071', flow='입찰 상세 관리', kind='정상', title='입찰 상세에 공고 정보와 고객 정보가 채워져 보인다',
     pre='관리자 계정, 공고번호와 기관이 있는 공고에 회사명이 있는 고객이 신청한 입찰 요청 1건',
     steps='1. 관리자 화면 왼쪽 메뉴 [입찰 요청 관리] 에서 그 입찰 건 줄을 눌러 입찰 상세로 들어간다\n2. 공고 정보, 고객 정보, 기타 정보 칸을 본다',
     expect='1. 공고 정보에 그 공고의 제목, 기관, 공고번호가 보이고 "-" 가 아니다\n'
            '2. 고객 정보에 신청한 고객의 회사명과 이메일이 보이고 "-" 가 아니다\n'
            '3. GET /api/admin/bid-requests/{id} 응답의 memberCompanyName 이 그 회원의 회사명, serviceLevel 이 그 입찰 건의 service_level 과 같다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='BACKLOG BL-003 회귀(CR-182). 고치기 전에는 세 칸이 모두 "-" 였다'),

dict(id='IT-12-072', flow='대시보드', kind='정상', title='대시보드 최근 입찰 표에 공고 제목과 회원이 보인다',
     pre='관리자 계정, 입찰 요청 1건 이상',
     steps='1. 관리자 화면 왼쪽 메뉴 [대시보드] 를 연다\n2. 최근 입찰 요청 표의 첫 줄을 본다',
     expect='1. 첫 줄의 공고 제목, 기관, 회원 칸에 그 입찰 건의 공고 제목, 기관, 회원 이메일이 보이고 "-" 가 아니다',
     judge=['가상'],
     req=['BID-ADMIN-001'], fc=['BID-ADMIN-001'], screen='관리자 /', pri='Medium',
     issue='BACKLOG BL-003 회귀(CR-182)'),

dict(id='IT-12-073', flow='입찰 상세 관리', kind='정상', title='입찰 상세 고객 제출 문서에 고객이 올린 서류가 보인다',
     pre='관리자 계정, 고객이 서류 2건을 올린 입찰 요청 1건',
     steps='1. 관리자 화면에서 그 입찰 건의 입찰 상세로 들어간다\n2. 고객 제출 문서 영역을 본다',
     expect='1. 고객 제출 문서에 고객이 올린 두 파일 이름이 보이고 "고객이 업로드한 문서가 없습니다" 가 없다\n'
            '2. 관리자 토큰으로 GET /api/bid-requests/{id}/client-documents 를 부르면 200 이고 2건이 온다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-003', 'BID-REQ-002'], fc=['BID-ADMIN-003', 'BID-REQ-002'], screen='관리자 /bid-requests/{id}', pri='High',
     issue='BACKLOG BL-003 회귀(CR-182). 고치기 전에는 없는 주소를 불러 늘 "없습니다" 로 보였다'),

dict(id='IT-12-074', flow='입찰 상세 관리', kind='예외', title='고객 제출 문서를 불러오지 못하면 빈 목록이 아니라 실패로 보인다',
     pre='관리자 계정, 고객이 서류를 올린 입찰 요청 1건, 고객 제출 문서 목록 요청이 실패한다',
     steps='1. 관리자 화면에서 그 입찰 건의 입찰 상세로 들어간다\n2. 고객 제출 문서 영역을 본다',
     expect='1. 고객 제출 문서 영역에 빨간 띠 "고객 제출 문서를 불러오지 못했습니다" 가 보이고 "고객이 업로드한 문서가 없습니다" 는 없다',
     judge=['가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', pri='Medium'),

dict(id='IT-12-075', flow='관리자 확인과 알림', kind='정상', title='템플릿 비활성화를 화면 안 확인 창으로 묻고 취소하면 그대로 둔다',
     pre='관리자 계정, 어느 입찰 문서도 쓰지 않는 활성 템플릿 1개',
     steps='1. 관리자 화면 왼쪽 메뉴 [문서 템플릿] 에서 그 템플릿 줄의 [비활성화] 를 누른다\n2. 확인 창의 [취소] 를 누른다\n'
           '3. 다시 [비활성화] 를 누르고 확인 창의 [비활성화] 를 누른다',
     expect='1. 브라우저 기본 확인 창이 아니라 화면 안 확인 창이 뜨고, 제목 "템플릿 비활성화", 안내에 그 템플릿 이름, 빨간 [비활성화] 단추가 있다\n'
            '2. 취소 뒤 창이 닫히고 그 템플릿이 활성으로 남아 있다\n'
            '3. 실행 뒤 창이 닫히고 목록에서 그 템플릿이 비활성으로 보인다\n'
            '4. 그 템플릿이 DB 에서 비활성이다',
     judge=['가상', '가상', '가상', '서버'],
     req=['BID-TPL-003'], fc=['BID-TPL-003'], screen='관리자 /templates', pri='Medium'),

dict(id='IT-12-076', flow='관리자 확인과 알림', kind='예외', title='원본 공고 삭제가 거부되면 확인 창 안에 사유를 보이고 창을 남긴다',
     pre='관리자 계정, 노출 중인 공고문이 연결된 원본 공고 1건',
     steps='1. 관리자 화면 왼쪽 메뉴 [원본 공고] 에서 그 공고 줄의 [삭제] 를 누른다\n2. 확인 창의 [삭제] 를 누른다',
     expect='1. 확인 창 맨 위 빨간 띠에 서버가 준 거부 사유가 보이고 창이 닫히지 않는다\n'
            '2. 브라우저 기본 알림창이 뜨지 않는다\n'
            '3. 그 원본 공고가 DB 에서 삭제 표시 없이 남아 있다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='Medium'),

dict(id='IT-12-077', flow='관리자 확인과 알림', kind='정상', title='일괄 번역할 공고가 없으면 확인 창 없이 토스트로 알린다',
     pre='관리자 계정, 원본 공고 목록 현재 쪽의 공고가 모두 번역됨',
     steps='1. 관리자 화면 왼쪽 메뉴 [원본 공고] 를 연다\n2. [이 페이지 일괄 번역] 을 누른다',
     expect='1. 확인 창과 브라우저 기본 알림창이 뜨지 않고 안내 토스트 "이 페이지에 미번역 공고가 없습니다." 가 보인다',
     judge=['가상'],
     req=['BID-OPP-001'], fc=['BID-OPP-001'], screen='관리자 /opportunities', pri='Low'),

dict(id='IT-12-078', flow='관리자 확인과 알림', kind='예외', title='테스트 공고 추가에서 제목을 비우면 제목 칸 아래에 알린다',
     pre='관리자 계정',
     steps='1. 관리자 화면 왼쪽 메뉴 [원본 공고] 에서 [테스트 공고 추가] 를 누른다\n2. 제목을 비운 채 추가 단추를 누른다',
     expect='1. 제목 칸 아래에 "제목을 입력해 주세요." 가 보이고 브라우저 기본 알림창이 뜨지 않는다\n'
            '2. 대화상자가 열린 채 남고 다른 화면으로 옮겨 가지 않는다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='Low'),

dict(id='IT-12-079', flow='관리자 확인과 알림', kind='예외', title='테스트 공고 추가가 겹치는 공고번호로 거부되면 대화상자 안에 사유를 보인다',
     pre='관리자 계정, 이미 있는 원본 공고의 공고번호 1개',
     steps='1. 관리자 화면 왼쪽 메뉴 [원본 공고] 에서 [테스트 공고 추가] 를 누른다\n2. 공고번호에 이미 있는 공고번호, 제목에 "겹침 시험" 을 넣고 추가 단추를 누른다',
     expect='1. 대화상자 맨 위 빨간 띠에 서버가 준 거부 사유가 보이고 브라우저 기본 알림창이 뜨지 않는다\n'
            '2. 대화상자가 열린 채 남는다\n'
            '3. 제목이 "겹침 시험" 인 원본 공고가 DB 에 생기지 않는다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-004'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='Low'),

dict(id='IT-12-080', flow='공고 관리', kind='정상', title='원본 공고 상세의 수행 장소는 계약 사무소 주소가 아니라 제목의 기지 이름이거나 숨는다',
     pre='관리자 계정, SAM 수행 장소가 비어 있고 영문 제목에 기지 목록 낱말이 있는 원본 공고 1건, 제목에 기지 낱말도 없는 원본 공고 1건',
     steps='1. 관리자 토큰으로 GET /api/admin/opportunities/{두 공고 id} 를 부른다\n'
           '2. 관리자 화면 [원본 공고] 에서 두 공고의 상세를 차례로 연다',
     expect='1. 첫 공고 응답의 placeOfPerformance 가 그 기지의 한글 이름이고 둘째 공고는 null 이다\n'
            '2. 두 응답 모두 placeOfPerformanceShort 가 "APO, AP" 가 아니다\n'
            '3. 첫 공고 상세의 "수행 장소" 묶음 장소 칸에 기지 한글 이름이 보인다\n'
            '4. 둘째 공고 상세에는 "수행 장소" 묶음이 없다',
     judge=['서버', '서버', '가상', '가상'],
     req=['BID-ADMIN-004', 'BIZ-103'], fc=['BID-ADMIN-004'], screen='관리자 /opportunities', pri='Medium'),


# CR-207 관리자 등급별 메뉴 권한. 근거는 T1-1 BID-ADMIN-005, 006, T1-3 BIZ-155~158, T3-3 관리자 권한, T3-4 CR-207, CR-207 문서 예외와 경계 표다.
# 일반 등급 관리자와 수퍼관리자 2명은 회차마다 시딩으로 만든다. 지금 쓰는 관리자 계정의 등급은 바꾸지 않는다

dict(id='IT-12-081', flow='관리자 권한', kind='정상', title='수퍼관리자가 등급을 만들고 열 메뉴를 체크한다',
     pre='수퍼관리자 계정',
     steps='1. 관리자 화면 왼쪽 메뉴 [관리자 권한] 을 연다\n'
           '2. 등급 탭에서 [등급 추가] 를 누른다\n'
           '3. 등급 이름에 "시험 영업" 을 넣고 회원 관리, 1:1 문의를 체크한 뒤 [저장] 을 누른다',
     expect='1. 메뉴 띠 맨 아래 1:1 문의 아래에 "관리자 권한" 이 보이고 화면 위에 "등급", "관리자 계정" 탭 이름이 보인다\n'
            '2. 등급 창에 등급 이름 칸과 메뉴 12개 체크가 메뉴 띠 순서로 보인다\n'
            '3. 창이 닫히고 "등급을 저장했습니다" 가 뜨며 등급 표에 "시험 영업", 회원 관리, 1:1 문의, 관리자 수 0 줄이 보인다\n'
            '4. admin_grades 에 "시험 영업" 행(super_admin 0)이 있고 admin_grade_menus 에 MEMBERS, INQUIRIES 두 행만 있다',
     judge=['합동', '가상', '가상', '서버'],
     req=['BID-ADMIN-005'], fc=['BID-ADMIN-005'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-082', flow='관리자 권한', kind='정상', title='등급을 고치면 이름과 메뉴가 통째로 바뀐다',
     pre='수퍼관리자 계정, 메뉴가 회원 관리, 공고문 관리인 시딩 등급 1개',
     steps='1. 관리자 권한 등급 탭에서 시딩 등급 줄의 [수정] 를 누른다\n'
           '2. 이름 끝에 " 2" 를 붙이고 회원 관리, 공고문 관리 체크를 끄고 1:1 문의를 체크한 뒤 [저장] 을 누른다',
     expect='1. 등급 창에 지금 이름과 회원 관리, 공고문 관리 체크가 채워져 열린다\n'
            '2. 등급 표 그 줄의 이름 끝에 " 2" 가 붙고 열 수 있는 메뉴가 1:1 문의 하나다\n'
            '3. admin_grade_menus 에 그 등급 행이 INQUIRIES 하나뿐이다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-005'], fc=['BID-ADMIN-005'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-083', flow='관리자 권한', kind='정상', title='관리자가 쓰지 않는 등급을 지운다',
     pre='수퍼관리자 계정, 관리자가 없는 시딩 등급 1개',
     steps='1. 관리자 권한 등급 탭에서 시딩 등급 줄의 [삭제] 를 누른다\n'
           '2. 확인 창에서 [삭제] 를 누른다',
     expect='1. 제목 "등급 삭제", 안내 "{등급 이름} 등급을 삭제합니다. 되돌릴 수 없습니다." 확인 창이 뜨고 [삭제] 가 빨간 단추다\n'
            '2. 창이 닫히고 "등급을 삭제했습니다" 가 뜨며 등급 표에서 그 줄이 사라진다\n'
            '3. admin_grades 와 admin_grade_menus 에 그 등급 행이 없다',
     judge=['가상', '가상', '서버'],
     req=['BID-ADMIN-005'], fc=['BID-ADMIN-005'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-084', flow='관리자 권한', kind='정상', title='일반 등급 관리자는 등급이 여는 메뉴만 보고 연다',
     pre='메뉴가 회원 관리, 1:1 문의인 등급의 시딩 관리자 계정',
     steps='1. 시딩 관리자로 관리자 화면에 로그인한다\n'
           '2. 메뉴 띠의 [회원 관리] 를 누른다\n'
           '3. 관리자 토큰으로 GET /api/admin/members 와 GET /api/admin/notices 를 부른다',
     expect='1. 대시보드가 없어 첫 화면이 회원 관리로 열리고 메뉴 띠에 회원 관리, 1:1 문의 두 개만 지금 순서로 보인다. 관리자 권한은 없다\n'
            '2. 머리 오른쪽 이메일 옆에 등급 이름이 보인다\n'
            '3. 회원 관리 표에 시딩 관리자 자신의 이메일 줄이 보인다\n'
            '4. 앞 호출은 200, 뒤 호출은 403 이고 code ADMIN_MENU_FORBIDDEN, menu NOTICES 다',
     judge=['합동', '가상', '가상', '서버'],
     req=['BID-ADMIN-005', 'BIZ-155'], fc=['BID-ADMIN-005'], screen='관리자 공통 틀', src=['CR-207']),

dict(id='IT-12-085', flow='관리자 권한', kind='정상', title='수퍼관리자 내 권한은 모든 메뉴와 관리자 권한이다',
     pre='수퍼관리자 계정',
     steps='1. 수퍼관리자 토큰으로 GET /api/admin/me 를 부른다\n'
           '2. 관리자 화면에 로그인해 메뉴 띠를 본다',
     expect='1. 응답 superAdmin true, gradeName "수퍼관리자", menus 가 13개(ADMIN_PERMISSIONS 포함)다\n'
            '2. 메뉴 띠에 지금 메뉴 12개와 맨 아래 관리자 권한이 보이고 첫 화면은 대시보드다',
     judge=['서버', '가상'],
     req=['BID-ADMIN-005', 'BIZ-156'], fc=['BID-ADMIN-005'], screen='관리자 공통 틀', src=['CR-207']),

dict(id='IT-12-086', flow='관리자 권한', kind='정상', title='배포 때 지금 관리자는 모두 수퍼관리자가 되고 고객은 등급이 없다',
     pre='관리자와 고객이 있는 V72 DB, V73 을 적용한 서버',
     steps='1. V72 DB 에 V73 을 적용하고 members 와 admin_grades 를 조회한다\n'
           '2. V73 을 적용한 서버의 members 와 admin_grades 를 조회한다',
     expect='1. V73 적용 전에 role ADMIN 이던 회원은 적용 뒤 모두 admin_grade_id 가 수퍼관리자 등급이다\n'
            '2. role CUSTOMER 인 회원은 모두 admin_grade_id 가 NULL 이다\n'
            '3. admin_grades 에 super_admin 1 인 행이 하나다',
     judge=['단위', '서버', '서버'],
     pair={1: [1], 2: [2], 3: [2]},
     req=['BID-ADMIN-005', 'BIZ-156'], fc=['BID-ADMIN-005'], screen='없음(데이터)', src=['CR-207']),

dict(id='IT-12-087', flow='관리자 권한', kind='정상', title='관리자 알림 메일은 그 메뉴를 여는 관리자에게만 간다',
     pre='서버 단위시험',
     steps='1. 수퍼관리자, 수집 등급, 공고문 등급, 입찰과 문의 등급 관리자를 두고 관리자 알림 8가지를 일으킨다',
     expect='1. 수집 완료, 수집 실패, SAM 키 교체 임박은 수퍼관리자와 수집 등급에게만 간다\n'
            '2. 입찰 요청 접수, 문서 생성 완료, 마감 임박 관리자 알림, 1:1 문의 접수는 수퍼관리자와 입찰과 문의 등급에게 맞게 가고 공고문 등급에게는 가지 않는다\n'
            '3. 공고 사전 분석 완료와 실패는 원본 공고 메뉴가 있는 관리자에게만 간다',
     judge=['단위', '단위', '단위'],
     req=['BID-ADMIN-005', 'BIZ-158'], fc=['BID-ADMIN-005'], screen='없음(메일)', src=['CR-207']),

dict(id='IT-12-088', flow='관리자 권한', kind='정상', title='가입한 회원을 이메일로 찾아 등급을 붙여 관리자로 추가한다',
     pre='수퍼관리자 계정, 비밀번호로 가입한 시딩 고객 1명, 시딩 등급 1개',
     steps='1. 관리자 권한에서 [관리자 계정] 탭을 열고 [관리자 추가] 를 누른다\n'
           '2. 시딩 고객 이메일을 넣고 [찾기] 를 누른다\n'
           '3. 등급에서 시딩 등급을 선택하고 [추가] 를 누른다',
     expect='1. 창에 이메일 칸과 [찾기] 만 보인다\n'
            '2. 그 회원의 회사명, 담당자, 가입일과 등급 선택 칸이 보이고 등급을 선택하기 전에는 [추가] 가 잠겨 있다\n'
            '3. 창이 닫히고 "{이메일} 계정을 관리자로 추가했습니다" 가 뜨며 관리자 표에 그 이메일과 시딩 등급 줄이 보인다\n'
            '4. members 의 그 회원이 role ADMIN, admin_grade_id 시딩 등급이다',
     judge=['가상', '가상', '합동', '서버'],
     req=['BID-ADMIN-006', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-089', flow='관리자 권한', kind='정상', title='관리자 표에서 등급을 바꾸면 그 관리자의 다음 요청부터 바뀐 권한이다',
     pre='수퍼관리자 계정, 메뉴가 회원 관리인 등급의 시딩 관리자, 메뉴가 1:1 문의인 시딩 등급',
     steps='1. 관리자 계정 탭에서 시딩 관리자 줄의 등급 선택 칸을 1:1 문의 등급으로 바꾼다\n'
           '2. 시딩 관리자의 바꾸기 전 토큰으로 GET /api/admin/members 와 GET /api/admin/inquiries 를 부른다',
     expect='1. "등급을 바꿨습니다" 가 뜨고 선택 칸이 1:1 문의 등급이다\n'
            '2. members 의 그 관리자 admin_grade_id 가 1:1 문의 등급이다\n'
            '3. 같은 토큰으로 회원 목록은 403 menu MEMBERS, 1:1 문의 목록은 200 이다',
     judge=['가상', '서버', '서버'],
     req=['BID-ADMIN-006', 'BIZ-155', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-090', flow='관리자 권한', kind='정상', title='관리자를 해제하면 고객으로 돌아간다',
     pre='수퍼관리자 계정, 일반 등급 시딩 관리자 1명',
     steps='1. 관리자 계정 탭에서 시딩 관리자 줄의 [관리자 해제] 를 누른다\n'
           '2. 확인 창에서 [관리자 해제] 를 누른다\n'
           '3. 왼쪽 메뉴 [회원 관리] 에서 그 이메일을 찾는다',
     expect='1. 제목 "관리자 해제", 안내 "{이메일} 계정은 고객으로 돌아가고 관리자 콘솔에 들어올 수 없습니다." 확인 창이 뜨고 [관리자 해제] 가 빨간 단추다\n'
            '2. 창이 닫히고 "관리자에서 해제했습니다" 가 뜨며 관리자 표에서 그 줄이 사라진다\n'
            '3. 회원 관리에서 그 회원 역할이 고객으로 보인다\n'
            '4. members 의 그 회원이 role CUSTOMER, admin_grade_id NULL 이고 회원 기간 이력 행 수가 해제 전과 같다',
     judge=['가상', '가상', '가상', '서버'],
     req=['BID-ADMIN-006', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-091', flow='관리자 권한', kind='정상', title='회원 관리 역할 칸은 관리자면 등급 이름을 함께 보인다',
     pre='수퍼관리자 계정, 등급 "시험 영업" 시딩 관리자 1명, 시딩 고객 1명',
     steps='1. 관리자 화면 [회원 관리] 를 연다\n'
           '2. 관리자 토큰으로 GET /api/admin/members 를 부른다',
     expect='1. 시딩 관리자 줄 역할 칸이 "관리자(시험 영업)", 시딩 고객 줄은 고객이다\n'
            '2. 응답의 시딩 관리자 adminGradeName "시험 영업", 시딩 고객 adminGradeName null 이다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-002', 'BID-ADMIN-006'], fc=['BID-ADMIN-002'], screen='관리자 /members', src=['CR-207']),

dict(id='IT-12-092', flow='관리자 권한', kind='예외', title='해제된 관리자가 열어 둔 화면은 다음 요청에서 로그인 화면으로 가고, 다시 추가하면 선택한 등급이 된다',
     pre='수퍼관리자 계정, 일반 등급 시딩 관리자 1명이 관리자 화면에 로그인해 회원 관리를 열어 둔 상태',
     steps='1. 수퍼관리자가 시딩 관리자를 해제한다\n'
           '2. 시딩 관리자 화면에서 메뉴 띠의 다른 메뉴를 누른다\n'
           '3. 수퍼관리자가 같은 이메일을 다른 시딩 등급으로 관리자 추가한다',
     expect='1. 시딩 관리자 화면이 로그인 화면으로 가고 "관리자 계정이 아닙니다" 가 보인다\n'
            '2. 시딩 관리자의 남은 토큰으로 GET /api/admin/me 가 403 이다\n'
            '3. 다시 추가한 회원이 role ADMIN, admin_grade_id 다른 시딩 등급이다',
     judge=['합동', '서버', '서버'],
     req=['BID-ADMIN-006', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='관리자 공통 틀', src=['CR-207']),

dict(id='IT-12-093', flow='관리자 권한', kind='예외', title='등급 이름이 비었거나 없는 이메일이거나 메뉴 없는 등급이면 안내를 보인다',
     pre='수퍼관리자 계정, 메뉴를 하나도 체크하지 않은 등급의 시딩 관리자 1명',
     steps='1. 등급 탭 [등급 추가] 에서 이름을 비우고 [저장] 을 누른다\n'
           '2. 관리자 토큰으로 이름 "   " 인 등급 만들기를 부른다\n'
           '3. 관리자 계정 탭 [관리자 추가] 에서 가입하지 않은 이메일로 [찾기] 를 누른다\n'
           '4. 메뉴 없는 등급의 시딩 관리자로 관리자 화면에 로그인한다',
     expect='1. 이름 칸 아래 "등급 이름을 넣으세요" 가 보이고 창이 남는다\n'
            '2. 400 ADMIN_GRADE_NAME_REQUIRED 이고 admin_grades 행이 늘지 않는다\n'
            '3. 결과 자리에 "가입한 회원이 아닙니다" 가 보이고 [추가] 가 잠겨 눌리지 않는다\n'
            '4. 메뉴 띠가 비고 본문에 "열 수 있는 메뉴가 없습니다. 수퍼관리자에게 요청하세요." 와 [로그아웃] 이 보인다',
     judge=['가상', '서버', '가상', '가상'],
     req=['BID-ADMIN-005', 'BID-ADMIN-006', 'BIZ-156'], fc=['BID-ADMIN-005', 'BID-ADMIN-006'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-094', flow='관리자 권한', kind='예외', title='수퍼관리자 둘이 동시에 서로를 해제하면 하나만 된다',
     pre='1 은 서버 단위시험(공용 서버의 수퍼관리자 수를 맞출 수 없다), 2 는 수퍼관리자 계정',
     steps='1. 수퍼관리자 2명이 서로를 해제하는 요청을 동시에 보낸다\n'
           '2. 수퍼관리자 토큰으로 이름 "동시 시험" 등급 만들기 두 요청을 동시에 보낸다',
     expect='1. 하나는 성공, 다른 하나는 409 LAST_SUPER_ADMIN 이고 수퍼관리자가 1명 남는다\n'
            '2. 응답 상태가 201 하나와 409 ADMIN_GRADE_NAME_DUPLICATE 하나이고 admin_grades 에 "동시 시험" 이 한 행이다',
     judge=['단위', '서버'],
     req=['BID-ADMIN-005', 'BID-ADMIN-006', 'BIZ-156'], fc=['BID-ADMIN-006'], screen='없음(API)', src=['CR-207']),

dict(id='IT-12-095', flow='관리자 권한', kind='예외', title='같은 관리자 추가나 등급 삭제가 두 번 와도 결과가 한 번과 같다',
     pre='수퍼관리자 계정, 시딩 고객 1명, 시딩 등급 2개(A 는 관리자 없음)',
     steps='1. 시딩 고객을 등급 B 로 관리자 추가를 두 번 부른다\n'
           '2. 두 번째는 등급 A 로 부른다\n'
           '3. 등급 A 삭제를 두 번 부른다',
     expect='1. 첫 호출 성공, 두 번째는 409 ALREADY_ADMIN 이다\n'
            '2. 그 회원 admin_grade_id 가 등급 B 그대로다\n'
            '3. 첫 삭제 성공, 두 번째는 404 ADMIN_GRADE_NOT_FOUND 다',
     judge=['서버', '서버', '서버'],
     req=['BID-ADMIN-005', 'BID-ADMIN-006', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='없음(API)', src=['CR-207']),

dict(id='IT-12-096', flow='관리자 권한', kind='예외', title='메뉴가 일부인 관리자도 함께 쓰는 화면 요소는 맞게 열리고 닫힌다',
     pre='메뉴가 입찰 요청 관리 하나인 등급의 시딩 관리자, 시딩 입찰 건 1개',
     steps='1. 시딩 관리자로 관리자 화면에 로그인한다\n'
           '2. 입찰 요청 관리에서 시딩 입찰 건 상세를 열고 분석 패널을 본다\n'
           '3. 같은 토큰으로 GET /api/admin/notices/{그 건 공고 id}/compliance-matrix 와 GET /api/admin/inquiries/counts 를 부른다',
     expect='1. 메뉴 띠에 1:1 문의 답변 대기 숫자가 없고 counts 요청이 나가지 않는다\n'
            '2. 분석 패널에 공고 요구 항목 줄이 보이고 "불러오지 못했습니다" 띠가 없다\n'
            '3. compliance-matrix 는 200, counts 는 403 menu INQUIRIES 다',
     judge=['가상', '합동', '서버'],
     req=['BID-ADMIN-005', 'BIZ-155'], fc=['BID-ADMIN-005'], screen='관리자 /bid-requests', src=['CR-207']),

dict(id='IT-12-097', flow='관리자 권한', kind='예외', title='관리자 권한 화면은 좁은 폭에서 표 안에서 가로로 움직이고 체크는 두 줄로 나뉜다',
     pre='수퍼관리자 계정, 등급 3개 이상과 관리자 3명 이상',
     steps='1. 브라우저 폭 1280 에서 관리자 권한 두 탭을 본다\n'
           '2. 폭을 1024 로 줄이고 두 탭과 [등급 추가] 창을 본다',
     expect='1. 1280 에서 등급 표와 관리자 표가 줄마다 한 줄로 보이고 화면 전체 가로 스크롤이 없다\n'
            '2. 1024 에서 두 표 모두 줄마다 한 줄로 보이고, 틀보다 넓은 표는 표 안에서만 가로로 움직이며 화면 전체 가로 스크롤이 없다\n'
            '3. 등급 창의 메뉴 체크 12개가 1280 과 1024 모두 한 줄에 세 개씩 네 줄로 나뉘어 잘리지 않는다',
     judge=['합동', '합동', '합동'],
     req=['BID-ADMIN-005'], fc=['BID-ADMIN-005'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-098', flow='관리자 권한', kind='예외', title='인증 실패와 권한 부족을 지금 규칙대로 가르고 등급 기능은 수퍼관리자만 부른다',
     pre='메뉴 12개를 모두 체크한 등급의 시딩 관리자, 시딩 고객',
     steps='1. 토큰 없이 GET /api/admin/notices 를 부른다\n'
           '2. 고객 토큰으로 GET /api/admin/notices 를 부른다\n'
           '3. 시딩 관리자 토큰으로 GET /api/admin/grades 와 POST /api/admin/admins 를 부른다\n'
           '4. 시딩 관리자로 로그인해 주소창에 /admin-permissions 를 친다',
     expect='1. 401 이다\n'
            '2. 403 이고 code 가 ADMIN_MENU_FORBIDDEN 이 아니다\n'
            '3. 둘 다 403 ADMIN_MENU_FORBIDDEN, menu ADMIN_PERMISSIONS 다\n'
            '4. 본문에 "이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요." 가 보이고 등급 목록 요청이 나가지 않는다',
     judge=['서버', '서버', '서버', '가상'],
     req=['BID-ADMIN-005', 'BIZ-155', 'BIZ-156'], fc=['BID-ADMIN-005'], screen='관리자 공통 틀', src=['CR-207']),

dict(id='IT-12-099', flow='관리자 권한', kind='예외', title='마지막 수퍼관리자는 자기 등급을 바꾸거나 자기를 해제할 수 없다',
     pre='서버 단위시험(공용 서버의 수퍼관리자 수를 1명으로 줄일 수 없다)',
     steps='1. 수퍼관리자가 1명인 상태에서 그 사람이 자기 등급을 일반 등급으로 바꾼다\n'
           '2. 같은 상태에서 자기를 해제한다\n'
           '3. 수퍼관리자가 2명인 상태에서 그중 하나가 자기 등급을 내리고 같은 토큰으로 GET /admin/grades 를 부른다',
     expect='1. 409 LAST_SUPER_ADMIN 이고 등급이 그대로다\n'
            '2. 409 LAST_SUPER_ADMIN 이고 role ADMIN 이 그대로다\n'
            '3. 등급 바꾸기는 성공하고 바로 다음 GET /admin/grades 가 403 이다',
     judge=['단위', '단위', '단위'],
     req=['BID-ADMIN-006', 'BIZ-156'], fc=['BID-ADMIN-006'], screen='없음(API)', src=['CR-207']),

dict(id='IT-12-100', flow='관리자 권한', kind='예외', title='수퍼관리자 등급은 화면에 단추가 없고 API 로도 고치거나 지울 수 없다',
     pre='수퍼관리자 계정',
     steps='1. 관리자 권한 등급 탭에서 수퍼관리자 줄을 본다\n'
           '2. 수퍼관리자 등급 id 로 PUT /api/admin/grades/{id} 와 DELETE /api/admin/grades/{id} 를 부른다',
     expect='1. 수퍼관리자 줄의 열 수 있는 메뉴가 "모든 메뉴" 이고 [수정] [삭제] 가 없다\n'
            '2. 둘 다 400 ADMIN_GRADE_SUPER_LOCKED 이고 admin_grades 의 수퍼관리자 행이 그대로다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-005', 'BIZ-156'], fc=['BID-ADMIN-005'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-101', flow='관리자 권한', kind='예외', title='관리자가 쓰는 등급은 지울 수 없고 관리자 수를 알려 준다',
     pre='수퍼관리자 계정, 시딩 관리자 2명이 쓰는 시딩 등급',
     steps='1. 등급 탭에서 시딩 등급 [삭제] 를 누르고 확인 창 [삭제] 를 누른다',
     expect='1. 확인 창 맨 위 빨간 띠에 "이 등급을 쓰는 관리자 2명의 등급을 먼저 바꾸세요" 가 보이고 창이 남는다\n'
            '2. DELETE 응답이 409 ADMIN_GRADE_IN_USE, adminCount 2 이고 그 등급 행과 메뉴 행이 그대로다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-005', 'BIZ-156'], fc=['BID-ADMIN-005'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-102', flow='관리자 권한', kind='예외', title='권한 없는 주소를 직접 치거나 쓰는 중에 메뉴가 빠지면 막고 메뉴 띠를 고친다',
     pre='메뉴가 회원 관리, 공고문 관리인 등급의 시딩 관리자, 수퍼관리자 계정',
     steps='1. 시딩 관리자로 로그인해 주소창에 /collection 을 친다\n'
           '2. 공고문 관리를 연 채로 둔다\n'
           '3. 수퍼관리자가 그 등급에서 공고문 관리 체크를 끄고 저장한다\n'
           '4. 시딩 관리자 화면에서 공고문 목록 다음 쪽을 누른다',
     expect='1. 본문에 "이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요." 가 보이고 수집 화면 요청이 나가지 않는다\n'
            '2. "이 메뉴를 쓸 권한이 없습니다" 오류 알림이 뜨고 메뉴 띠에서 공고문 관리가 빠지며 본문이 권한 없음 안내로 바뀐다\n'
            '3. 공고문 목록 요청이 403 ADMIN_MENU_FORBIDDEN menu NOTICES 다',
     judge=['가상', '합동', '서버'],
     req=['BID-ADMIN-005', 'BIZ-155'], fc=['BID-ADMIN-005'], screen='관리자 공통 틀', src=['CR-207']),

dict(id='IT-12-103', flow='관리자 권한', kind='예외', title='메뉴 표시를 달지 않은 관리자 기능은 수퍼관리자만 열린다',
     pre='서버 단위시험',
     steps='1. /admin 아래 모든 관리자 기능을 훑는다\n'
           '2. 메뉴 표시가 없는 시험용 기능을 메뉴 12개 등급 관리자가 부른다',
     expect='1. 메뉴 표시가 없는 기능은 /admin/me 와 수퍼관리자 전용 표시를 단 것뿐이다\n'
            '2. 403 ADMIN_MENU_FORBIDDEN menu ADMIN_PERMISSIONS 다',
     judge=['단위', '단위'],
     req=['BID-ADMIN-005', 'BIZ-155'], fc=['BID-ADMIN-005'], screen='없음(API)', src=['CR-207']),

dict(id='IT-12-104', flow='관리자 권한', kind='예외', title='메뉴가 늘어도 지금 등급에는 들어가지 않고 수퍼관리자만 본다',
     pre='서버 단위시험',
     steps='1. 메뉴가 회원 관리인 등급과 수퍼관리자 등급의 열 수 있는 메뉴를 읽는다',
     expect='1. 일반 등급은 저장한 메뉴 행만 돌려준다\n'
            '2. 수퍼관리자 등급은 저장 행 없이 AdminMenu 값 전부를 돌려준다',
     judge=['단위', '단위'],
     req=['BID-ADMIN-005', 'BIZ-156'], fc=['BID-ADMIN-005'], screen='없음(API)', src=['CR-207']),

dict(id='IT-12-105', flow='관리자 권한', kind='예외', title='비밀번호 없이 SNS 로만 가입한 회원은 관리자로 추가하지 않는다',
     pre='수퍼관리자 계정, 비밀번호가 없는 시딩 고객 1명',
     steps='1. 관리자 계정 탭 [관리자 추가] 에서 그 이메일로 [찾기] 를 누른다\n'
           '2. 관리자 토큰으로 그 회원 관리자 추가를 부른다',
     expect='1. 결과 자리에 "비밀번호가 없어 관리자 콘솔에 로그인할 수 없습니다. 고객 화면에서 비밀번호 재설정을 먼저 하세요" 가 보이고 [추가] 가 잠긴다\n'
            '2. 400 ADMIN_PASSWORD_REQUIRED 이고 그 회원 role CUSTOMER 가 그대로다',
     judge=['가상', '서버'],
     req=['BID-ADMIN-006', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-106', flow='관리자 권한', kind='예외', title='이미 관리자인 이메일을 찾으면 추가를 막는다',
     pre='수퍼관리자 계정, 일반 등급 시딩 관리자 1명',
     steps='1. 관리자 계정 탭 [관리자 추가] 에서 시딩 관리자 이메일로 [찾기] 를 누른다',
     expect='1. 결과 자리에 "이미 관리자인 계정입니다" 가 보이고 [추가] 가 잠긴다',
     judge=['가상'],
     req=['BID-ADMIN-006', 'BIZ-157'], fc=['BID-ADMIN-006'], screen='관리자 /admin-permissions', src=['CR-207']),

dict(id='IT-12-107', flow='입찰 상세 단계 탭', kind='정상', title='입찰 상세 위에 단계 여섯과 단계마다 완료, 지금, 아직이 보인다',
     pre='관리자 계정, 서류 접수 입찰 건, 분석 중이고 관리자 결정 전인 입찰 건, 관리자 검토이고 리뷰가 끝나 처리 전 지적이 없는 입찰 건',
     steps='1. 관리자 화면 [입찰 요청 관리] 에서 서류 접수 건을 연다\n'
           '2. 분석 중이고 관리자 결정 전인 건을 연다\n'
           '3. 관리자 검토이고 리뷰가 끝난 건을 연다',
     expect='1. 머리 아래 단계 표시에 1 고객 서류 읽기, 2 입찰 분석, 3 수주 전략, 4 목차와 절 기획, 5 전체 리뷰, 6 제출 검사가 이 순서로 보이고 1 이 지금("분석 단계 전"), 2~6 이 아직이다\n'
            '2. 1 이 완료("읽음 N건"), 2 가 지금("결정 대기"), 3~6 이 아직이다\n'
            '3. 1~5 가 완료(5 는 "처리 전 지적 없음"), 6 이 지금("제출 불가")이다',
     judge=['가상', '가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-108', flow='입찰 상세 단계 탭', kind='정상', title='주소에 탭이 없으면 지금 단계 탭이 열리고, 선택한 탭은 새로고침과 문서 편집 뒤에도 그대로다',
     pre='관리자 계정, 관리자 검토이고 생성 문서가 있는 입찰 건',
     steps='1. 입찰 상세 관리(/bid-requests/{id})를 주소에 tab 없이 연다\n'
           '2. 탭 줄에서 [3 수주 전략] 을 누른다\n'
           '3. 새로고침한다\n'
           '4. [기본 정보] 탭의 생성 문서에서 문서 편집으로 갔다가 브라우저 뒤로 가기로 돌아온다\n'
           '5. 브라우저 뒤로 가기를 한 번 더 누른다',
     expect='1. 단계 표시의 지금 단계 탭이 선택되고 본문에 그 영역만 보이며 주소에 그 탭의 tab 값이 붙는다\n'
            '2. 주소가 ?tab=strategy 로 바뀌고 본문이 맨 위부터 수주 전략 영역을 보인다\n'
            '3. [3 수주 전략] 탭이 그대로 선택되어 있다\n'
            '4. [기본 정보] 탭이 선택된 채로 돌아온다\n'
            '5. 입찰 요청 관리 목록으로 돌아간다. 탭을 바꾼 횟수만큼 상세에 머물지 않는다',
     judge=['가상', '가상', '가상', '가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-109', flow='입찰 상세 단계 탭', kind='정상', title='[기본 정보] 탭과 [한 장 보기] 탭',
     pre='관리자 계정, 관리자 검토이고 리뷰가 끝난 입찰 건',
     steps='1. 입찰 상세에서 [기본 정보] 탭을 누른다\n'
           '2. [한 장 보기] 탭을 누른다',
     expect='1. 본문에 공고 정보, 고객 정보, 생성 문서, 고객 제출 문서, 기타 정보만 보인다\n'
            '2. 본문에 기본 정보 다섯과 단계 영역 여섯이 탭으로 나누기 전과 같은 순서로 한 장에 이어 보인다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-110', flow='입찰 상세 단계 탭', kind='예외', title='다른 탭을 보는 중에도 고객 서류를 읽는 중이면 문서 작성 중 전환을 막는다',
     pre='관리자 계정, 분석 중이고 고객 서류를 읽는 중인 입찰 건',
     steps='1. 그 입찰 상세에서 [기본 정보] 탭을 누른다\n'
           '2. [상태 전환] 을 눌러 문서 작성 중을 선택한다',
     expect='1. 단계 표시의 1 고객 서류 읽기가 지금("읽는 중")이다\n'
            '2. 전환 창에 "고객 서류를 읽는 중입니다" 가 보이고 전환 단추가 잠긴다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003', 'BIZ-087'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-111', flow='입찰 상세 단계 탭', kind='예외', title='관리자 검토에서 문서 작성 중으로 돌아간 건은 뒤 단계가 아직으로 보인다',
     pre='관리자 계정, 관리자 검토에서 문서 작성 중으로 돌아가 목차 확정 대기이고 앞 회차 전체 리뷰가 남은 입찰 건',
     steps='1. 그 입찰 상세를 주소에 tab 없이 연다\n'
           '2. [5 전체 리뷰] 탭을 누른다',
     expect='1. 단계 표시의 4 목차와 절 기획이 지금("확정 대기"), 5 전체 리뷰와 6 제출 검사가 아직이고 [4 목차와 절 기획] 탭이 열린다\n'
            '2. 본문에 앞 회차 전체 리뷰 영역이 탭으로 나누기 전과 같이 보인다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-112', flow='입찰 상세 단계 탭', kind='예외', title='영역이 아직 없는 단계 탭과 모르는 탭 값',
     pre='관리자 계정, 서류 접수 입찰 건',
     steps='1. 그 입찰 상세에서 [2 입찰 분석] 탭을 누른다\n'
           '2. 주소의 tab 값을 xyz 로 바꿔 연다',
     expect='1. 본문에 "아직 시작하지 않은 단계입니다" 한 줄이 보인다\n'
            '2. [1 고객 서류 읽기] 탭이 열리고 주소가 ?tab=reading 으로 바뀐다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-113', flow='입찰 상세 단계 탭', kind='정상', title='영역에서 관리자 결정을 저장하면 단계 표시가 바로 바뀐다',
     pre='관리자 계정, 분석 중이고 입찰 분석이 끝나 관리자 결정 전인 시험용 입찰 건',
     steps='1. [2 입찰 분석] 탭에서 관리자 결정을 Go 로 저장한다',
     expect='1. 새로고침 없이 단계 표시의 2 입찰 분석이 완료("Go")가 되고 3 수주 전략이 지금으로 바뀐다. 선택한 탭은 [2 입찰 분석] 그대로다',
     judge=['가상'],
     req=['BID-ADMIN-003', 'BIZ-092'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-114', flow='입찰 상세 단계 탭', kind='정상', title='머리, 단계 표시, 탭 줄은 고정되고 본문만 스크롤된다(1920, 1280 폭)',
     pre='관리자 계정, 관리자 검토이고 리뷰가 끝난 입찰 건',
     steps='1. 브라우저 폭 1920 에서 그 입찰 상세의 [6 제출 검사] 탭을 열고 본문을 끝까지 내린다\n'
           '2. 브라우저 폭 1280 에서 같은 화면을 연다',
     expect='1. 머리(목록으로, 공고 제목, 상태 배지, [상태 전환]), 단계 표시, 탭 줄이 화면 위에 그대로 있고 본문만 움직인다\n'
            '2. 단계 이름과 상태 글이 잘리지 않고, 탭 줄이 넘치면 탭 줄만 가로로 스크롤된다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-115', flow='입찰 상세 단계 탭', kind='정상', title='제출 검사 요구 줄 표는 조치가 필요한 줄만 20줄씩 보이고 처리한 줄은 단추로 펼친다',
     pre='관리자 계정, 요구 줄이 21줄 넘고 충족 줄과 미충족 줄이 함께 있는 입찰 건',
     steps='1. 그 입찰 상세의 [6 제출 검사] 탭을 연다\n'
           '2. 표 아래 쪽 넘김에서 2 를 누른다\n'
           '3. [처리한 줄 M줄도 보기] 를 누른다\n'
           '4. 상태 거르기에서 충족을 선택한다\n'
           '5. 상태 거르기를 전체 상태로 되돌리고 원문이 긴 줄의 [처리] 를 누른다\n'
           '6. 조치가 필요한 줄 하나를 동등 인정으로 처리해 저장한다',
     expect='1. 충족, 동등 인정, 답하지 않는 줄이 아닌 줄만 첫 20줄이 보이고, 표 위에 조치가 필요한 줄 수와 접어 둔 처리한 줄 수가 보인다. 원문과 답한 문장 칸은 두 줄까지만 보인다\n'
            '2. 21번째 줄부터 보인다\n'
            '3. 처리한 줄도 원래 순서대로 함께 보이고 첫 쪽으로 간다. 단추가 [조치가 필요한 줄만 보기] 로 바뀐다\n'
            '4. 충족 줄만 모두 보이고 펼치기 단추가 없다\n'
            '5. 창에 원문, 번역, 답한 문장이나 사유가 줄이지 않고 보인다\n'
            '6. 그 줄이 표에서 접히고 안내 줄의 두 수가 하나씩 바뀐다. 단계 표시와 탭은 그대로다',
     judge=['가상', '가상', '가상', '가상', '가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-116', flow='입찰 상세 단계 탭', kind='정상', title='입찰 분석 종합 분석 리포트는 핵심 시사점만 펼쳐 맨 위에 두고 나머지 절은 접는다. 인쇄본은 접지 않는다',
     pre='관리자 계정, 입찰 분석이 분석 완료인 입찰 건',
     steps='1. 그 입찰 상세의 [2 입찰 분석] 탭에서 종합 분석 리포트를 본다\n'
           '2. 경쟁사 제목을 누르고 다시 누른다\n'
           '3. [모두 펼치기] 를 누르고 [모두 접기] 를 누른다\n'
           '4. [인쇄] 를 누른다',
     expect='1. 맨 위에 안내 한 줄과 [모두 펼치기], 그 아래 핵심 시사점이 펼쳐 있고, 과업 개요부터 수면 아래 이슈까지 아홉 절은 제목과 첫머리 한 줄만 보인다. 비어 있는 절의 첫머리는 없음이다\n'
            '2. 경쟁사만 펼쳤다가 접힌다\n'
            '3. 아홉 절이 모두 펼쳐지고 단추가 [모두 접기] 로 바뀐다. 다시 누르면 모두 접힌다\n'
            '4. 인쇄 미리보기의 종합 분석 리포트는 열 절이 모두 펼친 채 지금 순서(핵심 시사점이 마지막)다',
     judge=['가상', '가상', '가상', '합동'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

dict(id='IT-12-117', flow='입찰 상세 단계 탭', kind='정상', title='전체 리뷰는 처리 전 지적만 펼치고 반영, 받지 않음은 단추로 펼친다',
     pre='관리자 계정, 관리자 검토이고 리뷰가 끝나 처리 전, 반영, 받지 않음 지적이 함께 있고 판정이 문제 아님인 처리 전 지적도 있는 입찰 건',
     steps='1. 그 입찰 상세의 [5 전체 리뷰] 탭을 연다\n'
           '2. [처리한 지적 M건도 보기] 를 누른다\n'
           '3. [처리 전 지적만 보기] 를 누르고 처리 전 지적 하나를 받지 않음으로 저장한다\n'
           '4. 목록 끝의 [문제 아님 N건 펼치기] 를 누른다',
     expect='1. 처리 전 지적 가운데 판정이 문제 아님이 아닌 것만 보이고, 목록 위에 처리 전 지적 수와 접어 둔 처리한 지적 수(반영, 받지 않음)가 보인다\n'
            '2. 모든 지적이 원래 순서대로 보이고 안내 앞 문장이 지적 수를 모두 보이고 있다는 문장으로 바뀐다\n'
            '3. 그 지적이 목록에서 접히고 안내 줄의 수가 바뀐다. 단계 표시 5 의 처리 전 지적 수도 하나 줄어든다\n'
            '4. 3단계까지 판정이 문제 아님인 처리 전 지적이 목록에 보이지 않고 목록 끝에 "문제 아님 N건 펼치기" 가 있으며 N 이 그 지적 수와 같다\n'
            '5. 4단계 뒤 문제 아님 지적 N건이 목록 끝에 보이고 단추가 "문제 아님 접기" 로 바뀐다',
     judge=['가상', '가상', '가상', '가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211', 'CR-212']),

dict(id='IT-12-118', flow='입찰 상세 단계 탭', kind='정상', title='제출 검사의 리뷰 알림에서 전체 리뷰를 누르면 전체 리뷰 탭으로 간다',
     pre='관리자 계정, 관리자 검토이고 리뷰 회차가 있는 입찰 건',
     steps='1. 그 입찰 상세의 [6 제출 검사] 탭에서 리뷰 알림 한 줄의 전체 리뷰를 누른다\n'
           '2. [한 장 보기] 탭에서 같은 전체 리뷰를 누른다',
     expect='1. [5 전체 리뷰] 탭이 열리고 주소의 tab 이 review 로 바뀐다. 뒤로 가기를 누르면 목록으로 간다\n'
            '2. 탭은 그대로이고 화면이 전체 리뷰 영역으로 내려간다',
     judge=['가상', '가상'],
     req=['BID-ADMIN-003'], fc=['BID-ADMIN-003'], screen='관리자 /bid-requests/{id}', src=['CR-211']),

]

# CR-207 관리자 권한 서버 판정. 재료는 시딩 12-3 이고, 시딩 회원은 시험 관리자와 같은 비밀번호로 로그인한다.
# 바꾸거나 지우는 기대결과는 시딩 행에만 건다. 이름으로 새로 만드는 등급은 같은 조회 끝에서 지우고, 남으면 시딩이 지운다
def seed_admin(name):
    return f'admin:seed.12-3.{name}@example.com'


def uuid_of(col):
    return (f"LOWER(CONCAT_WS('-', SUBSTR(HEX({col}),1,8), SUBSTR(HEX({col}),9,4), SUBSTR(HEX({col}),13,4), "
            f"SUBSTR(HEX({col}),17,4), SUBSTR(HEX({col}),21)))")


def forbidden(i, menu):
    return (f"r[{i}]['status'] == 403 and r[{i}]['body'].get('error') == 'ADMIN_MENU_FORBIDDEN' "
            f"and r[{i}]['body'].get('menu') == '{menu}'")


GRADE_MENUS = "(SELECT GROUP_CONCAT(x.menu ORDER BY x.menu) FROM admin_grade_menus x WHERE x.grade_id = g.id)"
MEMBER_GRADE = "SELECT m.role, HEX(m.admin_grade_id) AS g FROM members m WHERE m.id = UNHEX('{val:0:hex}')"
GRADES = '/api/admin/grades'
ADMINS = '/api/admin/admins'
OK_DELETE = (200, 204)

CR207_PROBES = {
    'IT-12-081': {4: dict(steps=[('sql', "SELECT COUNT(*) AS n FROM admin_grades WHERE name = '시험 영업'"),
                                 ('api', ADMIN, 'POST', GRADES, {'name': '시험 영업', 'menus': ['MEMBERS', 'INQUIRIES']}),
                                 ('sql', f"SELECT {uuid_of('g.id')} AS id, g.super_admin, {GRADE_MENUS} AS menus "
                                         "FROM admin_grades g WHERE g.name = '시험 영업'"),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:2:id}')],
                          always=[3],
                          check="r[1]['status'] == 201 and len(r[2]) == 1 and int(r[2][0]['super_admin']) == 0 "
                                "and r[2][0]['menus'] == 'INQUIRIES,MEMBERS'")},
    'IT-12-082': {3: dict(steps=[('key', '12.c207_grade_edit_s'),
                                 ('api', ADMIN, 'PUT', GRADES + '/{val:0:id}', {'name': '{val:0:name} 2', 'menus': ['INQUIRIES']}),
                                 ('sql', f"SELECT g.name, {GRADE_MENUS} AS menus FROM admin_grades g WHERE g.id = UNHEX('{{val:0:hex}}')")],
                          check="r[1]['status'] == 200 and r[2][0]['menus'] == 'INQUIRIES' and r[2][0]['name'] == r[0][0]['name'] + ' 2'")},
    'IT-12-083': {3: dict(steps=[('key', '12.c207_grade_del_s'),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:0:id}'),
                                 ('sql', "SELECT (SELECT COUNT(*) FROM admin_grades WHERE id = UNHEX('{val:0:hex}')) AS g, "
                                         "(SELECT COUNT(*) FROM admin_grade_menus WHERE grade_id = UNHEX('{val:0:hex}')) AS m")],
                          check=f"r[1]['status'] in {OK_DELETE} and int(r[2][0]['g']) == 0 and int(r[2][0]['m']) == 0")},
    'IT-12-084': {4: dict(steps=[('key', '12.c207_admin_mi'),
                                 ('api', seed_admin('a'), 'GET', '/api/admin/members'),
                                 ('api', seed_admin('a'), 'GET', '/api/admin/notices')],
                          check="r[1]['status'] == 200 and " + forbidden(2, 'NOTICES'))},
    'IT-12-085': {1: dict(steps=[('api', ADMIN, 'GET', '/api/admin/me')],
                          check="r[0]['status'] == 200 and r[0]['body']['superAdmin'] == True "
                                "and r[0]['body']['gradeName'] == '수퍼관리자' and len(r[0]['body']['menus']) == 13 "
                                "and 'ADMIN_PERMISSIONS' in r[0]['body']['menus']")},
    'IT-12-086': {2: dict(steps=[('sql', "SELECT COUNT(*) AS n, COALESCE(SUM(admin_grade_id IS NOT NULL), 0) AS graded "
                                         "FROM members WHERE role = 'CUSTOMER'")],
                          check="int(r[0][0]['n']) > 0 and int(r[0][0]['graded']) == 0"),
                  3: dict(steps=[('sql', "SELECT COUNT(*) AS n FROM admin_grades WHERE super_admin = 1")],
                          check="int(r[0][0]['n']) == 1")},
    'IT-12-088': {4: dict(steps=[('key', '12.c207_cust_add_s'),
                                 ('key', '12.c207_grade_general'),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:1:id}'}),
                                 ('sql', MEMBER_GRADE)],
                          check="r[2]['status'] in (200, 201) and r[3][0]['role'] == 'ADMIN' and r[3][0]['g'] == r[1][0]['hex']")},
    'IT-12-089': {2: dict(steps=[('key', '12.c207_admin_m_s'),
                                 ('key', '12.c207_grade_inq'),
                                 ('api', ADMIN, 'PUT', ADMINS + '/{val:0:id}/grade', {'gradeId': '{val:1:id}'}),
                                 ('sql', MEMBER_GRADE)],
                          check="r[2]['status'] == 200 and r[3][0]['g'] == r[1][0]['hex']"),
                  3: dict(steps=[('key', '12.c207_admin_m_s'),
                                 ('key', '12.c207_grade_inq'),
                                 ('api', seed_admin('b1'), 'GET', '/api/admin/me'),
                                 ('api', ADMIN, 'PUT', ADMINS + '/{val:0:id}/grade', {'gradeId': '{val:1:id}'}),
                                 ('api', seed_admin('b1'), 'GET', '/api/admin/members'),
                                 ('api', seed_admin('b1'), 'GET', '/api/admin/inquiries')],
                          check="r[2]['status'] == 200 and r[3]['status'] == 200 and " + forbidden(4, 'MEMBERS')
                                + " and r[5]['status'] == 200")},
    'IT-12-090': {4: dict(steps=[('key', '12.c207_admin_rel_s'),
                                 ('api', ADMIN, 'DELETE', ADMINS + '/{val:0:id}'),
                                 ('sql', "SELECT m.role, m.admin_grade_id IS NULL AS no_grade, (SELECT COUNT(*) FROM member_memberships x "
                                         "WHERE x.member_id = m.id) AS ms FROM members m WHERE m.id = UNHEX('{val:0:hex}')")],
                          need="int(r[0][0]['ms']) > 0",
                          check=f"r[1]['status'] in {OK_DELETE} and r[2][0]['role'] == 'CUSTOMER' and int(r[2][0]['no_grade']) == 1 "
                                "and int(r[2][0]['ms']) == int(r[0][0]['ms'])")},
    'IT-12-091': {2: dict(steps=[('key', '12.c207_admin_mi'),
                                 ('key', '12.c207_cust'),
                                 ('api_all', ADMIN, '/api/admin/members')],
                          check="[x.get('adminGradeName') for x in r[2] if x.get('email') == r[0][0]['email']] == [r[0][0]['grade']] "
                                "and [x.get('adminGradeName') for x in r[2] if x.get('email') == r[1][0]['email']] == [None]")},
    'IT-12-092': {2: dict(steps=[('key', '12.c207_admin_rel_again'),
                                 ('api', seed_admin('d'), 'GET', '/api/admin/me'),
                                 ('api', ADMIN, 'DELETE', ADMINS + '/{val:0:id}'),
                                 ('api', seed_admin('d'), 'GET', '/api/admin/me')],
                          check=f"r[1]['status'] == 200 and r[2]['status'] in {OK_DELETE} and r[3]['status'] == 403"),
                  3: dict(steps=[('key', '12.c207_admin_rel_again'),
                                 ('key', '12.c207_grade_other'),
                                 ('api', ADMIN, 'DELETE', ADMINS + '/{val:0:id}'),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:1:id}'}),
                                 ('sql', MEMBER_GRADE)],
                          check="r[3]['status'] in (200, 201) and r[4][0]['role'] == 'ADMIN' and r[4][0]['g'] == r[1][0]['hex']")},
    'IT-12-093': {2: dict(steps=[('sql', 'SELECT COUNT(*) AS n FROM admin_grades'),
                                 ('api', ADMIN, 'POST', GRADES, {'name': '   ', 'menus': ['MEMBERS']}),
                                 ('sql', 'SELECT COUNT(*) AS n FROM admin_grades')],
                          check="r[1]['status'] == 400 and r[1]['body'].get('error') == 'ADMIN_GRADE_NAME_REQUIRED' "
                                "and r[2][0]['n'] == r[0][0]['n']")},
    'IT-12-094': {2: dict(steps=[('sql', "SELECT COUNT(*) AS n FROM admin_grades WHERE name = '동시 시험'"),
                                 ('burst', ADMIN, 'POST', GRADES, 2, {'name': '동시 시험', 'menus': ['DASHBOARD']}),
                                 ('sql', f"SELECT {uuid_of('id')} AS id FROM admin_grades WHERE name = '동시 시험'"),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:2:id}')],
                          always=[2, 3],
                          check="sorted([x['status'] for x in r[1]]) == [201, 409] "
                                "and [x['body'].get('error') for x in r[1] if x['status'] == 409] == ['ADMIN_GRADE_NAME_DUPLICATE'] "
                                "and len(r[2]) == 1")},
    'IT-12-095': {1: dict(steps=[('key', '12.c207_cust_twice'),
                                 ('key', '12.c207_grade_dup_b'),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:1:id}'}),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:1:id}'})],
                          check="r[2]['status'] in (200, 201) and r[3]['status'] == 409 and r[3]['body'].get('error') == 'ALREADY_ADMIN'"),
                  2: dict(steps=[('key', '12.c207_cust_twice'),
                                 ('key', '12.c207_grade_dup_a'),
                                 ('key', '12.c207_grade_dup_b'),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:2:id}'}),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:1:id}'}),
                                 ('sql', MEMBER_GRADE)],
                          check="r[4]['status'] == 409 and r[5][0]['role'] == 'ADMIN' and r[5][0]['g'] == r[2][0]['hex']"),
                  3: dict(steps=[('key', '12.c207_grade_dup_a'),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:0:id}'),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:0:id}')],
                          check=f"r[1]['status'] in {OK_DELETE} and r[2]['status'] == 404 "
                                "and r[2]['body'].get('error') == 'ADMIN_GRADE_NOT_FOUND'")},
    'IT-12-096': {3: dict(steps=[('key', '12.c207_admin_bid'),
                                 ('key', '12.c207_bid_notice'),
                                 ('api', seed_admin('g'), 'GET', '/api/admin/notices/{val:1:id}/compliance-matrix'),
                                 ('api', seed_admin('g'), 'GET', '/api/admin/inquiries/counts')],
                          check="r[2]['status'] == 200 and " + forbidden(3, 'INQUIRIES'))},
    'IT-12-098': {1: dict(steps=[('api', 'guest', 'GET', '/api/admin/notices')],
                          check="r[0]['status'] == 401"),
                  2: dict(steps=[('key', '12.c207_cust'),
                                 ('api', seed_admin('i'), 'GET', '/api/admin/notices')],
                          check="r[1]['status'] == 403 and 'ADMIN_MENU_FORBIDDEN' not in str(r[1]['body'])"),
                  3: dict(steps=[('key', '12.c207_admin_all'),
                                 ('api', seed_admin('h'), 'GET', GRADES),
                                 ('api', seed_admin('h'), 'POST', ADMINS, {})],
                          check=forbidden(1, 'ADMIN_PERMISSIONS') + ' and ' + forbidden(2, 'ADMIN_PERMISSIONS'))},
    'IT-12-100': {2: dict(steps=[('sql', f"SELECT {uuid_of('id')} AS id, name, updated_at FROM admin_grades WHERE super_admin = 1"),
                                 ('api', ADMIN, 'PUT', GRADES + '/{val:0:id}', {'name': '{val:0:name}', 'menus': ['DASHBOARD']}),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:0:id}'),
                                 ('sql', f"SELECT {uuid_of('g.id')} AS id, g.name, g.updated_at, {GRADE_MENUS} AS menus "
                                         "FROM admin_grades g WHERE g.super_admin = 1")],
                          check="r[1]['status'] == 400 and r[1]['body'].get('error') == 'ADMIN_GRADE_SUPER_LOCKED' "
                                "and r[2]['status'] == 400 and r[2]['body'].get('error') == 'ADMIN_GRADE_SUPER_LOCKED' "
                                "and len(r[3]) == 1 and r[3][0]['id'] == r[0][0]['id'] and r[3][0]['name'] == r[0][0]['name'] "
                                "and r[3][0]['updated_at'] == r[0][0]['updated_at'] and r[3][0]['menus'] is None")},
    'IT-12-101': {2: dict(steps=[('key', '12.c207_grade_in_use'),
                                 ('api', ADMIN, 'DELETE', GRADES + '/{val:0:id}'),
                                 ('sql', "SELECT (SELECT COUNT(*) FROM admin_grades WHERE id = UNHEX('{val:0:hex}')) AS g, "
                                         "(SELECT COUNT(*) FROM admin_grade_menus WHERE grade_id = UNHEX('{val:0:hex}')) AS m")],
                          need="int(r[0][0]['admins']) == 2",
                          check="r[1]['status'] == 409 and r[1]['body'].get('error') == 'ADMIN_GRADE_IN_USE' "
                                "and int(r[1]['body'].get('adminCount', -1)) == 2 and int(r[2][0]['g']) == 1 "
                                "and int(r[2][0]['m']) == int(r[0][0]['menus'])")},
    'IT-12-102': {3: dict(steps=[('key', '12.c207_admin_mn'),
                                 ('api', seed_admin('k'), 'GET', '/api/admin/me'),
                                 ('api', ADMIN, 'PUT', GRADES + '/{val:0:gid}', {'name': '{val:0:grade}', 'menus': ['MEMBERS']}),
                                 ('api', seed_admin('k'), 'GET', '/api/admin/notices?page=1')],
                          check="r[1]['status'] == 200 and r[2]['status'] == 200 and " + forbidden(3, 'NOTICES'))},
    'IT-12-105': {2: dict(steps=[('key', '12.c207_cust_nopw'),
                                 ('key', '12.c207_grade_general'),
                                 ('api', ADMIN, 'POST', ADMINS, {'memberId': '{val:0:id}', 'gradeId': '{val:1:id}'}),
                                 ('sql', MEMBER_GRADE)],
                          check="r[2]['status'] == 400 and r[2]['body'].get('error') == 'ADMIN_PASSWORD_REQUIRED' "
                                "and r[3][0]['role'] == 'CUSTOMER'")},
}

for _item in ITEMS:
    if _item['id'] in CR207_PROBES:
        _item['probe'] = CR207_PROBES[_item['id']]
