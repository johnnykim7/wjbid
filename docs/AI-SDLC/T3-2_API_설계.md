# SAM.gov Bidding Agency Platform API 설계

> 설계 버전: 1.82 | 최종 수정: 2026-12-19 | 관련 CR: CR-233, CR-230, CR-229, CR-228, CR-227, CR-225, CR-222, CR-221, CR-219, CR-220, CR-215, CR-213, CR-212, CR-210, CR-207, CR-206, CR-173 4회차, CR-174, CR-203, CR-173, CR-172, CR-001, CR-002, CR-003, CR-003a, CR-129, CR-131, CR-132, CR-135, CR-136, CR-137, CR-140, CR-141, CR-142, CR-143, CR-144, CR-146, CR-147, CR-152, CR-153, CR-155, CR-157, CR-159, CR-160, CR-162, CR-168, CR-169, CR-170, CR-171, CR-178, CR-179, CR-180, CR-182, CR-183, CR-186, CR-187, CR-188, CR-189, CR-191, CR-194, CR-196, CR-198, CR-199, CR-202

> 단계: 3. Detail Design | 실행스펙 섹션 3에 포함
>
> 경로 + 메서드 + 한줄 설명 수준으로 작성한다.
> Request/Response 상세 스키마는 작성하지 않는다 — Claude Code가 데이터 모델을 보고 구현 시 자동 도출.

---

## 공통 사항

### 공통 라이브러리 참조

- **공통 라이브러리**: 없음 — 아래 직접 정의
- **참조 문서**: 없음

| 영역 | 공통 라이브러리 제공 여부 | 적용 방식 |
|------|------------------------|----------|
| 응답 포맷 (래퍼) | 아니오 | ApiResponse<T> 직접 정의 |
| 에러 코드 체계 | 아니오 | HTTP 상태코드 + message 필드 |
| 페이징 | 아니오 | Spring Data Page<T> |
| 인증/인가 | 아니오 | JWT + Spring Security |
| 로깅 | 아니오 | SLF4J |
| 검색/필터 | 아니오 | 쿼리 파라미터 기반 |

### API 기본 규격

- **Base URL**: `/api` (버전 프리픽스 없음, 기존 구현 유지)
- **인증**: 🔒 표시된 엔드포인트에 JWT Bearer 토큰 필요
- **응답 래퍼**: `ApiResponse<T>` — `{ success, data, message }`
- **페이징**: `Page<T>` — `{ content[], totalElements, totalPages, number, size }`
- **에러**: `{ success: false, message, errorCode }`
- **회원 전용 (CR-157)**: 인증 칸 `🔒 회원` 은 회원(BIZ-072)과 관리자만 부른다. 로그인한 무료회원은 403 `{ "error": "MEMBERSHIP_REQUIRED", "message": "회원 전용입니다" }`. 로그인하지 않았거나 토큰이 끝났으면 401 `{ "error": "LOGIN_REQUIRED", "message": "로그인이 필요합니다" }` 이고, 화면은 이것을 받고 토큰을 새로 받는다 (BIZ-071)
- **관리자 메뉴 권한 (CR-207)**: 인증 칸 `🔒 ADMIN` 인 API 는 관리자 등급이 그 API 가 속한 메뉴를 열어야 부른다(BIZ-155, 속한 메뉴는 CR-207 문서 4절). 등급이 열지 않으면 403 `{ "error": "ADMIN_MENU_FORBIDDEN", "message": "이 메뉴를 쓸 권한이 없습니다", "menu": "<AdminMenu>" }`. `🔒 수퍼관리자` 는 수퍼관리자 등급만 부르고, 아니면 같은 403 에 menu `ADMIN_PERMISSIONS` 다. 관리자가 아니면 지금처럼 403 이다

---

## A. 인증 (Auth) — Sprint 1

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| POST | /auth/register | 이메일 회원가입 (CUSTOMER 역할). 이미 가입된 이메일은 409, `error: EMAIL_ALREADY_EXISTS` (CR-131, BIZ-008). 확인을 마친 인증번호가 없으면 400 `EMAIL_NOT_VERIFIED`, 가입하면 그 번호를 다 쓴 것으로 하고 이메일 확인 시각을 채운다 (CR-146, BIZ-062). CR-228: `businessCheckToken`, `representativeName`, `openedOn`(YYYY-MM-DD), `requestApproval`(없으면 false), `address`(선택, 500자 이하. 회원 정보의 주소로 저장)를 더 받고 `businessRegistrationNumber` 는 숫자 10자리여야 한다(400). 검사 순서는 이메일 중복, 이메일 확인, 등록증 확인이다. 확인 번호가 없으면 400 `BUSINESS_CHECK_REQUIRED`, 시간이 지났거나 이미 가입에 사용했거나 올린 이메일이 다르면 410 `BUSINESS_CHECK_EXPIRED`. 자동 승인 조건을 채우지 못하면 422 `BUSINESS_NOT_VERIFIED` 와 `reasons`(BIZ-174 순서)이고 회원과 인증번호는 그대로다. 그때 `requestApproval` 이 true 면 승인 대기 회원을 만들고 202 `{status: "PENDING"}`, 토큰은 주지 않는다 (BIZ-174, BIZ-175) | | BID-AUTH-001, BID-AUTH-011 |
| POST | /auth/business-registrations | 사업자등록증 올리기, multipart `file` 과 `email`(이메일 가입) 또는 `ticket`(SNS 가입). 201 `{checkToken, readStatus, readWaitSeconds, expiresAt}`. 올리면 읽기를 시작한다. 이메일 확인을 마치지 않았으면 400 `EMAIL_NOT_VERIFIED`, SNS 표 410 `SNS_TICKET_EXPIRED`, PDF, JPG, PNG 가 아니거나 빈 파일이면 400 `BUSINESS_FILE_INVALID`, 크기 초과 400 `BUSINESS_FILE_TOO_LARGE`, 하루 횟수 초과 429 `BUSINESS_CHECK_DAILY_LIMIT` (CR-228, BIZ-176, POL-049) | | BID-AUTH-011 |
| GET | /auth/business-registrations/{checkToken} | 읽기 상태와 읽은 값 `{readStatus, certificate, companyName, businessRegistrationNumber, representativeName, openedOn, address}`. 안 보이는 값은 null. 없는 번호와 시간 지난 번호는 410 `BUSINESS_CHECK_EXPIRED` (CR-228) | | BID-AUTH-011 |
| POST | /auth/login | 로그인 (JWT Access+Refresh 발급). CR-228: 승인 대기 회원이고 비밀번호가 맞으면 403 `SIGNUP_APPROVAL_PENDING`, 틀리면 지금과 같은 401 (BIZ-175) | | BID-AUTH-002 |
| POST | /auth/refresh | Refresh 토큰으로 Access 토큰 갱신 | | BID-AUTH-003 |
| POST | /auth/email-codes | 인증번호 보내기 `{email, purpose}`. purpose 는 `SIGNUP`(없으면 이것) 또는 `PASSWORD_RESET`(CR-186). 200 `{expiresInSeconds, resendAfterSeconds}`. 가입 번호를 이미 가입된 메일로 요청하면 409 `EMAIL_ALREADY_EXISTS`, 재설정 번호를 가입되지 않은 메일로 요청하면 404 `EMAIL_NOT_REGISTERED`(CR-186, BIZ-097), 간격 전 429 `EMAIL_CODE_TOO_SOON`(`retryAfterSeconds`), 하루 한도 429 `EMAIL_CODE_DAILY_LIMIT`, 메일 실패 502 `EMAIL_SEND_FAILED` (CR-146, POL-037) | | BID-AUTH-005 |
| POST | /auth/email-codes/verify | 인증번호 확인 `{email, code, purpose}`. 그 쓰임의 마지막 번호를 본다(purpose 없으면 SIGNUP, CR-186). 200. 틀림 400 `EMAIL_CODE_MISMATCH`(`remainingAttempts`), 시간 지남 410 `EMAIL_CODE_EXPIRED`, 횟수 넘음 429 `EMAIL_CODE_LOCKED` (CR-146) | | BID-AUTH-005 |
| POST | /auth/password-reset | 비밀번호 재설정 `{email, newPassword}`. 200 `{reset: true}`. 그 이메일의 재설정 번호 확인을 마친 지 POL-037 시간 안이어야 하고, 바꾸면 그 번호를 다 쓴 것으로 한다. 확인이 없거나 시간이 지났으면 400 `EMAIL_NOT_VERIFIED`, 새 비밀번호 8자 미만 400, 회원이 없으면 404 `EMAIL_NOT_REGISTERED` (CR-186, BIZ-097) | | BID-AUTH-009 |
| GET | /auth/sns/providers | 키가 설정된 SNS 목록 `[NAVER, KAKAO]` 중 일부(GOOGLE 은 보류) (CR-146) | | BID-AUTH-006 |
| GET | /oauth2/authorization/{provider} | SNS 로그인 시작. 스프링 기본 주소, SNS 로그인 화면으로 보낸다 (CR-146) | | BID-AUTH-006, BID-AUTH-007 |
| GET | /login/oauth2/code/{provider} | SNS 가 돌려보내는 주소(SNS 앱에 등록). 이어진 회원이면 LOGIN 표를 만들어 화면 `/auth/sns/done?ticket=`, 처음이면 SIGNUP 표로 `/register/sns?ticket=`, SNS 이메일로 가입된 회원이 있으면 `/login?sns=EMAIL_IN_USE`, 취소 `/login?sns=CANCELLED`, 실패 `/login?sns=FAILED` 로 보낸다 (CR-146, BIZ-063). CR-228: 이어진 회원이 승인 대기면 `/login?sns=PENDING` | | BID-AUTH-006, BID-AUTH-007 |
| POST | /auth/sns/login | LOGIN 표 `{ticket}` 를 Access, Refresh 토큰으로 바꾼다. 한 번만. 쓴 표, 시간 지난 표 410 `SNS_TICKET_EXPIRED` (CR-146, POL-038) | | BID-AUTH-007 |
| GET | /auth/sns/signup/{ticket} | SNS 가입 화면 채울 값 `{provider, email, emailVerifiedByProvider}`. 쓴 표, 시간 지난 표 410 `SNS_TICKET_EXPIRED` (CR-146) | | BID-AUTH-006 |
| POST | /auth/sns/register | SNS 가입 `{ticket, email, companyName, businessRegistrationNumber, contactPerson, phone, agreeTerms, agreePrivacy, agreeMarketing}`. 이메일이 SNS 확인 메일과 다르거나 SNS 확인이 없으면 확인을 마친 인증번호가 있어야 한다(없으면 400 `EMAIL_NOT_VERIFIED`). 이미 가입된 메일 409 `EMAIL_ALREADY_EXISTS`, 같은 SNS 계정이 먼저 가입을 마쳤으면 409 `SNS_ACCOUNT_IN_USE`, 표 410 `SNS_TICKET_EXPIRED`. 성공하면 회원, SNS 연결, 동의 이력을 남기고 토큰을 준다 (CR-146, BIZ-062, BIZ-063). CR-228: 등록증 칸 넷, `address`, 오류, 승인 대기 신청은 `/auth/register` 와 같다. 승인 대기로 신청하면 SNS 연결까지 남기고 202 `{status: "PENDING"}` 이다 | | BID-AUTH-006, BID-AUTH-011 |
| GET | /members/me | 내 정보 조회. CR-157: `membership` `{ member, endsOn }` 를 싣는다. member 는 회원이면 true(관리자 포함), endsOn 은 오늘을 품은 기간 중 가장 늦은 끝일(YYYY-MM-DD, 관리자와 무료회원은 null) | 🔒 | BID-AUTH-004, BID-AUTH-008 |
| PATCH | /members/me | 내 정보 수정. CR-183: `businessRegistrationNumber` 를 받는다. 보내지 않으면(null) 그대로 두고, 빈 글자면 지운다 | 🔒 | BID-AUTH-001, BID-AUTH-004 |

---

## B. 공고 수집 (Opportunity Collection) — Sprint 2

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| POST | /admin/collection/trigger | 수동 수집 트리거 (daysBack 파라미터) | 🔒 ADMIN | BID-OPP-002 |
| GET | /admin/collection/status | 수집 상태 조회 | 🔒 ADMIN | BID-OPP-005 |
| GET | /admin/collection/runs | 수집 이력 목록 (페이징) | 🔒 ADMIN | BID-OPP-005 |
| GET | /admin/collection/sam-key | 지금 SAM 키(앞 12자, 등록 시각, 등록한 관리자, 만료 예정일, 남은 날, 발급 화면 주소) (CR-203) | ADMIN | BID-OPP-012 |
| PUT | /admin/collection/sam-key | SAM 키 교체. SAM.gov 검색 한 번으로 확인한 뒤 저장 (CR-203) | ADMIN | BID-OPP-012 |

> 스케줄 수집(BID-OPP-001)은 cron으로 자동 실행 — API 없음

**SAM 키 (CR-203)**

GET /admin/collection/sam-key 응답 본문(ApiResponse 래퍼 없이 이 관리 화면의 다른 API 와 같은 모양):

```json
{
  "registered": true,
  "maskedKey": "SAM-0a1b2c3d…",
  "registeredAt": "2026-11-14T08:35:00",
  "registeredByName": null,
  "expiresOn": "2027-02-12",
  "daysRemaining": 90,
  "alertFromDays": 14,
  "issueUrl": "https://sam.gov/profile/details"
}
```

등록이 없으면 `registered` 가 false 이고 alertFromDays, issueUrl 밖의 값은 null 이다. `alertFromDays` 는 SAM_KEY_ALERT_DAYS 의 가장 큰 날로, 화면이 남은 날 표시를 경고 색으로 바꾸는 기준이다. `registeredByName` 이 null 이면 서버 설정 파일에서 옮긴 행이다.

PUT /admin/collection/sam-key 요청 `{ "apiKey": "SAM-..." }`. 앞뒤 공백을 잘라 SAM.gov 검색 한 번으로 확인하고, 받아들여지면 새 행으로 저장한다. 응답은 GET 과 같다. 요청 본문은 서버 기록에 남기지 않는다(BIZ-142).

| 상황 | HTTP | 코드 |
|------|------|------|
| 빈 값 | 400 | SAM_KEY_EMPTY |
| SAM.gov 가 401, 403 | 400 | SAM_KEY_REJECTED |
| 연결 실패, 시간 초과, 429, 5xx | 502 | SAM_KEY_UNVERIFIED |

오류 본문은 `{ "error": "<코드>", "message": "<안내 문구>" }` 이다. 확인 호출은 SAM 호출 기록에 key-check 로 남고, 응답 본문 속 키는 지운다.

---

## B-2. 공고 관리 — Admin (Opportunity Admin) — CR-003

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/opportunities | 공고 목록 (첨부파일 수, 분석 상태, 노출 상태 포함) | 🔒 ADMIN | BID-ADMIN-004 |
| GET | /admin/opportunities/{id} | 공고 상세 + 사전 분석 결과 | 🔒 ADMIN | BID-ADMIN-004 |
| GET | /admin/opportunities/{id}/analysis | 사전 분석 결과 상세 | 🔒 ADMIN | BID-OPP-006 |
| POST | /admin/opportunities/{id}/attachments | 첨부파일 수동 업로드 (multipart). **CR-019**: StorageService 실제 저장 → SUCCESS. `MANUAL_FETCH_REQUIRED` 첨부 있으면 그 행 갱신, 없으면 신규 | 🔒 ADMIN | BID-OPP-007 |
| POST | /admin/opportunities/{id}/analyze | 사전 분석 트리거 (수동) | 🔒 ADMIN | BID-OPP-006 |
| POST | /admin/opportunities/{id}/approve | 노출 승인 (HIDDEN → VISIBLE) | 🔒 ADMIN | BID-OPP-008 |
| POST | /admin/opportunities/{id}/hide | 노출 해제 (VISIBLE → HIDDEN) | 🔒 ADMIN | BID-OPP-008 |
| PATCH | /admin/opportunities/{id}/analysis | 사전 분석 결과 보정 (관리자 수정) | 🔒 ADMIN | BID-OPP-006 |

> 사전 분석은 첨부파일 다운로드 완료 시 자동 트리거됨. 수동 트리거는 재분석 또는 수동 업로드 후 사용.
> 승인(approve)은 OpportunityAnalysis 상태가 COMPLETED일 때만 가능.
> **CR-019 첨부 보강**: 관리자 원본 목록/상세 응답(OpportunityAdminDto)에 `manualFetchRequiredCount`(외부서 가져와야 할 첨부 수)를 포함해 "가져와야 함" 표식을 노출한다. 첨부 목록(`GET /admin/opportunities/{id}/attachments` 신규)은 각 첨부의 downloadStatus(SUCCESS/MANUAL_FETCH_REQUIRED 등)와 sourceUrl(외부 다운로드 링크)을 반환.
> **CR-160 PIEE 받기 결과**: 관리자 원본 목록/상세 응답(OpportunityAdminDto)에 `pieeFetchStatus`(WAITING, FETCHING, DONE, NOT_FOUND, FAILED, 받지 않는 공고는 null), `pieeFetchStatusAt`, `pieeFileCount`, `pieeFetchMessage`, `pieeUrl`(POL-040 `PIEE_NOTICE_URL` 에 공고번호를 넣은 주소, 공고번호가 비면 null)을 더한다. 새 엔드포인트는 없다.
> **CR-191 수행 장소**: 관리자 원본 상세 응답의 `placeOfPerformance` 는 원본 JSON 값이 아니라 목록 줄(C-2)과 같은 계산의 글이다. 짧은 수행 장소, 없으면 영문 제목에서 찾은 기지의 한글 이름, 둘 다 없으면 null (BIZ-103). `placeOfPerformanceShort` 는 짧은 수행 장소 그대로다. 고객 공고 상세 응답(OpportunityDto)의 `placeOfPerformance` 는 짧은 수행 장소다.

---

## B-3. 공고문 관리 — Admin (Notice Admin) — CR-016

> 공고문 = 원본(Opportunity)에서 선별·한글화된 산출물. 베이스 경로 `/admin/notices` (context-path `/api` 포함 시 `/api/admin/notices`). 구현체: [NoticeAdminController](../backend/src/main/java/com/biddingagency/controller/admin/NoticeAdminController.java).

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/notices | 공고문 목록 (한글화 상태, 노출 상태) | 🔒 ADMIN | BID-NOTICE |
| GET | /admin/notices/{id} | 공고문 상세 (한글화 결과) | 🔒 ADMIN | BID-NOTICE |
| POST | /admin/notices/{id}/publish | 노출 (검수 완료 → 고객 노출, 게이트②) | 🔒 ADMIN | BID-NOTICE |
| POST | /admin/notices/{id}/hide | 비노출 (VISIBLE → HIDDEN) | 🔒 ADMIN | BID-NOTICE |
| POST | /admin/notices/{id}/regenerate | 한글화 재생성 (markAnalyzing → 비동기 재실행). ANALYZING 중엔 FE에서 버튼 disabled | 🔒 ADMIN | BID-NOTICE |
| **POST** | **/admin/notices/{id}/cancel** | **강제 중단 (CR-039)** — ANALYZING만 허용. Aimbase 워크플로우 취소 best-effort 후 결과 무관 FAILED 전환. 비-ANALYZING은 무시(idempotent) | 🔒 ADMIN | BID-NOTICE |
| PATCH | /admin/notices/{id} | 한글화 결과 보정 (관리자 수동) | 🔒 ADMIN | BID-NOTICE |
| **DELETE** | **/admin/notices/{id}** | **공고문 삭제 (CR-040)** — hard delete. VISIBLE/ANALYZING이면 409 거부. 고아 VerificationLog 함께 제거, 원본 Opportunity 보존 | 🔒 ADMIN | BID-NOTICE |
| GET | /admin/notices/{id}/compliance-matrix | 컴플라이언스 매트릭스 (CR-159). 공고의 매트릭스 줄과 질의 후보, 평가 항목 구조 | 🔒 ADMIN | BID-OPP-006 |

**POST /admin/notices/{id}/cancel 응답 (CR-039)**:
```json
{ "status": "CANCELLED", "generationStatus": "FAILED", "noticeId": "..." }
```
> 강제 중단 후 generationStatus가 FAILED가 되므로 FE 재생성 버튼 disabled(=ANALYZING 조건)가 풀려 재시도 가능. 우리 쪽 상태는 Aimbase 응답과 무관하게 항상 즉시 FAILED (BIZ-021).
> **Aimbase 취소 연동 (CR-105)**: `POST /api/v1/workflows/runs/{runId}/cancel` 협조적 중지. `LLMPlatformClient.cancelWorkflowRun`은 @Async — cancel 후 응답이 running이면 `GET /workflows/runs/{runId}`를 2.5초 간격 폴링해 terminal 확정까지 백그라운드 대기(가이드 §4-7). 우리 화면 잠금 해제(즉시 FAILED)는 비동기라 폴링에 막히지 않음.
> **stuck 자동 정리**: `NoticeStuckCleanupScheduler`(@Scheduled)가 analysis_started_at 임계분(POL-012, 기본 60분) 초과 ANALYZING 건을 동일 cancel 경로로 자동 FAILED. API 호출 아님(백그라운드).

**GET /admin/notices/{id}/compliance-matrix 응답 (CR-159)**:

| 칸 | 설명 |
|----|------|
| lines | 매트릭스 줄, REQ ID 순. 줄마다 reqId, level(SHALL, SHOULD, MAY), text(원문 그대로), translation, sourceFile, page, clause, quote, verb, category, fulfillmentParty, factorId, factorTitle, queryCandidate |
| questions | 질의 후보 줄. reqId, ambiguity(모호한 점), draftQuery(질의(안)) |
| factorTree | 평가 항목 구조(공고문 factor_tree_json 그대로). 없으면 null |

- 요구 항목의 매트릭스 줄(T3-1)에서 읽는다. 매트릭스 줄이 없는 공고는 lines, questions 가 빈 배열이다
- 공고문이 없으면 404

---

## B-4. 기지 관리와 지난 낙찰 다시 받기 (Admin, CR-136)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/bases | 기지 목록과 기지마다 지금 걸리는 공고번호 수(matchedCount) | 🔒 ADMIN | BID-MKT-010 |
| POST | /admin/bases | 기지 추가. `nameKo`, `nameEn`, `matchTerms[]`(하나 이상), `region?`, `latitude?`, `longitude?`, `sortOrder?` | 🔒 ADMIN | BID-MKT-010 |
| PUT | /admin/bases/{id} | 기지 수정(같은 본문) | 🔒 ADMIN | BID-MKT-010 |
| DELETE | /admin/bases/{id} | 기지 삭제 | 🔒 ADMIN | BID-MKT-010 |
| GET | /admin/bases/unmatched | 어느 기지에도 걸리지 않은 공고(낙찰 공지 제외) 목록 줄과 건수, 최근 게시순 | 🔒 ADMIN | BID-MKT-010 |
| POST | /admin/opportunities/award-backfill | 지난 낙찰 공지 다시 받기. 본문 `postedFrom`, `postedTo`(YYYY-MM-DD, 한 해 안) | 🔒 ADMIN | BID-MKT-008 |

- 검증: 이름 비면 400, 영문 이름 겹치면 409, 찾을 낱말 0개 400, 위도·경도 한쪽만 400, 위도 -90~90·경도 -180~180 밖 400.
- 다시 받기 응답: `samCalls`(이번에 부른 SAM 검색 수), `fetched`(받은 낙찰 공지 수), `filled`(이미 있던 공지에 업체·금액을 채운 수), `created`(새로 넣은 수), `withoutAwardee`(업체 이름이 오지 않은 수). 기간이 한 해를 넘거나 시작이 끝보다 늦으면 400. SAM 이 한도 초과나 인증 실패를 주면 502 와 그 사유. 검색 조건은 발주처(POL-002)와 낙찰 공지 유형.

---

## B-5. 미 연방 계약 받기 (Admin, CR-142)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| POST | /admin/federal-contracts/sync | 받기 바로 실행. 본문 `mode`(FULL, DAILY). 회차를 만들고 뒤에서 돌린 뒤 202 와 회차 id 를 준다 | 🔒 ADMIN | BID-MKT-027 |
| GET | /admin/federal-contracts/sync-runs | 최근 받기 회차 `size`건(기본 20, 최대 100), 최근 시작순. 줄은 T3-1 federal_contract_sync_runs 칸 그대로 | 🔒 ADMIN | BID-MKT-027 |

- 돌고 있는 회차가 있으면 409. mode 가 없거나 다른 값이면 400.
- 매일 받기는 스케줄러(POL-032)가 같은 처리를 부른다. 관리자 화면은 두지 않는다.

---

## B-6. 고객 화면 사진 (Admin, CR-153)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/site-photos | 사진 자리 목록(sort_order 순)과 자리마다 모든 사진(숨긴 것 포함, 넣은 순), 올리기 규칙 | 🔒 ADMIN | BID-SITE-001 |
| POST | /admin/site-photos | 사진 올리기. multipart `slotKey`, `file`. 줄여 저장한 뒤 사진 한 장 정보(201) | 🔒 ADMIN | BID-SITE-001 |
| PATCH | /admin/site-photos/{id} | 보임 바꾸기. 본문 `{ visible }` | 🔒 ADMIN | BID-SITE-001 |
| DELETE | /admin/site-photos/{id} | 삭제(204). 올린 사진이면 저장 파일도 삭제한다 | 🔒 ADMIN | BID-SITE-001 |

**목록 응답**: `rules`(`allowedTypes[]`, `maxUploadMb`, `maxMegapixels`, `minWidth`, `saveWidth`, `saveMaxKb`, POL-039 의 지금 값), `slots[]`(`key`, `name`, `location`, `photos[]`).

**사진 한 장**: `id`, `slotKey`, `url`, `fileName`, `width`, `height`, `originalWidth`(함께 배포된 사진은 null), `originalHeight`, `sizeBytes`, `bundled`(함께 배포된 사진이면 참), `visible`, `createdAt`.

**올리기 오류**: 자리가 없으면 404. 400 은 사유 문구와 함께: 받는 형식이 아니거나 그림으로 읽을 수 없음, 무게 상한 넘음, 화소 수 상한 넘음, 가로 최소보다 좁음(BIZ-068, POL-039). 파일이 비었거나 없으면 400.

**사진 주소(url)**: 함께 배포된 사진은 bundled_path 그대로(`/img/...`), 올린 사진은 `<context-path>/site-photos/{id}/image`(운영 `/api/site-photos/{id}/image`).

---

## B-7. 자료실 (Admin, CR-196)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/shared-files | 파일 목록(최근 순, 쪽 나눔)과 올리기 규칙. `q` 를 주면 파일 이름이나 올린 사람 이메일에 그 글자가 든 파일만(CR-198) | ADMIN | BID-SHARE-003 |
| POST | /admin/shared-files/uploads | 올리기 시작(CR-206). 본문 `{ fileName, sizeBytes, secret }`(`secret` 생략하면 일반자료). 이름, 막는 확장자, 크기(0 초과, 상한 이하)를 보고 `{ uploadId, partBytes, partCount }`(201) | ADMIN | BID-SHARE-001 |
| PUT | /admin/shared-files/uploads/{uploadId}/parts/{index} | 조각 하나(CR-206). 본문은 바이트 그대로(`application/octet-stream`). index 는 0 부터 partCount-1, 크기는 partBytes(마지막은 나머지)와 같아야 한다. 같은 번호를 다시 보내면 덮어쓴다(204) | ADMIN, 시작한 관리자 | BID-SHARE-001 |
| POST | /admin/shared-files/uploads/{uploadId}/complete | 모으기(CR-206). 조각을 이어 붙여 비밀자료는 암호화 저장 뒤 비밀번호 메일 발송, 응답에 비밀번호 한 번. 일반자료는 그대로 저장하고 메일 없음. 실패하면 조각과 저장 파일을 지운다(201) | ADMIN, 시작한 관리자 | BID-SHARE-001 |
| DELETE | /admin/shared-files/uploads/{uploadId} | 그만두기(CR-206). 조각을 지운다(204) | ADMIN, 시작한 관리자 | BID-SHARE-001 |
| POST | /admin/shared-files/{id}/download-ticket | 받기 허가(CR-206). 비밀자료는 본문 `{ password }` 가 맞으면, 일반자료는 본문 없이 `{ ticket }`(200). 비밀번호 판정, 잠금, 받기 기록은 이때 한다 | ADMIN | BID-SHARE-002 |
| GET | /admin/shared-files/download/{ticket} | 받기표로 파일 내용(CR-206). 로그인 토큰을 보지 않고 표만 본다. 표는 발급 뒤 60초 안에 한 번만 사용할 수 있다. 없거나 지났거나 사용한 표는 404 TICKET_INVALID | 받기표 | BID-SHARE-002 |
| DELETE | /admin/shared-files/{id} | 삭제(204). 올린 사람만 | ADMIN | BID-SHARE-003 |
| GET | /admin/shared-files/logs | 기록(최근 순, 쪽 나눔). `q` 를 주면 파일 이름이나 관리자 이메일에 그 글자가 든 기록만(CR-198) | ADMIN | BID-SHARE-004 |

**검색어 `q`(CR-198)**: 앞뒤 빈칸을 떼고 대소문자를 가리지 않는다. 100자까지만 쓴다. `%`, `_` 는 글자 그대로 찾는다. 비었으면 전체 목록.

**목록 응답**: `rules`(`maxUploadMb`, `blockedExtensions[]`), `files[]`(`id`, `fileName`, `secret`(CR-199), `sizeBytes`, `uploadedByEmail`, `createdAt`, `lockedUntil`, `mine`), 쪽 정보. 비밀번호와 관련된 값은 내보내지 않는다.

**올리기 응답**: `id`, `fileName`, `secret`(CR-199), `sizeBytes`, `createdAt`, `mailedTo`(가린 주소), `password`(CR-198, 4자리마다 하이픈). 서버는 비밀번호를 남기지 않아 이 응답에서 한 번만 준다. 일반자료는 `mailedTo`, `password` 가 null 이다. `Cache-Control: no-store`. 모으기(complete) 응답이 이 모양이다(CR-206).

**나눠 올리기(CR-206)**: 화면은 시작 응답의 `partBytes` 대로 파일을 잘라 index 순서로 보내고 모두 204 를 받으면 모으기를 부른다. 조각이 실패하면 같은 번호를 다시 보낸다. 끝내 실패하면 그만두기를 부른다. 없거나 지났거나 남이 시작한 올리기는 조각, 모으기, 그만두기 모두 404 `UPLOAD_NOT_FOUND`. 번호가 범위 밖이거나 크기가 다르면 400 `PART_INVALID`. 모으기 때 빠진 조각이 있으면 400 `PARTS_MISSING` 이고 조각을 지운다. 크기 초과는 시작에서 400 `TOO_LARGE`. 한 번에 올리기(`POST /admin/shared-files`, multipart)는 없앴다.

**받기(CR-206)**: 받기 허가 응답은 `{ ticket }` 과 `Cache-Control: no-store`. 오류는 지금의 받기와 같다(틀림 400 `remainingAttempts`, 잠김 429 `retryAfterMinutes`, 비밀번호 없음 400 `PASSWORD_REQUIRED`). 받기표 주소 응답은 `application/octet-stream`, `Content-Disposition: attachment`(파일 이름), `Content-Length`(원본 무게), `X-Content-Type-Options: nosniff`. 응답 본문으로 받던 `POST /admin/shared-files/{id}/download` 는 없앴다.

**올리기 오류**: 400 받지 않는 확장자, 무게 상한 넘음, 빈 파일. 502 비밀자료 메일을 보내지 못함(저장을 되돌린다, BIZ-112).

**받기 응답**: `Content-Disposition: attachment`, `Content-Type: application/octet-stream`, `X-Content-Type-Options: nosniff`.

**받기 오류**: 404 파일 없음. 400 비밀자료인데 비밀번호가 없음(`PASSWORD_REQUIRED`, 틀림으로 세지 않음, CR-199). 400 비밀번호 틀림(`remainingAttempts`). 429 잠김(`retryAfterMinutes`). 500 저장 파일이 바뀌었거나 잘림. 일반자료에는 틀림과 잠김이 없다.

**삭제 오류**: 403 올린 사람이 아님. 404 파일 없음.

**로그인 변경 (POST /auth/login, BID-AUTH-010)**: 잠겨 있으면 429 와 `retryAfterMinutes`. 틀림은 지금과 같이 401 이다.

## C. 공고 열람 (Opportunity Browse) — Sprint 3

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /opportunities | 공고 목록 조회 (필터/검색/페이징). **사용자: visibility=VISIBLE만** (CR-003). 고객 화면은 더 쓰지 않고(CR-155, 마감 전 공고는 C-2 의 collected), 관리자 콘솔이 공개 공고문 수를 셀 때 쓴다 CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-BROWSE-001 |
| GET | /opportunities/{id} | 공고 상세 조회 (사전 분석 결과 포함 — CR-003). 응답 `responseDeadline` 은 날짜만, `responseDeadlineAt` 은 서울 시각 표시가 붙은 마감 시각(CR-138). `samUrl` 은 SAM.gov 원문 공개 주소(`uiLink` 는 SAM 로그인이 필요한 작업공간 주소라 화면 단추는 `samUrl` 을 쓴다, CR-152). `opportunityId` 는 이 공고문이 만들어진 모은 공고 id 이고 관심 공고 저장에 쓴다(CR-155) CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-BROWSE-002, 004 |
| GET | /opportunities/origin/{opportunityId} | 원본 공고 상세 (CR-152). 모은 원본 공고 하나(지운 것 제외)를 공고 상세와 같은 꼴로 준다. `id` 는 원본 공고 id, `title` 은 한글 제목(없으면 원문 제목), `description` 은 모아 둔 원문 본문(없으면 null), `analysis` 는 없다. 더하는 값: `originalTitle`(원문 제목), `publicNoticeId`(같은 공고의 공개 한글 공고문 id, 없으면 null. 있으면 화면이 공고문 상세로 전환한다), `samUrl`(SAM.gov 원문 공개 주소), `descriptionKo`(원문 본문을 한글로 옮긴 것, 없으면 null, CR-155). 없는 id 는 404 CR-157: 무료회원에게도 연다. `publicNoticeId` 도 무료회원에게 준다(BIZ-071). |  | BID-BROWSE-002 |
| GET | /opportunities/{id}/requirements | 공고 요구사항 목록 (카테고리별) CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-BROWSE-003 |
| GET | /opportunities/{id}/attachments | 공고 첨부문서 목록. `id` 는 모은 공고 id. CR-168: 엔티티 대신 저장된 첨부(받기 성공)만 `[{id, fileName, fileSize, contentType, source(SAM, PIEE, UPLOAD), sourceUrl}]` 로 준다. `sourceUrl` 은 SAM 첨부만 원문 주소, 나머지는 null. 없는 공고는 404 | | BID-OPP-003, BID-BROWSE-002 |
| GET | /opportunities/{id}/attachments/{attachmentId}/download | CR-168: 저장된 첨부 원본을 파일 이름(UTF-8)과 함께 내려준다(BIZ-084). 로그인한 고객이면 회원 구분 없음, 비로그인 401. 그 공고 첨부가 아니거나 저장되지 않은 첨부는 404 | 🔒 | BID-BROWSE-002 |
| ~~GET~~ | ~~/opportunities/search~~ | ~~키워드 검색~~ (CR-155 폐기. 마감 전 공고 검색은 C-2 의 collected `q`) | | BID-BROWSE-001 |
| GET | /opportunities/search/organization | 기관명 검색 | | BID-BROWSE-001 |
| ~~GET~~ | ~~/opportunities/near-deadline~~ | ~~마감 임박 공고~~ (CR-155 폐기. 첫 화면 마감 임박은 C-2 의 collected `sort=DEADLINE`, `dueWithinDays`) | | BID-BROWSE-001 |
| GET | /opportunities/recent | 최근 등록 공고 CR-157: 회원만(BIZ-071). CR-188: 테스트 공고의 공고문은 뺀다(BIZ-099). | 🔒 회원 | BID-BROWSE-001 |

---

## C-2. 모은 공고 목록과 집계 (CR-135)

메뉴 속 화면 2묶음(사전 공고, 변경 공고, 공고문 예시, 최근 낙찰, 월별 동향, 업종별 발주)이 쓴다. CR-155 부터 고객 마감 전 공고 화면(`/search`)과 첫 화면 마감 전 공고 목록도 collected 를 쓴다. C 의 공개 공고문 조회와 달리 **모은 원본 공고 전부**(지운 것 제외)를 읽는다. 모두 로그인 없이 부른다(GET /opportunities/** 공개). 읽기만 한다.

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /opportunities/collected | 모은 공고 목록, 게시일 최신순, 쪽. 거르기: `group`(PRE 사전, BID 입찰, AWARD 낙찰, OTHER 그 밖), `type`(SAM 공고 유형), `month`(게시 달 YYYY-MM), `sector`(업종 대분류, 예 23, 31-33, NONE), `openOnly`(답변 기한 남은 것만), `latestOnly`(같은 공고번호는 마지막 판 하나만, 업종별 최근 공고에 씀). 같은 거르기에서 유형별 건수를 함께 준다. CR-155 에서 더한 것: `q`(검색어. 한글 제목, 원문 제목, 공고번호에 대소문자 없이 들어 있는 것), `sort`(LATEST 게시일 최신순이 기본, DEADLINE 마감이 가까운 순이고 마감이 같으면 게시일 최신순), `dueWithinDays`(마감이 지금부터 N일 안인 것만, 1 이상). `openOnly` 는 낙찰 공지를 늘 뺀다(BIZ-069). 마감 전 공고 화면과 첫 화면은 `openOnly=true&latestOnly=true` 로 부른다. CR-187 에서 바꾼 것: `q` 는 띄어쓰기도 무시하고, 기지의 한글 이름, 영문 이름, 지역에 들어 있으면 그 기지 공고(BIZ-031, 같은 공고번호의 모든 차수와 낙찰 공지)도 찾는다(BIZ-098). `sort=OPEN_FIRST` 를 더한다. 공고 검색 화면은 검색어가 있으면 `latestOnly=true&sort=OPEN_FIRST&q=` 로 불러 마감 지난 공고와 낙찰 공지까지 받는다. CR-188: 테스트 공고는 목록과 건수 어디에도 넣지 않는다(BIZ-099). 모은 공고를 읽는 다른 조회(첫 화면 건수, 메뉴 속 화면, 낙찰 업체)도 같다 | | BID-MKT-001, 005, 006, BID-BROWSE-001, 005 |
| GET | /opportunities/amendments | 같은 공고번호로 두 번 이상 올라온 공고 묶음(낙찰 공지 제외), 마지막 게시일 최신순, 쪽. `openOnly`(마지막 판 마감 전만), `solicitationNumber`(그 공고번호 묶음만, 사전 공고의 "본 공고 나옴" 에서 씀). 묶음마다 판 목록. `openCount`(진행 중 묶음 수), `versionCount`(묶음에 든 판 수)를 함께 준다 | | BID-MKT-002 |
| GET | /opportunities/sample | 설정 `NOTICE_SAMPLE_ID` 의 공개 공고문. 응답 `notice`(공고 상세와 같은 공고문), `originalTitle`(원문 제목), `samUrl`(SAM.gov 공개 주소), `firstPostedDate`(같은 공고번호의 첫 게시일, 낙찰 공지 제외). 없으면 204 | | BID-MKT-003 |
| GET | /opportunities/awards | 낙찰 공지 목록, 쪽. `month`(공지 달), `sort`(LATEST 최신순, AMOUNT 금액순). 요약(건수, 금액 공개 건수, 합계, 최대)을 함께 준다 | | BID-MKT-004 |
| GET | /opportunities/stats/monthly | 첫 게시 달부터 이번 달까지 달마다 묶음 유형별 건수(빈 달 0 포함), 자료 기간 | | BID-MKT-005 |
| GET | /opportunities/stats/naics | 업종 대분류별 건수와 세부 코드별 건수, 업종 코드 없는 건수, 자료 기간 | | BID-MKT-006 |

**목록 줄 (collected, amendments 의 판, awards 공통)**

| 필드 | 설명 |
|------|------|
| id | 공고 id |
| noticeId | SAM 공고 ID |
| solicitationNumber | 공고번호 |
| title, titleKo | 원문 제목, 한글 제목(없으면 null) |
| agencyName | 발주처(모은 공고의 기관 이름, 없으면 null) (CR-155) |
| naicsCode | 업종 코드(원본 JSON 의 naicsCode, 없으면 null) (CR-155) |
| placeOfPerformance | 이행 장소. ~~짧은 이름이 있으면 그것, 없으면 원본 JSON 의 이행 장소, 둘 다 없으면 null (CR-155)~~ 짧은 수행 장소, 없으면 영문 제목에서 찾은 기지의 한글 이름(기지 목록 순서, ", " 로 잇는다), 둘 다 없으면 null. 원본 JSON 은 읽지 않는다 (BIZ-103, CR-191) |
| type, typeKo, group | SAM 공고 유형, 한글 유형 이름, 묶음 유형 |
| postedDate, responseDeadline | 게시일, 답변 기한(없으면 null) |
| awardAmount | 낙찰 금액 표시 문자열(낙찰 공지만, 없으면 null) |
| awardeeName | 낙찰 업체 이름(낙찰 공지만). 업체 이름 칸이 생기기 전(CR-136 전)에는 늘 null |
| publicNoticeId | 같은 공고의 공개 한글 공고문 id(없으면 null). 있으면 화면이 공고문 상세(`/search/{id}`)로, 없으면 원본 공고 상세(`/search/origin/{opportunityId}`)로 보낸다(CR-152) |
| samUrl | SAM.gov 원문 공개 주소. 주소 형식은 설정 `sam-gov.public-opportunity-url` |
| hasMainNotice | (사전 공고만) 같은 공고번호로 입찰 공고가 올라왔는지 |
| originalId | (낙찰 공지만) 같은 공고번호의 원래 공고 중 마지막 판 id(없으면 null) |
| originalPublicNoticeId, originalSamUrl | (낙찰 공지만) 원래 공고의 공개 한글 공고문 id(없으면 null)와 SAM.gov 원문 공개 주소. 화면의 "원래 공고" 가 쓴다 |

**자료 기간**: 응답마다 `dataFrom`, `dataTo`(대상 공고의 첫·마지막 게시일)와 `total` 을 준다.

**순서**: 목록은 게시 시각 최신순이고, 같은 시각이면 DB 의 id 순(바이트 순)이다. collected 의 `sort=DEADLINE` 은 마감 시각이 이른 순이고, 마감이 같으면 게시 시각 최신순, 그다음 id 순이다(CR-155). collected 의 `sort=OPEN_FIRST` 는 마감 전 공고(BIZ-069 의 마감 기준) 먼저, 그다음 나머지이고 둘 다 게시 시각 최신순, 그다음 id 순이다(CR-187).

**낙찰 요약**: `total`, `amountKnownCount`, `amountSum`, `amountMax`, `awardeeKnownCount`(업체 이름 있는 공지 수, CR-136 전에는 0). 화면은 `awardeeKnownCount` 가 0 이면 업체 이름을 모으지 않는다고 밝히고, 1 이상이면 업체 칸을 보인다(CR-136 과 계약, 10/11).

**금액**: 합계·최대·금액순은 낙찰 금액 숫자 칸(`award_amount_usd`, CR-136)을 쓴다. 이미 모은 공지는 V44 가 금액 문자열(예 `$60,700.00`)을 읽어 채웠고, 이후는 수집이 SAM 금액 숫자로 채운다. 비면 금액 없음으로 센다.

**업종 대분류**: 원본 공고의 업종 코드 앞 두 자리. 31~33, 44~45, 48~49 는 한 대분류. 코드가 없으면 `NONE`. 한글 이름은 NAICS 공식 대분류 20개 전부를 둔다.

---

## C-3. 낙찰 업체와 기지별 집계 (CR-136)

메뉴 속 화면 3묶음(낙찰 업체, 기지별 지도)이 쓴다. C-2 와 같이 모은 원본 공고 전부(지운 것 제외)를 읽고, 로그인 없이 연다. 목록 줄은 C-2 「목록 줄」 과 같다. 숫자는 저장된 자료로만 센다(BIZ-028).

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /opportunities/awardees | 낙찰 업체 목록. `q`(업체 이름 일부, 대소문자 무시), `sort`(COUNT 건수순 기본, AMOUNT 금액순). 업체마다 낙찰 공지 목록을 함께 준다 | | BID-MKT-009 |
| GET | /opportunities/stats/bases | 기지별 공고 수·낙찰 수·마감 전 공고 수, 기지를 알 수 없는 공고 수, 자료 기간. 고객 머리말 추천 검색어도 이것을 쓴다(CR-187) | | BID-MKT-011 |
| GET | /opportunities/stats/bases/{baseId}/opportunities | 그 기지 공고 최근 게시순 `size`건(기본 10, 최대 50). 낙찰 공지 제외 | | BID-MKT-011 |

**낙찰 업체 응답**

| 필드 | 설명 |
|------|------|
| dataFrom, dataTo | 낙찰 공지의 첫·마지막 게시일 |
| totalAwards | 낙찰 공지 수 |
| awardsWithAwardee | 그중 업체 이름이 있는 수. 0 이면 화면은 빈 상태 |
| awardees[].key | 묶음 키. UEI 가 있으면 `UEI:<값>`, 없으면 `NAME:<정규화한 이름>` (BIZ-029) |
| awardees[].rank | 고른 정렬로 전체 업체 중 몇 번째인지. `q` 로 찾아도 바뀌지 않는다 |
| awardees[].name, uei | 표시 이름(가장 최근 공지의 이름), UEI(없으면 null) |
| awardees[].awardCount | 낙찰 공지 수 |
| awardees[].amountSum, amountCount | 금액 합계(달러, 금액이 있는 공지만 더함), 더한 공지 수 |
| awardees[].lastPostedDate | 가장 최근 공지일 |
| awardees[].awards[] | 목록 줄 + `awardAmountUsd`(숫자, 없으면 null). 최근 공지순 |

**기지별 집계 응답**

| 필드 | 설명 |
|------|------|
| dataFrom, dataTo | 대상 공고의 첫·마지막 게시일 |
| totalNumbers | 낙찰 공지를 뺀 공고의 공고번호 수(공고번호가 없으면 SAM 공고 ID 로 센다) |
| unmatchedNumbers | 그중 어느 기지에도 걸리지 않은 공고번호 수 |
| bases[] | id, nameKo, nameEn, region, latitude, longitude(없으면 null), opportunityCount(공고번호 수), awardCount(낙찰 공지 수), openCount(마감 전 공고번호 수, 마감 전 판정은 C 의 마감 전 공고와 같다). 기지 목록 순서대로. 기지가 없으면 빈 배열 |

기지 찾기는 BIZ-031. 한 공고가 여러 기지에 걸리면 각 기지에 세므로 기지별 합은 totalNumbers 보다 클 수 있다. 없는 baseId 는 404.

---

## C-3a. 사이트 자료 규모 (CR-162)

고객 포털 첫 화면 대표 문장 아래 한 줄이 쓴다. 로그인 없이 연다. 숫자는 조회 때마다 DB 에서 센다(BIZ-082). 고정 숫자나 미리 넣은 값을 돌려주지 않는다.

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /opportunities/stats/site | 미 연방 계약 자료 건수, 모은 공고 수, 마감 전 공고 수 | | BID-SITE-003 |

**응답**

| 필드 | 설명 |
|------|------|
| federalContracts | 미 연방 계약 자료 행 수(C-4 와 같은 자료) |
| notices | 모은 공고 수. 지우지 않은 모은 공고에서 같은 공고번호는 한 건으로 센다. 공고번호가 없는 공고는 한 건씩 센다. 모은 공고 화면에서 같은 공고번호 하나만 보기를 켠 건수와 같다 |
| openNotices | 마감 전 공고 수. 첫 화면과 마감 전 공고 화면의 건수와 같은 기준(BIZ-069: 낙찰 공지 제외, 마감이 지금 서울 시각보다 뒤, 같은 공고번호는 가장 늦은 판 하나) |

화면은 셋 중 하나라도 못 받으면 줄을 숨긴다.

---

## C-4. 미 연방 계약 자료 (CR-142)

메뉴 속 화면 4묶음(다음 달 공고, 재발주 달력, 낙찰가 범위)이 쓴다. federal_contracts 만 읽고 우리 공고와 섞지 않는다. 로그인 회원만 연다. 달과 오늘은 Asia/Seoul 날짜다.

- **변경 (CR-147)**: 재발주 예측을 지워 `GET /federal-contracts/recompete`, `GET /federal-contracts/recompete/calendar` 를 폐기한다(배포 뒤 404). 남는 것은 낙찰가 범위(award-range)와 업종 고르기(naics)이고, 업종 고르기의 기능 ID 는 BID-MKT-034 만 남는다. 자료 기준(`source`)은 남은 두 응답에 그대로 싣는다. 계약 줄에서 category, basisDateKind, basisDate, oneTimeConstruction 을 지운다. month 검증(이번 달부터 POL-033 달 수)은 recompete 와 함께 없어진다. 근거: 원문 "재발주 예측 삭제", 사용자 10/11 20:01 /전승(정할 것 1)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| ~~GET~~ | ~~/federal-contracts/recompete~~ | ~~고른 달 계약. `month`(YYYY-MM, 기본 다음 달), `category`(RecompeteCategory, 없으면 전부), `naics`(6자리), `sort`(END 그 달 날짜순 기본, AMOUNT 금액 큰 순), `page`, `size`(기본 20, 최대 100)~~ | 🔒 | ~~BID-MKT-028, 029~~ **폐기 (CR-147)** |
| ~~GET~~ | ~~/federal-contracts/recompete/calendar~~ | ~~이번 달부터 POL-033 달 수만큼 달마다 구분별 수. `naics`~~ | 🔒 | ~~BID-MKT-030~~ **폐기 (CR-147)** |
| GET | /federal-contracts/award-range | 낙찰가 범위. `noticeNumber`(우리 공고번호) 또는 `naics` 하나는 필수, `q`(작업 설명 낱말) | 🔒 | BID-MKT-034 |
| GET | /federal-contracts/naics | 업종 고르기 목록. `q`(코드나 이름 일부). 업종마다 code, name, count(계약 수), 계약 수 많은 순 50건 | 🔒 | BID-MKT-029, 034 |

**자료 기준 (`source`, 네 응답 공통)**

| 필드 | 설명 |
|------|------|
| totalCount | 표에 있는 계약 수 |
| lastSyncedAt | 마지막으로 성공한 받기의 끝난 시각(+09:00 붙인 ISO). 한 번도 없으면 null, 화면은 "자료를 받고 있습니다" |
| lagDays | 자료가 늦게 올라오는 날 수(POL-036 FEDERAL_DATA_LAG_DAYS) |
| dataFrom | 받는 시작일(POL-031) |

**계약 줄**

| 필드 | 설명 |
|------|------|
| id, piid, parentPiid | parentPiid 는 상위 계약이 없으면 null |
| awardType | FederalAwardType |
| description, recipientName, amountUsd | amountUsd 는 숫자, 없으면 null |
| naicsCode, naicsName | |
| startDate, endDate, potentialEndDate | potentialEndDate 는 아직 받지 않았거나 USAspending 에 없으면 null |
| solicitationNumber | 원래 공고번호, 없으면 null |
| publicNoticeId | 원래 공고번호로 낸 공개 한글 공고문이 있으면 그 공고문 id(화면은 공고 상세로 보낸다), 없으면 null |
| ~~category~~ | ~~RecompeteCategory(BIZ-050)~~ **폐기 (CR-147)** |
| ~~basisDateKind, basisDate~~ | ~~그 달에 걸린 날짜와 종류(ContractDateKind). 화면은 이 둘과 awardType, parentPiid 로 근거 한 줄을 만든다~~ **폐기 (CR-147)** |
| ~~oneTimeConstruction~~ | ~~한 번짜리 공사 꼬리표(BIZ-051)~~ **폐기 (CR-147)** |
| usaspendingUrl | USAspending 계약 쪽 주소. 앞부분은 설정 `app.federal-contract.award-page-url` |

**응답**
- recompete: `month`, `counts`(RECOMPETE, EXTENDABLE, IN_PARENT, UNCONFIRMED 마다 수, 업종 거르기는 반영하고 category 거르기는 반영하지 않는다), `items`(계약 줄), `page`, `size`, `totalElements`, `source`.
- calendar: `months[]`(month, RECOMPETE, EXTENDABLE, IN_PARENT, UNCONFIRMED 수), `source`.
- award-range: `naicsCode`, `naicsName`, `noticeNumber`·`noticeTitle`(공고번호로 찾았을 때만, 제목은 원문 제목), `rows[]`(group STANDALONE 상위 계약 없는 계약 또는 ORDER 상위 계약 안 주문, count 쓴 계약 수, excludedCount 0 이하라 뺀 수, minCount POL-034, min, p25, p50, p75, max. count 가 minCount 미만이면 다섯 값은 null), `evidence[]`(쓴 계약 줄 20건, 최근 시작순, category 와 basis 칸은 비움), `source`.

**검증**: month 형식이 틀리거나 이번 달부터 POL-033 달 수 밖이면 400. award-range 에 noticeNumber 와 naics 가 모두 없으면 400. noticeNumber 공고가 없으면 404, 그 공고에 업종 코드가 없으면 422(화면은 업종을 고르라고 안내).

---

## ~~C-5. 회원 계약과 옵션 연장 알림 (CR-142)~~ (CR-147 폐기)

- **폐기 (2026-10-11, CR-147)**: 옵션 연장 알림 화면과 회원 계약 표(member_contracts, V51 DROP)를 지우면서 아래 다섯 API(GET /member-contracts, GET /member-contracts/lookup, POST /member-contracts, PATCH /member-contracts/{id}, DELETE /member-contracts/{id})를 모두 폐기한다. 근거: 원문 "재발주 예측 삭제", 사용자 10/11 20:01 /전승(정할 것 1)

옵션 연장 알림 화면이 쓴다. 로그인 회원 본인 계약만. 남의 계약 id 는 404.

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| ~~GET~~ | ~~/member-contracts~~ | ~~내 계약 목록과 알림 설정~~ | 🔒 | ~~BID-MKT-032~~ **폐기 (CR-147)** |
| ~~GET~~ | ~~/member-contracts/lookup~~ | ~~계약번호로 찾기. `piid`. 표에 없으면 받는 범위 안에서 USAspending 검색 1회, 옵션 끝날짜를 아직 받지 않았으면 상세 1회~~ | 🔒 | ~~BID-MKT-031~~ **폐기 (CR-147)** |
| ~~POST~~ | ~~/member-contracts~~ | ~~등록. 본문 `piid`, `endDate?`, `potentialEndDate?`, `description?`. 계약을 찾으면 PUBLIC 으로 등록하고 본문 날짜는 쓰지 않는다. 못 찾으면 MANUAL 이고 endDate 필수~~ | 🔒 | ~~BID-MKT-031~~ **폐기 (CR-147)** |
| ~~PATCH~~ | ~~/member-contracts/{id}~~ | ~~MANUAL 계약의 `endDate`, `potentialEndDate`, `description` 고치기~~ | 🔒 | ~~BID-MKT-032~~ **폐기 (CR-147)** |
| ~~DELETE~~ | ~~/member-contracts/{id}~~ | ~~지우기~~ | 🔒 | ~~BID-MKT-032~~ **폐기 (CR-147)** |

**목록 응답**: `alertDays[]`(POL-035, 꺼져 있으면 빈 배열), `today`, `contracts[]`(id, piid, description, source, endDate, potentialEndDate, endDaysLeft, potentialDaysLeft, nextAlertOn, nextAlertKind, datesChangedOn, lastAlertedAt, federalContract 찾은 계약 줄 또는 null), `source`(C-4 와 같은 자료 기준, 찾은 계약 칸의 기준일과 늦음 안내에 쓴다). 지금 끝날짜가 가까운 순.

**찾기 응답**: `found`(참·거짓), `contract`(계약 줄, 못 찾았으면 null), `alreadyRegistered`(이미 내 계약이면 참).

**검증**: 계약번호는 앞뒤 공백·하이픈·빈칸을 빼고 대문자로 맞춘 뒤 비면 400. 같은 계약번호 두 번째 등록 409. MANUAL 인데 endDate 가 없으면 400. potentialEndDate 가 endDate 보다 앞이면 400. PUBLIC 계약 날짜 고치기 409. USAspending 이 실패하면 찾기는 502, 화면은 직접 넣기로 안내.

---

## C-6. 고객 화면 사진 (CR-153)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /site-photos | 자리별 보이는 사진 주소 목록. `{ slots: { <자리 키>: [url, ...] } }`. 모든 자리 키가 있고 보이는 사진이 없으면 빈 배열. 넣은 순 | | BID-SITE-002 |
| GET | /site-photos/{id}/image | 올린 사진 파일(image/jpeg). 없거나 함께 배포된 사진이면 404 | | BID-SITE-002 |

- 목록은 `Cache-Control: no-cache`. 고객 포털이 받은 목록을 브라우저에 남겨 두고 다음 방문에 쓴다(T3-4).
- 사진 파일은 한 번 저장되면 바뀌지 않으므로 `Cache-Control: public, max-age=31536000, immutable`.

---

## D. 즐겨찾기 (Bookmark) — Sprint 3

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /bookmarks | 내 즐겨찾기 목록 (페이징) | 🔒 | BID-BROWSE-004 |
| GET | /bookmarks/{opportunityId}/status | 북마크 여부 확인 | 🔒 | BID-BROWSE-004 |
| POST | /bookmarks/{opportunityId} | 북마크 추가 | 🔒 | BID-BROWSE-004 |
| DELETE | /bookmarks/{opportunityId} | 북마크 삭제 | 🔒 | BID-BROWSE-004 |

---

## E. 자격 진단 (적격성 진단, 공고별 판정), Sprint 3, CR-137 에서 고침, CR-140 판정

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /eligibility/notices | 진단할 공고 목록. 공개이고 분석이 끝난 공고문 중 참가 자격이 1개 이상인 것. 마감 전(마감일 가까운 순) 다음 마감 지남(마감일 최근 순). CR-140: 줄마다 판정과 걸린 자격 CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-QUAL-001, BID-MKT-015, BID-MKT-016, BID-MKT-019 |
| GET | /eligibility/notices/{noticeId} | 공고별 진단. 공고 머리, 자격 목록과 내 답, 개수 요약, 맞을 수 있는 서류함 서류. CR-140: 판정과 걸린 자격, 자격마다 붙인 서류 CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-QUAL-001, BID-MKT-017, BID-MKT-019 |
| PUT | /eligibility/notices/{noticeId}/answers/{itemNo} | 자격 하나의 답 저장(있으면 바꿈). 본문 `{ "answer": "HAVE" \| "LACK" \| "UNSURE" }`. CR-140: 없음, 확인 필요로 바꾸거나 옛 답에 다시 답하면 붙인 서류를 푼다(BIZ-043) CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-QUAL-001 |
| PUT | /eligibility/notices/{noticeId}/answers/{itemNo}/document | 있음으로 답한 자격에 증빙 서류 붙이기와 떼기(CR-140). 본문 `{ "documentId": "<내 서류 id>" \| null }` CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-MKT-018 |

CR-137 전에 있던 `POST /opportunities/{id}/qualification-check`(AI 자격 사전 진단 요청)는 실제 진단 없이 접수됐다는 응답만 주던 것이라 지운다(BIZ-032).

**GET /eligibility/notices 응답 줄**:

| 필드 | 설명 |
|------|------|
| noticeId, solicitationNumber, koreanTitle | 공고문 id, 공고번호, 한글 제목 |
| responseDeadline | 마감 일시(저장된 값 그대로. 수집 때 시간대가 확인되지 않아 화면은 날짜만 보인다) |
| open | 마감 전이면 true |
| itemCount | 참가 자격 수 |
| answeredCount | 지금 자격 이름과 맞는 내 답 수(BIZ-033) |
| gateCount | 통과 조건 자격 수(CR-140) |
| verdict | 판정(CR-140, BIZ-040). ELIGIBLE 참여 가능, DOCS_MISSING 서류 부족, DIFFICULT 어려움, UNDECIDED 판정 전 |
| blockers[] | 판정을 정한 자격(CR-140, BIZ-044). itemNo, title, sourceRef, problem, documentName, expiresOn. problem 은 LACK 없음, UNSURE 확인 필요, UNANSWERED 답 안 함, STALE 다시 답해야 함, NO_DOCUMENT 서류 없음, EXPIRED 서류 만료. 어려움은 LACK 만, 판정 전은 UNSURE, UNANSWERED, STALE 만, 서류 부족은 NO_DOCUMENT, EXPIRED 만 담는다. 참여 가능과 통과 조건 0개는 빈 배열. documentName, expiresOn 은 EXPIRED 일 때만 |

**GET /eligibility/notices/{noticeId} 응답**:

| 필드 | 설명 |
|------|------|
| notice | noticeId, solicitationNumber, koreanTitle, organizationName, responseDeadline, open |
| items[] | itemNo, title, description, mandatory, gate(통과 조건), sourceRef(원문 위치), evidenceBy(증빙 서류 글), answer(HAVE, LACK, UNSURE, 답 안 함은 null), stale(옛 이름의 답이 있어 다시 답해야 하면 true), answeredAt(지금 답을 저장한 시각, 답이 없거나 stale 이면 null), vaultCategory(증빙 서류 글과 맞은 서류함 분류 코드. CR-140 부터 증빙 서류 글이 맞지 않으면 자격 이름으로 맞춤. 없으면 null), vaultCategoryName(그 분류 이름), vaultDocuments[](그 분류에 올린 내 서류의 id, 이름, 올린 날), attachedDocument(CR-140. 붙인 서류의 id, name, expiresOn, expired. 붙인 서류가 없거나, 서류함에 없거나, 지금 답이 있음이 아니면 null) |
| verdict, blockers[] | 목록 줄과 같다(CR-140) |
| summary | gateCount(통과 조건 자격 수), have, lack, unsure, unanswered(통과 조건 자격 기준). allCount(전체 자격 수) |

- 404 `ELIGIBILITY_NOTICE_NOT_FOUND`: 공고문이 없거나 숨김이거나 분석이 끝나지 않았거나 참가 자격이 0개일 때. 공고문 id 가 UUID 모양이 아니면 400. 비로그인 401.
- PUT 400 `ELIGIBILITY_ANSWER_INVALID`: answer 가 셋 중 하나가 아닐 때. 400 `ELIGIBILITY_ITEM_INVALID`: itemNo 가 자격 목록 범위 밖일 때. 오류 본문은 `{ error, message }`. 저장 응답은 그 자격 한 줄(items[] 와 같은 모양)과 summary, CR-140 부터 verdict, blockers[].
- 서류 붙이기 PUT(CR-140): 400 `ELIGIBILITY_DOCUMENT_NOT_ALLOWED` 그 자격의 지금 답이 "있음" 이 아닐 때(답 없음, 옛 답 포함). 404 `ELIGIBILITY_DOCUMENT_NOT_FOUND` 서류가 없거나 남의 서류일 때. 그 밖은 답 저장과 같다. 응답은 답 저장 응답과 같은 모양이다. 고를 서류 목록은 `GET /member-documents`(N절)를 쓴다.

---

## F. 입찰 접수 (Bid Request) — Sprint 4

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| POST | /bid-requests | 입찰 참여 신청 (서비스 레벨 포함) CR-157: 회원만(BIZ-071). | 🔒 회원 | BID-REQ-001 |
| GET | /bid-requests/my | 내 입찰 목록 (페이징) | 🔒 | BID-REQ-003 |
| GET | /bid-requests/{id} | 입찰 상세 조회 | 🔒 | BID-REQ-004 |
| GET | /bid-requests/{id}/history | 상태 전이 이력 | 🔒 | BID-REQ-004 |
| GET | /bid-requests/{id}/documents | 입찰 문서 목록 | 🔒 | BID-REQ-004 |
| GET | /bid-requests/{id}/next-states | 허용 다음 상태 목록 | 🔒 | BID-FSM-001 |
| PATCH | /bid-requests/{id}/state | 상태 전이 실행 (고객: 취소만) | 🔒 | BID-FSM-001 |

> CR-143: `{id}` 가 붙은 위 경로는 그 입찰 건을 낸 회원과 관리자만 쓴다. 남의 입찰 건과 없는 입찰 건은 똑같이 404 "입찰 건을 찾을 수 없습니다"(BIZ-060). 상태 전이는 고객 허용 상태 확인(403) 다음에 주인을 본다.

---

## G. 고객 문서 제출 (Client Documents) — Sprint 4

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| POST | /bid-requests/{id}/client-documents | 문서 업로드 (multipart) | 🔒 | BID-REQ-002 |
| GET | /bid-requests/{id}/client-documents | 제출 문서 목록 | 🔒 | BID-REQ-002 |
| DELETE | /bid-requests/{id}/client-documents/{docId} | 제출 문서 삭제 | 🔒 | BID-REQ-002 |

> CR-143: 그 입찰 건을 낸 회원과 관리자만 쓴다. 남의 입찰 건이면 404(BIZ-060). 삭제는 그 서류가 경로의 입찰 건 것일 때만 하고 아니면 404 "서류를 찾을 수 없습니다". 올리기 크기 한도는 `spring.servlet.multipart.max-file-size`(BIZ-011, 지금 50MB)를 따르고 넘으면 400.

### G-1. 요구사항 슬롯 (CR-010)

공고 분석으로 도출된 BLOCKER 요구사항을 슬롯으로 펼쳐서 1:1 업로드 매핑. DOCS_PENDING → DOCS_RECEIVED 전이의 사전 조건(BIZ-015).

> CR-141: 슬롯은 공고 분석의 제출 서류에서 채운 요구 항목이다(BIZ-045). 모든 슬롯 API 는 그 입찰 건을 낸 회원만 쓴다. 남의 입찰 건이면 404(BIZ-049). 슬롯 목록 조회(GET)는 걷어내고 G-2 건별 제출 전 검사가 대신한다. 고객 올림이 아닌 항목(플랫폼 작성, 정부 양식)에 올리면 400.

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| ~~GET~~ | ~~/bid-requests/{id}/required-document-slots~~ | 걷어냄 (CR-141). G-2 `GET /bid-requests/{id}/pre-check` 가 대신한다 | 🔒 | BID-REQ-002 |
| POST | /bid-requests/{id}/required-document-slots/{requirementItemId}/upload | 슬롯에 직접 업로드 (multipart). 한 트랜잭션에서 ClientDocument 생성 + RequirementFulfillmentMap(`CLIENT_DOCUMENT`, `FULFILLED`) 생성/업데이트. CR-141: PDF 면 쪽수를 세어 page_count 에 넣고(세지 못하면 비움), 응답은 G-2 의 요구 항목 한 줄(clientItems[] 한 개) | 🔒 | BID-REQ-002, BID-MKT-023 |
| POST | /bid-requests/{id}/required-document-slots/{requirementItemId}/from-vault | 공통 서류함 서류를 입찰 건 서류로 복사해 잇는다 (CR-141). 본문 `{"memberDocumentId": "uuid"}`. 저장소 파일을 복사해 ClientDocument(분류는 요구 항목 이름, 쪽수 셈)를 만들고 연결을 만든다. 자기 서류가 아니면 404. 응답은 upload 와 같다 | 🔒 | BID-MKT-023 |
| DELETE | /bid-requests/{id}/required-document-slots/{requirementItemId} | 슬롯 매핑 해제. FulfillmentMap 삭제 (ClientDocument는 보존, 별도 DELETE 호출 시 제거) | 🔒 | BID-REQ-002, BID-MKT-023 |

**응답 스키마 (GET 슬롯 목록, CR-141 에서 걷어냄)**:
```json
{
  "data": [
    {
      "requirementItemId": "uuid",
      "title": "Business License",
      "description": "Valid US business license issued within 12 months",
      "isBlocker": true,
      "category": "REGISTRATION",
      "status": "FULFILLED|PENDING|MISSING",
      "fulfillmentType": "CLIENT_DOCUMENT|DOCUMENT_SECTION|ATTACHMENT|null",
      "mappedClientDocument": { "id": "uuid", "fileName": "...", "fileSize": 12345, "uploadedAt": "..." } | null
    }
  ],
  "summary": { "totalBlocker": 5, "fulfilledBlocker": 3, "canTransitionToDocsReceived": false }
}
```

**전이 차단 응답 (PATCH /bid-requests/{id}/state to DOCS_RECEIVED 미충족 시)**:
- HTTP 409 Conflict
- body: `{ "error": "REQUIREMENT_SLOTS_NOT_FULFILLED", "unfulfilledSlots": [{ "requirementItemId": "uuid", "title": "..." }] }`

### G-2. 제출 전 검사 (CR-141)

입찰 건마다 고객 올림 요구 항목과 올린 서류를 맞춰 판정한다. 그 입찰 건을 낸 회원만(BIZ-049). 응답은 다른 API 와 같이 래퍼 없이 본문을 그대로 준다.

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /bid-requests/my/pre-check | 내 입찰 건별 요약. 마감일 가까운 순 | 🔒 | BID-MKT-021 |
| GET | /bid-requests/{id}/pre-check | 입찰 건별 제출 전 검사. 남의 입찰 건이면 404 | 🔒 | BID-MKT-022 |

**응답 스키마 (GET /bid-requests/my/pre-check)**:
```json
[
  {
    "bidRequestId": "uuid", "state": "DOCS_PENDING",
    "solicitationNumber": "W90VN926RA081", "title": "...", "titleKo": "...",
    "responseDeadline": "2026-10-20T14:00:00+09:00",
    "analysisReady": true,
    "summary": { "required": 5, "uploaded": 3, "missing": 2, "mismatch": 1, "needsHuman": 2 }
  }
]
```
- analysisReady 는 그 공고에 요구 항목이 있는지다. false 면 summary 는 null.
- required 는 필수이고 고객 올림인 항목 수, uploaded 는 그중 이어진 수, missing 은 그 차. mismatch 는 형식 어긋남이거나 쪽수 넘음인 항목 수, needsHuman 은 형식이나 쪽수가 사람 확인인 항목 수(둘 다 이어진 항목만 센다).

**응답 스키마 (GET /bid-requests/{id}/pre-check)**:
```json
{
  "bidRequestId": "uuid", "state": "DOCS_PENDING",
  "solicitationNumber": "...", "title": "...", "titleKo": "...", "responseDeadline": "...", "noticeId": "uuid|null",
  "analysisReady": true,
  "clientItems": [
    {
      "requirementItemId": "uuid", "title": "Past Performance Questionnaire", "description": "...",
      "mandatory": true, "isBlocker": true, "sourceRef": "Solicitation p.38, Section 3.1.1", "notes": "...",
      "formatText": "PDF/Word", "pageLimitText": "1 page",
      "document": { "clientDocumentId": "uuid", "fileName": "ppq.pdf", "extension": "pdf", "pageCount": 2, "fileSize": 12345, "uploadedAt": "2026-10-11T12:00:00+09:00" },
      "presence": "UPLOADED",
      "format": { "verdict": "MATCH", "basis": "PDF/Word", "allowed": ["PDF", "WORD"] },
      "pages": { "verdict": "OVER", "basis": "1 page", "limit": 1 }
    }
  ],
  "platformItems": [ { "requirementItemId": "uuid", "title": "Technical Proposal", "fulfillmentParty": "PLATFORM_GENERATED", "sourceRef": "..." } ],
  "summary": { "required": 5, "uploaded": 3, "missing": 2, "mismatch": 1, "needsHuman": 2 },
  "canTransition": false,
  "editable": true,
  "maxUploadMb": 50
}
```
- presence: UPLOADED, MISSING. format.verdict: MATCH, MISMATCH, NEEDS_HUMAN, NO_CONDITION, NOT_UPLOADED(BIZ-047). pages.verdict: MATCH, OVER, NEEDS_HUMAN, NO_CONDITION, NOT_UPLOADED(BIZ-048). basis 는 공고 조건 원문 그대로, allowed 와 limit 은 원문에서 읽어 낸 기준이고 읽지 못하면 빈 배열과 null.
- canTransition 은 서류 대기 상태이고 필수 고객 서류가 모두 이어졌을 때 true(BIZ-046). 형식·쪽수 판정은 넣지 않는다.
- editable 은 접수 전(CREATED)이나 서류 대기(DOCS_PENDING)일 때 true. false 면 G-1 의 올리기, 서류함에서 고르기, 빼기, 자동 채우기가 409 로 거부된다. maxUploadMb 는 올릴 수 있는 파일 한도(spring.servlet.multipart.max-file-size)라 화면이 숫자를 따로 갖지 않는다.

---

## H. 입찰 관리 — Admin (Bid Admin) — Sprint 4

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/bid-requests | 전체 입찰 목록 (상태 필터/페이징) | 🔒 ADMIN | BID-ADMIN-003 |
| GET | /admin/bid-requests/stats | 상태별 통계 | 🔒 ADMIN | BID-ADMIN-003 |
| GET | /admin/bid-requests/requiring-client-action | 고객 액션 필요 건 | 🔒 ADMIN | BID-ADMIN-003 |
| GET | /admin/bid-requests/{id} | 입찰 상세 (상태 이력 포함) | 🔒 ADMIN | BID-ADMIN-003 |
| POST | /admin/bid-requests/{id}/transition | 상태 전이 실행 (관리자) | 🔒 ADMIN | BID-FSM-001 |
| POST | /admin/bid-requests/{id}/assign | 담당자 배정 | 🔒 ADMIN | BID-ADMIN-003 |
| GET | /admin/bid-requests/assigned-to-me | 내 담당 입찰 목록 | 🔒 ADMIN | BID-ADMIN-003 |
| GET | /admin/bid-requests/{id}/document-readings | 고객 서류 읽기 후보 목록 (CR-169) | 🔒 ADMIN | BID-DOC-004 |
| GET | /admin/document-readings/{readingId} | 고객 서류 사실 목록 (CR-169) | 🔒 ADMIN | BID-DOC-004 |
| POST | /admin/bid-requests/{id}/document-readings/run | 고객 서류 다시 읽기 (CR-169) | 🔒 ADMIN | BID-DOC-004 |
| GET | /admin/bid-requests/{id}/bid-analysis | 지금 입찰 분석 (CR-170) | 🔒 ADMIN | BID-DOC-006 |
| POST | /admin/bid-requests/{id}/bid-analysis/run | 다시 분석 (CR-170) | 🔒 ADMIN | BID-DOC-006 |
| POST | /admin/bid-requests/{id}/bid-analysis/decision | Bid/No-Bid 결정 기록 (CR-170) | 🔒 ADMIN | BID-DOC-007 |
| GET | /admin/bid-requests/{id}/win-strategy | 지금 수주 전략 (CR-171) | 🔒 ADMIN | BID-DOC-010 |
| POST | /admin/bid-requests/{id}/win-strategy/rerun | 수주 전략 작성, 다시 쓰기 (CR-171) | 🔒 ADMIN | BID-DOC-010 |
| POST | /admin/bid-requests/{id}/win-strategy/supplement | 평가 방식 보완 (CR-171) | 🔒 ADMIN | BID-DOC-010 |
| POST | /admin/bid-requests/{id}/win-strategy/method | 평가 방식 선택 (CR-171) | 🔒 ADMIN | BID-DOC-010 |
| POST | /admin/bid-requests/{id}/win-strategy/approve | 수주 전략 승인 (CR-171) | 🔒 ADMIN | BID-DOC-010 |
| POST | /admin/bid-requests/{id}/win-strategy/confirmations | 결정 조건 고객 확인 기록 (CR-171 후속) | 🔒 ADMIN | BID-DOC-010 |
| GET | /admin/bid-requests/{id}/proposal-planning | 지금 목차와 절 기획 (CR-172) | 🔒 ADMIN | BID-DOC-011 |
| POST | /admin/bid-requests/{id}/proposal-planning/confirm | 목차 확정 (CR-172) | 🔒 ADMIN | BID-DOC-011 |
| POST | /admin/bid-requests/{id}/proposal-planning/rerun | 다시 기획 (CR-172) | 🔒 ADMIN | BID-DOC-011 |

**GET /admin/bid-requests 응답 (CR-182)**: 입찰 건 한 건은 펼친 칸이다. `id, opportunityId, noticeId, opportunityTitle, displayTitle, solicitationNumber, agencyName, memberEmail, memberCompanyName, serviceLevel, state, stateDisplay, createdAt, updatedAt, submittedAt, history`. opportunityTitle 은 영문 원본 제목이다. 관리자 목록과 상세는 noticeId, displayTitle 이 null 이다. history 는 상세(GET /admin/bid-requests/{id})에만 있다. memberCompanyName 은 신청한 회원의 회사명(members.company_name), serviceLevel 은 그 건의 ServiceLevel 값(T3-1)이고, 없으면 null 이다. 두 칸은 CR-182 에서 더했다(BACKLOG BL-003). 같은 모양을 쓰는 고객 입찰 목록과 상세 응답에도 두 칸이 생긴다

**POST /admin/bid-requests/{id}/transition (CR-169)**: 입찰 건이 ANALYZING 이 되면 고객 서류 읽기를 비동기로 시작한다. ANALYZING 에서 GENERATING 으로 갈 때 후보 가운데 읽는 중(워크플로우 대기 한도 안)인 서류가 있으면 409 `DOCUMENT_READING_IN_PROGRESS`(BIZ-087).

**POST /admin/bid-requests/{id}/transition (CR-170)**: ANALYZING 진입 때 읽을 대상이 없고 읽는 중인 후보도 없으면 입찰 분석을 바로 시작한다(BIZ-090). ANALYZING 에서 GENERATING 으로 갈 때 고객 서류를 읽는 중이면 먼저 409 `DOCUMENT_READING_IN_PROGRESS`(BIZ-087)이고, 읽는 중이 아니면 지금 입찰 분석의 관리자 결정이 GO, CONDITIONAL_GO 가 아니면 409 `BID_DECISION_REQUIRED`(BIZ-092). ANALYZING 에서 CLOSED 를 허용한다.

**GET /admin/bid-requests/{id}/document-readings 응답 (CR-169)**: `{readingStarted, inProgress, items[]}`. readingStarted 는 그 건이 분석 단계에 들어간 적이 있는지(지금 상태가 ANALYZING 이후이거나, 종료한 건은 상태 이력 state_history 에 ANALYZING 진입이 있으면 true. CR-170 에서 분석에서 종료로 가는 전이가 생겨 지금 상태만으로 판단하지 않는다), inProgress 는 읽는 중인 후보가 있는지다. items 줄 하나:

| 칸 | 설명 |
|----|------|
| readingId | 읽기 줄 id. 아직 읽기를 걸지 않은 후보는 null |
| fileName | 서류 파일 이름. 같은 내용이 여럿이면 공고별 서류의 이름을 먼저 쓴다 |
| origin | `BID_DOCUMENT`(공고별 서류), `VAULT`(공통 서류함) |
| documentId | client_documents 또는 member_documents 의 id |
| category | 서류 분류. 공고별 서류는 documentCategory, 서류함 서류는 DocumentCategory |
| fulfills | `[{requirementTitle, reqId}]` 이 서류로 충족 매핑된 요구 항목. 서류함 서류는 같은 해시의 공고별 서류가 충족하는 것 |
| status | ReadingStatus. 아직 읽기를 걸지 않은 후보는 null |
| readAs | ReadAs |
| factCount, visionUsed, failureReason, readAt | document_readings 의 칸 |

**GET /admin/document-readings/{readingId} 응답 (CR-169)**: `{readingId, fileName, status, readAs, visionUsed, failureReason, readAt, facts[{category, key, value, page, anchor, confidence, readMode}]}`. 없으면 404.

**POST /admin/bid-requests/{id}/document-readings/run (CR-169)**: 요청 `{readingIds?: [], force: false}`. readingIds 가 비면 읽음이 아닌 후보 전부를, 있으면 그것만(그 건의 후보가 아니면 400) 다시 읽는다. force 면 읽음도 다시 읽는다. 읽는 중인 서류는 건너뛴다. 입찰 건이 ANALYZING 이 아니면 409 `NOT_ANALYZING`. 응답은 목록 조회와 같다.

**GET /admin/bid-requests/{id}/bid-analysis 응답 (CR-170)**: `{analysis, readingInProgress}`. analysis 는 지금 분석이고 회차가 없으면 null 이다. readingInProgress 는 읽는 중인 후보 서류가 있는지다. analysis 칸:

| 칸 | 설명 |
|----|------|
| analysisId, status, startedAt, finishedAt, failureReason | 회차. 대기 한도를 넘은 RUNNING 은 FAILED 로 바꿔 응답한다 |
| report, capturePlan, decision | 산출물 본문. 아직 없으면 null. 칸별 내용은 CR-170 문서 2.4 |
| questions | 확인 필요 `[{target, question, reason, field}]` |
| pwinPercent, aiVerdict, verdictReason, scores, strengths, weaknesses, issueRanking | 서버 계산(BIZ-091) |
| adminDecision, adminNote, decidedBy{id, name}, decidedAt | 관리자 결정 |
| startedBy{id, name} | 시작한 관리자 |

**POST /admin/bid-requests/{id}/bid-analysis/run (CR-170)**: 요청 본문 없음. 신규 회차를 RUNNING 으로 만들고 워크플로우 bid-analysis 를 비동기로 시작한다. 입찰 건이 ANALYZING 이 아니거나, 지금 분석이 분석 중이거나, 읽는 중인 후보 서류가 있으면 409 `BID_ANALYSIS_NOT_ALLOWED`(사유 `NOT_ANALYZING`, `ANALYSIS_RUNNING`, `READING_IN_PROGRESS`). 응답은 조회와 같다.

**POST /admin/bid-requests/{id}/bid-analysis/decision (CR-170)**: 요청 `{decision, note}`. decision 은 `GO`, `CONDITIONAL_GO`, `NO_GO`. 입찰 건이 ANALYZING 이 아니거나 지금 분석이 분석 중이면 409 `BID_ANALYSIS_NOT_ALLOWED`. CONDITIONAL_GO 와 NO_GO 는 note 가 비면 400 `DECISION_NOTE_REQUIRED`. 지금 분석이 없으면 DECISION_ONLY 회차를 생성해 기록한다. 다시 정하면 덮어쓰고 정한 사람과 시각을 갱신한다. 응답은 조회와 같다(BIZ-092).

**POST /admin/bid-requests/{id}/bid-analysis/decision (CR-171)**: 결정이 GO, CONDITIONAL_GO 면 커밋 뒤 수주 전략 회차를 시작한다(BIZ-117). 지금 전략 회차가 작성 중이면 시작하지 않는다. 응답은 그대로다.

**POST /admin/bid-requests/{id}/transition (CR-171)**: ANALYZING 에서 GENERATING 으로 갈 때 결정 가드 다음에 지금 수주 전략 회차가 승인되어 있지 않거나 승인이 지금 결정에 연결되어 있지 않으면 409 `WIN_STRATEGY_REQUIRED`(BIZ-120).

**GET /admin/bid-requests/{id}/win-strategy 응답 (CR-171)**: `{strategy, canStart, startBlockers[], approvable, approveBlockers[]}`. strategy 는 지금 전략이고 회차가 없으면 null 이다. canStart 와 startBlockers 는 시작, 다시 쓰기, 보완 가능 여부와 사유(`NOT_ANALYZING`, `NOT_GO`, `RUNNING`), approvable 과 approveBlockers 는 승인 가능 여부와 사유(`NOT_DONE`, `DECISION_CHANGED`, `METHOD_UNKNOWN`, `CONDITION_OPEN`, `ALREADY_APPROVED`)다. strategy 칸:

| 칸 | 설명 |
|----|------|
| strategyId, status, startedAt, finishedAt, failureReason, supplement, instruction | 회차. 대기 한도를 초과한 RUNNING 은 FAILED 로 바꿔 응답한다 |
| inputDecision, inputDecidedAt, goConditions | 시작할 때의 결정과 조건 목록 |
| evaluation, evaluationMethod | 요소별 판정과 서버 계산 평가 방식 |
| methodChoice, methodChoiceReason, methodChosenBy{id, name}, methodChosenAt, effectiveMethod | 관리자 선택과 전략서가 따르는 평가 방식 |
| strategy | 수주 전략서. 칸별 내용은 CR-171 문서 2.4 |
| questions | 확인 필요 `[{target, question, reason, field}]` |
| approvedBy{id, name}, approvedAt, approvalNote | 승인 |
| startedBy{id, name} | 시작한 관리자 |
| confirmations, unappliedConfirmations | 고객 확인 `[{condition, result, note, confirmedBy{id, name}, confirmedAt}]`(지금 회차의 입력 결정에 묶인 기록, result 는 MET, NOT_MET. CR-221)과 그 가운데 지금 회차 시작 뒤에 기록한 수 (CR-171 후속, BIZ-124) |

**POST /admin/bid-requests/{id}/win-strategy/rerun (CR-171)**: 요청 `{instruction?}`. 신규 회차를 RUNNING 으로 만들고 워크플로우 win-strategy 를 비동기로 시작한다. 같은 입찰 분석 회차의 앞 회차가 LPTA, TRADEOFF 를 선택했으면 이어받는다. 시작할 수 없으면 409 `WIN_STRATEGY_NOT_ALLOWED`(사유는 startBlockers 와 같다). 응답은 조회와 같다.

**POST /admin/bid-requests/{id}/win-strategy/supplement (CR-171)**: 요청 본문 없음. 평가 방식 보완 회차를 시작한다. 선택은 이어받지 않는다. 오류는 rerun 과 같다.

**POST /admin/bid-requests/{id}/win-strategy/method (CR-171)**: 요청 `{choice, reason}`. choice 는 `LPTA`, `TRADEOFF`, `PROCEED_UNKNOWN`, reason 은 필수(비면 400 `METHOD_REASON_REQUIRED`). 지금 회차가 DONE 이 아니거나 계산된 평가 방식이 UNKNOWN 이 아니면 409 `WIN_STRATEGY_NOT_ALLOWED`(사유 `NOT_DONE`, `NOT_UNKNOWN`). LPTA, TRADEOFF 면 그 선택을 기록한 신규 회차를 시작하고(시작 가드는 rerun 과 같다), PROCEED_UNKNOWN 이면 지금 회차에 기록한다. 응답은 조회와 같다.

**POST /admin/bid-requests/{id}/win-strategy/approve (CR-171)**: 요청 `{note?}`. 승인 조건(BIZ-119)이 하나라도 어긋나면 409 `WIN_STRATEGY_NOT_APPROVABLE` 과 approveBlockers. 승인자와 시각을 기록한다. 응답은 조회와 같다.

**POST /admin/bid-requests/{id}/win-strategy/confirmations (CR-171 후속)**: 요청 `{condition, result, note}`(result 는 MET, NOT_MET. CR-221). 지금 회차의 입력 결정에 묶어 그 조건의 고객 확인을 기록하고, 같은 조건이 있으면 결과, 내용, 기록한 관리자, 시각을 바꾼다(BIZ-124). result 가 없거나 MET, NOT_MET 이 아니면 400 검증 오류(CR-221). 입찰 건이 ANALYZING 이 아니거나, 결정이 GO, CONDITIONAL_GO 가 아니거나, 지금 회차가 DONE 이 아니거나, 회차의 입력 결정이 지금 결정이 아니거나, 이미 승인되었으면 409 `WIN_STRATEGY_NOT_ALLOWED`(사유 `NOT_ANALYZING`, `NOT_GO`, `NOT_DONE`, `DECISION_CHANGED`, `ALREADY_APPROVED`). condition 이 지금 회차 goConditions 에 글자 그대로 없으면 400 `CONDITION_UNKNOWN`, note 가 비면 400 `CONFIRMATION_NOTE_REQUIRED`, 1000자를 넘으면 400 검증 오류. 승인 조건은 바뀌지 않는다. 응답은 조회와 같다.

**POST /admin/bid-requests/{id}/transition (CR-172)**: GENERATING 진입 때 서버가 문서를 바로 작성하지 않고 기획 회차를 RUNNING 으로 시작해 문서마다 목차 설계와 절 기획을 실행한다(BIZ-125). 절 작성은 목차 확정 뒤에 시작한다. 응답은 그대로다.

**GET /admin/bid-requests/{id}/proposal-planning 응답 (CR-172)**: `{planning, documents[], confirmable, confirmBlockers[], canRerun, rerunBlockers[]}`. planning 은 지금 회차이고 없으면 null 이다. 회차가 없어도 입찰 건이 문서 작성 중이면 documents 는 문서 구성의 문서를 준다.

| 칸 | 설명 |
|----|------|
| planning{planningId, status, instruction, startedBy{id, name}, startedAt, finishedAt, failureReason, confirmedBy{id, name}, confirmedAt, confirmNote} | 회차 |
| documents[{documentId, documentType, evaluated, chapters[{chapterId, factorLabel, factorTitle, sections[{sectionId, subfactorLabel, title, requirementRefs, outline, plan, plannedAt}]}]}] | 문서마다 장과 절. outline 은 목차 전략표 줄, plan 은 섹션 기획서(T3-1 plan_json 꼴), 없으면 null |
| confirmable, confirmBlockers[{reason, documentType, targets[]}] | 목차 확정 가능 여부와 막는 사유(BIZ-129). reason 은 `NOT_GENERATING`, `NOT_WAITING`, `DOCUMENT_EMPTY`, `REQ_UNASSIGNED`, `HOT_BUTTON_UNASSIGNED`, `OUTLINE_MISSING`, `PLAN_MISSING`. targets 는 REQ ID, Hot Button id, 절 제목 |
| canRerun, rerunBlockers[] | 다시 기획 가능 여부와 사유 `NOT_GENERATING`, `RUNNING`, `CONFIRMED`(BIZ-130) |

**POST /admin/bid-requests/{id}/proposal-planning/confirm (CR-172)**: 요청 `{note?}`(1000자까지, 넘으면 400 검증 오류). 확정 조건(BIZ-129)이 하나라도 어긋나면 409 `PROPOSAL_PLANNING_NOT_CONFIRMABLE` 과 confirmBlockers. 확정자와 시각을 기록하고 CONFIRMED 로 바꾼 뒤 커밋 뒤에 문서마다 절 작성, 절 검증, 묶기를 비동기로 시작한다. 하나라도 묶이면 REVIEW 로 전환한다(CR-169 규칙 그대로). 응답은 조회와 같다.

**POST /admin/bid-requests/{id}/proposal-planning/rerun (CR-172)**: 요청 `{instruction?}`(2000자까지, 넘으면 400 검증 오류). 입찰 건이 GENERATING 이 아니거나 지금 회차가 RUNNING, CONFIRMED 면 409 `PROPOSAL_PLANNING_NOT_ALLOWED`(사유는 rerunBlockers 와 같다). 신규 회차를 RUNNING 으로 만들고 커밋 뒤에 목차 설계와 절 기획을 비동기로 시작한다. 회차가 없는 GENERATING 건도 이것으로 시작한다. 응답은 조회와 같다.

---

## I. 문서 템플릿 관리 (Document Template) — Sprint 6

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/document-templates | 템플릿 목록 | 🔒 ADMIN | BID-TPL-002 |
| GET | /admin/document-templates/{documentType} | 문서 유형별 템플릿 | 🔒 ADMIN | BID-TPL-002 |
| POST | /admin/document-templates | 템플릿 등록 | 🔒 ADMIN | BID-TPL-001 |
| PATCH | /admin/document-templates/{id} | 템플릿 수정 | 🔒 ADMIN | BID-TPL-001 |
| DELETE | /admin/document-templates/{id} | 템플릿 비활성화 (BIZ-010) | 🔒 ADMIN | BID-TPL-001 |

---

## J. 문서 편집 (Document Edit) — Sprint 7

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /bid-documents/{id} | 문서 상세 (현재 버전 포함) | 🔒 ADMIN | BID-EDIT-001 |
| GET | /bid-documents/{id}/versions | 버전 목록 | 🔒 ADMIN | BID-DOC-003 |
| GET | /bid-documents/{id}/versions/{versionNo} | 특정 버전 조회 | 🔒 ADMIN | BID-DOC-003 |
| POST | /bid-documents/{id}/versions | 새 버전 저장 (편집) | 🔒 ADMIN | BID-EDIT-001 |
| POST | /bid-documents/{id}/lock | 문서 잠금 (DRAFT → LOCKED) | 🔒 ADMIN | BID-EDIT-002 |
| POST | /bid-documents/{id}/unlock | 잠금 해제 (LOCKED → DRAFT) | 🔒 ADMIN | BID-EDIT-002 |
| GET | /bid-documents/{id}/translation | 한글 번역 조회 (CR-215). 상세는 CR-215 절 | 🔒 ADMIN | BID-EDIT-004 |
| POST | /bid-documents/{id}/translation | 한글 번역 시작 (CR-215). 상세는 CR-215 절 | 🔒 ADMIN | BID-EDIT-004 |
| GET | /bid-documents/{id}/export/pdf | PDF 내보내기. CR-173 2회차: 판 내용의 붙임 노드 자리에서 새 쪽을 열고 고객 서류의 그 쪽을 원본 그대로 잇는다(그림 서류는 한 쪽 PDF 로 감싼다). 붙일 파일이나 쪽을 찾지 못하면 409 와 그 붙임(파일 이름, 쪽)을 준다(BIZ-137). CR-173 4회차: 그 문서의 문서 서식(빈 값은 POL-046 기본값)대로 장 제목, 절 제목, 문단, 목록, 표를 그리고 바닥에 "Page N of M" 을 둔다. 표지 요구가 있으면 첫 쪽이 표지다(BIZ-153). CR-210 7차: 한 PDF 안에서 이미 이은 고객 서류 쪽은 다시 잇지 않고 그 붙임 자리에 앞에 이은 쪽을 가리키는 한 줄을 둔다. 일부만 이미 이었으면 새 쪽만 잇는다(BIZ-137). CR-210 8차: 필수 서류 칸에 매핑된 고객 서류는 처음 붙임 자리에 1쪽부터 끝쪽까지 전체를 잇고, 같은 내용의 다른 올림은 같은 서류로 본다(BIZ-137). CR-210 11차: 평가받는 문서는 표지 요구와 상관없이 첫 쪽이 표지이고, 장 제목이나 절 제목이 있으면 표지 다음이 목차 쪽, 장이 둘 이상이면 장마다 장 앞이 간지다. 쪽수 제한이 있으면 쪽수에서 빼는 것에 적힌 목차 쪽과 간지만 둔다. 쪽 번호는 본문 쪽과 목차 쪽에만 둔다(BIZ-153) | 🔒 ADMIN | BID-EDIT-003 |
| GET | /bid-documents/{id}/export/docx | Word 파일 다운로드 (CR-173 4회차). PDF 와 같은 버전, 같은 문서 서식, 같은 노드 해석으로 그린다. 붙임 자리에는 파일 이름과 쪽 범위를 한 줄로 적고 원본 쪽은 넣지 않는다. 글꼴은 원래 이름(Times New Roman, Arial, Calibri)을 적는다. 붙일 파일이나 쪽을 찾지 못하면 PDF 와 같은 409 를 준다. 응답 `application/vnd.openxmlformats-officedocument.wordprocessingml.document`, 파일 이름은 PDF 와 같은 꼴에 확장자 docx(BIZ-153). CR-210 11차: PDF 와 같은 표지, 목차, 간지를 둔다. 표지와 간지 쪽 바닥글은 비우고, 목차는 Word 목차 필드로 넣되 필드 안의 줄과 쪽 번호는 PDF 목차 쪽과 같다. 장 제목과 절 제목에 개요 수준 1, 2 를 단다(BIZ-153) | 🔒 ADMIN | BID-EDIT-003 |
| GET | /admin/proposal-blocks/{blockId}/attachments/{index}/pages | 붙임 쪽 보기 (CR-173 2회차). 증빙 블록의 index 번째 붙임의 쪽만 담은 PDF. 블록이 증빙이 아니거나 index 가 없으면 404, 파일이나 쪽이 없으면 409 | 🔒 ADMIN | BID-DOC-001 |

---

## J-2. 제안서 트리 (Admin, CR-030, CR-159)

베이스 경로 `/admin/bid-documents/{documentId}`. 구현체: [ProposalAdminController](../backend/src/main/java/com/biddingagency/controller/admin/ProposalAdminController.java). CR-030 의 일곱은 이 문서에 빠져 있던 것을 CR-159 에서 옮겨 적었다.

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /chapters | 장과 절 트리. CR-159: 절마다 requirementRefs(대응 REQ ID) | 🔒 ADMIN | BID-DOC-001 |
| GET | /sections/{sectionId} | 절 본문 블록과 메타. CR-169: sourceDocuments[{readingId, fileName, status, factCount}](근거 서류)를 더 준다. 지금 상태가 읽음이 아니게 된 서류도 상태와 함께 준다 | 🔒 ADMIN | BID-DOC-001, BID-DOC-005 |
| POST | /sections/{sectionId}/regenerate | 그 절만 다시 작성 | 🔒 ADMIN | BID-DOC-001 |
| POST | /sections/{sectionId}/lock | 절 잠금(다시 작성 막음) | 🔒 ADMIN | BID-DOC-001 |
| POST | /sections/{sectionId}/unlock | 절 잠금 해제 | 🔒 ADMIN | BID-DOC-001 |
| GET | /sections/{sectionId}/verification | 절 검증 결과(최신 1건) | 🔒 ADMIN | BID-DOC-001 |
| POST | /sections/{sectionId}/reverify | 본문은 두고 검증만 다시 | 🔒 ADMIN | BID-DOC-001 |
| GET | /coverage | 커버리지 검증 (CR-159, BIZ-078) | 🔒 ADMIN | BID-COMP-002 |
| POST | /reassemble | 다시 묶기 (CR-210 13차, BIZ-164). AI 없이 지금 절 본문으로 묶는다. 200 `{versionNo, changed}`: changed 가 false 면 마지막 판과 같아 새 판을 만들지 않았고 versionNo 는 마지막 판 번호다. 409 `{"error":"REASSEMBLE_NOT_ALLOWED","reason":"NOT_IN_REVIEW, DOCUMENT_LOCKED, SECTION_DRAFTING, DOCUMENT_EMPTY 가운데 하나"}` | 🔒 ADMIN | BID-DOC-001 |

**GET /coverage 응답 (CR-159)**:

| 칸 | 설명 |
|----|------|
| matrixReady | 그 공고에 매트릭스 줄이 있으면 true. false 면 아래 칸은 비고 화면은 "매트릭스 없음" 을 보인다 |
| evaluatedDocument | 평가받는 문서면 true (CR-178, BIZ-095). false 면 matrixReady 와 상관없이 아래 칸은 비고(수는 0) 화면은 "평가 대상 아님" 을 보인다 |
| targetCount | 대상(Shall, 플랫폼 생성) 줄 수. CR-180: 그 문서가 받는 줄만 센다(BIZ-096) |
| fulfilledCount | 대상 가운데 이 문서의 절로 충족된 줄 수 |
| missing | 누락 REQ. 줄마다 reqId, text, unmapped(매핑 안 된 REQ 이면 true) |
| unknownIds | 절이 들고 있으나 매트릭스에 없는 REQ ID. 줄마다 reqId, sectionId, sectionTitle |
| sections | 절마다 sectionId, refs(reqId, fulfilled) |

- 볼 때마다 계산한다(저장하지 않는다). 문서가 없으면 404

---

## K. 회원 관리 — Admin (Member Admin)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/members | 회원 목록 (페이징). CR-157: 줄마다 `member`(회원 여부, 관리자 true), `membershipEndsOn`(지금 기간의 끝일, 없으면 null). CR-228: 줄마다 `approvalStatus`(PENDING, APPROVED), 거르기 `approvalStatus=PENDING`. 승인 대기 수는 이 거르기의 전체 건수를 쓴다 | 🔒 ADMIN | BID-ADMIN-001, BID-ADMIN-002, BID-ADMIN-007 |
| GET | /admin/members/{memberId} | 회원 한 명의 가입 정보 `{ id, email, emailVerifiedAt, companyName, businessRegistrationNumber, contactPerson, phone, address, role, createdAt, lastLoginAt, member, membershipEndsOn }`. 시각은 목록과 같은 `yyyy-MM-dd HH:mm`, 빈 칸은 목록처럼 싣지 않는다. 없는 회원 404 `MEMBER_NOT_FOUND` (CR-183) | 🔒 ADMIN | BID-ADMIN-002 |
| PATCH | /admin/members/{memberId} | 회원 정보 수정 `{ companyName, businessRegistrationNumber, contactPerson, phone, address }`. 다섯 칸을 통째로 바꾼다. companyName 은 비울 수 없고(400), 나머지는 비우면 지운다. 길이는 표 칸과 같다(회사명 255, 사업자등록번호 50, 담당자 100, 전화번호 50). 이메일과 역할은 받지 않는다. 응답은 GET 과 같은 회원 상세. 없는 회원 404 `MEMBER_NOT_FOUND` (CR-183) | 🔒 ADMIN | BID-ADMIN-002 |
| GET | /admin/members/{memberId}/memberships | 그 고객의 회원 기간 이력, 시작일 늦은 순. 줄 `{ id, startsOn, endsOn, memo, createdByEmail, createdAt, current }`. current 는 오늘을 품은 기간이면 true (CR-157) | 🔒 ADMIN | BID-ADMIN-002 |
| POST | /admin/members/{memberId}/memberships | 회원 기간 넣기 `{ startsOn, endsOn, memo }`. 201 과 넣은 줄. 끝일이 시작일보다 앞이면 400 `MEMBERSHIP_PERIOD_INVALID`, 없는 회원 404 `MEMBER_NOT_FOUND` (CR-157, BIZ-072) | 🔒 ADMIN | BID-ADMIN-002 |
| DELETE | /admin/members/{memberId}/memberships/{membershipId} | 회원 기간 삭제. 204. 그 고객의 기간이 아니면 404 `MEMBERSHIP_NOT_FOUND` (CR-157) | 🔒 ADMIN | BID-ADMIN-002 |
| GET | /admin/members/{memberId}/documents | 그 회원의 공통 서류함 줄 목록 `[{ documentId, category, title, fileName, fileSize, registeredOn, viewAs }]`. 고정 칸 일곱 줄(사업자등록증, 사업자등록증명원 국문과 영문, 지명원·회사소개 PPT 국문과 영문, 재무제표, 인허가증)이 먼저이고 기타 서류가 최근 등록 순으로 뒤에 온다. 올리지 않은 고정 칸은 category 와 title 만 싣는다. title 은 고정 칸이면 분류 이름(국문·영문 칸은 "(국문)", "(영문)" 을 붙임), 기타면 문서 제목이다. registeredOn 은 `yyyy-MM-dd`. viewAs 는 브라우저에서 여는 형식(`application/pdf`, `image/jpeg`, `image/png`)이고 그 밖의 파일은 싣지 않는다. 없는 회원 404 `MEMBER_NOT_FOUND` (CR-227, BIZ-173) | 🔒 ADMIN | BID-ADMIN-002 |
| GET | /admin/members/{memberId}/documents/{documentId}/file | 서류 원본. 항상 내려받기(attachment), `application/octet-stream`, nosniff, no-store. 그 회원의 서류가 아니거나 저장본이 없으면 404 `MEMBER_DOCUMENT_NOT_FOUND`, 없는 회원 404 `MEMBER_NOT_FOUND` (CR-227, BIZ-173) | 🔒 ADMIN | BID-ADMIN-002 |
| GET | /admin/members/{memberId}/signup-check | 그 회원의 가입 확인 `{ approvalStatus, reasons, input: { businessRegistrationNumber, companyName, representativeName, openedOn }, read: { status, certificate, businessRegistrationNumber, companyName, representativeName, openedOn }, nts: { result, businessStatus, checkedAt }, decision, decidedByEmail, decidedAt, requestedAt }`. CR-228 전에 가입한 회원처럼 확인 기록이 없으면 404 `SIGNUP_CHECK_NOT_FOUND` (CR-228) | 🔒 ADMIN, 회원 관리 | BID-ADMIN-007 |
| POST | /admin/members/{memberId}/signup-check/recheck | 고객이 넣은 값으로 국세청 재조회. 200 과 위와 같은 응답. 승인 상태는 바꾸지 않는다. 승인 대기가 아니면 409 `SIGNUP_ALREADY_DECIDED` (CR-228) | 🔒 ADMIN, 회원 관리 | BID-ADMIN-007 |
| POST | /admin/members/{memberId}/signup-approval | 승인 또는 반려 `{ decision, reason }`. decision 은 `APPROVED`, `REJECTED`. 반려는 reason 1 ~ 500자가 있어야 한다(400). 승인 200, 반려 204. 이미 처리했으면 409 `SIGNUP_ALREADY_DECIDED`, 없는 회원 404 `MEMBER_NOT_FOUND` (CR-228, BIZ-175) | 🔒 ADMIN, 회원 관리 | BID-ADMIN-007 |

- **변경 (CR-207)**: 목록과 상세의 회원 줄에 `adminGradeName`(관리자면 등급 이름, 고객이면 싣지 않음)을 더한다. 역할과 등급은 이 API 로 바꾸지 않는다

---

## K-2. 관리자 권한 (Admin, CR-207)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/me | 로그인한 관리자의 `{ memberId, email, gradeId, gradeName, superAdmin, menus[] }`. menus 는 열 수 있는 AdminMenu 이름이고 수퍼관리자는 모든 메뉴와 ADMIN_PERMISSIONS 다. 메뉴가 없으면 빈 목록 | 🔒 ADMIN(메뉴 상관없음) | BID-ADMIN-005 |
| GET | /admin/grades | 등급 목록, 수퍼관리자 등급이 먼저이고 나머지는 이름 순. 줄 `{ id, name, superAdmin, menus[], adminCount }`. 수퍼관리자 등급의 menus 는 빈 목록이고 화면이 "모든 메뉴" 로 보인다 | 🔒 수퍼관리자 | BID-ADMIN-005 |
| POST | /admin/grades | 등급 만들기 `{ name, menus[] }`. 201 과 만든 줄. 이름은 앞뒤 공백을 자르고 비면 400 `ADMIN_GRADE_NAME_REQUIRED`, 50자 넘으면 400 `ADMIN_GRADE_NAME_TOO_LONG`, 겹치면 409 `ADMIN_GRADE_NAME_DUPLICATE`. menus 에 없는 값이나 ADMIN_PERMISSIONS 가 있으면 400 `ADMIN_MENU_INVALID`. 같은 메뉴가 두 번 오면 한 번으로 본다. 빈 목록도 받는다 (BIZ-157) | 🔒 수퍼관리자 | BID-ADMIN-005 |
| PUT | /admin/grades/{gradeId} | 등급 수정 `{ name, menus[] }`. 이름과 메뉴를 통째로 바꾼다. 검사는 POST 와 같다. 수퍼관리자 등급이면 400 `ADMIN_GRADE_SUPER_LOCKED`, 없으면 404 `ADMIN_GRADE_NOT_FOUND` (BIZ-156) | 🔒 수퍼관리자 | BID-ADMIN-005 |
| DELETE | /admin/grades/{gradeId} | 등급 삭제. 204. 수퍼관리자 등급이면 400 `ADMIN_GRADE_SUPER_LOCKED`, 관리자가 쓰고 있으면 409 `{ "error": "ADMIN_GRADE_IN_USE", "adminCount": N }`, 없으면 404 `ADMIN_GRADE_NOT_FOUND` (BIZ-157) | 🔒 수퍼관리자 | BID-ADMIN-005 |
| GET | /admin/admins | 관리자 목록, 이메일 순. 줄 `{ memberId, email, contactPerson, companyName, gradeId, gradeName, superAdmin, lastLoginAt }`. 시각은 회원 목록과 같은 `yyyy-MM-dd HH:mm` | 🔒 수퍼관리자 | BID-ADMIN-006 |
| GET | /admin/admins/candidate?email= | 관리자 추가 전에 회원 찾기. 이메일은 앞뒤 공백을 자르고 대소문자를 가리지 않고 똑같은 것만 찾는다. `{ memberId, email, companyName, contactPerson, createdAt, admin, hasPassword }`. 없으면 404 `MEMBER_NOT_FOUND` | 🔒 수퍼관리자 | BID-ADMIN-006 |
| POST | /admin/admins | 관리자 추가 `{ memberId, gradeId }`. 201 과 관리자 목록의 줄. 회원이 없으면 404 `MEMBER_NOT_FOUND`, 이미 관리자면 409 `ALREADY_ADMIN`, 비밀번호가 없으면 400 `ADMIN_PASSWORD_REQUIRED`, 등급이 없으면 404 `ADMIN_GRADE_NOT_FOUND` (BIZ-157). CR-228: 승인 대기 회원이면 409 `SIGNUP_APPROVAL_PENDING` (BIZ-175) | 🔒 수퍼관리자 | BID-ADMIN-006 |
| PUT | /admin/admins/{memberId}/grade | 관리자 등급 바꾸기 `{ gradeId }`. 200 과 관리자 목록의 줄. 관리자가 아니면 404 `ADMIN_NOT_FOUND`, 등급이 없으면 404 `ADMIN_GRADE_NOT_FOUND`, 마지막 수퍼관리자를 다른 등급으로 바꾸면 409 `LAST_SUPER_ADMIN`. 같은 등급이면 바뀌는 것 없이 200 (BIZ-156) | 🔒 수퍼관리자 | BID-ADMIN-006 |
| DELETE | /admin/admins/{memberId} | 관리자 해제. 204. 역할을 CUSTOMER 로, 등급을 비운다. 관리자가 아니면 404 `ADMIN_NOT_FOUND`, 마지막 수퍼관리자면 409 `LAST_SUPER_ADMIN` (BIZ-156, BIZ-157) | 🔒 수퍼관리자 | BID-ADMIN-006 |

- 수퍼관리자 수를 세는 요청(등급 바꾸기, 해제)은 수퍼관리자 등급 행을 잠그고(`SELECT ... FOR UPDATE`) 센다
- 로그인 응답(`POST /auth/login`)의 roles 는 그대로 `ROLE_ADMIN` 이다. 메뉴는 로그인 뒤 `GET /admin/me` 로 받는다

---

## L. 요금 안내 (Pricing) — Sprint 7, CR-129

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /pricing | 회원 월 금액 조회 | | BID-PRICE-001 |

**응답** (CR-129)

```json
{ "memberMonthlyPrice": 50000 }
```

| 필드 | 타입 | 설명 |
|------|------|------|
| memberMonthlyPrice | number 또는 null | 회원 월 요금(원, 부가세 별도). 설정 `PRICING_MEMBER_MONTHLY_KRW` 가 비었거나 정수로 읽을 수 없으면 null |

> 단계 이름과 포함 항목은 화면 정의 파일에 두고, 바뀌는 금액만 이 API 가 내준다(POL-010). 고객 포털의 요금 안내와 홈 요금 구역이 같이 쓴다.

---

## Q. 고객센터 1:1 문의 (CR-132)

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /inquiries/types | 문의 유형 목록(사용 중인 것만, 순서대로) | | BID-SUPPORT-001 |
| POST | /inquiries | 문의 등록. 로그인 토큰이 있으면 회원과 묶는다. 파일을 붙이면 multipart(CR-202) | 선택 | BID-SUPPORT-001, BID-SUPPORT-006 |
| GET | /inquiries/attachment-rules | 파일 붙이기 제한(POL-043). 화면이 보내기 전에 먼저 거른다 (CR-202) | | BID-SUPPORT-006 |
| GET | /admin/inquiries | 문의 목록. `status`(RECEIVED, ANSWERED, 없으면 전체), `typeCode`, `page`, `size`. 최근 접수가 위 | 🔒 ADMIN | BID-SUPPORT-003 |
| GET | /admin/inquiries/counts | 상태별 건수(목록 거르기, 메뉴 미답변 숫자) | 🔒 ADMIN | BID-SUPPORT-003 |
| GET | /admin/inquiries/{id} | 문의 상세(관리자 알림 결과, 답변, 붙은 파일 목록 포함) | 🔒 ADMIN | BID-SUPPORT-003 |
| GET | /admin/inquiries/{id}/attachments/{attachmentId} | 붙은 파일 내려받기(BIZ-123) (CR-202) | 🔒 ADMIN | BID-SUPPORT-006 |
| POST | /admin/inquiries/{id}/answer | 답변 보내기. 고객 메일 발송이 성공하면 답변완료(BIZ-024) | 🔒 ADMIN | BID-SUPPORT-003 |

**GET /inquiries/types 응답**

```json
[{ "code": "SERVICE", "label": "서비스 이용 문의" }, { "code": "CONSULTING", "label": "서비스 상담" }]
```

**POST /inquiries 요청 / 응답(201)**

```json
{ "typeCode": "CONSULTING", "title": "등록 대행 상담 신청", "content": "...", "name": "홍길동", "email": "you@example.com" }
```

```json
{ "id": "6f1c...", "status": "RECEIVED", "createdAt": "2026-10-11T09:42:10" }
```

| 필드 | 제약 |
|------|------|
| typeCode | 필수. 사용 중인 유형 코드 |
| title | 필수, 200자 이하 |
| content | 필수, 5000자 이하 |
| name | 필수, 100자 이하 |
| email | 필수, 이메일 형식, 255자 이하 |

**POST /inquiries 파일 붙여 보내기 (CR-202)**

파일이 있으면 `multipart/form-data` 로 보낸다. 파일이 없으면 위 JSON 그대로 보낸다.

| 부분 | 내용 |
|------|------|
| request | 위 JSON 과 같은 본문. 부분의 Content-Type 은 `application/json` |
| files | 붙일 파일. 여러 개면 같은 이름으로 여러 번 넣는다 |

- 로그인 토큰이 없는데 `files` 가 하나라도 있으면 문의째 거부한다(BIZ-122).
- 파일 검사(수, 크기, 확장자, 빈 파일, 이름)를 모두 통과해야 문의와 파일을 저장한다. 하나라도 어긋나면 아무것도 저장하지 않는다.
- 응답은 JSON 접수와 같다(201).

**GET /inquiries/attachment-rules 응답 (CR-202)**

```json
{ "maxFiles": 5, "maxMb": 10, "blockedExtensions": ["exe", "bat", "html"] }
```

- 값은 POL-043 설정에서 읽는다. `maxMb` 는 서버가 받는 한 파일 상한 50MB 를 넘지 않게 줄여서 준다.

**GET /admin/inquiries 응답**: `Page<T>`, 항목

```json
{ "id": "6f1c...", "createdAt": "2026-10-11T09:42:10", "typeCode": "SAM_REGISTRATION", "typeLabel": "SAM.gov 등록 문의",
  "title": "...", "name": "박서연", "email": "...", "member": false, "status": "RECEIVED" }
```

**GET /admin/inquiries/counts 응답**

```json
{ "all": 24, "received": 3, "answered": 21 }
```

**GET /admin/inquiries/{id} 응답**

```json
{ "id": "6f1c...", "typeCode": "PAYMENT", "typeLabel": "결제·환불 문의", "title": "...", "content": "...",
  "name": "이도윤", "email": "...", "memberId": "a1b2...", "memberCompanyName": "한빛시설관리",
  "status": "ANSWERED", "createdAt": "2026-10-11T08:15:02",
  "adminNotice": { "total": 2, "success": 2, "lastSentAt": "2026-10-11T08:15:03" },
  "answer": "...", "answeredAt": "2026-10-11T10:20:44", "answeredByEmail": "admin@...",
  "attachments": [{ "id": "9d2e...", "fileName": "사업자등록증.pdf", "sizeBytes": 482113 }] }
```

- `adminNotice` 는 알림 이력(reference_type=Inquiry)에서 센다. 보낸 적이 없으면 total 0.
- 비로그인 문의는 `memberId`, `memberCompanyName` 이 null. 미답변이면 답변 세 칸이 null.
- `attachments` 는 붙은 파일을 올린 순서대로 준다. 없으면 빈 배열(CR-202).

**GET /admin/inquiries/{id}/attachments/{attachmentId} 응답 (CR-202)**

- 200, `application/octet-stream`, `Content-Disposition: attachment; filename*=UTF-8''<파일 이름>`, `X-Content-Type-Options: nosniff`, `Content-Length`.
- 그 문의에 붙은 파일이 아니거나 저장 파일이 없으면 404 INQUIRY_ATTACHMENT_NOT_FOUND.

**POST /admin/inquiries/{id}/answer 요청 / 응답(200)**

```json
{ "answer": "..." }
```

응답은 상세와 같은 모양(답변완료로 바뀐 뒤).

**오류**

| 상황 | 상태 | `error` |
|------|------|---------|
| 칸 검사 실패(필수 빠짐, 길이 넘침, 이메일 형식) | 400 | (Spring 검사 오류) |
| 없거나 사용하지 않는 유형 코드 | 400 | INQUIRY_TYPE_INVALID |
| 없는 문의 | 404 | INQUIRY_NOT_FOUND |
| 답변완료 문의에 다시 답변 | 409 | INQUIRY_ALREADY_ANSWERED |
| 답변 본문이 비었거나 5000자 넘음 | 400 | (Spring 검사 오류) |
| 고객 답변 메일 발송 실패 | 502 | INQUIRY_ANSWER_MAIL_FAILED (상태는 미답변 그대로) |
| 로그인하지 않고 파일을 붙임 (CR-202) | 400 | INQUIRY_ATTACHMENT_LOGIN_REQUIRED |
| 파일 수가 상한을 넘음 (CR-202) | 400 | INQUIRY_ATTACHMENT_TOO_MANY |
| 파일 하나가 파일당 상한을 넘음 (CR-202) | 400 | INQUIRY_ATTACHMENT_TOO_LARGE |
| 받지 않는 확장자 (CR-202) | 400 | INQUIRY_ATTACHMENT_BLOCKED |
| 빈 파일 (CR-202) | 400 | INQUIRY_ATTACHMENT_EMPTY |
| 파일 이름이 없거나 지우고 나니 빔 (CR-202) | 400 | INQUIRY_ATTACHMENT_NAME_INVALID |
| 서버가 받는 한 파일 상한(50MB)이나 한 요청 상한(100MB)을 넘음 (CR-202) | 413 | (서버가 요청을 읽기 전에 거부) |
| 붙은 파일이 아니거나 저장 파일이 없음 (CR-202) | 404 | INQUIRY_ATTACHMENT_NOT_FOUND |

오류 본문은 `{ "error": "<코드>", "message": "<설명>" }` (CR-131 이메일 중복과 같은 모양).

---

## P. 성공 제안서 패턴 — Admin (RFP Pattern) — CR-013

### P-1. 성공 제안서 등록/조회

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| GET | /admin/rfp-samples | 등록 목록 (페이징, 메타 + 파일수) | 🔒 ADMIN | BID-RFP-001 |
| POST | /admin/rfp-samples | 성공 제안서 메타 등록 | 🔒 ADMIN | BID-RFP-001 |
| GET | /admin/rfp-samples/{id} | 상세 (메타 + 원본 파일들) | 🔒 ADMIN | BID-RFP-001 |
| POST | /admin/rfp-samples/{id}/files | 원본 파일 업로드 (multipart, 로컬 저장). isPws 쿼리로 PWS 구분 | 🔒 ADMIN | BID-RFP-001 |
| DELETE | /admin/rfp-samples/{id} | 등록 삭제 (파일 CASCADE) | 🔒 ADMIN | BID-RFP-001 |
| DELETE | /admin/rfp-samples/{id}/files/{fileId} | 파일 삭제 | 🔒 ADMIN | BID-RFP-001 |

> 🔄 **CR-013-R**: 슬롯 자동추정 제거. 원본은 통째 보관(파일명=섹션 태그).

**POST /admin/rfp-samples 요청 본문**:
```json
{
  "opportunityNo": "W90VN725RA012",
  "industryType": "GROUND_MAINTENANCE",
  "outcome": "WON",
  "company": "녹화창조", "agency": "군산 AB",
  "awardAmount": 3800000000, "fiscalYear": 2025
}
```

### ~~P-2. 슬롯 배치~~ — **CR-013-R 폐기**

> ❌ **폐기됨 (2026-05-29, CR-013-R).** `/admin/rfp-samples/{id}/slots/*` (getSlots/assign/unassign) 엔드포인트 전부 제거. 원본을 슬롯에 배치하지 않고 통째 보관.

### P-3. 패턴 추출/가이드 — **CR-013-R (공고유형 단위)**

| 메서드 | 경로 | 설명 | 인증 | 기능 ID |
|--------|------|------|------|---------|
| POST | /admin/pattern-guides/{industryType}/extract | 공고유형 단위 패턴 추출 트리거 | 🔒 ADMIN | BID-RFP-003 |
| GET | /admin/pattern-guides | 전체 유형 가이드 목록 (status/source/sampleCount) | 🔒 ADMIN | BID-RFP-004 |
| GET | /admin/pattern-guides/{industryType} | 가이드 상세 (guideJson + markdown) | 🔒 ADMIN | BID-RFP-004 |
| PUT | /admin/pattern-guides/{industryType} | 수동 편집 → source=HUMAN_EDITED (자동추출 보호) | 🔒 ADMIN | BID-RFP-004 |

> 🔄 **CR-013-R**: 경로 키 `{slotCode}` → `{industryType}`. `POST .../extract`: 해당 유형 성공 제안서 1건 미만이면 400. 비동기 시작 → status=EXTRACTING 반환.
> Aimbase가 `save_pattern_guide` MCP 콜백으로 결과 저장.

---

## MCP 서버 (Aimbase 연동) — Sprint 5, CR-002 갱신

### 엔드포인트

| 메서드 | 경로 | 설명 | 비고 |
|--------|------|------|------|
| POST | /mcp | JSON-RPC 2.0 (HTTP 전송) | 기존. 직접 호출용 |
| GET | /mcp/sse | SSE 스트림 연결 | **CR-002 신규**. Aimbase 연결용 |
| POST | /mcp/message?sessionId={id} | SSE 세션 메시지 수신 | **CR-002 신규**. SSE 응답 반환 |
| GET | /mcp/opportunity-attachments/{id}/download | 공고 첨부 원본 내려받기 | CR-019. Aimbase download_file 용 |
| GET | /mcp/rfp-files/{id}/download | 성공 제안서 원본 내려받기 | CR-013. Aimbase parse_document 용 |
| GET | /mcp/document-readings/{readingId}/download | 고객 서류를 읽는 꼴로 내려받기 | CR-169. Aimbase download_file 용. 같은 해시의 서류 가운데 하나의 파일을 읽는 꼴로 준다: PDF 와 TXT, CSV, MD, HWP, HWPX 는 원본, 그림은 한 쪽 PDF(`application/pdf`), DOCX, XLSX, PPTX 는 글자만 뽑은 UTF-8 텍스트(`text/plain`). read_as `NONE` 이거나 파일이 없으면 404 |

> SSE 전송: Aimbase가 `GET /mcp/sse`로 연결 → `endpoint` 이벤트로 메시지 URL 수신 → `POST /mcp/message`로 JSON-RPC 메시지 전송 → SSE `message` 이벤트로 응답 수신

### 열쇠 확인 (CR-144, BIZ-061)

| 경로 | 받는 조건 | 막을 때 |
|------|----------|--------|
| POST /mcp, GET /mcp/sse, POST /mcp/message | `X-API-Key` 머리글이 서버 열쇠와 같다 | 401, 본문 없음. 도구를 부르지 않는다 |
| GET /mcp/opportunity-attachments/{id}/download, GET /mcp/rfp-files/{id}/download, GET /mcp/document-readings/{readingId}/download(CR-169) | 위 머리글, 또는 주소의 `exp`, `sig` 가 그 경로의 서명과 맞고 기한 안이다 | 401, 본문 없음 |

- 서버 열쇠는 환경변수 `MCP_API_KEY`(설정 `app.mcp.api-key`)다. 비어 있으면 /mcp 요청을 모두 401 로 막고(열어 두지 않는다) 기동할 때 경고를 남긴다.
- 서명 주소는 이 플랫폼이 만든다. `{SELF_BASE_URL}/mcp/opportunity-attachments/{id}/download?exp={만료 시각, 초}&sig={서명}` 꼴이다. 서명은 서버 열쇠로 만든 HMAC-SHA256(경로와 만료 시각)을 base64url 로 적은 것이다.
- 기한은 설정 `app.mcp.download-url-ttl`(환경변수 `MCP_DOWNLOAD_URL_TTL`, 처음 값 1시간)이다. 이 플랫폼이 Aimbase 실행을 기다리는 한도(30분)보다 길게 둔다.
- 서명 주소를 주는 곳은 공고 분석 워크플로우 입력의 `attachmentFiles[].downloadUrl` 과 `get_reference_samples` 의 `files[].downloadUrl` 이다. CR-169: 고객 서류 읽기 워크플로우 입력의 `files[].downloadUrl` 을 더한다.
- Aimbase 등록 bidding-agency-mcp 의 config 에 `headers: {"X-API-Key": 열쇠}` 를 싣는다. Aimbase 가 등록 머리글을 SSE 연결, 메시지 보내기, Streamable 요청에 모두 싣는다(Aimbase 쪽 CR).
- 401 은 보안 설정의 인증 실패처럼 상태만 준다. 막을 때 방법, 경로, 보낸 곳만 남기고 열쇠와 서명 값은 남기지 않는다.

### JSON-RPC 메서드

| 메서드 | 설명 |
|--------|------|
| initialize | MCP 서버 초기화 + 서버 정보 반환 |
| tools/list | 사용 가능한 Tool 목록 반환 |
| tools/call | 특정 Tool 실행 |

### MCP Tool 목록

| Tool 이름 | 설명 | 주요 입력 | 기능 ID |
|-----------|------|----------|---------|
| get_opportunity | 공고 상세 조회 | opportunityId | BID-MCP-002 |
| search_opportunities | 키워드로 공고 검색 | keyword, limit | BID-MCP-002 |
| get_opportunity_requirements | 공고 요구사항 목록 | opportunityId | BID-MCP-002 |
| get_bid_request | 입찰 요청 상세 + 문서 목록 | bidRequestId | BID-MCP-004 |
| save_document_version | AI 생성 문서 저장 | bidRequestId, documentType, contentJson | BID-MCP-003 |
| get_document_template | 문서 템플릿 조회 | documentType | BID-MCP-003 |
| transition_bid_state | 입찰 상태 전이 | bidRequestId, targetState | BID-MCP-004 |
| get_opportunity_analysis | 공고 사전 분석 결과 조회 (CR-003) | opportunityId | BID-MCP-002 |
| save_opportunity_analysis | 공고 사전 분석 결과 저장 (CR-003). CR-159: complianceMatrix(줄, 질의 후보), factorTree 를 더 받아 공고문에 담고 요구 항목의 매트릭스 줄을 맞춘다 CR-180: factorTree 의 factors[] 마다 documentType(TECHNICAL_PROPOSAL, PAST_PERFORMANCE, PRICING_SUMMARY)과 맨 위 coverLetterRequired 를 받아 그대로 담는다. 모르는 문서 종류도 저장은 하고 경고를 남기며, 그 항목은 구성의 첫 평가받는 문서가 받는다(BIZ-096) CR-189: priceItems{items[{clin, description, quantity, unit, period, sourceRef}]} 를 받아 가격 항목 칸에 담는다. 보내지 않으면 앞 값을 둔다(BIZ-100) | opportunityId, summary, documentFormats, requiredDocuments, llmPromptPreset, complianceMatrix, factorTree, priceItems | BID-MCP-002 |
| get_past_submissions | 과거 제출 이력 조회 (CR-003) | memberId, limit | BID-MCP-002 |
| get_reference_samples | 공고유형 매칭 성공 제안서 원본 파일 메타+다운로드URL 조회 (CR-013-R) | industryType | BID-RFP-003 |
| save_pattern_guide | 공고유형별 패턴 가이드 저장 — Aimbase 콜백 (CR-013-R) | industryType, guide{골격/체크리스트/금기} | BID-RFP-003 |
| get_proposal_design_input | 제안서 설계 입력 (CR-028). 공고 본문, 공고문 요약, 요구서류, factorTree. CR-159: complianceMatrix(reqId, level, text, verb, fulfillmentParty, factorId, factorTitle) 를 더 준다. CR-169: clientDocuments[{readingId, fileName, origin, category, fulfills[{requirementTitle, reqId}], status, factCount, facts[{category, key, value}]}] 를 더 준다. 읽음이 아닌 후보도 상태와 함께 주고, facts 의 value 는 300자까지. CR-178: evaluatedDocument(평가받는 문서면 true)를 더 주고, false 면 factorTree, priceItems 는 null, complianceMatrix 는 빈 배열이다(BIZ-095) CR-180: factorTree 는 그 문서가 받는 평가 항목만, complianceMatrix 는 그 문서가 받는 줄만 준다(구성의 첫 평가받는 문서는 평가 항목이 없거나 문서 종류를 모르는 줄까지). priceItems 는 가격 요약이 구성에 있으면 가격 요약에만, 없으면 구성의 첫 평가받는 문서에만 준다(BIZ-096) CR-189: company{companyName, businessRegistrationNumber, address, uei, cageCode, contactPerson, phone, email}(회원 정보의 회사 칸)를 더 준다. 정부 양식 문서(GOVERNMENT_FORMS)면 formRequirements[{reqId, title, text, translation, clause, sourceRef}](맡는 쪽 SYSTEM_FORM 인 요구 서류와 매트릭스 줄 전부, reqId 는 매트릭스 줄만)를 더 주고, 다른 문서는 빈 배열이다(BIZ-102) CR-171: winStrategy{method, hotButtons, winningTheme, whyUs, delivery, gateEvidence, conditionResolutions}(입찰 건의 승인된 지금 수주 전략, 없으면 null)를 더 준다(BIZ-121) CR-172: instruction(지금 기획 회차의 다시 기획 지시, 없으면 null)을 더 준다(BIZ-130) CR-173: formRequirements 줄마다 sourceFile, page(그 요구가 있는 공고 파일과 쪽, 없으면 null)를 더 준다. 목차 설계가 formSource 로 옮긴다(BIZ-133) CR-173 4회차: noticeFacts(get_section_context 와 같은 꼴, 공고 분석 사실 전부)를 더 준다. 목차 설계가 문서 서식의 값과 근거 사실 이름을 여기서 찾는다(BIZ-152) | documentId | BID-DOC-001, BID-DOC-005, BID-DOC-011 |
| save_proposal_structure | 제안서 장과 절 트리 저장 (CR-028). CR-159: 절의 requirementRefs 는 매트릭스의 REQ ID 만 받고, 없는 ID 가 있으면 전체 거부하며 그 ID 들을 준다. 응답에 unassignedReqIds(어느 절에도 없는 대상 REQ ID)를 더한다. 매트릭스 줄이 없는 공고는 검사하지 않는다(BIZ-076). CR-169: 절의 sourceReadingIds 는 그 건 후보 가운데 읽음인 readingId 만 받고, 아닌 id 가 있으면 전체 거부하며 unknownReadingIds 로 준다. 응답에 unusedReadingIds(어느 절에도 걸리지 않은 읽음 서류)를 더한다(BIZ-088). CR-178: 평가받지 않는 문서의 절에 requirementRefs 가 하나라도 있으면 전체 거부한다. 그 문서의 unassignedReqIds 는 빈 배열이다(BIZ-095) CR-180: 매트릭스에 있어도 그 문서가 받지 않는 REQ ID 가 있으면 전체 거부하고 그 ID 들을 준다. unassignedReqIds 는 그 문서가 받는 대상 줄로만 센다(BIZ-096) CR-172: 절마다 outline{evaluationItem, hotButtonIds[], proposalStrategy, deliveryStrategy, topicDraft, pages}(선택)를 받아 목차 전략표 줄로 저장한다. hotButtonIds 가 승인된 수주 전략에 없거나 pages 가 1 미만이면 전체 거부한다. unassignedReqIds 를 그 문서가 담당하는 매트릭스 줄 전부(수준과 이행 주체 무관)로 넓히고 unassignedHotButtonIds 를 더한다(BIZ-126). 입찰 건의 지금 기획 회차가 기획 중이 아니면 거부한다(BIZ-125) CR-173: 정부 양식 문서의 절은 formSource{sourceFile, pageFrom, pageTo}(선택)와 requirementRefs 를 받는다. requirementRefs 는 맡는 쪽이 SYSTEM_FORM 인 매트릭스 줄의 REQ ID 만 받고 아니면 전체 거부한다(BIZ-095 의 예외). 서버가 formSource 의 쪽 글을 뽑아 양식 원문으로 저장하고, 어긋나면(공고 첨부에 없는 파일, 쪽 범위, 20쪽 넘음, 뽑은 글 없음) 그 절은 양식 원문 없이 저장하고 응답 formSourceErrors[{title, reason}] 로 준다. 정부 양식 문서의 unassignedReqIds 는 어느 절에도 걸리지 않은 SYSTEM_FORM 줄이다. 응답 sections[] 마다 formSource(양식 원문이 저장됐으면 true)를 더한다. 평가받는 문서의 절에 온 formSource 는 버린다(BIZ-102, 133) CR-173 4회차: submissionFormat{pageSize, marginsInch{top, bottom, left, right}, bodyFont, bodyFontPt, tableFontMinPt, lineSpacing, pageLimit, pageLimitExcludes[], titlePageRequired, sources{칸 이름: 공고 사실 key}}(선택)를 받아 검사를 지난 값만 문서에 저장한다. 어긋난 값은 그 값만 버리고 응답 formatErrors[{field, value, reason}](reason 은 OUT_OF_RANGE 허용 범위 밖, NOT_ALLOWED 받지 않는 값, NO_SOURCE 근거 사실 이름 없음, UNKNOWN_FACT 공고 사실에 없는 이름, NOT_IN_FACT 사실 글에 없는 값, NO_PAGE_LIMIT 쪽수 제한 없이 온 빼는 것)로 준다. 목차 저장 전체는 거부하지 않는다. 응답에 submissionFormat(저장한 값, 버리거나 빈 값은 null)을 더한다(BIZ-152) | documentId, chapters[{factorLabel, factorTitle, sourceSection, sections[{subfactorLabel, title, scope, requirementRefs, minWords, sourceReadingIds, outline, formSource}]}], submissionFormat | BID-DOC-001, BID-DOC-005, BID-DOC-011 |
| get_section_context | 절 작성 입력 (CR-028). 절 범위, requirementRefs, 참조 샘플. CR-159: requirements[{reqId, text, translation, verb, level, factorId, factorTitle}] 를 더 준다. CR-169: sourceDocuments[{readingId, fileName, category, facts[{category, key, value, page, anchor, confidence, readMode}]}] 를 더 준다. 읽음인 근거 서류만 준다 CR-189: documentType, noticeFacts[{key, value, sourceFile, anchor, page, confidence}](설계가 보는 공고문의 공고 분석 사실 전부, 없으면 빈 배열), priceItems(그 절의 문서가 가격 항목을 받는 문서일 때만, 아니면 null), company(get_proposal_design_input 과 같은 꼴)를 더 준다(BIZ-101) CR-172: outline(목차 전략표 줄)과 plan(섹션 기획서)을 더 주고(없으면 null), requirements 줄마다 answerForm(섹션 기획서의 답의 형태, 섹션 기획서가 없으면 기본값)을 붙인다(BIZ-127, 131). CR-172 후속(11/11): requirements 줄마다 clause, sourceFile, page(그 요구가 나온 공고 원문의 조항, 파일, 쪽, 없으면 null)를 붙인다. 같은 줄을 쓰는 get_section_plan_input, get_section_verify_input 도 같다 CR-173: formSource{sourceFile, pageFrom, pageTo, text}(양식 원문, 없으면 null)를 더 준다(BIZ-132) CR-174: fixNotes(고칠 것, 그 절의 fix_notes_json 그대로, 없으면 null)를 더 준다(BIZ-146) CR-210 4차: clientDocuments(이 입찰의 다른 읽은 고객 서류 [{readingId, fileName, category, facts[{category, key, value, page}]}], 그 절의 근거 서류와 읽지 않은 서류는 빼고 없으면 빈 목록)를 더 준다(BIZ-089) | sectionId | BID-DOC-001, BID-DOC-005, BID-DOC-011, BID-DOC-012 |
| save_form_fills | 양식 채움 저장 (CR-173). 양식 원문이 있는 절만 받는다. 채움 검사 일곱(BIZ-135: 자리, 출처 값, 서명, 고객 칸 사유, 빈 목록, 한글, 겹침)을 하고 하나라도 걸리면 저장하지 않고 status REJECTED 와 reasons[] 를 준다. 통과하면 form_fills_json 에 저장하고 양식 원문에 채움을 넣은 본문 블록으로 절 본문을 바꾸고 절을 작성 끝(DRAFTED)으로 둔다. 검사 결과는 통과와 탈락 모두 절 검증 기록(RULE, 탈락이면 사유)으로 남긴다. 응답은 status(SAVED, REJECTED), reasons[], filled(채운 자리 수), clientRequired(고객이 정할 칸 수) | sectionId, fills[{anchor, kind, value, source, sourceKey, readingId, reason}] | BID-DOC-001 |
| get_section_plan_input | 절 기획 입력 (CR-172). documentType, 장과 절(장 라벨과 제목, 절 라벨, 제목, scope, minWords, outline), 절마다 requirements(get_section_context 와 같은 꼴)와 줄마다 answerFormDefault, sourceDocuments(get_section_context 와 같은 꼴), winStrategy(get_proposal_design_input 과 같은 꼴), 같은 문서에서 앞서 저장한 섹션 기획서의 sectionStrategy 와 topic, instruction, company, noticeSummary. sectionIds 는 그 문서의 절만 받고 아니면 거부한다 | documentId, sectionIds[] | BID-DOC-011 |
| save_section_plans | 섹션 기획서 저장 (CR-172). 절마다 저장 검사(BIZ-128)를 하고 통과한 절만 plan_json, planned_at 에 저장한다. 입찰 건의 지금 기획 회차가 기획 중이 아니면 전부 거부한다. 단 작성 중이고 근거 서류나 붙일 서류 가운데 지금 읽음 서류에 없는 것이 있는 절은 받는다(CR-233, BIZ-178). 저장하면 그 절의 근거 서류에서 지금 읽음 서류에 없는 것을 빼고 execution.readingIds 를 추가한다. 응답은 saved[sectionId], rejected[{sectionId, reasons[]}], remaining[sectionId](그 문서에서 아직 섹션 기획서가 없는 절) | documentId, plans[{sectionId, plan}] | BID-DOC-011 |
| save_section_blocks | 절 블록 저장 (CR-028). CR-159 변경 없음. CR-173: 양식 원문이 있는 절은 받지 않고 save_form_fills 로 저장하라는 오류를 준다(BIZ-132) | sectionId, blocks | BID-DOC-001 |
| get_form_pages | 공고 첨부 쪽 글 읽기 (CR-173). 문서의 공고 첨부(내려받기 성공분) 하나의 쪽 범위를 iText 로 뽑아 sourceFile, totalPages, pages[{page, text}] 를 준다. 읽기만 한다. 파일과 쪽 범위 검사는 save_proposal_structure 의 formSource 와 같고(1 이상, pageFrom 이하 pageTo, 파일 쪽수 이하, 20쪽 이하) 어긋나면 error 에 사유를 준다. 목차 설계가 양식 전문의 시작과 끝 쪽을 정하는 데 쓴다(BIZ-133) | documentId, sourceFile, pageFrom, pageTo | BID-DOC-001 |
| get_document_pages | 고객 서류 쪽 글 읽기 (CR-173 2회차). sectionId, readingId, pageFrom, pageTo 를 받아 그 절의 근거 서류 하나의 쪽 범위를 준다. 응답 fileName, totalPages, pages[{page, text, facts[]}]. text 는 그 쪽의 글 층(스캔 쪽은 빈 글), facts 는 서류 읽기가 그 쪽에서 뽑은 사실이다. 읽기만 한다. 한 번에 app.proposal.form-source.max-pages(20)쪽까지. 근거 서류가 아님, 쪽으로 읽을 수 없는 꼴, 쪽 범위, 쪽수 초과, 파일 없음은 error 로 준다(BIZ-136) | sectionId, readingId, pageFrom, pageTo | BID-DOC-001 |
| get_section_verify_input | 절 검증 입력 (CR-031). CR-159: requirements(get_section_context 와 같은 꼴)를 더 준다. CR-169: sourceDocuments(get_section_context 와 같은 꼴)를 더 준다(BIZ-089) CR-189: documentType, noticeFacts, priceItems, company(get_section_context 와 같은 꼴)를 더 준다(BIZ-101) CR-172: requirements 줄마다 answerForm(get_section_context 와 같은 값)을 붙인다. NOT_ANSWERED 줄의 requirementChecks 는 충족 매핑에 남기지 않는다(BIZ-131) CR-210 4차: clientDocuments(이 입찰의 다른 읽은 고객 서류 [{readingId, fileName, category, facts[{category, key, value, page}]}], 그 절의 근거 서류와 읽지 않은 서류는 빼고 없으면 빈 목록)를 더 준다(BIZ-089) | sectionId | BID-DOC-001, BID-DOC-005, BID-DOC-011 |
| save_client_document_facts | 고객 서류 읽기 결과 저장 (CR-169). results 줄의 sourceFile 을 targets 의 targetPath 와 맞춰 readingId 별로 사실을 저장하고 읽음으로 바꾼다. 사실이 0개여도 읽음이다. targets 에 없는 경로와 그 건 후보가 아닌 readingId 는 버리고 응답의 ignored 로 준다. 저장한 수와 버린 수를 돌려준다 | bidRequestId, targets[{readingId, targetPath}], results(extract_facts 의 structured_data 배열) | BID-DOC-004 |
| get_bid_analysis_input | 입찰 분석 입력 (CR-170). step 마다 필요한 것만 제공한다. REPORT: 공고 메타(공고번호, 종류, 기관, NAICS, PSC, 게시일, 마감일), 공고 분석(get_proposal_design_input 과 같은 꼴), 같은 공고번호의 다른 공고, 같은 기관 최근 공고 20건(제목, 종류, 공고번호, 게시일, NAICS, 낙찰사), 고객 회사 칸, 고객 서류 사실(분류별, 값 300자까지), 참가 자격 답. CAPTURE_PLAN: 공고 메타, 공고 분석 요약과 평가 항목 구조, 고객 회사 칸, 고객 서류 사실, 그 회차의 종합 분석 리포트, 앞 단계가 올린 확인 필요(priorQuestions, 대상과 질문). DECISION: 공고 메타, 그 회차의 종합 분석 리포트(자격, 경쟁사, BCC, 공정성, 발주 이력)와 캡처플랜, 고객 회사 칸, 매트릭스 줄 수와 고객 제출 줄, 정책 가중치, 앞 단계가 올린 확인 필요(CR-179). 단계마다 확인 필요를 따로 올려 같은 질문이 겹치므로 뒤 단계는 이것을 보고 새 것만 올린다 | bidRequestId, analysisId, step | BID-DOC-006 |
| search_award_history | 낙찰 이력 찾기 (CR-170). 읽기만. federal_contracts 와 낙찰 공고를 같이 찾아 줄마다 source `FEDERAL_CONTRACT`, `SAM_AWARD_NOTICE` 를 단다. 줄: 계약번호나 공고번호, 제목이나 설명, 수주사 이름과 UEI, 금액, 시작일과 끝날, NAICS, PSC, 계약 부서, 계약 구분. 원본 JSON 은 제공하지 않는다. limit 은 50 까지(초기값 20). 조건이 하나도 없으면 거부한다 | naicsCodes[], pscCodes[], recipientName, keyword, solicitationNumber, fromDate, toDate, limit | BID-DOC-006 |
| save_bid_analysis | 입찰 분석 저장 (CR-170). 그 회차가 RUNNING 일 때만 저장한다. part 는 REPORT, CAPTURE_PLAN, DECISION 순서이고 앞 단계가 없으면 거부한다. 본문 꼴이 틀리면 틀린 곳의 경로를 응답하고 거부한다. questions 는 앞 단계 것 뒤에 이어 붙인다. DECISION 이면 Pwin, 판정, 강점과 약점, 핵심이슈 순위를 계산하고 DONE 으로 바꾼다(BIZ-091). 응답은 저장한 것과 계산 값이다 | bidRequestId, analysisId, part, body, questions | BID-DOC-006 |
| get_win_strategy_input | 수주 전략 입력 (CR-171). EVALUATION: 공고 메타, 평가 항목 트리, 평가에 관한 공고 사실(사실 이름에 평가, 낙찰, evaluation, award, basis 가 포함된 것. 보완 회차면 공고 사실 전부와 공고 원문 본문), 공고 분석 요약, 매트릭스 줄 요약. STRATEGY: 공고 메타, evaluation{method, choice, effective, factors, conflicts}, 그 회차가 기댄 입찰 분석의 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정, goConditions, 고객 회사 칸, 고객 서류 사실(분류별, 값 300자까지), 참가 자격 답, 매트릭스 줄 요약, 다시 쓰기 지시, 앞 단계 확인 필요, conditionConfirmations[{condition, note}](그 회차의 입력 결정에 묶이고 회차 시작 전에 기록한 고객 확인, CR-171 후속) | bidRequestId, strategyId, step | BID-DOC-010 |
| save_win_strategy | 수주 전략 저장 (CR-171). 그 회차가 RUNNING 일 때만 저장한다. part 는 EVALUATION, STRATEGY 순서이고 앞 단계가 없으면 거부한다. 본문 꼴이 틀리면 틀린 곳의 경로를 응답하고 거부한다. EVALUATION 이면 평가 방식을 계산해 저장하고(BIZ-118) 응답에 준다. STRATEGY 는 method 가 전략서가 따르는 평가 방식과 같아야 하고, 평가 방식별 필수 칸, conditionResolutions 의 조건이 goConditions 와 글자 그대로 같은지, hotButtons 의 reqIds 가 매트릭스에 있는지, conditionConfirmations 에 있는 조건의 해소 줄이 RESOLVED 이고 needsCustomer false 인지(BIZ-124) 본다. 저장하면 DONE 으로 바꾼다. questions 는 앞 단계 것 뒤에 이어 붙인다 | bidRequestId, strategyId, part, body, questions | BID-DOC-010 |
| get_notice_verify_input | 공고문 검증 입력 (CR-031). CR-159 변경 없음 | noticeId | BID-OPP-006 |
| save_verification_result | 검증 결과 저장 (CR-031). CR-159: 제안서 절이면 requirementChecks[{reqId, answered, evidenceQuote, reason}] 를 더 받아 충족 매핑을 채운다(BIZ-077) | targetType, targetId, verdict, attempt, hallucinations, missingFromSource, wordCount, requirementChecks | BID-COMP-001 |
| get_review_context | 전체 리뷰 입력 (CR-174). 회차가 리뷰 중일 때만 준다. evaluationMethod, company(get_proposal_design_input 과 같은 꼴), noticeFacts(get_section_context 와 같은 꼴), documents[{documentId, documentType, sections[{sectionId, label, title, formSection, status, blockCount, charCount}]}], lines[{reqId, text, sectionIds[], status}](요구 줄마다 그 요구를 맡은 절과 제출 검사 줄 상태). 읽기만 한다 | reviewId | BID-DOC-012 |
| get_review_section | 전체 리뷰 절 읽기 (CR-174). 회차가 리뷰 중이 아니거나 절이 그 회차 입찰 건의 것이 아니면 error 를 준다. 응답 sectionId, documentType, title, formSection, blocks[{blockId, blockType, text}], requirements[{reqId, text, verb, answerForm}]. 읽기만 한다 | reviewId, sectionId | BID-DOC-012 |
| save_review_findings | 리뷰 지적 저장 (CR-174). 여러 번 부를 수 있고 받은 지적을 쌓는다. 지적마다 저장 대조(BIZ-145)를 하고 통과한 것만 저장한다. 회차가 리뷰 중이 아니면 전부 거부한다. 빈 목록도 받는다(지적 0개). 응답 saved(수), rejected[{index, reasons[]}]  CR-212: reviewer(CLAUDE, GPT)를 받는다. reviewer 가 없거나 그 검토관의 실행이 돌고 있지 않으면 전부 거부한다. 처음 부르면 그 실행의 saved_at 을 남긴다 | reviewId, reviewer, findings[{type, critical, locations[{sectionId, blockId, quote}], problem, fixDirection, basis}] | BID-DOC-012 |
| get_judge_issues | 심사 입력 (CR-212). 그 심사위원 차수나 판정관의 실행이 돌고 있을 때만 준다. 맡은 판정할 지적마다 issueId, orderNo, kind, findings[{findingId, reviewer, type, critical, locations[{sectionId, blockId, quote}], problem, fixDirection, basis}], blocks[{sectionId, blockId, text}](자리 블록 글), lines[{reqId, text}](자리 절이 맡은 요구 줄)를 준다. 토론은 넷의 1차 판정을, 다시 판정은 넷의 1차 판정과 토론을, 판정관은 세 차수 전부를 judgments[{judge, roundNo, verdict, reason, quotes[], willChange}] 로 더하고, 판정관에는 criteria[{no, text}](여섯 기준)를 더한다. 읽기만 한다 | reviewId, judge(C1, C2, G1, G2, ARBITER), roundNo(심사위원만) | BID-DOC-012 |
| save_judgments | 심사 판정 저장 (CR-212). 그 심사위원 차수의 실행이 돌고 있지 않으면 전부 거부한다. 여러 번 부를 수 있고 같은 지적은 마지막 저장이 남는다. 판정마다 맡은 지적인지, 1차와 다시 판정은 verdict(VALID, NOT_VALID, UNSURE)가 있는지, 토론은 verdict 가 없고 willChange 가 있는지, VALID 와 NOT_VALID 는 quotes 가 하나 이상이고 인용이 그 블록 글에 그대로 있는지(BIZ-145 와 같은 대조, 블록은 그 입찰 건 절의 것) 보고 통과한 것만 저장한다. 다시 판정은 1차와 다르면 changed 를 남긴다. 빈 목록도 받는다. 응답 saved, rejected[{index, reasons[]}] | reviewId, judge, roundNo, judgments[{issueId, verdict, reason, quotes[{sectionId, blockId, quote}], willChange}] | BID-DOC-012 |
| save_arbitration | 판정 저장 (CR-212). 판정관 실행이 돌고 있지 않으면 전부 거부한다. 판정마다 판정관이 맡은 지적인지, criteria 가 no 1 ~ 6 을 하나씩 갖는지, VALID 와 NEEDS_DECISION 은 type, critical, 그 판정할 지적에 들어 있는 리뷰 지적의 selectedFindingIds 가 하나 이상인지, NOT_VALID 는 셋이 없는지 보고 통과한 것만 저장한다. 같은 지적은 마지막 저장이 남는다. 응답 saved, rejected[{index, reasons[]}] | reviewId, verdicts[{issueId, verdict, criteria[{no, passed, note}], reason, type, critical, selectedFindingIds[]}] | BID-DOC-012 |

> CR-141: save_requirements(LLM 추출 요구사항 저장)를 걷어냈다. 요구 항목은 공고 분석에서 채운다(BIZ-045).
> CR-159: get_opportunity_requirements 는 제출 서류 줄만 준다(BIZ-075). get_proposal_design_input 부터 save_verification_result 까지 일곱은 CR-028, CR-031 에서 들어왔으나 이 표에 빠져 있던 것을 옮겨 적었다.
> 모든 MCP Tool은 무상태(BIZ-013). 각 호출은 독립적으로 처리.
> requestId를 멱등 키로 사용.

### Aimbase 워크플로우 호출 (CR-002 신규, BID-MCP-005)

플랫폼 → Aimbase 방향 호출. `LLMPlatformClient`가 담당.

| 용도 | Aimbase API | 메서드 | 비고 |
|------|-------------|--------|------|
| 워크플로우 실행 | `/api/v1/workflows/{id}/run` | POST | 비동기 시작 |
| 실행 결과 폴링 | `/api/v1/workflows/{id}/runs/{runId}` | GET | 5초 간격, 최대 360회(설정 app.aimbase.polling, 상용 720회) |

**인증**: `X-API-Key: plat-20cf57fbc623424584eeda2e355cbb43`

**설정 프로퍼티**:
```yaml
app.aimbase:
  base-url: ${AIMBASE_URL:http://59.8.160.12:8280}
  api-key: ${AIMBASE_API_KEY:plat-...}
  polling.interval-ms: 3000
  polling.max-attempts: 60
  workflows:
    document-generation: bid-document-generation
    opportunity-analysis: ${AIMBASE_WF_OPP_ANALYSIS:...}
    slot-pattern-extraction: ${AIMBASE_WF_SLOT_PATTERN:placeholder-slot-pattern-workflow-id}  # CR-013
    client-document-read: ${AIMBASE_WF_CLIENT_DOCUMENT_READ:client-document-read}  # CR-169
    bid-analysis: ${AIMBASE_WF_BID_ANALYSIS:bid-analysis}  # CR-170
    win-strategy: ${AIMBASE_WF_WIN_STRATEGY:win-strategy}  # CR-171
    proposal-section-plan: ${AIMBASE_WF_PROPOSAL_SECTION_PLAN:proposal-section-plan}  # CR-172
```

**고객 서류 읽기 워크플로우 입력 (CR-169)**: `{bidRequestId, files[{readingId, fileName, downloadUrl, workspacePath}], hwpFiles[{readingId, workspacePath, convertedPath}], targets[{readingId, targetPath}]}`. workspacePath 는 `docs/{readingId}.{확장자}`(그림은 `.pdf`, DOCX, XLSX, PPTX, TXT, CSV, MD 는 `.txt`, HWP 는 원래 확장자), HWP 의 targetPath 는 convertedPath(`docs/{readingId}.txt`), 나머지는 workspacePath 다. 읽을 수 없는 형식은 넣지 않는다. 실행이 끝나면 서버가 targets 가운데 아직 읽는 중인 줄을 읽지 못함으로 바꾼다.

**입찰 분석 워크플로우 입력 (CR-170)**: `{bidRequestId, analysisId}`. 단계 report, capture_plan, decision 이 차례로 get_bid_analysis_input 과 save_bid_analysis 를 부른다(AGENT_CALL, 연결 cli-runner-bidding-tools-001, 스킬 sam-proposal). 정의는 `docs/workflows/bid-analysis.steps.json`.

**수주 전략 워크플로우 입력 (CR-171)**: `{bidRequestId, strategyId}`. 단계 evaluation, strategy 가 차례로 get_win_strategy_input 과 save_win_strategy 를 부른다(AGENT_CALL, 연결 cli-runner-bidding-tools-001, 스킬 sam-proposal 의 00, 01, 03). 정의는 `docs/workflows/win-strategy.steps.json`. 실행이 끝나도 회차가 RUNNING 이면 서버가 FAILED 로 바꾼다.

**절 기획 워크플로우 입력 (CR-172)**: `{documentId, bidRequestId, sectionIds[]}`. sectionIds 는 장 순서, 절 순서로 세 개씩이다. 단계 하나(AGENT_CALL, 연결 cli-runner-bidding-tools-001, 스킬 sam-proposal 의 05, 00)가 get_section_plan_input 과 save_section_plans 를 부르고, 거부되면 사유대로 고쳐 다시 저장한다. 정의는 `docs/workflows/proposal-section-plan.steps.json`. 서버는 문서의 절을 다 돌린 뒤 섹션 기획서가 없는 절만 한 번 더 실행한다(BIZ-125). 목차 설계(proposal-design) 입력은 그대로이고 다시 기획 지시는 get_proposal_design_input 이 준다.

**절을 쓰기 전 확인 (CR-233)**: 서버는 절 쓰기(문서 작성의 첫 작성, `POST /sections/{sectionId}/regenerate`, 리뷰 반영 다시 쓰기)에서 절을 작성 중으로 둔 뒤 proposal-write-section 을 부르기 전에 BIZ-178 의 없는 서류를 찾는다. 없으면 지금처럼 부른다. 있으면 (1) 이 건 후보 가운데 처음 보는 내용과 읽지 못한 내용으로 고객 서류 읽기 워크플로우를 부르고 끝나기를 기다린다. 다른 요청이 읽는 중이면 읽기 기한까지 기다린다 (2) 섹션 기획서가 있는 절은 proposal-section-plan 을 `{documentId, bidRequestId, sectionIds:[그 절]}` 로 부르고, 저장되지 않으면 한 번 더 부른다. 그래도 저장되지 않으면 절 작성을 부르지 않고 RULE 기록 "근거 서류가 바뀐 절의 섹션 기획서를 다시 저장하지 못했습니다" 를 남긴 뒤 NEEDS_REGEN 으로 둔다 (3) 섹션 기획서가 없는 절은 source_reading_ids 에서 없는 서류를 뺀다. 관리자 API, 워크플로우 정의와 입력 꼴은 그대로다. save_section_plans 설명이 바뀌어 BE 배포 뒤 Aimbase 연결을 다시 맺는다

**정부 양식 절 작성 (CR-173)**: 서버는 양식 원문이 있는 절도 proposal-write-section 을 같은 입력으로 부른다. 그 절은 save_form_fills 로 저장하고 서버는 절 검증(proposal-verify-fidelity)을 부르지 않는다. 실행 뒤 절이 작성 끝이 아니면(검사 탈락이나 채움 저장 안 함) 한 번 더 부르고, 그래도 아니면 다시 작성 대상(NEEDS_REGEN)으로 둔다. 채움을 한 번도 저장하지 않았으면 서버가 "양식 채움이 저장되지 않았습니다" 탈락 기록(RULE)을 남긴다. 검증만 다시(`POST /sections/{sectionId}/reverify`)는 이 절이면 저장한 채움을 지금 출처 값으로 다시 검사해 기록하고, 떨어지면 NEEDS_REGEN 으로 둔다. 제출 검사는 이 절의 마지막 채움 검사 기록(RULE)을 절 검증 결과로 본다(BIZ-132).

**증빙 원본 붙임 (CR-173 2회차)**: 도구 넷이 바뀐다.
- get_section_plan_input: sourceDocuments 의 서류마다 totalPages(PDF 쪽수, 그림은 1)와 attachable(PDF 나 그림이면 true)을 더 준다
- save_section_plans: 저장 검사(BIZ-128)에 증빙 지정 사유 여섯을 더한다(증빙이 아닌 줄의 evidence, 증빙 줄의 evidence 없음, 빈 evidence 의 reason 없음, 근거 서류가 아닌 readingId, 붙일 수 없는 꼴, 쪽 범위)(BIZ-136)
- save_section_blocks: 기획이 있는 절은 증빙 블록마다 sourceEvidence.reqId 가 기획에서 evidence 가 비지 않은 증빙 줄이어야 하고, 그런 줄마다 증빙 블록이 하나 있어야 한다. 어긋나면 저장하지 않고 status REJECTED 와 reasons[] 를 준다. 통과하면 서버가 블록의 sourceEvidence 에 attachments 와 equivalenceReason 을 기획에서 옮겨 싣는다(BIZ-137)
- get_section_verify_input: attachments[{reqId, fileName, pageFrom, pageTo, equivalenceReason, facts[]}](그 절의 붙임과 그 쪽의 서류 사실)을 더 준다

**영문 본문 (CR-173 3회차)**: save_section_blocks 의 저장 검사에 사유 셋을 더한다(BIZ-140). 블록 글의 줄마다 짝이 맞는 괄호 밖 한글, `REQ-` 뒤 숫자 꼴, 확장자가 pdf, doc, docx, xls, xlsx, hwp, hwpx, jpg, jpeg, png, zip 인 낱말이 있으면 저장하지 않는다. 사유는 `블록 N: <검사 이름> "<걸린 글 앞뒤 40자>"` 꼴이고 증빙 블록 사유와 한 reasons[] 로 준다. 블록의 sourceEvidence 는 보지 않는다. 도구 입력과 응답 꼴은 그대로다. 문서 PDF 내보내기는 한글을 나눔고딕으로 그린다(응답 꼴 그대로).

---

## M. FlowGuard 연동 (CR-001) — 인프라

| 메서드 | 경로 | 설명 | 인증 | 비고 |
|--------|------|------|------|------|
| GET | /health | 헬스체크 (DB 연결 포함) | | FlowGuard 5분 폴링 |
| GET | /validation/bid-requests/{id} | BidRequest 상태 조회 | | Probe용 읽기 전용 |
| GET | /validation/bid-requests?state= | 상태별 BidRequest 목록 | | Probe용 읽기 전용 |
| GET | /validation/opportunities/{id} | Opportunity 조회 | | Probe용 읽기 전용 |
| GET | /validation/bid-documents?bidRequestId= | BidDocument 목록 조회 | | Probe용 읽기 전용 |

> Validation API 는 설정 `app.validation-api.enabled` 가 켜진 곳에서만 열린다(CR-143). 기본값이 꺼짐이라 운영에는 경로가 없고(404), 로컬은 application-local.yml 에서 켠다. 인증은 없다.
> X-Flow-Id 헤더는 FlowIdFilter에서 전체 요청에 대해 자동 수신·전파.

---

## API 요약

| 영역 | 엔드포인트 수 | Sprint |
|------|-------------|--------|
| A. 인증 | 5 | 1 |
| B. 공고 수집 (Admin) | 3 | 2 |
| C. 공고 열람 | ~~8~~ 7 | 3, CR-152(origin 더함), CR-155(search, near-deadline 폐기) |
| C-2. 모은 공고 목록과 집계 | 6 | CR-135 |
| C-3. 낙찰 업체와 기지별 집계 | 3 | CR-136 |
| C-4. 미 연방 계약 자료 | 2 | CR-142, CR-147(recompete 둘 폐기) |
| ~~C-5. 회원 계약과 옵션 연장 알림~~ | ~~5~~ 0 | CR-142, CR-147 폐기 |
| B-5. 미 연방 계약 받기 (Admin) | 2 | CR-142 |
| B-4. 기지 관리와 지난 낙찰 다시 받기 (Admin) | 6 | CR-136 |
| B-6. 고객 화면 사진 (Admin) | 4 | CR-153 |
| C-6. 고객 화면 사진 | 2 | CR-153 |
| N. 회사 공통 서류함 | 8 | CR-125, CR-136, CR-230 |
| D. 즐겨찾기 | 4 | 3 |
| E. 자격 진단 | 4 | 3, CR-137, CR-140 |
| F. 입찰 접수 | 7 | 4 |
| G. 고객 문서 제출 | 8 | 4, CR-010, CR-141 |
| H. 입찰 관리 (Admin) | 17 | 4, CR-169, CR-170, CR-171 |
| I. 문서 템플릿 (Admin) | 5 | 6 |
| J. 문서 편집 | 7 | 7 |
| K. 회원 관리 (Admin) | 1 | — |
| L. 요금 안내 | 1 | 7 |
| Q. 고객센터 1:1 문의 | 6 | CR-132 |
| M. FlowGuard 연동 | 5 | — (CR-001) |
| B-2. 공고 관리 (Admin) | 8 | CR-003 |
| P. 성공 제안서 패턴 (Admin) | 13 | CR-013 |
| B-3. 공고문 관리 (Admin) | 9 | CR-016, CR-039, CR-040, CR-159 |
| J-2. 제안서 트리 (Admin) | 8 | CR-030, CR-159 |
| MCP Tools | 36 | 5, CR-003, CR-013, CR-028, CR-031, CR-141, CR-169, CR-170, CR-171, CR-172, CR-173, CR-174, CR-212 |
| MCP SSE 엔드포인트 | 2 | CR-002 |
| Aimbase 워크플로우 호출 | 2 | CR-002 |
| CR-194. 제출 검사와 가격 표 | 10 | CR-194 |
| CR-174. 전체 리뷰와 최종 파일 검사 | 5 | CR-174 |
| K-2. 관리자 권한 (Admin) | 10 | CR-207 |
| **합계** | **REST 177 + MCP 36 + SSE 2 + Aimbase 2** | |

> CR-230: N 에 서류 원본 하나를 더해 REST 177 이다. CR-227, CR-228, CR-229 에서 더한 API 는 이 표에 아직 들어 있지 않다.

> CR-212: MCP 도구 셋(get_judge_issues, save_judgments, save_arbitration)을 더해 36 이다. REST 는 받지 않음 경로가 바뀌고 수는 그대로다.

> CR-207: 관리자 권한 열을 더해 REST 176 이다.

> CR-174: 리뷰 넷과 최종 파일 검사 하나를 더해 REST 166 이다. MCP 는 MCP Tool 목록 표의 줄을 다시 세어 33 이다. CR-172, CR-173 에서 더한 다섯이 이 표에 빠져 있었고 이번에 셋을 더했다.

> CR-141: G 는 문서 3, 슬롯 3(올리기, 서류함에서 고르기, 빼기. 목록 조회는 걷어냄), 제출 전 검사 2 다. 그전에는 슬롯을 세지 않았다.

> CR-147: REST 124 에서 재발주 조회 둘(C-4)과 회원 계약 다섯(C-5)을 빼 117 이다.

> CR-153: 고객 화면 사진 관리자 4(B-6)와 공개 2(C-6)를 더해 123 이다.

> CR-159: 이 표에 없던 B-3 공고문 관리 8 과 J-2 제안서 트리 7, 이번에 더한 둘(컴플라이언스 매트릭스, 커버리지 검증)을 넣어 REST 140 이다. MCP 는 표에 빠져 있던 제안서와 검증 도구 일곱을 넣어 19 다.

> CR-170: H 는 CR-169 의 고객 서류 읽기 셋이 빠져 있던 것과 이번 입찰 분석 셋을 더해 12, REST 146 이다. MCP 는 CR-169 의 save_client_document_facts 가 빠져 있던 것과 이번 셋을 더해 23 이다.

---

## N. 회사 공통 서류함 (CR-125)

> member 종속 공통 서류 보관 + 제안서 슬롯 자동채움. 인증=본인 member(CUSTOMER).

| 메서드 | 경로 | 설명 |
|--------|------|------|
| GET | `/member-documents` | 내 서류함 — 고정 카테고리 6슬롯 + 기타 목록(MemberDocumentVaultResponse) |
| POST | `/member-documents` (multipart) | 업로드 — `file`, `category`, `displayName?`, `description?`(기타) |
| PUT | `/member-documents/{id}` (multipart) | 교체(파일 재업로드, displayName/description 갱신) |
| DELETE | `/member-documents/{id}` | 삭제(StorageService 파일도 삭제) |
| POST | `/bid-requests/{bidRequestId}/required-document-slots/auto-fill` | 서류함에서 같은 카테고리 서류를 미충족 슬롯에 일괄 자동매칭(CR-125 2단계). CR-141: 슬롯 이름으로 서류함 분류를 찾고, 고객 올림 항목만, 그 입찰 건을 낸 회원만 |
| GET | `/member-documents/expiry` | 서류별 만료 상태(CR-136). 응답: `alertDays[]`(POL-016, 꺼져 있으면 빈 배열), `soonDays`(가장 큰 알림 날, 꺼져 있으면 null), `today`(Asia/Seoul 날짜), `summary`(expired, soon, noDate, total), `documents[]`(id, category, categoryLabel, displayName, fileName, expiresOn, daysLeft, status, lastAlertedAt) |
| PATCH | `/member-documents/{id}/expiry` | 만료일만 넣기·수정·삭제(CR-136). 본문 `{"expiresOn": "YYYY-MM-DD" 또는 null}`. 응답 MemberDocumentDto |
| GET | `/member-documents/{id}/file` | 서류 원본(CR-230). 항상 내려받기(attachment), `application/octet-stream`, nosniff, no-store. 남의 서류이거나 저장본이 없으면 404 `MEMBER_DOCUMENT_NOT_FOUND`, 로그인하지 않으면 401 (BIZ-173) |

- 응답 DTO: `MemberDocumentDto`(LAZY 폭발 방지) / `MemberDocumentVaultResponse`(fixedSlots[] + others[]).
- 소유 검증: 타 member 문서 접근 시 403/404. auto-fill은 미충족(PENDING/MISSING) 슬롯만 대상, 이미 충족 슬롯 미덮어씀.
- CR-136: POST·PUT 에 `expiresOn?`(YYYY-MM-DD) 를 더하고 MemberDocumentDto 에 `expiresOn` 을 싣는다. 날짜 형식이 틀리면 400.
- CR-136 만료 상태(ExpiryStatus): `EXPIRED`(만료일이 오늘보다 앞), `SOON`(남은 날 0 이상 soonDays 이하), `OK`(그보다 많이 남음, 알림이 꺼져 있으면 0 이상 전부), `NONE`(만료일 없음). daysLeft = 만료일 - 오늘(Asia/Seoul). lastAlertedAt 은 이 서류의 알림 이력(DOCUMENT_EXPIRY) 중 보내기에 성공한 마지막 시각.
- **변경 (CR-147)**: 고정 칸은 6슬롯에서 다섯 칸(BUSINESS_REGISTRATION, BUSINESS_REGISTRATION_CERTIFICATE, COMPANY_PROFILE, FINANCIAL_STATEMENT, LICENSE, 이 순서)이 된다. POST `/member-documents` 에 `language`(KO, EN)를 받는다. 국문·영문 칸(BUSINESS_REGISTRATION_CERTIFICATE, COMPANY_PROFILE)에 language 가 없으면 400(언어를 고르라는 안내), 다른 칸에 오면 무시하고 비워 둔다. 같은 칸·같은 언어로 다시 올리면 그 언어 서류만 바뀐다(BIZ-065). PUT `/member-documents/{id}` 는 그 서류의 분류와 언어를 그대로 둔다. GET `/member-documents` 응답의 `fixedSlots[]` 는 칸마다 `files[]` 를 낸다. `files[]` 한 줄은 `{ language(KO, EN 또는 null), document(서류 또는 null) }` 이고, 국문·영문 칸은 KO, EN 두 줄, 다른 칸은 language null 한 줄이다. MemberDocumentDto 에 `language` 를 더한다. auto-fill 처럼 분류로 서류 하나를 고를 때 국문·영문 칸은 EN 을 먼저, 없으면 KO 를 고른다(BIZ-065). 근거: 원문 "서류함 필요리스트", 사용자 10/11 20:01 /전승(정할 것 3)
- **변경 (CR-230)**: MemberDocumentDto 에 `viewAs` 를 더한다. 브라우저에서 여는 형식(`application/pdf`, `image/jpeg`, `image/png`)이고 파일 이름 확장자로 정하며 그 밖의 파일은 싣지 않는다. 관리자 서류 목록의 `viewAs` 와 같은 값이다(BIZ-173)

## CR-194: 제출 검사와 가격 표

### 제출 검사 (관리자)

| 메서드 | 경로 | 설명 |
|--------|------|------|
| GET | `/admin/bid-requests/{id}/submission-check` | 제출 검사 결과. 응답: `submittable`, `blockers[]`(이유 코드와 건수), `sections[]`(documentId, sectionId, title, verdict, inputChanged), `lines[]`(reqId, text, translation, fulfillmentParty, status, evidenceQuote, reason, note), `conditions[]`(key, text, resolved, note), `price`(status, lineCount, filledCount, total) |
| PUT | `/admin/bid-requests/{id}/submission-check/lines/{reqId}` | 줄의 처리를 적는다. 본문 `{"disposition", "reason", "sourceRef"}`. NOT_ANSWERED 는 reason, sourceRef 필수, EQUIVALENT 는 reason 필수. 빠지면 400 |
| DELETE | `/admin/bid-requests/{id}/submission-check/lines/{reqId}` | 줄의 처리를 지운다 |
| PUT | `/admin/bid-requests/{id}/submission-check/conditions/{key}` | 결정 조건의 해소 근거를 적는다. 본문 `{"reason"}` 필수 |
| DELETE | `/admin/bid-requests/{id}/submission-check/conditions/{key}` | 해소를 지운다 |

- CR-173 2회차: lines[] 의 status 는 대응 절 기획의 증빙 줄을 BIZ-138 로 가른다. evidence 가 빈 줄은 NOT_MET 과 reason `EVIDENCE_NONE`, equivalenceReason 이 있는 줄은 EQUIVALENCE_CHECK 와 reason 에 그 이유다. 관리자가 적은 줄 처리가 있으면 그것이 먼저다

### 가격 표

| 메서드 | 경로 | 설명 |
|--------|------|------|
| GET | `/bid-requests/{id}/price-table` | 본인 건의 가격 표. 응답: `status`(NOT_READY, NOT_APPLICABLE, INCOMPLETE, COMPLETE), `editable`, `periods[]`(period, lines[](clin, description, quantity, unit, sourceRef, unitPrice, amount), subtotal), `total` |
| PUT | `/bid-requests/{id}/price-table` | 단가를 저장한다. 본문 `{"unitPrices": [{"clin", "period", "unitPrice"}]}`. 금액은 받지 않는다. 음수이거나 공고 가격 항목에 없는 줄이면 400, 건이 확정 뒤면 409, 본인 건이 아니면 404 |
| GET | `/bid-requests/{id}/price-table/export` | 엑셀 내려받기 |
| GET | `/admin/bid-requests/{id}/price-table` | 관리자 조회. 응답은 고객 조회와 같고 `editable` 은 false |
| GET | `/admin/bid-requests/{id}/price-table/export` | 관리자 엑셀 내려받기 |

### MCP 도구 변경

- `get_section_context`, `get_section_verify_input` 응답에 `decisionConditions`(글 목록, 입찰 분석이 없거나 조건이 없으면 빈 목록)를 더한다
- `save_verification_result` 는 저장할 때 입력 묶음을 서버가 계산해 남긴다. 도구 입력은 그대로다
- BE 배포 뒤 Aimbase 연결을 다시 맺는다

## CR-174: 전체 리뷰와 최종 파일 검사

### 전체 리뷰 (관리자)

| 메서드 | 경로 | 설명 |
|--------|------|------|
| POST | `/admin/bid-requests/{id}/review` | 리뷰 회차를 시작한다. 본문 없음. 시작 조건(BIZ-147)이 안 맞으면 409 와 사유 코드 `REVIEW_NOT_IN_REVIEW`(관리자 검토가 아님), `REVIEW_NO_SECTION`, `REVIEW_SECTION_DRAFTING`(작성 중이거나 아직 쓰지 않은 절), `REVIEW_RUNNING`. 응답은 GET 과 같다 |
| GET | `/admin/bid-requests/{id}/review` | 지금 회차. 응답 `review`(reviewId, status, evaluationMethod, startedBy, startedAt, finishedAt, failureReason, findingCount, 회차가 없으면 null), `startable`, `notStartableReason`, `summary`(critical, open, applied, declined, stale. critical 은 상태와 상관없이 치명 지적 수, stale 은 처리 전 지적 가운데 지남 수), `findings[]`(findingId, rank, type, critical, locations[](documentType, documentId, sectionId, sectionLabel, sectionTitle, sectionOrder, blockId, quote), problem, fixDirection, basis, status, stale, declineReason, decidedBy, decidedAt). 순위는 치명이 먼저다. sectionOrder 는 그 건 문서 순서, 절 순서로 센 절의 차례이고 반영이 절을 다시 쓰는 차례와 같다. 반영 확인 창이 이 차례로 늘어놓는다 |
| POST | `/admin/bid-requests/{id}/review/apply` | 지적을 반영한다. 본문 `{"findingIds": [...]}` 하나 이상. 거부 조건(BIZ-146)에 하나라도 걸리면 아무것도 바꾸지 않고 409 와 `rejected[{findingId, reason}]`(reason `STALE`, `NOT_OPEN`, `SECTION_LOCKED`, `SECTION_DRAFTING`, `REVIEW_RUNNING`, `NOT_IN_REVIEW`). 받으면 202 와 다시 쓸 절 목록 `sections[{documentType, sectionId, title}]`. 다시 쓰기와 다시 묶기는 뒤에서 차례로 돈다 |
| POST | `/admin/bid-requests/{id}/review/findings/{findingId}/decline` | 받지 않음. 본문 `{"reason"}` 필수(빠지면 400). 처리 전이 아니면 409 |

### 최종 파일 검사 (관리자)

| 메서드 | 경로 | 설명 |
|--------|------|------|
| POST | `/admin/bid-requests/{id}/final-check` | 최종 파일 검사를 돌린다(BIZ-148). 본문 없음. 관리자 검토나 확정이 아니면 409. 파일을 만들다 실패해도 200 과 status FAILED 를 기록한다. 응답 `finalCheck`(아래 꼴) |

`finalCheck` 꼴: `{finalCheckId, status, checkedBy, checkedAt, stale, failureReason, files[{fileKind, documentType, fileName, counts{code: n}, hits[{code, documentType, sectionTitle, quote, cell}], failureReason}]}`. 검사한 적이 없으면 null. 파일의 failureReason 은 그 파일을 만들지 못했을 때만 있다.

### 제출 검사 응답 변경

- `GET /admin/bid-requests/{id}/submission-check` 응답에 `finalCheck`(위 꼴, stale 은 지금 입력 지문과 비교한 값)와 `review`(done, finishedAt, open, stale, 회차가 없으면 done false)를 더한다
- `blockers[]` 코드에 FINAL_PLACEHOLDER, FINAL_MARKER, FINAL_EMPTY, FINAL_ATTACHMENT, FINAL_BEHIND, FINAL_FAILED, FINAL_STALE 을 더한다. CR-173 4회차: FINAL_PAGE_LIMIT(쪽수 제한을 넘은 파일)을 더한다. 그 hit 은 sectionTitle, quote, cell 이 없고 pageCount(센 쪽수)와 pageLimit 을 갖는다(BIZ-148). 마지막 검사의 지문과 지금 지문이 다르거나 검사한 적이 없으면 FINAL_STALE 하나만 내고 나머지 FINAL_* 은 내지 않는다
- CR-210 8차: FINAL_UNATTACHED(파일에 붙지 않은 필수 서류)를 더한다. 필수 서류 칸이 있으면 files 에 fileKind CLIENT_DOCUMENTS 줄(documentType, fileName 없음)이 더해지고 그 hit 의 quote 는 붙지 않은 서류 파일 이름이다(BIZ-148)
- 리뷰는 blockers 에 들어가지 않는다

### 관리자 가격 표 엑셀

- `GET /admin/bid-requests/{id}/price-table/export` 는 머리글과 소계, 합계 칸을 영문(CLIN, Description, Quantity, Unit, Unit Price, Amount, Subtotal, Total)으로 쓴다. 연차 이름은 공고 분석의 가격 항목 값 그대로다. 고객 `GET /bid-requests/{id}/price-table/export` 는 그대로 한글이다

### 문서 다시 묶기

- 관리자 "이 절만 다시"(기존 절 다시 작성 API)와 반영으로 절을 다시 쓰면 작성과 검증 뒤 서버가 그 문서를 다시 묶어 신규 판을 저장한다(BIZ-146). API 꼴은 그대로다

### MCP 도구와 워크플로우

- 신규 도구 `get_review_context`, `get_review_section`, `save_review_findings`(MCP Tool 목록)
- `get_section_context` 응답에 `fixNotes` 를 더한다
- 신규 워크플로우 proposal-review(입력 reviewId, bidRequestId). 서버 설정 키 `proposal-review`(기본값 proposal-review)
- 워크플로우 proposal-write-section 지시문이 fixNotes 를 처리한다. 입력 avoidHallucinations 는 보내지 않는다
- BE 배포 뒤 Aimbase 연결을 다시 맺는다

## CR-210: 풀셋트 시험 결함 고침

### 제출 검사 응답 변경

- `GET /admin/bid-requests/{id}/submission-check` 의 `conditions[]` 줄에 `confirmation`(note, confirmedBy, confirmedAt, 없으면 null)을 더한다. 승인된 수주 전략의 고객 확인 가운데 지금 입찰 분석 회차에 묶였고 그 조건 글이 지금 결정 조건에 그대로 있는 것이다(BIZ-109, BIZ-124)
- `resolved` 는 `note`(관리자 해소 근거)나 `confirmation` 가운데 하나라도 있으면 true 다. `blockers[]` 의 CONDITION_UNRESOLVED 는 둘 다 없는 조건만 센다
- `PUT`, `DELETE .../submission-check/conditions/{key}` 는 그대로다. DELETE 는 관리자 근거만 지우고 고객 확인은 남는다

### 입찰 신청과 공고문 조회

- `POST /bid-requests` 의 opportunityId 로 공고문을 찾지 못하면 404 와 메시지 "공고문을 찾을 수 없습니다" 다. 입찰 건은 만들지 않는다
- 같은 공고문 찾기를 쓰는 관리자 `GET /admin/notices/{id}`, 분석 진행 조회, 다시 생성, 강제 중단, 삭제도 없는 번호면 500 대신 404 다
- `get_opportunity_analysis` 는 없는 번호에 지금처럼 status NOT_FOUND 를 돌려준다

### MCP 도구 변경

- `get_section_context`, `get_section_verify_input` 응답에 `conditionConfirmations`(condition, note, confirmedAt 목록, 없으면 빈 목록)를 더한다. 제출 검사의 `confirmation` 과 같은 목록이다. `decisionConditions` 는 그대로다
- `save_opportunity_analysis` 의 제출물과 매트릭스 줄 fulfillmentParty 설명에 BIZ-159 를 적는다. 입력 꼴은 그대로다
- 워크플로우 opportunity-analysis, proposal-write-section, proposal-verify-fidelity 의 지시문만 바뀐다. 입력과 응답 꼴, 단계는 그대로다
- BE 배포 뒤 Aimbase 연결을 다시 맺는다

### 목차 설계의 정부 양식 줄 (2차, 2026-11-23)

- `get_proposal_design_input` 의 complianceMatrix 는 평가받는 문서에 맡는 쪽이 SYSTEM_FORM 인 줄을 싣지 않는다. 정부 양식 줄은 정부 양식 문서의 formRequirements 로만 간다(BIZ-096, BIZ-102)
- `save_proposal_structure` 는 평가받는 문서의 절에 정부 양식 줄 REQ ID 가 있으면 "이 문서가 받지 않는 REQ ID" 로 전체를 거부하고, 평가받는 문서의 unassignedReqIds 에 정부 양식 줄을 넣지 않는다
- `GET /admin/bid-requests/{id}/proposal-planning` 의 confirmBlockers 에서 REQ_UNASSIGNED 는 평가받는 문서의 정부 양식 줄을 세지 않고, 정부 양식 문서의 걸리지 않은 양식 요구 줄을 documentType GOVERNMENT_FORMS 로 낸다(BIZ-129). `POST .../proposal-planning/confirm` 의 409 사유도 같다
- 두 도구의 설명과 워크플로우 proposal-design 지시문이 바뀐다. 입력과 응답 꼴은 그대로다. BE 배포 뒤 Aimbase 연결을 다시 맺는다

### 섹션 기획의 근거 서류, 세금 조항 분류, 수행 방법 약속 (3차, 2026-11-23)

- `get_section_plan_input` 응답에 `clientDocuments`(get_proposal_design_input 의 clientDocuments 와 같은 꼴: readingId, fileName, origin, category, fulfills, status, factCount, 읽음이면 facts 요약)를 더한다(BIZ-160)
- `save_section_plans` 의 execution.readingIds 는 그 건의 읽은 고객 서류 readingId 면 된다. 저장하면 그 절의 근거 서류(source_reading_ids) 뒤에 없던 것만 순서대로 더한다. 읽은 서류가 아니거나 그 건의 서류가 아니면 그 절을 "execution.readingIds: 이 건의 읽은 고객 서류가 아닙니다: <readingId>" 로 거부한다. 기획서 글에 읽은 고객 서류의 파일 이름이 있는데 그 이름의 서류가 하나도 근거 서류나 execution.readingIds 에 없으면 "고객 서류 <fileName> 을 적었지만 readingId(<id>)가 execution.readingIds 에 없습니다" 로 거부한다. 증빙 줄의 evidence readingId 는 그 절의 근거 서류와 execution.readingIds 를 합친 것 가운데서 받는다
- `get_document_pages` 는 그 절의 근거 서류와 그 건의 읽은 고객 서류를 받는다
- `save_opportunity_analysis` 의 fulfillmentParty 설명에 "제출만으로 확인되는 조항처럼 채울 칸도 서명 칸도 없는 조항은 PLATFORM_GENERATED" 를 더한다(BIZ-159). 입력 꼴은 그대로다
- 워크플로우 opportunity-analysis, proposal-section-plan, proposal-verify-fidelity 의 지시문이 바뀐다. 입력과 응답 꼴, 단계는 그대로다. BE 배포 뒤 Aimbase 연결을 다시 맺는다

### 요구 번호 이어받기와 회사 사실의 근거 (4차, 2026-11-23)

- `save_opportunity_analysis` 의 매트릭스 줄 맞춤: 열쇠가 맞지 않은 줄 가운데 원문이 같은 앞 줄과 새 줄이 각각 하나면 앞 줄의 REQ ID 와 충족 매핑을 둔 채 열쇠, 조항 표기와 나머지 칸을 새 분석대로 고쳐 쓴다(BIZ-074). 같은 원문이 둘 이상이면 열쇠로만 맞춘다. 입력과 응답 꼴은 그대로다
- `get_section_context`, `get_section_verify_input` 응답에 `clientDocuments` 를 더한다. 꼴은 sourceDocuments 와 같고 사실은 category, key, value, page 만 싣는다. 그 절의 근거 서류와 읽지 않은 서류는 싣지 않는다(BIZ-089)
- `GET /admin/bid-requests/{id}/submission-check` 의 절 검증 입력 묶음(sourceReadingHashes)은 그 절의 근거 서류와 이 입찰의 읽은 고객 서류의 내용 해시다(BIZ-107). 응답 꼴은 그대로다
- 두 도구의 설명과 워크플로우 proposal-write-section, proposal-verify-fidelity 의 지시문이 바뀐다. 입력 꼴과 단계는 그대로다. BE 배포 뒤 Aimbase 연결을 다시 맺는다

### 정부 양식 줄 판정 (5차, 2026-11-24)

- `GET /admin/bid-requests/{id}/submission-check` 의 `lines[].status` 에 `CLIENT_INPUT`(고객 작성 필요), `reason` 에 `CLIENT_FIELDS_OPEN` 을 더한다. 충족 기록이 없거나 확인 전인 줄이 정부 양식 문서 절에만 걸리면 그 절로 가른다(BIZ-105). CLIENT_INPUT 은 `blockers` 에 세지 않는다
- `sections[]` 가운데 양식 원문이 있는 절은 저장한 채움을 지금 출처 값으로 다시 검사해 떨어지면 `inputChanged` 가 true 다(BIZ-132). 이 조회는 검증 기록을 남기지 않는다. 응답 꼴은 그대로다
- MCP 도구와 워크플로우는 그대로다. 관리자 화면이 모르는 줄 상태를 받으면 요구 줄 표를 그리지 못하므로 관리자 화면(fe)을 be 보다 먼저 또는 함께 배포한다

### 숨긴 공고문과 분석이 끝나지 않은 공고문 (6차, 2026-11-25)

- `POST /bid-requests`: 공고문을 공개된 공고문에서 찾는다. 숨긴 공고문 번호면 없는 번호와 같은 404 "공고문을 찾을 수 없습니다" 이고 입찰 건을 만들지 않는다(BIZ-161)
- 입찰 건이 쓰는 공고문은 그 원본 공고의 분석이 끝난 공고문 가운데 분석 시각이 가장 늦은 1건이다(BIZ-162). `get_bid_analysis_input`, `get_win_strategy_input`, 문서 구성을 쓰는 모든 API 와 MCP 도구(목차 설계, 절 기획, 절 작성과 검증 입력, 전체 리뷰, 제출 검사, 최종 파일 검사, 양식 채우기, 가격 표)가 이 공고문을 쓴다. 응답 칸은 그대로다
- `GET /admin/bid-requests/{id}` 의 `noticeId` 와 한글 제목도 이 공고문에서 온다. 고객 `GET /bid-requests/{id}` 는 지금처럼 공개된 공고문이다
- 그런 공고문이 없을 때(사유 코드 `NOTICE_NOT_READY`):
  - `GET /admin/bid-requests/{id}/bid-analysis` 응답에 `noticeReady`(boolean)를 더한다. `POST .../bid-analysis/rerun` 은 409 `BID_ANALYSIS_NOT_ALLOWED`, reason `NOTICE_NOT_READY`. 분석 단계 진입과 읽기 끝의 저절로 시작은 하지 않는다
  - 수주 전략 `startBlockers` 에 `NOTICE_NOT_READY` 가 들어가 `canStart` 가 false 다. 작성, 다시 쓰기, 평가 방식 보완, 평가 방식 선택은 지금처럼 그 사유로 409 이고, Go 결정 저장 때 시작하지 않는다
  - `PATCH /admin/bid-requests/{id}/state` 의 GENERATING 전환(분석 단계와 관리자 검토에서)은 409 `NOTICE_NOT_READY`
  - 목차 `rerunBlockers` 에 `NOTICE_NOT_READY`, `confirmBlockers` 에 reason `NOTICE_NOT_READY` 한 줄(상태 사유와 같이 그 줄만)
  - 절 다시 쓰기 `POST /admin/bid-documents/{documentId}/sections/{sectionId}/regenerate`, 절 다시 검증 `.../reverify`, 문서 하나 다시 만들기 `POST /admin/bid-requests/{id}/documents/{type}/regenerate` 는 409 `{"error":"NOTICE_NOT_READY"}`
  - 전체 리뷰 시작은 409 `REVIEW_NOT_STARTABLE`, reason `REVIEW_NOTICE_NOT_READY` 이고 개요의 `notStartableReason` 도 그 값이다. 지적 반영은 모든 지적이 거부되고 사유 `NOTICE_NOT_READY` 다

### 필수 서류 전체 붙임과 붙지 않은 필수 서류 (8차, 2026-11-26)

- `GET /bid-documents/{id}/export/pdf` 와 Word 내보내기: 필수 서류 칸에 매핑된 고객 서류는 그 문서의 처음 붙임 자리에 1쪽부터 끝쪽까지 전체를 잇는다. 같은 내용(SHA-256)의 다른 올림은 같은 서류로 본다. Word 의 그 자리 줄은 전체 쪽 범위다(BIZ-137)
- `POST /admin/bid-requests/{id}/final-check`, 제출 검사의 최종 파일 검사: files 에 필수 서류 줄 `{fileKind: "CLIENT_DOCUMENTS", documentType: null, fileName: null, counts: {FINAL_UNATTACHED: n}, hits: [{code: "FINAL_UNATTACHED", quote: "<서류 파일 이름>"}]}` 이 더해진다. 필수 서류 칸이 없으면 줄이 없다(BIZ-148)

### 제출 본문의 약점 문장 (9차, 2026-11-26)

- 워크플로우 proposal-write-section 지시문만 바뀐다(BIZ-163). 입력, 응답 꼴, 단계, MCP 도구는 그대로다

### 자리표시 자리 (10차, 2026-11-27)

- 워크플로우 proposal-write-section 지시문의 BIZ-163 항목만 바뀐다. 자리표시는 채울 사실 값 하나를 대신해 문장 안 그 자리나 표 칸에 둔다. 입력, 응답 꼴, 단계, MCP 도구, 최종 파일 검사의 자리표시 찾기는 그대로다

### 표지, 목차 쪽, 간지 (11차, 2026-11-28)

- 문서 PDF 와 Word 내보내기: 위 두 줄. 응답 꼴과 오류는 그대로다
- MCP 도구 save_proposal_structure 의 submissionFormat.pageLimitExcludes 가 TABLE_OF_CONTENTS(목차 쪽), DIVIDERS(간지)도 받는다. 쪽수 제한이 남을 때만 받고 근거 사실 이름만 본다(BIZ-152)
- 최종 파일 검사: 센 쪽수에서 쪽수에서 빼는 것에 적힌 목차 쪽과 간지도 뺀다(BIZ-148). 응답 꼴은 그대로다

### 평가자 판정, 수행 방법 약속, 수치 기준 (14차, 2026-11-29)

- 워크플로우 proposal-write-section 과 proposal-verify-fidelity 지시문만 바뀐다(BIZ-166, BIZ-089). 입력, 응답 꼴, 단계, 연결, MCP 도구는 그대로다

### 회사 상태 단정 문장 (15차, 2026-11-30)

- 워크플로우 proposal-write-section 지시문에 회사의 지금 상태 줄과 스스로 점검 3-6 을, proposal-verify-fidelity 지시문에 3-2 회사 상태 단정 문장 대조를 더한다(BIZ-089). 지어낸 말은 지금처럼 hallucinations 에 {sentence, reason} 으로 넣는다. 입력, 응답 꼴, 단계, 연결, MCP 도구는 그대로다

### 고객 확인도 회사 상태의 근거 (16차, 2026-11-30)

- 두 지시문의 회사 상태 줄과 3-2 가 facts 다음으로 conditionConfirmations(get_section_context, get_section_verify_input 이 이미 내려 주는 고객 확인)를 근거로 본다(BIZ-089, BIZ-109). 입력, 응답 꼴, 단계, 연결, MCP 도구는 그대로다

### 서류 수치는 적힌 단위 그대로 (17차, 2026-12-01)

- 워크플로우 proposal-write-section 지시문의 수치 기준 줄 다음에 서류 수치를 적힌 숫자와 단위 그대로 쓰는 줄을, 스스로 점검에 3-7 을 더한다(BIZ-089). proposal-verify-fidelity 지시문, 입력, 응답 꼴, 단계, 연결, MCP 도구는 그대로다

## CR-212: 전체 리뷰 두 검토관과 네 심사위원

### 전체 리뷰 (관리자) 변경

| 메서드 | 경로 | 설명 |
|--------|------|------|
| POST | `/admin/bid-requests/{id}/review` | 시작 조건과 409 사유는 그대로다(BIZ-147). 시작하면 phase REVIEWING 과 REVIEWER_CLAUDE 실행 줄을 만들고 커밋 뒤 실행을 순서대로 부른다(BIZ-165). 응답은 GET 과 같다 |
| GET | `/admin/bid-requests/{id}/review` | `review` 에 phase, legacy(CR-212 전 회차면 true), runs[](role, roundNo, seqNo, status, startedAt, finishedAt, failureCode, failureReason)를 더한다. failureReason 은 실패한 실행의 역할과 사유다. `summary` 는 판정할 지적 단위로 valid, critical(판정이 문제 아님이 아닌 것 가운데 치명), needsDecision, notValid, open(처리 전 가운데 판정이 문제 아님이 아닌 것), applied, declined, stale 이다. `findings[]` 대신 `issues[]`(issueId, rank, kind, verdict, verdictSource, foundBy, type, critical, status, stale, declineReason, decidedBy, decidedAt, arbiterReason, criteria[](no, passed, note), findings[](findingId, reviewer, type, critical, locations[] 는 지금과 같은 꼴, problem, fixDirection, basis, selected), judgments[](judge, roundNo, verdict, reason, quotes[], willChange, changed))를 준다. foundBy 는 BOTH, CLAUDE, GPT 다. 순서는 T3-1 proposal_review_issues 의 목록 순서다 |
| POST | `/admin/bid-requests/{id}/review/apply` | 본문 `{"issueIds": [...]}` 하나 이상. 409 의 `rejected[{issueId, reason}]`, reason 은 지금과 같다. 지남은 들어 있는 리뷰 지적의 자리 전부로 본다. 다시 쓸 절은 판정관이 선택한 리뷰 지적의 자리 절이다(BIZ-146) |
| POST | `/admin/bid-requests/{id}/review/issues/{issueId}/decline` | `.../review/findings/{findingId}/decline` 을 바꾼다. 본문과 응답은 지금과 같다 |

### 제출 검사 응답 변경

- `GET /admin/bid-requests/{id}/submission-check` 의 `review`(done, finishedAt, open, stale)는 판정할 지적 단위로 센다. open 은 처리 전 가운데 판정이 문제 맞음, 판단 필요인 것과 판정 없이 옮긴 예전 지적이다. 꼴은 그대로다(BID-COMP-004 CR-212)

### 실행 순서 (서버 안)

- 실행은 하나씩 부르고, 실행마다 proposal_review_runs 줄을 만든 뒤 워크플로우를 부르고 끝을 기다린다. 끝나면 그 실행의 저장 여부로 끝과 실패를 가르고 다음 실행을 정한다
- 순서: REVIEWER_CLAUDE, REVIEWER_GPT, 대조(서버, phase MATCHING), JUDGE_C1, JUDGE_G1, JUDGE_C2, JUDGE_G2 의 1차 심사, 1차에서 넷의 판정이 같지 않은 지적이 있으면 같은 순서의 토론, 토론에서 바꾸겠다는 지적이 있으면 같은 순서의 다시 판정, 판정관이 맡을 지적이 있으면 ARBITER
- 넷의 판정이 같다는 것은 넷이 모두 판정을 저장했고 판정 값이 모두 같은 것이다. 판정 없음이 하나라도 있으면 같지 않다
- 판정관이 맡는 지적은 두 검토관 일치와 토론에서 아무도 바꾸겠다고 하지 않은 지적을 뺀 판정할 지적 전부다. 판정관이 판정하지 않은 지적은 판단 필요(verdict_source NOT_JUDGED)다
- 실행 하나가 실패하면 회차가 실패하고 뒤 실행을 부르지 않는다. 서버가 뜰 때 RUNNING 인 회차와 실행 줄은 실패다

### 전체 리뷰 이어 하기 (CR-220)

| 메서드 | 경로 | 설명 |
|--------|------|------|
| POST | `/admin/bid-requests/{id}/review/resume` | 실패한 지금 회차를 실패한 단계부터 이어 한다(BIZ-147 CR-220). 본문 없음. 같은 회차를 RUNNING 으로 되돌리고 실패 사유와 종료 시각을 비우고 resumedBy, resumedAt 을 남긴다. 실패한 실행 줄은 그 실행이 저장한 것을 지우고, workflowRunId 가 있으면 Aimbase 중지를 요청한 뒤 RUNNING 으로 되돌린다(시작 시각은 다시 부른 시각, 끝과 저장 시각, 실패 칸, workflowRunId, resetsAt 은 비움). 커밋 뒤 실행 순서를 다시 부르고 완료된 실행은 건너뛴다. 막히면 409, code `REVIEW_NOT_RESUMABLE`, reason 은 `RESUME_NO_REVIEW`(회차 없음), `RESUME_NOT_FAILED`(리뷰 중이거나 완료), `RESUME_LEGACY`(CR-212 전 회차), `REVIEW_NOT_IN_REVIEW`, `REVIEW_NO_SECTION`, `REVIEW_SECTION_DRAFTING`, `REVIEW_NOTICE_NOT_READY`(시작 조건과 같음), `RESUME_BODY_CHANGED`(시작 때 본문 지문과 지금 절 본문 지문이 다르거나 절 구성이 다름) 가운데 이 차례로 먼저 걸린 하나다. 응답은 GET 과 같다. 메뉴는 입찰 요청 관리 |
| GET | `/admin/bid-requests/{id}/review` | `resumable`(지금 회차를 이어 할 수 있음), `notResumableReason`(위 reason, 이어 할 수 있으면 null)을 더한다. `review` 에 resumedBy(id, name), resumedAt(마지막 한 번, 이어 한 적 없으면 null)을, `runs[]` 에 resetsAt(구독 한도로 실패하고 Aimbase 가 풀리는 시각을 주었을 때만, 서버 시간대)을 더한다 |

- 실행 순서는 이어 할 때 완료(DONE)된 실행 줄을 부르지 않고 다음으로 넘어간다. 대조는 판정할 지적이 없을 때만 하고, 있으면 들어 있는 판정할 지적 가운데 두 검토관 일치 밖의 수로 심사를 정한다. 판정 정리(아무도 바꾸지 않은 지적, 판정관이 판정하지 않은 지적)는 다시 해도 같은 결과다
- Aimbase 워크플로우 실행 오류의 `error.resetsAt`(Aimbase CR-219, ISO-8601 시간대 포함)을 읽어 실패 종류가 USAGE_LIMIT 일 때 실행 줄에 남긴다. 칸이 없거나 읽을 수 없으면 비운다

### MCP 도구

- `save_review_findings` 변경, `get_judge_issues`, `save_judgments`, `save_arbitration` 신규(MCP Tool 목록)
- `get_review_context`, `get_review_section` 은 그대로이고 회차가 리뷰 중이면 단계와 상관없이 준다. 심사위원과 판정관도 쓴다

### 워크플로우

| 워크플로우 | 서버 설정 키(기본값) | 입력 | 연결 |
|-----------|--------------------|------|------|
| proposal-review (변경) | `proposal-review` | reviewId, bidRequestId, reviewer(CLAUDE) | cli-runner-bidding-tools-001 |
| proposal-review-gpt (신규) | `proposal-review-gpt` | reviewId, bidRequestId, reviewer(GPT). 지시문은 proposal-review 와 같다 | Aimbase CR-210 의 Codex 연결 |
| proposal-review-judge (신규) | `proposal-review-judge` | reviewId, judge(C1, C2), roundNo(1, 2, 3). 지시문은 차수마다 나뉜다 | cli-runner-bidding-tools-001 |
| proposal-review-judge-gpt (신규) | `proposal-review-judge-gpt` | reviewId, judge(G1, G2), roundNo. 지시문은 proposal-review-judge 와 같다 | Codex 연결 |
| proposal-review-arbiter (신규) | `proposal-review-arbiter` | reviewId | cli-runner-bidding-tools-001 |

- 설정 키는 `app.aimbase.workflows.<키>` 다(지금 proposal-review 와 같은 방식)
- BE 배포 뒤 Aimbase 연결을 다시 맺는다. 워크플로우 넷은 Aimbase 에 등록하고 proposal-review 는 고친다. GPT 쪽 둘은 Aimbase CR-210 이 끝나야 등록한다

## CR-213: 가격 표 수정공고와 CLIN 번호 대조

### MCP 도구 변경

- `save_opportunity_analysis` 의 priceItems 꼴이 `{items:[{clin, description, quantity, unit, period, sourceRef}], periods:[{period, start, end, sourceRef}]}` 가 된다. period 는 items 의 period 와 같은 글자, start 와 end 는 YYYY-MM-DD 이고 원문에 날짜가 없으면 비운다. 설명에 "수정 공고가 바꾼 줄, 수량, 단위, 기간, 날짜는 수정 공고 값이고 나중 수정 공고가 이긴다" 를 적는다. 서버는 받은 가격 항목 덩어리를 그대로 담고 periods 가 없어도 받는다. priceItems 를 보내지 않으면 앞 값을 둔다(BIZ-100)
- `save_verification_result`: targetType PROPOSAL_SECTION 이고 양식 원문이 없는 절이며 공고 가격 항목이 1줄 이상이면, 저장 전에 서버가 그 절 본문(블록 글 평탄화)의 CLIN 꼴 글자를 공고 가격 항목과 맞춘다(BIZ-167). 안 맞는 번호마다 hallucinations 에 `{sentence, reason}` 한 줄을 더하고 verdict 를 FAIL 로 저장한다. 같은 번호는 한 줄이다. sentence 는 그 번호가 든 문장이고, reason 은 "가격 표에 없는 CLIN 번호 <번호> 입니다. 가격 표의 번호만 쓰고, 가격 표를 받지 않는 절은 CLIN 번호를 쓰지 않습니다" 다. 응답의 verdict, hallucinationCount 는 더한 뒤 값이다. 도구 입력은 그대로다
- `get_section_context`, `get_section_verify_input` 의 priceItems 는 공고문 가격 항목 덩어리라 periods 가 같이 간다. 꼴은 그대로다

### 제출 검사 응답 변경

- `GET /admin/bid-requests/{id}/submission-check` 의 `price` 에 `periodMismatches[]`(clin, period, quantity, unit, periodStart, periodEnd, months)를 더한다. 불일치 줄이 없으면 빈 배열이다. `blockers[]` 에 `PRICE_PERIOD_MISMATCH`(건수는 불일치 줄 수)를 더한다(BIZ-168). 다른 칸은 그대로다

### 워크플로우

| 워크플로우 | 바뀌는 것 |
|-----------|----------|
| opportunity-analysis (v3) | build_compliance_matrix 지시 4-2 에 수정 공고와 periods, response_schema 의 priceItems 에 periods. 저장 단계는 priceItems 를 그대로 넘겨 그대로다 |
| proposal-write-section | 공고 사실 규칙에 CLIN 번호 줄(가격 항목의 clin 만, 가격 항목이 없는 절은 쓰지 않음) |
| proposal-verify-fidelity | 공고 문장 대조에 CLIN 번호 줄(가격 항목에 없으면 requirements 에 있어도 환각) |

- 연결(connection_id)과 단계 구성은 바뀌지 않는다. setup-aimbase 로 올리기 전에 상용 현행 정의와 연결 등 핵심 칸을 대조한다

## CR-215: 제안서 한글 번역 보기

### 한글 번역 조회

`GET /bid-documents/{id}/translation?versionNo={n}`. versionNo 를 주지 않으면 문서의 지금 판이다. 문서가 없으면 404 다.

```json
{
  "versionNo": 3,
  "current": { "versionNo": 3, "status": "RUNNING", "chunkDone": 2, "chunkTotal": 5, "failureReason": null, "contentJson": null, "startedAt": "2026-12-04T09:10:00+09:00", "finishedAt": null },
  "previous": { "versionNo": 2, "status": "DONE", "chunkDone": 4, "chunkTotal": 4, "failureReason": null, "contentJson": { "type": "doc", "content": [] }, "startedAt": "2026-12-04T08:40:00+09:00", "finishedAt": "2026-12-04T08:46:00+09:00" }
}
```

- `current`: 그 판의 번역 줄. 없으면 null 이다. contentJson 은 DONE 일 때만 준다
- `previous`: current 가 DONE 이 아니면, 그 판보다 앞 판의 번역 가운데 판 번호가 가장 큰 DONE 줄이다. 없거나 current 가 DONE 이면 null 이다. 뒤 판의 번역은 주지 않는다
- 시각은 Asia/Seoul 오프셋을 붙인다

### 한글 번역 시작

`POST /bid-documents/{id}/translation`, 요청 `{ "versionNo": 3 }`(없으면 지금 판). 응답은 위 current 꼴이다.

| 응답 | 언제 |
|------|------|
| 202 | 새로 시작했거나 번역 실패인 판을 다시 시작함(진행 0, 사유 비움). 실행 줄 대기 칸이 가득 차 넣지 못하면 그 줄을 FAILED(사유 "번역 대기가 가득 찼습니다. 잠시 뒤 다시 번역해 주세요.")로 저장해 돌려준다 |
| 200 | 그 판이 이미 번역 중. 그 줄을 돌려주고 새로 시작하지 않는다. 두 요청이 동시에 줄을 만들려 하면 유니크에 걸린 쪽이 먼저 만든 줄을 받는다 |
| 404 | 문서나 판이 없음 |
| 409 `TRANSLATION_ALREADY_DONE` | 그 판은 이미 번역 끝 |
| 409 `NOTHING_TO_TRANSLATE` | 보낼 글 칸이 없음. 줄을 만들지 않는다 |

### 번역 실행 (서버, BIZ-169)

1. 판 content_json 을 본문 순서대로 훑어 글 칸을 모은다. 글 칸은 heading 과 paragraph(목록 줄, 표 머리와 칸, 인용 안의 문단을 포함)다. 칸의 글은 text 노드 글을 이은 것이고 hardBreak 는 줄바꿈 글자다. 공백만 있는 칸, codeBlock, horizontalRule, evidencePages 는 보내지 않는다. 칸 id 는 본문 순서 번호다
2. 칸을 본문 순서대로 묶어 조각을 만든다. 조각 글자 수 합이 설정 `app.document-translation.chunk-chars` 를 초과하기 전까지 담고, 한 칸이 그보다 크면 그 칸 혼자 조각이다
3. 번역 전용 실행 줄(translationExecutor)에 한 번 넣고 그 안에서 조각마다 워크플로우를 하나씩 순서대로 부른다. 조각이 끝날 때마다 chunk_done 을 올린다
4. 응답 segments 의 id 집합이 보낸 것과 같고 ko 가 모두 비어 있지 않아야 한다. 아니면 FAILED 이고 사유에 맞지 않는 칸 수를 적는다
5. 모든 조각이 끝나면 판 content_json 을 복사해 글 칸마다 내용을 한글 text 노드 하나로 바꾸고(줄바꿈 글자는 hardBreak 노드) content_json 에 저장한 뒤 DONE
6. 조각 하나라도 워크플로우 실패나 시한 초과면 FAILED 와 사유이고 다음 조각은 부르지 않는다
7. 서버가 뜰 때 RUNNING 줄을 모두 FAILED(사유 "서버가 다시 시작되어 번역이 멈췄습니다.")로 바꾼다

### 워크플로우

| 워크플로우 | 서버 설정 키(기본값) | 입력 | 응답 | 연결 |
|-----------|--------------------|------|------|------|
| translate-bid-document (신규) | `document-translation`(`translate-bid-document`) | documentType, segments[{id, text}] | structured_data.segments[{id, ko}], response_schema 고정 | cli-runner-bidding-001 |

- 지시: 영문 제안서 글을 한국어 업무 문서체로 옮긴다. 칸마다 따로 옮기고 칸을 합치거나 나누지 않는다. REQ ID, CLIN 번호, FAR, DFARS 조항 번호, 숫자, 금액, 날짜, 회사와 사람 이름, 대괄호 자리표시, 인증서나 서식에 인쇄된 글자를 그대로 옮겨 적은 칸은 원문 그대로 둔다
- 설정 키는 `app.aimbase.workflows.document-translation` 이고 조각 글자 수는 `app.document-translation.chunk-chars`(기본 6000)다
- 정의는 `docs/workflows/translate-bid-document.steps.json` 이다. Aimbase 에 등록하기 전에 상용 현행 번역 워크플로우(translate-opportunity-description)의 연결과 대조한다

## CR-219: 계열사 장비 서류 작성 기준

### MCP 도구 변경

- `save_client_document_facts`: results 의 사실에 holder(사실 주인)가 있으면 앞뒤 빈칸을 빼고 저장한다. 비었거나 빈칸뿐이면 칸을 두지 않는다(BIZ-170). 다른 칸과 저장 규칙은 그대로다
- `get_proposal_design_input`, `get_section_plan_input`, 입찰 분석과 수주 전략 입력의 clientDocuments: facts 요약 줄에 holder 가 있으면 싣는다. 꼴은 `{category, key, value, holder}` 이고 holder 는 있을 때만 있다
- `get_section_context`, `get_section_verify_input` 의 clientDocuments: 사실 줄에 holder 가 있으면 싣는다. 꼴은 `{category, key, value, page, holder}` 이다. sourceDocuments 와 증빙 블록 attachments 는 저장된 사실을 그대로 실으므로 holder 가 같이 간다
- 도구 설명의 사실 꼴에 holder 를 더한다. CR-219 전에 읽은 서류의 사실에는 holder 가 없다

### 워크플로우

| 워크플로우 | 바뀌는 것 |
|-----------|----------|
| client-document-read | 지시에 사실 주인 규칙, response_schema 의 facts 줄에 holder |
| bid-analysis | 리포트와 결정 지시에 다른 회사 자원을 고객 회사 자원으로 채점하지 않는 줄과 제공 약정이 없으면 결정 조건을 내는 줄 |
| proposal-section-plan | 지킬 것에 다른 회사 사실 줄 |
| proposal-write-section | 회사 사실 규칙 옆에 다른 회사 사실 기준, 스스로 점검 한 줄 |
| proposal-verify-fidelity | 회사 사실 대조에 다른 회사 사실 기준(그 회사 보유는 환각 아님, 고객 확인 없는 제공, 고객 회사 보유, 과업 장비 충족은 환각) |

- 연결(connection_id)과 단계 구성은 바뀌지 않는다. 올리기 전에 상용 현행 정의와 연결 등 핵심 칸을 대조한다
- 수주 전략(win-strategy) 지시는 바꾸지 않는다. 군산 1회차 수주 전략은 장비표를 계열사 소유로 근거 칸에 적었고 2회차는 계열사 장비를 쓰지 않았다(12/04 상용 실측). 입력의 clientDocuments 에는 holder 가 실린다

## CR-221: 고객 미충족 확인이 제출 검사에서 해소로 처리

### 고객 확인 결과

| API | 바뀌는 것 |
|-----|----------|
| `POST /admin/bid-requests/{id}/win-strategy/confirmations` | 요청에 `result`(MET, NOT_MET) 필수. 없으면 400 `CONFIRMATION_RESULT_REQUIRED`("확인 결과를 선택하세요"), 다른 값이면 400(요청 본문 해석 오류)이고 둘 다 기록하지 않는다. 같은 조건을 다시 기록하면 result 도 바뀐다 |
| `GET /admin/bid-requests/{id}/win-strategy` | `strategy.confirmations[]` 줄에 `result` |
| `GET /admin/bid-requests/{id}/submission-check` | `conditions[].confirmation` 에 `result`. `resolved` 는 `note`(관리자 해소 근거)가 있거나 `confirmation.result` 가 MET 이면 true 다. NOT_MET 이면 note 가 있어야 true 이고, `blockers[]` 의 CONDITION_UNRESOLVED 는 resolved false 인 조건을 센다 |

- `PUT`, `DELETE .../submission-check/conditions/{key}` 는 그대로다. 미충족 확인이 있는 조건의 근거를 DELETE 하면 다시 미해결이다

### MCP 도구

| 도구 | 바뀌는 것 |
|------|----------|
| get_win_strategy_input (STRATEGY) | `conditionConfirmations[]` 줄에 `result`(MET, NOT_MET) |
| save_win_strategy (STRATEGY) | 저장 검사: MET 기록이 있는 조건의 해소 줄은 status RESOLVED, needsCustomer false 여야 하고, NOT_MET 기록이 있는 조건의 해소 줄은 needsCustomer false 여야 한다(status 는 RESOLVED, OPEN 가운데 지시문 9항대로). 어기면 지금처럼 거부하고 경로는 conditionResolutions[i] |
| get_section_context, get_section_verify_input | `conditionConfirmations` 에 result 가 MET 인 기록만 싣는다. 칸 꼴(condition, note, confirmedAt)은 그대로다 |

### 워크플로우

| 워크플로우 | 바뀌는 지시 |
|-----------|-----------|
| win-strategy | 1항 입력 설명의 conditionConfirmations 에 result. 9항: result MET 은 지금처럼 note 로 해소 방안을 쓰고 RESOLVED, needsCustomer false. result NOT_MET 은 고객이 충족하지 못한다고 확인한 조건이라 고객 충족으로 해소하지 않는다. instruction 에 고객 충족이 아닌 다른 해소 방법(협력사 수행 등)이 있으면 그 방법을 해소 방안으로 RESOLVED, 없으면 고객이 충족하지 못한다는 것과 남은 길을 해소 방안에 적고 OPEN. 둘 다 needsCustomer false 이고 그 조건으로 확인 필요를 올리지 않는다. note 는 회사 사실로 옮기지 않는다 |

- proposal-write-section, proposal-verify-fidelity 지시문은 바꾸지 않는다. 서버가 충족 확인만 전달한다
- 연결(connection_id)과 단계 구성은 바뀌지 않는다. 올리기 전에 상용 현행 정의와 연결 등 핵심 칸을 대조한다
- MCP 도구 응답 칸이 늘어 BE 배포 뒤 Aimbase 연결을 다시 맺는다


## CR-222: 가격 표 원문 줄과 머리 줄, 원문 옮김 대조

### MCP 도구 변경

| 도구 | 바뀌는 것 |
|------|----------|
| save_opportunity_analysis | 인자 `priceSources` 를 더한다. 읽기 단계 결과 목록(`{{extract_facts.structured_data}}`, 파일마다 `{index, structured_data:{priceLines, priceChanges, ...}}`)을 그대로 받는다. 객체 목록과 JSON 글 둘 다 받는다. 서버는 원소마다 structured_data 의 priceLines `{clin, description, quantity, unit, period, page, header, sourceFile}` 와 priceChanges `{clin, field, from, to, page, sourceFile}` 만 꺼내 공고문 가격 항목에 `sources:{lines, changes}` 로 담는다. 번호는 대문자로 맞추고 빈칸을 빼며 번호가 빈 줄은 버린다. field 가 정한 여섯(DESCRIPTION, QUANTITY, UNIT, PERIOD_OF_PERFORMANCE, ADDED, DELETED) 밖이면 그 변경 줄을 버린다. 꼴이 맞지 않는 원소는 건너뛰고 저장은 실패시키지 않는다. priceItems 를 보내고 priceSources 가 없으면 sources 를 비운다. priceItems 를 보내지 않으면 sources 도 앞 값을 둔다(BIZ-100) |
| get_section_context, get_section_verify_input, 가격 표, 입찰 분석 입력 | 공고문 가격 항목에서 sources 를 빼고 items 와 periods 만 준다. 꼴은 그대로다 |

### 제출 검사 응답 변경

`GET /admin/bid-requests/{id}/submission-check` 의 `price` 에 둘을 더한다. 줄이 없으면 빈 배열이다(BIZ-171).

| 칸 | 꼴 | 뜻 |
|----|----|----|
| headerMismatches[] | `{clin, period, quantity, unit, subClins[]}` | 수량이 붙은 머리 줄. subClins 는 그 머리 번호의 하위 번호(가격 항목과 원문 줄에서 모은 것, 정렬) |
| sourceMismatches[] | `{kind, clin, period, quantity, unit, sourceQuantity, sourceUnit, sourceRef}` | 공고 가격 표와 다른 가격 표 줄. kind 는 MISSING(원문 금액 줄이 가격 항목에 없음, period, quantity, unit 은 원문 줄 값), EXTRA(가격 항목 줄이 원문에 없음, source 칸 비움), QUANTITY(수량이 원문과 다름). sourceRef 는 원문 줄의 `<sourceFile> p.<page>` |

- `blockers[]` 에 `PRICE_HEADER_QUANTITY`(건수 = headerMismatches 수), `PRICE_SOURCE_MISMATCH`(건수 = sourceMismatches 수)를 더한다. 다른 칸은 그대로다
- 원문 금액 줄이 없는 공고는 sourceMismatches 가 빈 배열이다. 머리 줄 대조는 원문 줄이 없어도 가격 항목의 하위 번호로 한다

### 워크플로우

| 워크플로우 | 바뀌는 것 |
|-----------|----------|
| opportunity-analysis (v3) | extract_facts 지시와 응답에 priceLines, priceChanges(원문 그대로 옮김, 머리 줄 표시, 수정 공고가 적은 번호만). build_compliance_matrix 지시 4-2 를 원천(priceLines), 하지 않는 것(요약 사실로 줄 만들기, 기간마다 스크립트로 찍어 내기), 머리 줄과 안내 줄 제외, 줄마다 원문 확인(글자 층은 검색, 그림은 Read), 수정 공고 범위, 기간 길이 규칙 범위로 고친다. save 단계 인자에 `"priceSources": "{{extract_facts.structured_data}}"` |

- 연결(connection_id)과 단계 구성은 바뀌지 않는다. 올리기 전에 상용 현행 정의와 연결, 단계 등 핵심 칸을 대조한다
- MCP 도구 인자가 늘어 BE 배포 뒤 Aimbase 연결을 다시 맺는다


## CR-225: 큰 도구 결과 나눠 주기

### MCP 도구 변경

| 도구 | 바뀌는 것 |
|------|----------|
| get_section_context, get_section_verify_input, get_section_plan_input | 선택 인자 `chunk`(정수, 1부터)를 더한다. 결과가 app.mcp.tool-result-max-chars 이하면 응답은 그대로다. 넘으면 응답 앞에 `chunk`, `totalChunks`, `chunkNotice`(다음에 부를 번호 안내)를 싣고 그 부분만 준다(BIZ-172) |

- 칸 차례를 지켜 채우고, 다 들어가지 않는 목록은 줄 단위로 다음 부분에 같은 이름으로 잇는다. 줄 하나(서류 하나)가 한 부분보다 크면 그 안의 목록(사실)을 나누고 짧은 칸(id, 이름)을 되풀이한다
- 없는 번호를 넣으면 오류 글로 전체 부분 수를 알린다
- 다른 도구는 나누지 않는다. 결과가 상한을 넘으면 서버 기록에 경고를 남긴다
- 워크플로우 지시문은 바꾸지 않는다. 도구 설명과 응답의 chunkNotice 가 이어 부르기를 안내한다
- MCP 도구 인자가 늘어 BE 배포 뒤 Aimbase 연결을 다시 맺는다

## CR-229: 정부 양식 입력

### 고객 API

| 메서드 | 경로 | 설명 |
|--------|------|------|
| GET | `/bid-requests/{id}/form-inputs` | 본인 건의 정부 양식과 칸. 본인 건이 아니면 404 |
| PUT | `/bid-requests/{id}/form-inputs` | 바꾼 칸의 답만 보낸다. 저장하고 양식 절 본문을 다시 만들고 조건이 맞으면 다시 묶는다(BIZ-177). 응답은 조회와 같다 |

조회 응답

| 칸 | 꼴 | 뜻 |
|----|----|----|
| status | `NOT_READY`, `NOT_APPLICABLE`, `INCOMPLETE`, `COMPLETE` | NOT_READY 는 문서를 쓰기 전이거나 양식 채움이 아직 없음. NOT_APPLICABLE 은 문서 작성이 끝났고 입력할 정부 양식 칸이 없음. INCOMPLETE 는 답하지 않은 칸이 하나 이상. COMPLETE 는 모두 답함 |
| editable | boolean | 확정 전이면 true |
| maxLength | 정수 | 값 하나의 글자 수 상한(POL-050) |
| answeredCount, totalCount | 정수 | 답한 칸 수, 서명을 뺀 전체 칸 수 |
| forms[] | `{sectionId, title, sourceFile, pageFrom, pageTo, busy, answeredCount, totalCount, fields[]}` | 문서 순서, 절 순서. busy 는 그 절을 다시 쓰는 중이거나 잠긴 절이면 true |
| forms[].fields[] | `{key, type, label, anchor, excerpt, reason, page, options[], slots[], answer}` | 원문 순서. type 은 `SIGNATURE`, `CHOICE`, `BLANKS`, `AFTER`. label 은 한글 이름이고 없으면 null. excerpt 는 채울 자리 둘레의 양식 원문이며 `[{text, slot}]` 조각의 배열이다. slot 은 그 조각이 몇 번째 보기나 빈칸의 자리인지(0부터)이고 그 밖의 글은 null 이다. 빈칸이 여럿이면 표 머리가 보이도록 위로 5줄을 더 싣는다. reason 은 AI 가 적은 영문 이유. options 는 CHOICE 의 보기 글(하나일 수 있음), slots 는 BLANKS 의 밑줄마다 앞에 있는 글이고 낱말이 없으면 빈 글이다 |
| forms[].fields[].answer | `{leftBlank, choice, values[]}` 또는 null | 지금 쓰이는 답. 칸의 종류나 수가 달라져 쓰지 않는 답은 null |

저장 요청 `{"answers": [{"key", "leftBlank", "choice", "values"}]}`

- leftBlank 가 true 면 비워 둠이다. CHOICE 는 choice(0부터), BLANKS 와 AFTER 는 values(slots 수와 같은 길이, AFTER 는 1)를 보낸다
- leftBlank 가 false 이고 choice 가 없고 values 가 없거나 모두 빈 글이면 그 칸의 답을 지운다
- 하나라도 걸리면 아무것도 저장하지 않는다. 오류 응답은 `{"error", "message", "keys[]"}` 이고 keys 는 걸린 칸의 key 다
- 같은 칸이 두 절에 있으면 처음 절에만 보이고 답은 두 절에 모두 들어간다

| 코드 | HTTP | 상황 |
|------|------|------|
| FORM_INPUT_LOCKED | 409 | 확정 뒤의 건 |
| FORM_INPUT_SECTION_BUSY | 409 | 보낸 칸이 있는 절을 다시 쓰는 중이거나 잠긴 절 |
| FORM_INPUT_HANGUL | 400 | 값에 한글이 있음 |
| FORM_INPUT_TOO_LONG | 400 | 값이 상한보다 긺 |
| FORM_INPUT_INVALID | 400 | 없는 칸, 서명 칸, 종류나 수가 맞지 않는 답 |

### 바뀌는 API 와 도구

| 이름 | 바뀌는 것 |
|------|----------|
| 다시 묶기(BIZ-164) | 요청과 응답은 그대로다. 묶기 전에 그 문서의 정부 양식 절 본문을 다시 만든다 |
| 제출 검사 조회 | 응답 꼴은 그대로다. CLIENT_INPUT 줄은 답하지 않은 칸이 있는 절만이다 |
| save_form_fills | fills[] 에 선택 칸 `labelKo`(칸의 한글 이름, 100자 이하)를 더한다. CLIENT 줄에만 저장한다. 한글 검사(BIZ-135)에서 이 칸은 보지 않고, 100자를 넘으면 앞 100자만 둔다. 도구 설명에 CLIENT 줄마다 적으라는 것과 선택 상자가 있는 줄은 줄마다 채움을 따로 두라는 것을 안내하고 워크플로우 지시문은 바꾸지 않는다 |

- MCP 도구 인자가 늘어 BE 배포 뒤 Aimbase 연결을 다시 맺는다
