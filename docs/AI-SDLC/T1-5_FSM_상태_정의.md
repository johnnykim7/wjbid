# SAM.gov Bidding Agency Platform FSM 상태 정의

> 설계 버전: 1.16 | 최종 수정: 2026-12-19 | 관련 CR: CR-233, CR-228, CR-215, CR-212, CR-210, CR-174, CR-172, CR-003, CR-018, CR-132, CR-141, CR-154, CR-162, CR-169, CR-170, CR-171

> 단계: 1. Requirements | 설계
>
> 모든 엔티티의 상태 흐름을 여기서 정의한다. 구현 시 상태 전이 검증의 기준이 된다.

## 전체 요약

| 엔티티 | 상태 코드 목록 |
|--------|--------------|
| Opportunity (공고 노출) | HIDDEN → VISIBLE (CR-003) |
| OpportunityAnalysis (공고 분석) | PENDING → ANALYZING → COMPLETED / FAILED (CR-003) |
| BidRequest (입찰 요청) | CREATED → DOCS_PENDING → DOCS_RECEIVED → ANALYZING → GENERATING → REVIEW → CONFIRMED → SUBMITTED → AWARDED / NOT_AWARDED, (각 단계) → CLOSED (CR-018) |
| BidDocument (입찰 문서) | DRAFT → LOCKED → ARCHIVED |
| Inquiry (1:1 문의) | RECEIVED, ANSWERED (CR-132) |
| BidDocumentTranslation (한글 번역) | RUNNING, DONE, FAILED. 실패한 판을 다시 번역하면 RUNNING (CR-215) |
| Member (회원 가입 승인) | PENDING → APPROVED. 반려하면 회원을 지운다 (CR-228) |

---

## Opportunity 노출 상태 (CR-003)

```mermaid
stateDiagram-v2
    [*] --> HIDDEN : 공고 수집
    HIDDEN --> VISIBLE : 관리자 승인 (사전 분석 COMPLETED 필수)
    VISIBLE --> HIDDEN : 관리자 비노출 처리
```

### HIDDEN | 비노출
- **설명**: 수집된 공고가 아직 사용자에게 노출되지 않은 상태. 사전 분석 미완료 또는 관리자 미승인
- **진입 조건**: 공고 수집 시 기본값
- **허용 다음 상태**: VISIBLE
- **관련 기능 ID**: BID-OPP-008

### VISIBLE | 노출
- **설명**: 관리자가 사전 분석 결과를 검수 후 승인하여 사용자에게 노출되는 상태
- **진입 조건**: OpportunityAnalysis가 COMPLETED 상태 + 관리자 승인
- **허용 다음 상태**: HIDDEN (비노출 복귀 가능)
- **관련 기능 ID**: BID-OPP-008, BID-BROWSE-001
- **변경 (CR-210 6차)**: 공개 여부는 고객에게 보이는지만 정한다. 고객의 입찰 신청은 공개된 공고문으로만 받고(BIZ-161), 이미 받은 입찰 건은 공개 여부와 관계없이 분석이 끝난 공고문으로 진행한다(BIZ-162)

---

## Inquiry 문의 상태 (CR-132)

```mermaid
stateDiagram-v2
    [*] --> RECEIVED : 고객이 1:1 문의를 보냄
    RECEIVED --> ANSWERED : 관리자 답변 메일 발송 성공
```

### RECEIVED | 미답변
- **진입**: 문의 저장
- **나가는 전이**: ANSWERED(답변 메일 발송 성공). 메일이 실패하면 RECEIVED 에 머문다(BIZ-024)

### ANSWERED | 답변완료
- **진입**: 답변 메일 발송 성공. 답변 본문, 보낸 시각, 보낸 관리자를 함께 남긴다
- **금지 전이**: ANSWERED 에서 RECEIVED 로 되돌리기, ANSWERED 에 다시 답변. 요청하면 409

---

## Member 가입 승인 상태 (CR-228)

> `members.approval_status`. 회원 구분(회원, 무료회원)과 따로다. CR-228 전에 가입한 회원과 자동 승인된 회원은 처음부터 APPROVED 다.

```mermaid
stateDiagram-v2
    [*] --> APPROVED : 자동 승인 조건을 모두 채운 가입
    [*] --> PENDING : 관리자 확인으로 신청
    PENDING --> APPROVED : 관리자 승인, 또는 읽기를 마친 뒤 자동 승인
    PENDING --> [*] : 관리자 반려(회원 삭제)
```

### PENDING | 승인 대기
- **진입**: 자동 승인 조건(BIZ-174)을 채우지 못한 고객이 관리자 확인을 신청
- **나가는 전이**: APPROVED(관리자 승인, 또는 이유가 `READING` 뿐이던 신청의 읽기가 끝나 조건을 모두 채움), 삭제(관리자 반려)
- **막는 것**: 로그인, 토큰 발급, 서비스 알림, 관리자 지정(BIZ-175)
- **동시 처리**: 상태가 PENDING 인 줄만 바꾼다. 먼저 저장된 처리만 남고 뒤의 요청은 409 `SIGNUP_ALREADY_DECIDED`, 자동 승인은 아무것도 하지 않는다

### APPROVED | 승인
- **진입**: 자동 승인, 관리자 승인
- **금지 전이**: APPROVED 에서 PENDING 으로 되돌리기, APPROVED 회원의 반려. 요청하면 409

---

## BidDocumentTranslation 한글 번역 상태 (CR-215)

> 문서 판 하나의 한글 번역 한 줄의 상태다. 문서 상태(BidDocument)와 따로 돌고 문서 상태를 바꾸지 않는다(BIZ-169).

```mermaid
stateDiagram-v2
    [*] --> RUNNING : 관리자가 한글 번역 만들기
    RUNNING --> DONE : 모든 조각 번역 끝
    RUNNING --> FAILED : 조각 실패, 시한 초과, 대기 칸 가득, 서버 재시작
    FAILED --> RUNNING : 관리자가 다시 번역
```

### RUNNING | 번역 중
- **진입**: 그 판의 줄이 없을 때 번역 요청(줄을 만든다), 또는 번역 실패인 판에 다시 번역(진행 0, 사유 비움)
- **나가는 전이**: DONE(모든 조각을 받아 번역 본문 저장), FAILED(조각 하나라도 실패하거나 시한 초과, 실행 줄 대기 칸 가득, 서버 재시작)
- **금지 전이**: 번역 중에 같은 판 번역 요청은 새로 시작하지 않고 그 줄을 돌려준다

### DONE | 번역 끝
- **진입**: 모든 조각의 한글을 받아 원래 짜임대로 다시 지은 번역 본문을 저장
- **금지 전이**: 같은 판을 다시 번역하기(409). 영문을 고치면 새 판이 생기므로 새 판을 번역한다

### FAILED | 번역 실패
- **진입**: 위 RUNNING 의 실패 사유. 사유를 남기고 번역 본문은 두지 않는다
- **나가는 전이**: RUNNING(다시 번역)
- **금지 전이**: FAILED 에서 DONE 으로 바로 가기

---

## OpportunityAnalysis 분석 상태 (CR-003)

```mermaid
stateDiagram-v2
    [*] --> PENDING : 첨부파일 다운로드 완료 또는 관리자 수동 업로드
    PENDING --> ANALYZING : LLM 분석 시작
    ANALYZING --> COMPLETED : 분석 성공
    ANALYZING --> FAILED : 분석 실패
    FAILED --> PENDING : 재시도
    COMPLETED --> PENDING : 재분석 요청
```

### PENDING | 분석 대기
- **설명**: 첨부파일이 준비되었으나 아직 LLM 분석이 시작되지 않은 상태
- **진입 조건**: AttachmentDownloaded 이벤트 수신 또는 관리자 수동 업로드 완료
- **허용 다음 상태**: ANALYZING
- **관련 기능 ID**: BID-OPP-006

### ANALYZING | 분석 중
- **설명**: Aimbase 워크플로우가 첨부파일을 분석하고 있는 상태
- **진입 조건**: 분석 워크플로우 트리거
- **허용 다음 상태**: COMPLETED, FAILED
- **관련 기능 ID**: BID-OPP-006
- **비고**: Aimbase Workflow 비동기 실행. 결과는 MCP 콜백으로 저장

### COMPLETED | 분석 완료
- **설명**: LLM 분석이 성공적으로 완료되어 요약/양식/필요서류/프롬프트 프리셋이 저장된 상태
- **진입 조건**: Aimbase 워크플로우 성공 완료
- **허용 다음 상태**: PENDING (재분석 필요시)
- **관련 기능 ID**: BID-OPP-006, BID-OPP-008
- **비고**: 관리자가 분석 결과를 검수하고 승인하면 Opportunity가 VISIBLE로 전이

### FAILED | 분석 실패
- **설명**: LLM 분석이 실패한 상태
- **진입 조건**: Aimbase 워크플로우 실패
- **허용 다음 상태**: PENDING (재시도)
- **관련 기능 ID**: BID-OPP-006
- **비고**: 관리자에게 실패 알림. 수동 재시도 가능

---

## BidRequest (입찰 요청)

```mermaid
stateDiagram-v2
    [*] --> CREATED : 입찰 참여 신청
    CREATED --> DOCS_PENDING : 필요 문서 안내
    DOCS_PENDING --> DOCS_RECEIVED : 고객 문서 제출 완료
    DOCS_RECEIVED --> ANALYZING : AI 요구사항 분석 시작
    ANALYZING --> GENERATING : 분석 완료 → 문서 생성 시작
    GENERATING --> REVIEW : AI 문서 생성 완료
    REVIEW --> CONFIRMED : 관리자 검토/편집 완료
    CONFIRMED --> SUBMITTED : 제출 완료
    SUBMITTED --> AWARDED : 입찰 결과 낙찰 (CR-018)
    SUBMITTED --> NOT_AWARDED : 입찰 결과 탈락 (CR-018)

    CREATED --> CLOSED : 취소
    DOCS_PENDING --> CLOSED : 취소
    DOCS_RECEIVED --> CLOSED : 취소
    ANALYZING --> CLOSED : No-Go 종료 (CR-170)
    REVIEW --> GENERATING : 재생성 요청
    CONFIRMED --> REVIEW : 수정 필요
```

### CREATED | 신청 접수
- **설명**: 고객이 공고에 대해 입찰 참여 의사를 밝힌 초기 상태
- **진입 조건**: 고객이 공고 상세에서 "입찰 참여" 클릭 + 서비스 레벨 선택
- **허용 다음 상태**: DOCS_PENDING, CLOSED
- **관련 기능 ID**: BID-REQ-001

### DOCS_PENDING | 문서 대기
- **설명**: 고객에게 필요 문서 안내가 전달되어 문서 제출을 기다리는 상태
- **진입 조건**: 관리자가 필요 문서 체크리스트를 확인/보완 후 고객에게 안내
- **허용 다음 상태**: DOCS_RECEIVED, CLOSED
- **DOCS_RECEIVED 전이 가드 (CR-010, BIZ-015)**: `ComplianceService.validateClientDocumentSlots(bidRequestId)` 호출 → 공고의 모든 BLOCKER 요구사항 슬롯이 `RequirementFulfillmentMap` 으로 충족(`ClientDocument` 또는 `DocumentSection`/`Attachment`)된 경우에만 전이 허용. 미충족 시 전이 차단 + 미충족 슬롯 목록 응답
- **CR-141 (BIZ-045, BIZ-046)**: 슬롯은 공고 분석의 제출 서류에서 채운 요구 항목이고, BLOCKER 는 필수이고 고객 올림인 항목이다. 형식·쪽수 판정과 사람 확인은 가드에 넣지 않는다. 요구 항목이 없는 공고는 통과한다
- **관련 기능 ID**: BID-REQ-002, BID-BROWSE-003

### DOCS_RECEIVED | 문서 접수 완료
- **설명**: 고객이 필요 문서를 모두 제출한 상태
- **진입 조건**: 모든 BLOCKER 요구사항 슬롯 충족 (CR-010 게이트 통과)
- **허용 다음 상태**: ANALYZING, CLOSED
- **관련 기능 ID**: BID-REQ-002

### ANALYZING | 분석 중
- **설명**: AI(Aimbase)가 공고 요구사항을 분석하는 상태
- **진입 조건**: 관리자 승인 또는 자동 트리거 (문서 접수 완료 시)
- **허용 다음 상태**: GENERATING, CLOSED (CR-170)
- **관련 기능 ID**: BID-DOC-001, BID-DOC-004, BID-DOC-006, BID-DOC-007
- **비고**: Aimbase Workflow 비동기 실행. 실패 시 관리자에게 알림 후 ANALYZING에 머뭄
- **변경 (CR-141)**: 진입 때 부르던 AI 요구사항 추출을 걷어낸다. 요구 항목은 공고 분석에서 이미 채워져 있다(BIZ-045). 진입 때 실행하는 AI 작업은 없고, 다음 상태로는 관리자가 전환한다
- **변경 (CR-169)**: 진입 때 고객 서류 읽기(BID-DOC-004)를 비동기로 시작한다. 읽기가 실패해도 이 상태에 머물고 관리자가 다시 읽기를 고를 수 있다
- **GENERATING 전이 가드 (CR-169, BIZ-087)**: 후보 서류 가운데 읽는 중(워크플로우 대기 한도 안)인 것이 있으면 409 `DOCUMENT_READING_IN_PROGRESS`. 읽지 못함과 읽을 수 없는 형식은 막지 않는다. 상태와 전이 목록은 그대로다
- **변경 (CR-170)**: 고객 서류 읽기가 끝나면(진입 때 읽을 것이 없으면 바로) 입찰 분석(BID-DOC-006)을 비동기로 시작한다(BIZ-090). 분석이 실패해도 이 상태에 머물고 관리자가 다시 분석을 선택하거나 분석 없이 결정을 기록할 수 있다
- **GENERATING 전이 가드 (CR-170, BIZ-092)**: 지금 입찰 분석의 관리자 결정이 GO, CONDITIONAL_GO 가 아니면 409 `BID_DECISION_REQUIRED`. 읽는 중 가드(BIZ-087)를 먼저 보고, 읽는 중이 아닐 때 결정을 본다
- **GENERATING 전이 가드 (CR-171, BIZ-120)**: 결정 가드 다음에 지금 수주 전략 회차가 승인되어 있고 그 승인이 지금 결정(결정 시각)에 연결되어 있는지 확인한다. 아니면 409 `WIN_STRATEGY_REQUIRED`. 상태와 전이 목록은 그대로다
- **GENERATING 전이 가드 (CR-210, BIZ-162)**: 전략 가드 다음에 그 원본 공고에 분석이 끝난 공고문이 있는지 확인한다. 공개 여부는 보지 않는다. 없으면 409 `NOTICE_NOT_READY`. 상태와 전이 목록은 그대로다
- **변경 (CR-171)**: 관리자가 결정을 Go 나 조건부 Go 로 저장하면 수주 전략(BID-DOC-010)을 비동기로 시작한다(BIZ-117). 전략 작성이 실패해도 이 상태에 머물고 관리자가 다시 쓰기를 선택할 수 있다
- **CLOSED 전이 (CR-170)**: No-Go 로 정한 건을 관리자가 종료하는 전이다. 막지 않으며 고객 알림은 없다(BIZ-094). 종료한 건도 관리자 화면에 고객 서류 읽기와 입찰 분석을 보인다
- **금지 전이 (CR-170)**: 관리자 결정이 없거나 No-Go 인 채 GENERATING 으로 전환(409). 고객은 이 상태에서 전환할 수 없다(고객이 고를 수 있는 대상은 DOCS_RECEIVED 뿐)
- **금지 전이 (CR-171)**: 수주 전략이 승인되지 않았거나, 승인 뒤 결정을 다시 저장했거나 다시 분석한 채 GENERATING 으로 전환(409)

### GENERATING | 문서 작성 중
- **설명**: AI(Aimbase)가 제안서를 생성하는 상태
- **진입 조건**: 요구사항 분석 완료
- **허용 다음 상태**: REVIEW
- **관련 기능 ID**: BID-DOC-001
- **비고**: 생성 완료 시 관리자에게 이메일 알림 (BID-DOC-002)
- **변경 (CR-162)**: 표시 이름을 "문서 생성 중" 에서 "문서 작성 중" 으로 바꾼다. 고객에게 AI 가 문서를 만들어 준다는 인상을 주지 않는다(BIZ-081). 상태 값과 전이는 그대로다
- **변경 (CR-169)**: 문서 종류마다 설계, 절 작성, 절 검증이 끝나면 서버가 문서를 묶어 새 버전으로 저장한다. 모든 문서 종류를 마친 뒤 하나라도 묶였으면 서버가 REVIEW 로 넘기고, 이력의 전환한 사람은 작성을 시킨 관리자다. 하나도 묶이지 않으면 GENERATING 에 머문다. 전이 목록은 그대로다
- **변경 (CR-172)**: 진입하면 서버가 기획 회차를 시작해 문서마다 목차 설계와 절 기획을 실행하고 확정 대기로 둔다. 관리자가 목차를 확정해야 절 작성, 절 검증, 묶기를 실행한다(BIZ-125). 확정 전에는 REVIEW 로 전환하지 않는다. 다시 기획은 이 상태에서만 된다(BIZ-130). 새 상태는 없고 전이 목록은 그대로다
- **변경 (CR-210 6차)**: 관리자 검토에서 문서 작성 중으로 다시 갈 때도 분석이 끝난 공고문이 있어야 한다. 없으면 409 `NOTICE_NOT_READY` 다(BIZ-162)
- **변경 (CR-233)**: 절을 쓰기 전 확인(BIZ-178)이 절 하나를 다시 기획하는 것은 다시 기획(BIZ-130)이 아니어서 이 상태와 관리자 검토에서 모두 되고 기획 회차를 바꾸지 않는다. 절이 끝내 기획을 저장하지 못하면 작성 중에서 다시 작성 대상으로 가는 기존 전이를 쓴다. 새 상태와 전이는 없다

### REVIEW | 관리자 검토
- **설명**: AI가 생성한 문서를 관리자가 검토/편집하는 상태
- **진입 조건**: AI 문서 생성 완료
- **허용 다음 상태**: CONFIRMED, GENERATING
- **관련 기능 ID**: BID-EDIT-001
- **비고**: 재생성이 필요하면 GENERATING으로 복귀 가능
- **변경 (CR-174)**: 전체 리뷰, 리뷰 지적 반영, 최종 파일 검사를 이 상태에서 한다(BIZ-144~148). 반영과 "이 절만 다시"로 절을 다시 쓰면 서버가 그 문서를 다시 묶어 신규 판을 저장하고 상태는 REVIEW 에 머문다. 상태 값과 전이 목록은 그대로다
- **변경 (CR-212)**: 전체 리뷰 회차의 단계(검토관 리뷰, 대조, 1차 심사, 토론, 다시 판정, 판정)는 리뷰 회차 안의 표시이고 입찰 건 상태가 아니다(BIZ-147). 입찰 건 상태 값과 전이 목록은 그대로다

### CONFIRMED | 확정
- **설명**: 관리자가 최종 확인하여 문서가 확정된 상태. 문서 LOCKED 처리
- **진입 조건**: 관리자가 "확정" 처리 + 문서 잠금
- **허용 다음 상태**: SUBMITTED, REVIEW
- **관련 기능 ID**: BID-EDIT-002
- **비고**: 수정이 필요하면 REVIEW로 복귀 가능 (문서 잠금 해제 필요)
- **변경 (CR-174)**: 최종 파일 검사는 이 상태에서도 돌린다(BIZ-148). 전체 리뷰와 반영은 하지 않는다. 상태 값과 전이 목록은 그대로다

### SUBMITTED | 제출 완료
- **설명**: 입찰 서류가 SAM.gov에 제출되고 입찰 결과를 기다리는 상태
- **진입 조건**: 관리자가 제출 실행
- **허용 다음 상태**: AWARDED, NOT_AWARDED (CR-018)
- **관련 기능 ID**: BID-FSM-001
- **비고**: 제출 시 고객에게 "접수 완료" 알림 발송 (CR-018, BID-NOTIFY-003)

### AWARDED | 낙찰 (CR-018)
- **설명**: 입찰에 낙찰된 최종 상태
- **진입 조건**: 관리자가 입찰 결과를 낙찰로 수동 업데이트 (SUBMITTED에서만)
- **허용 다음 상태**: (최종 상태)
- **관련 기능 ID**: BID-FSM-001, BID-NOTIFY-004
- **비고**: 낙찰 시 고객에게 "낙찰" 알림 발송. 결과는 관리자가 외부(SAM.gov)에서 확인 후 수동 입력

### NOT_AWARDED | 탈락 (CR-018)
- **설명**: 입찰에서 탈락한 최종 상태
- **진입 조건**: 관리자가 입찰 결과를 탈락으로 수동 업데이트 (SUBMITTED에서만)
- **허용 다음 상태**: (최종 상태)
- **관련 기능 ID**: BID-FSM-001
- **비고**: 탈락은 고객 알림 미발송(MVP). 사용자 결정 시 추가 가능

### CLOSED | 종료
- **설명**: 입찰이 취소/만료/기타 사유로 종료된 상태
- **진입 조건**: 고객 취소 요청 또는 관리자 종료 처리 또는 공고 마감 초과
- **허용 다음 상태**: (최종 상태)
- **관련 기능 ID**: BID-FSM-001
- **변경 (CR-170)**: 분석 단계에서도 관리자가 종료할 수 있다(No-Go)

---

## BidDocument (입찰 문서)

```mermaid
stateDiagram-v2
    [*] --> DRAFT : AI 생성 또는 수동 생성
    DRAFT --> LOCKED : 관리자 확정
    LOCKED --> ARCHIVED : 제출 후 보관
    LOCKED --> DRAFT : 잠금 해제 (수정 필요)
```

### DRAFT | 초안
- **설명**: 문서가 편집 가능한 상태
- **진입 조건**: AI 생성 완료 또는 관리자 수동 생성
- **허용 다음 상태**: LOCKED
- **관련 기능 ID**: BID-DOC-001, BID-EDIT-001

### LOCKED | 잠금
- **설명**: 문서가 확정되어 편집 불가 상태
- **진입 조건**: 관리자가 "확정" 처리
- **허용 다음 상태**: ARCHIVED, DRAFT
- **관련 기능 ID**: BID-EDIT-002
- **비고**: 수정 필요 시 DRAFT로 복귀 가능 (BidRequest도 REVIEW로 복귀)

### ARCHIVED | 보관
- **설명**: 제출 완료 후 증거 보존 목적으로 보관
- **진입 조건**: BidRequest가 SUBMITTED로 전이
- **허용 다음 상태**: (최종 상태)
- **관련 기능 ID**: BID-FSM-001
