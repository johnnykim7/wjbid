# 실행 지시서: SAM.gov Bidding Agency Platform

> 설계 버전: 1.64 | 최종 수정: 2026-12-19 | 관련 CR: CR-233, CR-230, CR-229, CR-228, CR-227, CR-226, CR-224, CR-221, CR-210, CR-207, CR-206, CR-173 4회차, CR-205, CR-174, CR-203, CR-173, CR-172, CR-003, CR-132, CR-133, CR-135, CR-136, CR-137, CR-140, CR-141, CR-142, CR-143, CR-146, CR-147, CR-153, CR-155, CR-157, CR-159, CR-160, CR-162, CR-169, CR-170, CR-171, CR-178, CR-180, CR-181, CR-182, CR-183, CR-186, CR-187, CR-188, CR-189, CR-194, CR-196, CR-199, CR-202

> **프로젝트:** bidding-agency-platform (미군 조달 입찰 AI 대행 서비스)
> **프로젝트 유형:** 풀스택 (BE: Java 17 + Spring Boot 3.2 / FE: React 19 × 2)
> **버전:** v1
> **최종 갱신:** 2026-03-19
>
> 이 문서는 **실행 지시서**입니다.
> Claude Code는 CLAUDE.md → 이 문서 → 해당 Sprint 참조 파일 순서로 읽습니다.
> 각 산출물의 상세 내용은 개별 파일을 직접 참조하세요.

---

## 0. 프로젝트 개요

SAM.gov에 올라오는 미군(USFK) 조달 입찰 공고를 자동 수집하고, AI(Aimbase)가 제안서를 작성하며, 관리자가 검토 후 최종 제출하는 입찰 대행 서비스.

- **유형:** 풀스택 (BE + Customer Portal + Admin Console)
- **모듈:** 14개 | **기능:** 45개 (MVP 31) | **비즈니스 규칙:** 14개 | **정책:** 11개
- **핵심 설계 결정:** Aimbase MCP 서버 아키텍처 (이 플랫폼이 MCP 서버), 관리자 중심 운영 모델 (ADMIN + CUSTOMER 2역할)
- **연관 서비스:** SAM.gov API, Aimbase (LLM 오케스트레이션), MinIO (파일 스토리지)

---

## 1. 산출물 맵

### 1단계: 요구사항 분석

| 번호 | 산출물 | 파일명 | 요약 |
|------|--------|--------|------|
| T1-1 | 기능 요구사항 명세서 | `T1-1_기능요구사항_명세서.md` | 14모듈 45기능 (MVP 31 / later 14) |
| T1-2 | 모듈 요약 | `T1-2_모듈_요약.md` | 모듈별 기능 수/MVP/책임 |
| T1-3 | 비즈니스 규칙 | `T1-3_비즈니스_규칙.md` | 14개 불변 규칙 |
| T1-4 | 정책 정의 | `T1-4_정책_정의.md` | 11개 변경 가능 규칙 |
| T1-5 | FSM 상태 정의 | `T1-5_FSM_상태_정의.md` | BidRequest 9상태 + BidDocument 3상태 |
| T1-6 | 이벤트 계약 | `T1-6_이벤트_계약.md` | 내부 8개 + 외부 3개 이벤트 |
| T1-7 | Sprint 구조도 | `T1-7_Sprint_구조도.md` | 8 Sprint, 의존관계, 검증 기준 |
| T1-8 | 시스템 가이드 | `T1-8_시스템_가이드.md` | 비개발자용 시스템 설명 |

### 2단계: 아키텍처 설계

| 번호 | 산출물 | 파일명 | 요약 |
|------|--------|--------|------|
| T2-1 | 기술 스택 결정서 | `T2-1_기술스택_결정서.md` | BE/FE/AI 기술 선택과 이유 |
| T2-2 | CLAUDE.md | 프로젝트 루트 `CLAUDE.md` | 프로젝트 컨텍스트, 규칙, 테스트 전략 |

### 3단계: 상세 설계

| 번호 | 산출물 | 파일명 | 요약 |
|------|--------|--------|------|
| T3-1 | 데이터 모델 | `T3-1_데이터_모델.md` | 15 엔티티, 10 Enum |
| T3-2 | API 설계 | `T3-2_API_설계.md` | REST 51개 + MCP Tool 8개 |
| T3-3 | 화면 구조 (IA) | `T3-3_화면_구조.md` | Portal 11페이지 + Admin 8페이지 |
| T3-4 | 화면 상호작용 | `T3-4_화면_상호작용.md` | 4개 복잡 페이지 인터랙션 |
| T3-5 | 단위테스트 명세 | `T3-5_단위테스트_명세.md` | 74개 테스트 케이스 |

### 관리

| 번호 | 산출물 | 파일명 | 요약 |
|------|--------|--------|------|
| CR | 변경 이력 | `CR_변경_이력.md` | CR 목록 |

---

## 2. 기술 스택 요약

### 백엔드

| 영역 | 선택 | 비고 |
|------|------|------|
| 언어 | Java 17 | |
| 프레임워크 | Spring Boot 3.2 | |
| DB 접근 | Spring Data JPA + Hibernate | |
| DB | MariaDB 11.2 | |
| 캐시 | Redis 7.2 | |
| 인증 | JWT (HS256) | Access 15min + Refresh 7day |
| 이메일 | Spring Mail + Thymeleaf | |
| MCP | MCP Java SDK | JSON-RPC 2.0 |

### 프론트엔드

| 영역 | 선택 | 비고 |
|------|------|------|
| 프레임워크 | React 19 + TypeScript 5 | Vite 7 빌드 |
| 상태 관리 | Context API | AuthContext |
| UI 라이브러리 | ds-ui(`@therecommerce-develop/ds-ui`) + Radix UI + Lucide Icons | 관리자 콘솔은 전 화면 ds-ui 부품, 아이콘 lucide-react, 글꼴 Pretendard (CR-182) |
| 스타일 | TailwindCSS 4.1 | |
| HTTP | Axios | |
| 에디터 | TipTap | 문서 편집 |

---

## 3. 모듈 총괄

| 모듈 | 기능 수 | 책임 | 외부 연동 |
|------|---------|------|----------|
| A. 인증 | 11 | 회원가입(이메일 인증번호), 로그인, JWT 관리, SNS 가입·로그인 (CR-146), 회원 구분 (CR-157), 비밀번호 재설정 (CR-186), 로그인 실패 횟수 제한 (CR-196), 사업자등록증 확인 (CR-228) | 네이버, 카카오 로그인(구글 보류), 알림 서버 메일 틀 (CR-146), 국세청 진위확인, 등록증 읽기 서비스 registration-reader (CR-228) |
| B. 공고 수집 | 13 | SAM.gov 수집 + **사전 분석 + 노출 관리** (CR-003), SAM 키 교체 (CR-203), 한국 수행 공고 수집 (CR-205) | SAM.gov API, **Aimbase** |
| C. 공고 열람 | 4 | 검색, 상세, 필요 문서, 북마크 | — |
| D. 입찰 접수 | 4 | 신청, 문서 업로드, 현황 조회 | MinIO |
| E. 문서 생성 (AI) | 3 | AI 제안서 생성, 버전 관리 | Aimbase |
| F. 문서 편집 | 3 | 관리자 편집, 잠금, PDF | — |
| G. 템플릿 | 2 | 문서 양식 CRUD | — |
| H. 알림 | 2 | 이메일 발송, 마감 알림 | SMTP |
| I. FSM | 1 | 상태 전이 관리 | — |
| J. MCP 서버 | 4 | Aimbase 연동 Tool | Aimbase |
| K. 자격 진단 | 2 | AI 사전 진단 | Aimbase |
| L. 요금 | 2 | 요금 안내 | — |
| M. 관리자 | 7 | 회원/입찰/수집/**공고** 관리 (CR-003), 관리자 등급과 메뉴 권한, 관리자 추가와 해제 (CR-207), 가입 승인 (CR-228) | — |
| N. 인증 가이드 | 1 | 정적 가이드 페이지 | — |
| O. 고객센터 | 6 | 1:1 문의 접수, 관리자 알림, 관리자 조회·답변 (CR-132), 공지사항, 자주 묻는 질문 (CR-133), 1:1 문의 파일 첨부 (CR-202) | bp-notification |
| P. 메뉴 속 화면 | ~~21~~ 20 | 속페이지 틀, 항목별 준비 안내, 등록·컨설팅 서비스 안내, ~~입찰 교실 4화면~~ 교육 3화면(CR-147: 무료 입찰 교실 폐기, 교육 자료·용어 사전·서식 모음은 고객센터 묶음) (CR-133, T1-1 R 모듈). 있는 데이터로 여는 6화면과 모은 공고 목록·집계 API 6개 (CR-135). 낙찰 업체 저장과 지난 낙찰 다시 받기, 낙찰 업체, 기지 관리와 기지별 지도, 서류 만료일과 유효기간 알림, 만료 메일 (CR-136, T1-1 T 모듈) | O. 고객센터(상담 신청), B. 공고 수집(모은 공고 읽기만, CR-136 은 낙찰 칸 저장), H. 알림(만료 메일, bp-notification) |
| V. 미 연방 계약 자료 | ~~10~~ 4 | USAspending 매일 받기와 옵션 끝날짜 받기, 받기 기록, ~~계약 구분(예측)과 근거, 다음 달 공고, 재발주 달력, 회원 계약과 옵션 연장 알림, 계약 끝 메일,~~ 낙찰가 범위 (CR-142, T1-1 V 모듈. CR-147 에서 재발주 예측, 회원 계약, 계약 끝 메일 폐기) | USAspending.gov API, ~~H. 알림(계약 끝 메일, bp-notification),~~ C. 공고 열람(공고 업종 코드 읽기) |
| U. 제출 전 검사 | 5 | 요구 항목을 공고 분석에서 채우기, 내 입찰 건과 건별 제출 전 검사, 요구 서류 올리기와 서류함에서 고르기, 형식·쪽수 판정 (CR-141, T1-1 U 모듈). AI 요구사항 추출과 MCP save_requirements 걷어냄 | MinIO, O. 고객센터(검토 신청) |
| W. 서류함 고정 칸 | 1 | 서류함 고정 다섯 칸과 국문·영문 칸, 영문 먼저 고르기(BIZ-065), 가장 긴 낱말 분류 찾기(BIZ-066) (CR-147, T1-1 W 모듈). 올린 서류 원본 열기와 내려받기(BIZ-173, CR-230) | 없음 |
| AA. 검색 노출과 광고 전환추적 | ~~5~~ 10 | 검색 사이트 소유확인 표시, 사이트 설명 문구, robots.txt 와 사이트맵, 광고 전환추적, 처리방침 자동 수집 장치와 행태정보 조항 (CR-224). 공개 화면 32개를 빌드 때 화면별 HTML 로 미리 그리기(`npm run build` 끝에 `scripts/prerender.mjs`), 없는 주소 404 안내, 링크 미리보기 대표 이미지, nginx gzip, 준비 중 메뉴 숨김과 혜택 문구 (CR-226) | 네이버 전환추적, 구글 태그 |

---

## 4. 데이터 모델 요약

> 상세: `docs/AI-SDLC/T3-1_데이터_모델.md`

- **엔티티 16개**: Member, Opportunity, OpportunityAttachment, **OpportunityAnalysis** (CR-003), OpportunityRequirementItem, BidRequest, ClientDocument, BidDocument, BidDocumentVersion, DocumentTemplate, RequirementFulfillmentMap, Bookmark, NotificationLog, CollectorRun, KeywordGroup, EventLog / CR-132: Inquiry, InquiryType 추가(T3-1) / CR-136: MilitaryBase 추가, Opportunity 낙찰 칸 3개, MemberDocument 만료일(T3-1) / CR-137: EligibilityAnswer 추가(T3-1) / CR-141: ClientDocument 쪽수 칸(T3-1) / CR-142: FederalContract, FederalContractSyncRun, MemberContract 추가(T3-1) / CR-202: InquiryAttachment 추가(T3-1)
- **FSM 관리 엔티티**: BidRequest (9상태), BidDocument (3상태), **Opportunity (2상태: HIDDEN/VISIBLE)**, **OpportunityAnalysis (4상태)** (CR-003), **Inquiry (2상태: RECEIVED/ANSWERED)** (CR-132)
- **핵심 원칙**: UUID PK, JSON 컬럼(stateHistory, rawJson, contentJson), 문서 버전 불변성, 콘텐츠 해시 중복 검출

---

## 5. Sprint별 참조 가이드

### Sprint 1: 프로젝트 세팅 + 인증

**목표:** 프로젝트 구조 정리, DB 마이그레이션, 회원가입/로그인 구현
**기능:** 5개 (작업 1-1, 1-2, BID-AUTH-001~003)

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | BE 아키텍처 규칙, 네이밍 |
| 2 | `docs/AI-SDLC/T3-1_데이터_모델.md` | Member, Role Enum |
| 3 | `docs/AI-SDLC/T1-1_기능요구사항_명세서.md` | BID-AUTH-001~003 |
| 4 | `docs/AI-SDLC/T1-3_비즈니스_규칙.md` | BIZ-008 (이메일 유일성) |
| 5 | `docs/AI-SDLC/T3-2_API_설계.md` | A. 인증 API |
| 6 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-AUTH-001~008 |
| 7 | `docs/AI-SDLC/T1-7_Sprint_구조도.md` | Sprint 1 검증 기준 |

#### FE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | FE 아키텍처 규칙 |
| 2 | `docs/AI-SDLC/T3-3_화면_구조.md` | 홈, 로그인, 회원가입, 프로필 |
| 3 | `docs/AI-SDLC/T3-2_API_설계.md` | A. 인증 API |
| 4 | `docs/AI-SDLC/T1-7_Sprint_구조도.md` | Sprint 1 FE 검증 기준 |

**핵심 설계 결정:**
- Role을 ADMIN + CUSTOMER 2개로 단순화. Flyway 마이그레이션으로 기존 역할 정리
- JWT HS256: Access 15min + Refresh 7day
- 회원가입 시 기본 역할은 CUSTOMER

**핵심 검증:** 회원가입 → DB 저장 → JWT 발급 → 인증 필요 API 호출 성공

---

### Sprint 2: 공고 수집 + 알림 + 사전 분석 (CR-003 확장)

**전제:** Sprint 1 완료
**기능:** 8개 (BID-OPP-001~008, BID-NOTIFY-001) — CR-003으로 BID-OPP-006~008 추가

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | BE 규칙 |
| 2 | `docs/AI-SDLC/T3-1_데이터_모델.md` | Opportunity, OpportunityAttachment, **OpportunityAnalysis (CR-003)**, CollectorRun, KeywordGroup, NotificationLog |
| 3 | `docs/AI-SDLC/T1-1_기능요구사항_명세서.md` | BID-OPP-001~005, **BID-OPP-006~008 (CR-003)**, BID-NOTIFY-001 |
| 4 | `docs/AI-SDLC/T1-3_비즈니스_규칙.md` | BIZ-004 (원본 보존), BIZ-005 (중복 검출), BIZ-012 (알림 멱등) |
| 5 | `docs/AI-SDLC/T1-4_정책_정의.md` | POL-001 (수집 주기), POL-002 (알림 대상) |
| 6 | `docs/AI-SDLC/T1-6_이벤트_계약.md` | OpportunitiesCollected, AttachmentDownloaded |
| 7 | `docs/AI-SDLC/T3-2_API_설계.md` | B. 공고 수집 API |
| 8 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-OPP, TC-ATT, TC-NOTI |
| 9 | `docs/AI-SDLC/T1-7_Sprint_구조도.md` | Sprint 2 검증 기준 |

**핵심 설계 결정:**
- SAM.gov API 호출은 cron 4회/일 + 수동 트리거
- 원본 JSON은 rawJson 필드에 보존 (BIZ-004)
- 이메일 발송은 Thymeleaf HTML 템플릿 사용
- 알림 중복 방지: idempotencyKey 기반
- **(CR-003)** 첨부파일 다운로드 완료 → 자동 사전 분석 트리거 (Aimbase 워크플로우)
- **(CR-003)** 관리자 수동 첨부파일 업로드 → 사전 분석 트리거
- **(CR-003)** Opportunity.visibility: HIDDEN(기본) → 관리자 승인 → VISIBLE (사용자 노출)
- **(CR-019)** 수집 시 SAM `resourceLinks`를 OpportunityAttachment로 적재. 외부 사이트라 자동 다운로드 불가하면 `MANUAL_FETCH_REQUIRED` 표식 (BIZ-020)
- **(CR-019)** 관리자 수동 업로드 → StorageService 실제 저장 + SUCCESS 전이 (`MANUAL_FETCH_REQUIRED` 행 갱신 또는 신규)
- **(CR-019)** 공고문 한글화(NoticeService) 시 SUCCESS 첨부의 다운로드 URL을 워크플로우 입력 `attachmentFiles[]`로 전달 → Aimbase parse_document 발췌 반영
- **(CR-160)** 수집 때 새 공고(정정 새 판 포함)와 내용이 바뀐 공고는 PIEE 받기 결과를 WAITING 으로 건다. 낙찰 공지, 공고번호 빈 공고, `PIEE_FETCH_ENABLED=false` 는 걸지 않는다 (BIZ-079)
- **(CR-160)** PIEE 받기 일꾼(`@Scheduled`, `app.piee.fetch-interval-ms`)이 WAITING 공고를 오래된 순으로 하나씩 집는다. 그 공고의 SAM 첨부가 PENDING 이면 `PIEE_SAM_WAIT_MINUTES` 까지 미룬다. WAITING 에서 FETCHING 은 조건부 갱신으로 한 번만 잡는다. FETCHING 이 `PIEE_TIMEOUT_SECONDS` 두 배를 넘으면 FAILED
- **(CR-160)** 받기: `PIEE_NOTICE_URL` 을 쿠키를 보관하며 연다(끝 주소가 `index.xhtml` 이면 NOT_FOUND). 같은 쿠키로 `viewPublicNotice.xhtml` 에 양식을 보낸다(`form_SUBMIT=1`, 화면의 `javax.faces.ViewState`, `form:_idcl=downloadAllAttachments`). 단추가 없으면 DONE 0개. 응답은 임시 파일로 받고 `PIEE_MAX_ZIP_MB` 를 넘으면 끊는다. 압축 파일마다 SHA-256 을 세어 BIZ-080 으로 넣거나 건너뛴다. 임시 파일은 끝나면 지운다. 새 라이브러리 없이 지금 쓰는 Apache HttpClient 5 와 java.util.zip 을 쓴다
- **(CR-160)** 압축 풀기와 첨부 넣기는 서비스(OpportunityAttachmentIngestService)로 옮겨 관리자 손 올리기(CR-037)와 같이 쓴다. 컨트롤러는 받고 돌려주기만 한다. SAM 자동 받기와 손 올리기도 content_sha256 을 남긴다
- **(CR-160)** OpportunityAdminDto 에 pieeFetchStatus, pieeFetchStatusAt, pieeFileCount, pieeFetchMessage, pieeUrl. 관리자 원본 공고 상세 PIEE 칸이 받기 결과 한 줄을 보이고 PIEE 입찰서류 보기 주소를 pieeUrl 로 쓴다

**핵심 검증:** cron 수집 → DB 저장 → 중복 검출 → 첨부 다운로드 → **사전 분석 자동 트리거** → 관리자 이메일 수신 → **관리자 승인 → 사용자 노출**

---

### Sprint 3: 공고 열람 + 자격 진단

**전제:** Sprint 2 완료
**기능:** 5개 (BID-BROWSE-001~004, BID-QUAL-001~002)

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | BE 규칙 |
| 2 | `docs/AI-SDLC/T3-1_데이터_모델.md` | Opportunity, OpportunityRequirementItem, Bookmark |
| 3 | `docs/AI-SDLC/T1-1_기능요구사항_명세서.md` | BID-BROWSE, BID-QUAL |
| 4 | `docs/AI-SDLC/T3-2_API_설계.md` | C. 공고 열람, D. 즐겨찾기, E. 자격 진단 |
| 5 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-BROWSE, TC-BM, TC-QUAL(CR-137, CR-140), TC-PRE(CR-141), TC-FED(CR-142) |

#### FE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | FE 규칙 |
| 2 | `docs/AI-SDLC/T3-3_화면_구조.md` | 공고 검색, 공고 상세, 즐겨찾기, 가이드 |
| 3 | `docs/AI-SDLC/T3-4_화면_상호작용.md` | 공고 상세 — 입찰 신청 (자격 진단 부분) |
| 4 | `docs/AI-SDLC/T3-2_API_설계.md` | C, D, E API |

- **(CR-162)** 사이트 자료 규모 `GET /opportunities/stats/site` 는 공개 조회다. 서비스가 미 연방 계약 자료 행 수, 모은 공고(지운 것 제외, 같은 공고번호 한 건), 마감 전 공고(모은 공고 목록의 마감 전, 같은 공고번호 하나만과 같은 계산)를 센다. 마감 전 판정과 같은 공고번호 하나만 남기는 계산은 모은 공고 목록의 것을 그대로 써 숫자가 어긋나지 않게 한다. 숫자를 저장하거나 고정하지 않는다(BIZ-082)
- **(CR-162)** 고객 포털: 메뉴 정의에서 맞춤 판정 묶음을 입찰 자격 진단으로 바꿔 맨 뒤로, 사이트 정보의 서비스 한 줄과 저작권 줄, 유틸 띠 회원 구분 꼬리표(AuthContext 의 membership, loading 이면 비움), 홈 공고 줄 글자 크기(wjbid-aida.css), 대표 문장 아래 자료 규모 한 줄(못 받으면 숨김), 등록·컨설팅 안내 간략화(화면 정의 파일의 단계 설명, 안내 상자, 준비할 것을 지우고 비용 한 줄)
- **(CR-162)** 고객 화면 문구는 CR-162 점검표(docs/CR/CR-162_고객화면_문구와_배치.md 부록)대로 고친다. 점검표 고칠 문구에 옛 이름(적격성 진단 등)이 남아 있으면 용어표 「고객 화면 이름」 이 우선한다. 요술봉, 로봇, 로켓 아이콘은 서류, 확인, 돋보기 아이콘으로. 고객 알림 제목의 "[Bidding Agency]" 머리말을 뺀다(BIZ-081)

**핵심 검증:** 공고 목록 페이징/검색/필터 → 상세 + 요구사항 + 첨부 → 북마크 토글

---

### Sprint 4: 입찰 접수 + FSM

**전제:** Sprint 3 완료
**기능:** 7개 (BID-REQ-001~004, BID-FSM-001, BID-PRICE-002, BID-NOTIFY-002)

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | BE 규칙 |
| 2 | `docs/AI-SDLC/T3-1_데이터_모델.md` | BidRequest, ClientDocument, ServiceLevel Enum, BidRequestState Enum |
| 3 | `docs/AI-SDLC/T1-5_FSM_상태_정의.md` | BidRequest 전체 FSM |
| 4 | `docs/AI-SDLC/T1-3_비즈니스_규칙.md` | BIZ-001 (FSM 화이트리스트), BIZ-006 (중복 신청), BIZ-011 (파일 크기) |
| 5 | `docs/AI-SDLC/T1-6_이벤트_계약.md` | BidRequestCreated, BidRequestStateChanged, DocumentsReceived, DeadlineApproaching |
| 6 | `docs/AI-SDLC/T3-2_API_설계.md` | F. 입찰 접수, G. 고객 문서 제출, H. 입찰 관리 |
| 7 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-BID, TC-FSM, TC-DOC-UPLOAD, TC-DEADLINE |

#### FE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | FE 규칙 |
| 2 | `docs/AI-SDLC/T3-3_화면_구조.md` | 내 입찰 현황, 입찰 상세, 대시보드, 입찰 관리 |
| 3 | `docs/AI-SDLC/T3-4_화면_상호작용.md` | 공고 상세 입찰 신청, 입찰 상세 문서 업로드, 입찰 상세 관리 |
| 4 | `docs/AI-SDLC/T3-2_API_설계.md` | F, G, H API |

**핵심 설계 결정:**
- FSM 화이트리스트: 허용 전이만 실행, 나머지 전부 거부
- 동일 공고 중복 신청 방지: (member_id, opportunity_id) UNIQUE 제약
- 마감 알림: D-7, D-3, D-1 스케줄러

**핵심 검증:** 신청 → CREATED → DOCS_PENDING → 문서 업로드 → DOCS_RECEIVED → 전체 FSM 전이 테스트

---

### Sprint 5: MCP 서버 + Aimbase 연동 (CR-002 갱신)

**전제:** Sprint 4 완료
**기능:** 6개 (BID-MCP-001~005, 작업 5-1)

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | BE 규칙, AI 연동 섹션 |
| 2 | `docs/AI-SDLC/T3-2_API_설계.md` | MCP 서버 전체 + Aimbase 워크플로우 호출 |
| 3 | `docs/AI-SDLC/T1-1_기능요구사항_명세서.md` | BID-MCP-001~005 |
| 4 | `docs/AI-SDLC/T1-3_비즈니스_규칙.md` | BIZ-013 (MCP 무상태) |
| 5 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-MCP 전체 |

**핵심 설계 결정 (CR-002):**
- MCP 전송: HTTP POST (`POST /mcp`) + **SSE** (`GET /mcp/sse` + `POST /mcp/message`) 이중 지원
- 11개 Tool (기존 8개 + CR-003 신규 3개: get_opportunity_analysis, save_opportunity_analysis, get_past_submissions)
- McpDispatcher 추출 → HTTP/SSE 공유
- LLMPlatformClient: `localhost:9000` → Aimbase `59.8.160.12:8280`, `X-API-Key` 인증 추가
- AIWorkflowService: 후처리 저장 로직 제거 (Aimbase MCP 콜백으로 대체)
- 순환 트리거 방지 가드 추가

**핵심 검증:**
1. Aimbase 연결 확인 (LLMPlatformClient.isHealthy())
2. Aimbase에서 SSE로 MCP 서버 등록 → discover → 11개 Tool 목록 확인
3. 워크플로우 실행 → MCP 콜백 → 데이터 저장 확인
4. Aimbase 셋업 스크립트 실행 (Connection, MCP Server, Workflow 생성)

---

### Sprint 6: 문서 생성 + 템플릿

**전제:** Sprint 5 완료
**기능:** 11개 (BID-TPL-001~002, BID-DOC-001~007, BID-DOC-010~011). BID-DOC-004~005 는 CR-169, BID-DOC-006~007 은 CR-170, BID-DOC-010 은 CR-171, BID-DOC-011 은 CR-172

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `CLAUDE.md` | BE 규칙 |
| 2 | `docs/AI-SDLC/T3-1_데이터_모델.md` | DocumentTemplate, BidDocument, BidDocumentVersion |
| 3 | `docs/AI-SDLC/T1-3_비즈니스_규칙.md` | BIZ-002 (버전 불변), BIZ-010 (사용 중 템플릿 삭제 불가) |
| 4 | `docs/AI-SDLC/T1-6_이벤트_계약.md` | DocumentGenerated, AimbaseWorkflowCompleted |
| 5 | `docs/AI-SDLC/T3-2_API_설계.md` | I. 문서 템플릿 |
| 6 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-TPL, TC-DOCGEN |

#### FE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `docs/AI-SDLC/T3-3_화면_구조.md` | 문서 양식 관리 |
| 2 | `docs/AI-SDLC/T3-2_API_설계.md` | I. 템플릿 API |

**핵심 설계 결정 (CR-003 / CR-014):**
- BID-DOC-001 LLM 입력 3파이프라인: ①OpportunityAnalysis(캐시) + ②ClientDocument[](사실 출처) + ③**성공 제안서 자산**(CR-014 개정 — 기존 "사용자 과거 BidDocument[]"에서 대체)
- ③ = 신규 공고 industry_type(BIZ-018) 매칭 → successGuide(PatternGuide.guideJson) + referenceSamples[](성공 제안서 원본 메타+다운로드 URL, Aimbase가 parse_document로 발췌) + referenceUsagePolicy(사실 복붙 금지, BIZ-019)
- 조회해서 전달하면 끝. industry_type=NULL(미분류)이면 빈 처리. 조건 분기 없음
- 사전 분석이 COMPLETED 상태여야 문서 생성 가능
- **(CR-169)** ②는 CR-169 전까지 설계, 절 작성, 절 검증에 들어가지 않았다. 입찰 건이 ANALYZING 이 되면 후보 서류(그 건의 client_documents, 그 회원의 만료 전 member_documents)를 내용 해시로 묶어 Aimbase 워크플로우 client-document-read 로 읽고 document_readings 에 사실을 남긴다(BIZ-085, 086). 같은 해시는 다시 읽지 않는다
- **(CR-169)** 읽는 꼴은 서버가 정해 서명 주소 `/mcp/document-readings/{readingId}/download` 로 준다. 그림은 iText 로 한 쪽 PDF, DOCX, XLSX, PPTX 는 Apache POI 로 글자만, HWP 는 스킬 `scripts/convert_hwp.py` 를 Aimbase skill_run 으로. 그 밖은 UNSUPPORTED
- **(CR-169)** 읽는 중이면 GENERATING 전환 409(BIZ-087). 설계가 절마다 sourceReadingIds 를 고르고 서버는 읽음 후보만 받는다(BIZ-088). 절 작성과 절 검증은 sourceDocuments 를 받고 회사 사실은 거기서만, 없으면 `[Client data required: ...]`(BIZ-089)
- **(CR-169)** Aimbase 소스는 고치지 않는다. 워크플로우 정의(`docs/workflows/client-document-read.steps.json` 신설, proposal-design, proposal-write-section, proposal-verify-fidelity 지시문)만 올린다. MCP 도구가 바뀌므로 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-169)** 문서 묶기는 서버(ProposalAssembleService)가 한다. 장, 절, 블록 순서로 TipTap 문서를 만들어 새 버전으로 저장하고(편집자는 작성을 시킨 관리자), 모든 문서 종류를 마친 뒤 하나라도 묶였으면 REVIEW 로 넘긴다. Aimbase proposal-assemble 은 부르지 않는다(10/25 상용 4차 시험 결함, 사용자 10:27 "1")
- **(CR-170)** 고객 서류 읽기가 끝나면(진입 때 읽을 것이 없으면 바로) 서버가 입찰 분석 회차(bid_analyses)를 만들고 Aimbase 워크플로우 bid-analysis 를 부른다(BIZ-090). 단계 셋이 스킬 01 STEP 2~7, 11, 02 로 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정을 save_bid_analysis 로 차례로 저장한다. 자료는 get_bid_analysis_input 과 search_award_history(federal_contracts, 낙찰 공고)이고 웹 검색은 쓰지 않는다(BIZ-093)
- **(CR-170)** Pwin, 판정, 강점과 약점, 핵심이슈 순위는 DECISION 저장 때 서버가 POL-041 로 계산한다(BIZ-091). 관리자 결정이 GO, CONDITIONAL_GO 가 아니면 GENERATING 전환 409 `BID_DECISION_REQUIRED`(BIZ-092). ANALYZING 에서 CLOSED 를 허용한다
- **(CR-170)** Aimbase 소스는 고치지 않는다. 워크플로우 정의 `docs/workflows/bid-analysis.steps.json` 을 신설해 올린다. MCP 도구가 셋 늘어나므로 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-171)** 입찰 분석 결정이 GO, CONDITIONAL_GO 로 저장되면 커밋 뒤 서버가 수주 전략 회차(win_strategies)를 만들고 Aimbase 워크플로우 win-strategy 를 부른다. 지금 회차가 작성 중이거나 같은 결정 시각으로 이미 돈 회차가 있으면 시작하지 않는다(BIZ-117). 단계 둘이 스킬 01 평가 분석과 스킬 03 전략서로 get_win_strategy_input, save_win_strategy 를 차례로 부른다
- **(CR-171)** 평가 방식은 EVALUATION 저장 때 서버가 요소별 판정으로 계산한다. 가격 외 요소가 없거나 미상이 하나라도 있으면 UNKNOWN, 비교 평가가 하나라도 있으면 TRADEOFF, 전부 적합 판정이면 LPTA(BIZ-118). 전략서 본문 검사는 저장 때 서버가 하고 어긋나면 저장을 거부한다
- **(CR-171)** 승인은 회차가 작성 완료이고, 입찰 분석 결정과 결정 시각이 회차 입력과 같고, 평가 방식이 정해졌거나 미상인 채 진행이 기록되고, 조건 해소가 전부 RESOLVED 일 때만 된다(BIZ-119). 승인된 전략이 없으면 GENERATING 전환 409 `WIN_STRATEGY_REQUIRED`(BIZ-120). 목차 설계 입력 get_proposal_design_input 에 승인 전략 winStrategy 를 싣고, 절 작성과 절 검증 지시는 그대로다(BIZ-121)
- **(CR-171 후속)** 관리자가 결정 조건마다 고객 확인을 기록한다(win_strategy_confirmations, V65_1). 기록은 회차의 입력 결정(bid_analysis_id, input_decided_at)에 묶이고 조건은 SHA-256 으로 유일하다. 회차를 시작하기 전에 기록한 것을 get_win_strategy_input STRATEGY 의 conditionConfirmations 로 싣고, 저장 검사가 그 조건의 해소 줄이 RESOLVED, needsCustomer false 인지 본다. 승인 조건은 바꾸지 않는다(BIZ-124). win-strategy 지시문 규칙 9 를 고쳐 상용 현행과 대조한 뒤 PUT 한다
- **(CR-171)** Aimbase 소스는 고치지 않는다. 워크플로우 정의 `docs/workflows/win-strategy.steps.json` 을 신설하고 proposal-design 설계 지시를 고쳐 올린다. MCP 도구가 둘 늘어나므로 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-172)** 입찰 건이 GENERATING 에 들어가면 서버가 기획 회차(proposal_plannings, V66)를 RUNNING 으로 만들고 문서 구성의 문서마다 proposal-design 을 부른 뒤, 평가받는 문서는 proposal-section-plan 을 장 순서, 절 순서로 절 세 개씩 부른다. 섹션 기획서가 없는 절은 한 번 더 부른다. 끝나면 WAITING, 실패하거나 장과 절이 없는 문서가 있으면 FAILED(BIZ-125). 서버 시작 때 RUNNING 회차는 FAILED 로 바꾼다
- **(CR-172)** 목차 전략표 줄은 save_proposal_structure 의 절 outline 으로 받아 proposal_section.outline_json 에, 섹션 기획서는 save_section_plans 로 받아 plan_json 에 저장한다. 섹션 기획서는 저장 검사 일곱(BIZ-128)을 절마다 하고 통과한 절만 저장한다. 답의 형태 기본값은 이행 주체로 계산한다(BIZ-127)
- **(CR-172)** 목차 확정(BIZ-129)이 되면 커밋 뒤 문서마다 절 작성, 절 검증, 묶기를 실행하고 하나라도 묶이면 REVIEW 로 전환한다(CR-169 그대로). 다시 기획(BIZ-130)은 GENERATING 에서 회차가 없거나 WAITING, FAILED 일 때만 신규 회차로 시작한다. 절 작성과 절 검증 입력은 목차 전략표 줄, 섹션 기획서, 요구마다 답의 형태를 받고, 답하지 않음 줄은 충족 매핑에 남기지 않는다(BIZ-131)
- **(CR-172)** Aimbase 소스는 고치지 않는다. 워크플로우 정의 `docs/workflows/proposal-section-plan.steps.json` 을 신설하고 proposal-design, proposal-write-section, proposal-verify-fidelity 지시를 고쳐 올린다. MCP 도구가 둘 늘어나므로 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-173)** 정부 양식 문서의 목차를 저장할 때 절에 formSource 가 있으면 서버가 공고 첨부(내려받기 성공분)에서 그 쪽 글을 iText 로 뽑아 proposal_section.form_source_json(V67)에 둔다. 어긋나면 그 절은 양식 원문 없이 두고 응답에 사유를 준다(BIZ-133). 목차 설계의 작업 자리에는 공고 첨부가 없으므로 쪽 범위는 get_form_pages(같은 파일과 쪽 범위 검사, 쪽마다 뽑은 글)로 읽어 정한다. 정부 양식 절은 맡는 쪽 SYSTEM_FORM 줄의 REQ ID 만 건다(BIZ-102)
- **(CR-173)** 양식 원문이 있는 절은 proposal-write-section 이 save_form_fills 로 채움만 저장한다. 서버가 채움 검사 일곱(BIZ-135, 한글과 겹침 포함)을 하고 통과하면 양식 원문에 채움을 넣은 본문 블록으로 바꿔 작성 끝으로 두고, 통과와 탈락 모두 RULE 검증 기록을 남긴다. 서버는 이 절에 절 검증을 부르지 않고, 작성 끝이 아니면 한 번 더 부른 뒤 다시 작성 대상으로 둔다. 이 절은 save_section_blocks 를 받지 않고, 검증만 다시 하면 저장한 채움을 지금 출처 값으로 다시 검사한다. 제출 검사는 이 절의 채움 검사 기록을 절 검증 결과로 본다(BIZ-132)
- **(CR-173)** Aimbase 소스는 고치지 않는다. proposal-design, proposal-write-section 지시를 고쳐 올린다. MCP 도구가 하나 늘어나므로 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-173 2회차)** 절 기획의 증빙 줄은 evidence(붙일 고객 서류 readingId 와 쪽 범위)와 원문과 다른 서류면 equivalenceReason 을 plan_json 에 둔다. save_section_plans 가 사유 여섯으로 검사하고, 절 기획은 새 도구 get_document_pages 로 근거 서류의 쪽 글과 그 쪽의 서류 사실을 읽어 쪽을 정한다. 서류 파일은 읽음의 내용 해시로 그 입찰 건의 client_documents 에서 찾는다(BIZ-136)
- **(CR-173 2회차)** save_section_blocks 는 기획이 있는 절에서 증빙 줄과 증빙 블록이 하나씩 맞아야 저장하고, 블록 source_evidence 에 기획의 붙임을 서버가 싣는다. 묶기는 증빙 블록 뒤에 evidencePages 노드를 두고, 문서 PDF 내보내기(서비스로 옮김)는 그 자리에 고객 서류의 쪽을 iText 쪽 복사로 잇는다. 파일이나 쪽이 없으면 409. 관리자 콘솔은 기획 확정 화면, 절 트리, 문서 편집기(붙임 노드 확장)에 붙임을 보인다(BIZ-137)
- **(CR-173 2회차)** 제출 검사 줄 판정은 관리자 줄 처리 다음에 대응 절 기획의 증빙 줄을 본다(BIZ-138). Aimbase 소스는 고치지 않는다. proposal-section-plan, proposal-write-section, proposal-verify-fidelity 지시를 하나씩 고쳐 올린다. MCP 도구가 하나 늘어나므로 배포 뒤 Aimbase 연결을 다시 맺는다. 마이그레이션 없음
- **(CR-173 3회차)** 절 본문은 영문이고 한글 사실은 괄호에 원문을 둔다(BIZ-139). save_section_blocks 는 괄호 밖 한글, REQ ID, 파일 이름이 든 블록을 저장하지 않는다(BIZ-140). 문서 PDF 는 한글을 서버 자원의 나눔고딕으로 그린다. Aimbase 소스는 고치지 않는다. proposal-write-section, proposal-verify-fidelity 지시를 하나씩 고쳐 올린다. 도구 설명이 바뀌므로 배포 뒤 Aimbase 연결을 다시 맺는다. 마이그레이션 없음
- **(CR-181)** 입찰 분석 PDF 다운로드는 관리자 콘솔만 바꾼다. 서버 API, 표, 워크플로우는 그대로다. 버튼이 인쇄용 문서를 body 바로 아래에 따로 그리고 window.print 를 부른다. 인쇄 전용 스타일로 인쇄 때는 그 문서만 보이게 한다. 세 탭과 확인 필요를 이어 그리되 그리는 조각은 화면 탭과 같은 것(BidAnalysisSections)을 쓰고, 접히는 내용은 인쇄 모드에서 펼친 채로 그린다. 인쇄 창이 닫히면(afterprint) 문서 제목을 되돌리고 인쇄용 문서를 지운다
- **(CR-178)** 목차 설계는 문서 종류를 따른다. 평가받는 문서(TECHNICAL_PROPOSAL, PAST_PERFORMANCE, PRICING_SUMMARY)만 설계 입력에 factorTree, priceItems, complianceMatrix 를 받고 절에 requirementRefs 를 건다. 커버레터는 장 1, 절 1 의 1쪽 제출 편지로 짠다. 평가받지 않는 문서의 requirementRefs 는 저장 거부, unassignedReqIds 는 빈 배열, 커버리지 응답은 evaluatedDocument false(BIZ-095). Aimbase 소스는 고치지 않고 `docs/workflows/proposal-design.steps.json` 의 설계 지시를 고쳐 다시 올린다
- **(CR-180)** 문서 구성은 공고를 따른다. 공고 분석 build_compliance_matrix 가 factorTree.factors[].documentType(TECHNICAL_PROPOSAL, PAST_PERFORMANCE, PRICING_SUMMARY, Section L 볼륨 구분이 없으면 TECHNICAL_PROPOSAL)과 factorTree.coverLetterRequired(Section L 이 cover letter, transmittal letter 를 요구할 때만 true)를 내고, save_opportunity_analysis 가 factor_tree_json 에 그대로 담는다(마이그레이션 없음). 문서 작성 시작은 구성(평가 항목의 문서 종류를 enum 순으로 한 번씩, 커버레터는 요구할 때만 맨 앞)대로 문서를 만들고, 두 키가 다 없는 옛 공고는 `app.ai.auto-generate-document-types`(POL-005)를 쓴다. 매트릭스 줄은 그 줄 factorId 의 평가 항목(하위 항목 ID 면 상위 항목)이 담기는 문서에 속하고, factorId 가 없거나 모르는 줄과 문서 종류가 없거나 모르는 평가 항목은 구성의 첫 평가받는 문서에 속한다. get_proposal_design_input, save_proposal_structure, 커버리지를 이 문서별 범위로 좁힌다(BIZ-096). Aimbase 소스는 고치지 않고 `docs/workflows/opportunity-analysis.steps.v3.json` 과 `docs/workflows/proposal-design.steps.json` 의 지시를 고쳐 다시 올린다
- **(CR-189)** 공고 분석 build_compliance_matrix 가 priceItems.items[{clin, description, quantity, unit, period, sourceRef}](가격 표를 옵션 연도까지 줄마다, 단가와 금액 없음)를 내고, save 단계 입력에 실어 save_opportunity_analysis 가 price_items_json 에 담는다. 보내지 않으면 앞 값을 둔다(BIZ-100). get_section_context, get_section_verify_input 은 documentType, noticeFacts(설계가 보는 공고문의 extracted_facts_json 전부), priceItems(그 문서가 구성의 priceOwner 일 때만), company(회원 회사 칸)를 더 주고, write-section, verify-fidelity 지시문이 공고 사실은 거기서만 쓰고 대조하게 한다(BIZ-101). 문서 구성은 공고문 required_documents_json 의 하위 항목이나 compliance_matrix_json 줄에 fulfillmentParty SYSTEM_FORM 이 있으면 구성 맨 끝에 GOVERNMENT_FORMS(평가받지 않음)를 더한다. 옛 공고(POL-005 목록)도 같다. get_proposal_design_input 은 company 를 모든 문서에, formRequirements(SYSTEM_FORM 요구 항목, opportunity_requirement_items 에서)를 GOVERNMENT_FORMS 에 준다. proposal-design 지시문은 양식마다 장 하나, 절 하나로 짠다(BIZ-102). 마이그레이션 없음. Aimbase 소스는 고치지 않고 `docs/workflows/` 의 opportunity-analysis.steps.v3, proposal-design, proposal-write-section, proposal-verify-fidelity 를 고쳐 다시 올리고, BE 배포 뒤 Aimbase 연결을 다시 맺는다. 화면은 문서 이름표에 Government Forms 를 더한다
- **(CR-194)** 절 검증은 작업 흐름이 실패하거나 이번 시도 결과가 없으면 UNVERIFIED 를 남기고 통과로 치지 않는다. SubmissionCheckService 가 SHALL 줄 전부, 절 판정, 결정 조건, 가격 표, 입력 묶음으로 제출 가능을 내고 산출물을 바꾸지 않는다. 입찰 상태 전이는 막지 않는다. 가격 표는 공고문 가격 항목과 bid_price_inputs 의 단가로 서버가 계산한다. 절 작성과 검증 입력에 decisionConditions 를 더한다. 최소 단어는 모든 절에서 끈다(설계와 작성 지시문이 하한을 쓰지 않아 min_words 가 비고 서버 분량 규칙이 돌지 않는다)
- **(CR-196)** 자료실 파일은 파일별 비밀번호로 암호화해서만 저장하고 비밀번호는 BpNotificationClient 메일(틀 BID_SHARED_FILE_PASSWORD, 알림 서버 CR-028 로 본문 미저장)로만 내보낸다. 메일 실패면 저장을 되돌린다. 응답을 쓰는 동안 인증이 필요하므로 StreamingResponseBody 를 쓰지 않고 HttpServletResponse 로 동기 전송한다. 로그인은 LoginAttemptService 가 잠금을 본다.
- **(CR-206)** 올리기는 나눠 올리기 하나다. SharedFileUploadService 가 시작(shared_file_uploads 행), 조각(저장 폴더 아래 shared-file-parts/{uploadId}/{번호}.part, 임시 이름에 쓴 뒤 바꿔 끼움), 모으기(행을 조건부로 지워 한 번만, 조각을 SequenceInputStream 으로 이어 SharedFileService 의 저장에 흘림), 그만두기를 맡고 실패하면 조각과 저장 파일을 지운다. 끝내지 못한 올리기는 sweep-cron 으로 지운다. 받기는 SharedFileDownloadTickets(메모리, 60초, 한 번)로 받기표를 주고 GET /admin/shared-files/download/{ticket} 은 SecurityConfig 에서 permitAll 로 열어 표만 본다. 화면은 표 주소를 a 요소로 열어 브라우저가 디스크로 받게 한다. 응답을 쓰는 동안 인증이 필요 없어져 동기 전송 이유는 사라졌지만 그대로 HttpServletResponse 에 쓴다.
- **(CR-199)** 비밀자료(secret TRUE)만 위 암호화, 메일, 틀림 잠금을 탄다. 일반자료는 원본 그대로 저장하고 메일을 보내지 않으며 SharedFileGate 가 비밀번호를 보지 않고 받기 기록만 남긴다. 비밀자료에 빈 비밀번호가 오면 틀림으로 세지 않고 PASSWORD_REQUIRED 로 거절한다.
- **(CR-203)** SAM 키는 sam_api_keys 의 가장 최근 행만 쓴다. SAM.gov 를 부르는 곳(수집, 공고 본문 받기, 첨부 받기)은 부를 때마다 지금 키를 읽고 기동 때 읽어 둔 값을 쓰지 않는다. 저장 전 SAM.gov 검색 한 번으로 확인하고(BIZ-141), 키 전체 값은 응답, 기록, 메일에 내지 않는다(BIZ-142). 수집 실패 메일은 BID_COLLECTION_FAILED 틀로 보낸다
- **(CR-174)** 관리자가 전체 리뷰를 시작하면 서버가 리뷰 회차(proposal_reviews, V69)를 RUNNING 으로 만들고 절마다 본문 지문을 남긴 뒤 커밋 뒤 워크플로우 proposal-review 를 한 번 부른다. 리뷰는 get_review_context, get_review_section 으로 읽고 save_review_findings 로 지적만 저장하며 본문을 고치지 않는다. 서버는 인용이 블록 글에 그대로 있는지 대조하고(BIZ-145), 워크플로우가 끝났는데 저장이 없으면 실패로 둔다(BIZ-147). 서버 기동 때 RUNNING 회차는 실패로 바꾼다
- **(CR-174)** 반영은 지적이 걸린 절을 문서 순서, 절 순서로 차례로 다시 쓴다. 서버가 절 작성을 부르기 직전마다 proposal_section.fix_notes_json 을 정하고(반영이면 선택한 지적, 검증 FAIL 뒤 자동 다시 쓰기면 앞 검증의 지적, 그 밖에는 NULL) get_section_context 가 fixNotes 로 싣는다. 워크플로우 입력 avoidHallucinations 는 보내지 않는다(BIZ-146)
- **(CR-174)** 절 하나 다시 쓰기(반영, 관리자 "이 절만 다시")는 작성과 검증 뒤 그 문서를 다시 묶어 신규 판을 저장한다. 반영으로 한 문서의 절 여럿이면 마지막 절 뒤 한 번이다. 묶기마다 DocumentGenerated 를 발행한다
- **(CR-174)** 최종 파일 검사는 문서 PDF 를 내려받기와 같은 코드로 만들고 관리자 가격 표 엑셀을 만든 뒤 그 파일의 글로 센다. 결과와 입력 지문을 final_file_checks 에 저장하고, 제출 검사는 지금 지문과 다르면 FINAL_STALE 하나만 낸다(BIZ-148). 관리자 가격 표 엑셀 머리글은 영문이다
- **(CR-174)** Aimbase 소스는 고치지 않는다. 워크플로우 정의 `docs/workflows/proposal-review.steps.json` 을 신규로 올리고 proposal-write-section 지시에 fixNotes 처리를 더한다. MCP 도구가 셋 늘어 BE 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-205)** 수집은 411TH CSB 검색(organizationName)에 더해 한국 수행 찾기를 돈다. 한국 수행 찾기는 organizationName 없이 게시일 창의 SAM 공고 전부를 쪽 번호(offset 0, 1, 2)로 받아 수행 장소 나라 코드 KOR, 또는 나라 코드가 없을 때 거리 주소나 도시 이름의 한국 지명(POL-045 KOREA_PLACE_TERMS)으로 거른다(BIZ-149, BIZ-150). 나라 코드가 다른 나라면 뺀다. 기지 찾을 낱말은 쓰지 않는다. 창은 keyword 에 KOR 가 든 마지막 끝난 회차 started_at 날짜 하루 전부터 오늘, 최대 KOREA_SCAN_MAX_DAYS. 411TH CSB 검색과 낙찰 채우기의 다음 쪽도 쪽 번호로 부른다. 낙찰 업체 이름이 AWARDEE_PLACEHOLDER_NAMES 와 같으면 비운다(BIZ-151). application.yml 의 sam-gov.keywords(main, korea, usfk-locations)는 지운다
- **(CR-173 4회차)** get_proposal_design_input 이 noticeFacts 를 주고, 목차 설계가 save_proposal_structure 에 submissionFormat 을 싣는다. 서버는 값마다 허용 범위(POL-046), 근거 사실 이름, 사실 글의 값을 보고 지난 값만 bid_documents.submission_format_json(V71)에 저장하며 버린 값은 formatErrors 로 돌려준다(BIZ-152)
- **(CR-173 4회차)** 문서 PDF 와 Word 파일은 버전 내용 노드를 한 곳에서 해석한 결과(제목, 글 조각, 목록, 표, 붙임)를 그린다. PDF 는 iText 로 문서 서식(빈 값은 POL-046)대로 그리고 고객 서류 원본 쪽을 이으며 Liberation Serif, Liberation Sans, Carlito, 나눔고딕을 심는다. Word 는 POI XWPF 로 같은 해석 결과를 그리고 원래 글꼴 이름을 적는다. `GET /bid-documents/{id}/export/docx` 를 둔다(BIZ-153)
- **(CR-173 4회차)** 최종 파일 검사는 문서 서식에 쪽수 제한이 있으면 문서 PDF 쪽수에서 빼는 쪽(표지, 붙임 쪽)을 뺀 값을 세어 FINAL_PAGE_LIMIT 을 남기고, 입력 지문에 문서 서식을 더한다(BIZ-148). Aimbase 소스는 고치지 않는다. `docs/workflows/proposal-design.steps.json` 의 design_structure 지시에 문서 서식 단락을 더해 PUT 하고 BE 배포 뒤 연결을 다시 맺는다
- **(CR-210)** WinStrategyService 가 절 작성과 제출 검사에 넘길 고객 확인 목록을 한 곳에서 만든다(지금 회차 승인, 회차 시작 전 기록, 지금 입찰 분석 회차에 묶임, 조건 글이 지금 결정 조건에 그대로 있음). ProposalMcpTool 의 get_section_context 와 get_section_verify_input 이 conditionConfirmations 로 싣고, SubmissionCheckService 의 결정 조건 줄이 confirmation 으로 싣고 해소를 근거나 고객 확인으로 가른다. 입력 묶음(BIZ-107)은 그대로다. NoticeService.findById 는 못 찾으면 ResponseStatusException 404 를 던지고, 못 찾음을 값으로 돌려야 하는 get_opportunity_analysis 는 Optional 찾기를 쓴다. 정부 양식 분류(BIZ-159)는 opportunity-analysis 지시문과 save_opportunity_analysis 도구 설명만 고치고 서버는 글자를 보고 바꾸지 않는다. Aimbase 소스는 고치지 않는다. 작업 흐름 셋은 교체 전에 상용 현행 정의와 connection_id 를 대조하고, MCP 응답 칸이 늘어 BE 배포 뒤 Aimbase 연결을 다시 맺는다
- **(CR-210 2차)** 매트릭스 줄의 담당 문서는 DocumentComposition 한 곳에서 줄 단위로 정한다(맡는 쪽 SYSTEM_FORM 이고 구성에 정부 양식 문서가 있으면 정부 양식 문서, 아니면 평가 항목대로). 목차 설계 입력의 complianceMatrix, 목차 저장의 남의 줄 거부, 걸리지 않은 줄, 커버리지가 모두 이 판정을 쓴다. 목차 확정 검사는 정부 양식 문서의 걸리지 않은 양식 요구 줄도 REQ_UNASSIGNED 로 낸다. proposal-design 지시문과 두 도구 설명만 바뀌고 응답 꼴은 그대로다
- **(CR-210 3차)** 섹션 기획서가 근거로 쓴 고객 서류는 ProposalPlanningService 가 저장하면서 그 절의 근거 서류에 더한다. 절 작성, 절 검증, 쪽 글 읽기는 따로 고치지 않고 절의 근거 서류를 그대로 읽는다(BIZ-160)
- **(CR-210 4차)** RequirementSyncService 의 매트릭스 줄 맞춤은 열쇠로 맞춘 뒤 남은 줄을 원문으로 한 번 더 맞춘다(같은 원문이 앞과 새 쪽에 하나씩일 때만). DocumentReadingService 가 그 입찰의 다른 읽은 고객 서류를 사실 네 칸으로 만들고 ProposalMcpTool 의 get_section_context 와 get_section_verify_input 이 clientDocuments 로 싣는다. SubmissionCheckService 의 입력 묶음은 그 절의 근거 서류와 그 입찰의 읽은 서류를 합쳐 센다. 증빙 붙임(EvidenceAttachService)과 섹션 기획은 그대로 절의 근거 서류를 읽는다
- **(CR-210 5차)** SubmissionCheckService 가 정부 양식 문서 절마다 고객이 정할 칸 수를 세고, 양식 원문이 있는 절은 FormFillService 의 읽기 전용 다시 검사(검증 기록을 남기지 않음)로 입력 바뀜을 본다. 충족 기록이 없거나 확인 전인 줄이 정부 양식 문서 절에만 걸리면 그 절로 가른다(BIZ-105). 관리자 화면 submissionCheck.ts 에 상태 CLIENT_INPUT 과 사유 문구를 더하고 fe 를 be 와 함께 배포한다
- **(CR-210 8차)** DocumentExportSource 가 입찰 건의 필수 서류 칸(충족 방식 CLIENT_DOCUMENT)과 판 내용 붙임의 고객 서류를 읽어, 붙임마다 같은 내용(SHA-256, 없으면 id)의 처음 서류 id 로 맞추고 필수 서류의 처음 붙임을 1쪽부터 쪽 수까지로 넓힌다. DocumentPdfService 와 DocumentDocxService 는 그 결과를 그대로 쓴다. FinalFileCheckService 는 문서 구성의 문서 마지막 판 붙임의 내용과 필수 서류 칸을 맞대 붙지 않은 서류마다 FINAL_UNATTACHED 를 센다
- **(CR-210 9차)** 작업 흐름 proposal-write-section 지시문에 BIZ-163 을 더한다. 서버 소스는 바뀌지 않는다
- **(CR-210 10차)** 작업 흐름 proposal-write-section 지시문의 BIZ-163 항목에 자리표시를 둘 자리를 더한다. 서버 소스는 바뀌지 않는다
- **(CR-210 11차)** DocumentExportSource 가 문서 종류(평가받는 문서)와 문서 서식으로 표지, 목차 쪽, 간지를 둘지 정한다. DocumentPdfService 는 표지와 목차 자리 쪽을 먼저 잇고 본문을 그리며 장 제목과 절 제목이 그려진 쪽을 모은 뒤 목차 쪽을 다시 그려 그 자리에 바꿔 넣는다. DocumentDocxService 는 같은 목차 줄과 쪽 번호를 PDF 쪽에서 받아 목차 필드로 넣고 표지와 간지를 바닥글 없는 구역 첫 쪽으로 둔다. FormatOptions.PageLimitExclude 에 TABLE_OF_CONTENTS, DIVIDERS 를 더하고 작업 흐름 proposal-design 지시문과 save_proposal_structure 설명에 적는다
- **(CR-210 14차)** 작업 흐름 proposal-write-section 지시문에 BIZ-166 과 BIZ-089 의 수행 방법 약속, 수치 기준 맞댐을 더하고, proposal-verify-fidelity 지시문에 BIZ-166 과 이미 갖췄다는 말의 대조, 같은 단위 수치 맞댐을 더한다. 서버 소스는 바뀌지 않는다
- **(CR-210 15차)** 작업 흐름 proposal-write-section 지시문에 회사의 지금 상태 줄(BIZ-089)과 스스로 점검 3-6 을 더하고 14차의 갖췄다는 말 문장은 그 줄로 옮긴다. proposal-verify-fidelity 지시문에 3-2 회사 상태 단정 문장 대조 단계를 더하고 판정이 그 결과도 센다. 서버 소스는 바뀌지 않는다
- **(CR-210 16차)** 두 지시문의 회사 상태 줄과 3-2 가 고객 확인(conditionConfirmations)도 근거로 보고, 대상이 있는지나 종류를 묻는 자리표시와 값 자리 자리표시를 가른다. 서버 소스는 바뀌지 않는다
- **(CR-210 17차)** 작업 흐름 proposal-write-section 지시문에 서류 수치를 적힌 숫자와 단위 그대로 쓰는 줄과 스스로 점검 3-7 을 더한다(BIZ-089). 서버 소스는 바뀌지 않는다
- **(CR-221)** 고객 확인에 결과(ConfirmationResult MET, NOT_MET, win_strategy_confirmations.result, V77 이 있는 줄을 MET 으로 채움)를 둔다. 기록 요청은 result 필수(@NotNull). WinStrategyService 의 고객 확인 목록(confirmedConditions)은 result 를 싣고, ProposalMcpTool 의 conditionConfirmations 는 MET 만 싣고, SubmissionCheckService 는 관리자 근거나 MET 확인이 있으면 해소로 가른다. 수주 전략 저장 검사는 MET 이면 RESOLVED 와 needsCustomer false, NOT_MET 이면 needsCustomer false 를 본다. win-strategy 지시문 9항을 고쳐 상용 현행과 대조한 뒤 올리고, BE 배포 뒤 Aimbase 연결을 다시 맺는다. 가상 고객 시뮬레이션(tools/simulation)도 결과를 보낸다
- **(CR-233)** AIWorkflowService 의 절 쓰기(writeSection)가 절을 작성 중으로 둔 뒤 DocumentReadingService 로 그 절의 없는 서류(근거 서류와 섹션 기획서 증빙 줄의 readingId 가운데 지금 읽음 서류에 없는 것)를 구한다. 있으면 읽지 않은 후보를 같은 흐름에서 읽고(분석 진입과 같은 대상, 읽는 중이면 기한까지 기다림), 섹션 기획서가 있는 절은 planSections 로 그 절 하나를 기획한다. 저장되지 않으면 한 번 더 부르고, 그래도 저장되지 않으면 RULE 기록과 NEEDS_REGEN 으로 끝낸다. 섹션 기획서가 없는 절은 근거 서류에서 없는 서류를 뺀다. ProposalPlanningService.saveSectionPlans 는 기획 중이 아니어도 작성 중이고 없는 서류가 있는 절을 받고, 저장하면 근거 서류에서 없는 서류를 뺀 뒤 execution.readingIds 를 추가한다(BIZ-178, BIZ-128, BIZ-160). 표와 화면은 바뀌지 않는다. save_section_plans 설명이 바뀌어 BE 배포 뒤 Aimbase 연결을 다시 맺는다

**핵심 검증:** 템플릿 등록 → **사전 분석 캐시 확인** → Aimbase Workflow 실행 (3파이프라인 입력) → 문서 생성 → DB 저장 → 관리자 이메일

---

### Sprint 7: 문서 편집 + 서비스 요금

**전제:** Sprint 6 완료
**기능:** 5개 (BID-EDIT-001~003, BID-PRICE-001, BID-ADMIN-003)

#### BE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `docs/AI-SDLC/T3-1_데이터_모델.md` | BidDocument, BidDocumentVersion |
| 2 | `docs/AI-SDLC/T1-5_FSM_상태_정의.md` | BidDocument FSM |
| 3 | `docs/AI-SDLC/T1-3_비즈니스_규칙.md` | BIZ-002, BIZ-003, BIZ-009 |
| 4 | `docs/AI-SDLC/T1-6_이벤트_계약.md` | DocumentConfirmed |
| 5 | `docs/AI-SDLC/T3-2_API_설계.md` | J. 문서 편집, L. 요금 안내 |
| 6 | `docs/AI-SDLC/T3-5_단위테스트_명세.md` | TC-EDIT |

#### FE 참조

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | `docs/AI-SDLC/T3-3_화면_구조.md` | 문서 편집, 요금 안내 |
| 2 | `docs/AI-SDLC/T3-4_화면_상호작용.md` | 문서 편집 페이지 전체 |
| 3 | `docs/AI-SDLC/T3-2_API_설계.md` | J, L API |

**핵심 검증:** TipTap 편집 → 새 버전 → 잠금 → 잠금 해제 → PDF 내보내기

---

### Sprint 8: 통합 테스트 + 안정화

**전제:** Sprint 7 완료
**기능:** 4개 (작업 8-1~8-4)

| 순서 | 읽을 파일 | 참조 범위 |
|------|----------|----------|
| 1 | 전체 설계 문서 | E2E 플로우 검증 |
| 2 | `docs/AI-SDLC/T1-5_FSM_상태_정의.md` | 전체 FSM 전이 검증 |
| 3 | `docs/AI-SDLC/T1-6_이벤트_계약.md` | 이벤트 흐름 검증 |

**핵심 검증:** 공고 수집 → 입찰 신청 → 문서 제출 → AI 생성 → 편집 → 확정 → 제출 전체 플로우

---

## 5-A. 구현 세션 분리 전략

**선택한 전략:** 옵션 A — Sprint 단위 BE/FE 분리

각 Sprint에서 BE를 먼저 구현하고, BE API가 완성되면 FE를 연동.

---

## 5-B. Git 브랜치 전략

### 브랜치 구조

| 브랜치 | 역할 | 보호 |
|--------|------|------|
| `main` | 운영 배포 가능 상태 | PR 머지만 허용 |
| `develop` | 개발 통합 | PR 머지 권장 |
| `feat/SPR-{N}-{기능명}` | Sprint 작업 | develop에 PR |

### 커밋 메시지 형식

`<type>: <설명>` — type: feat / fix / refactor / docs / chore / ui

---

## 6. 핵심 아키텍처 원칙

1. **FSM 화이트리스트** — 허용 전이 외 전면 차단 (BIZ-001)
2. **문서 버전 불변성** — 수정 시 새 버전 생성, 기존 불변 (BIZ-002)
3. **MCP 무상태** — Tool 호출 독립 처리, requestId 멱등 (BIZ-013)
4. **알림 멱등성** — idempotencyKey로 중복 발송 방지 (BIZ-012)
5. **원본 보존** — SAM.gov rawJson 변경 금지 (BIZ-004)

---

## 7. Sprint 의존관계 다이어그램

```
Sprint 1 (인증)
    │
    ▼
Sprint 2 (수집 + 알림)
    │
    ▼
Sprint 3 (열람 + 진단)
    │
    ▼
Sprint 4 (접수 + FSM)
    │
    ▼
Sprint 5 (MCP + Aimbase)
    │
    ▼
Sprint 6 (문서 생성)
    │
    ▼
Sprint 7 (편집 + 요금)
    │
    ▼
Sprint 8 (통합 테스트)
```

---

## 8. 설계 리뷰 시트

### 8-1. 모듈 관계도

```mermaid
flowchart LR
    AUTH[A. 인증] --> MEMBER_DB[(Member)]
    COLLECT[B. 수집] --> SAM[SAM.gov API]
    COLLECT --> OPP_DB[(Opportunity)]
    BROWSE[C. 열람] --> OPP_DB
    BID[D. 접수] --> AUTH
    BID --> BROWSE
    BID --> MINIO[MinIO]
    FSM[I. FSM] --> BID
    MCP[J. MCP] --> BROWSE
    MCP[J. MCP] --> BID
    MCP --> DOC[E. 문서 생성]
    DOC --> AIMBASE[Aimbase]
    DOC --> TPL[G. 템플릿]
    EDIT[F. 편집] --> DOC
    NOTIFY[H. 알림] --> SMTP[SMTP]
    FED[V. 미 연방 계약] --> USA[USAspending.gov API]
    %% CR-147 폐기: FED --> NOTIFY
    FED --> OPP_DB
```

### 8-2. 핵심 데이터 흐름

```mermaid
sequenceDiagram
    actor 고객
    actor 관리자
    participant Portal as Customer Portal
    participant API as Spring Boot API
    participant DB as MariaDB
    participant Aimbase
    participant MCP as MCP 서버

    Note over API: 스케줄 수집
    API->>DB: 공고 저장 (visibility=HIDDEN)
    API->>관리자: 수집 완료 이메일

    Note over API,Aimbase: CR-003 사전 분석 파이프라인
    API->>Aimbase: 첨부파일 분석 워크플로우
    Aimbase->>MCP: tools/call (save_opportunity_analysis)
    MCP->>DB: OpportunityAnalysis 저장
    API->>관리자: 분석 완료 알림

    관리자->>API: 분석 결과 검수 + 승인
    API->>DB: Opportunity.visibility → VISIBLE

    고객->>Portal: 공고 검색 (VISIBLE만)
    Portal->>API: GET /opportunities
    API-->>Portal: 공고 목록

    고객->>Portal: 입찰 신청
    Portal->>API: POST /bid-requests
    API->>DB: BidRequest (CREATED)

    고객->>Portal: 문서 업로드
    Portal->>API: POST /client-documents

    관리자->>API: 상태 전이 → ANALYZING → GENERATING
    Note over Aimbase: 3파이프라인 입력
    Aimbase->>MCP: get_opportunity_analysis (①캐시)
    Aimbase->>MCP: get_bid_request (②사용자 서류)
    Aimbase->>MCP: get_past_submissions (③과거 이력)
    Aimbase->>MCP: save_document_version
    MCP->>DB: BidDocument 생성
    API->>관리자: 문서 완성 이메일

    관리자->>API: 문서 편집 + 확정
    관리자->>API: 상태 전이 → SUBMITTED
```

### 8-3. 화면 - API 매핑 요약

| 화면 | 주요 API | 비고 |
|------|---------|------|
| 홈 | `GET /site-photos`, `GET /opportunities/collected`, `GET /opportunities/stats/site` (CR-162) | 문구는 정적 콘텐츠. 사진 자리 넷은 사진 목록에서 방문마다 한 장(CR-153). 마감 전 공고 목록과 건수는 모은 공고에서 `openOnly`, `latestOnly`, `sort`, `dueWithinDays` 로(CR-155) |
| 회원가입 | `POST /auth/email-codes`, `/auth/email-codes/verify`, `/auth/business-registrations`, `GET /auth/business-registrations/{checkToken}`, `POST /auth/register` | 이메일 인증번호 확인을 마친 주소만 가입 (BIZ-062, CR-146). 사업자등록증과 국세청 조회가 맞으면 바로 가입, 아니면 이유를 알리고 승인 대기 신청 (BIZ-174, BIZ-175, CR-228) |
| 비밀번호 재설정 | `POST /auth/email-codes`(purpose PASSWORD_RESET), `/auth/email-codes/verify`, `/auth/password-reset` | 재설정 번호 확인을 마친 사람만 비밀번호를 바꾼다 (BIZ-097, CR-186) |
| SNS 가입·로그인 | `GET /auth/sns/providers`, `/oauth2/authorization/{provider}`, `/auth/sns/signup/{ticket}`, `POST /auth/sns/register`, `/auth/sns/login` | 네이버, 카카오(구글 보류). 키가 있는 곳만 (CR-146) |
| 공고 검색 | ~~`GET /opportunities`, `/search`, `/near-deadline`~~ `GET /opportunities/collected` (CR-155) | 필터, 페이징. CR-155: 모은 공고 중 마감 전인 것 전부(BIZ-069), 검색어 `q`, 줄을 누르면 공고문 상세 또는 원본 공고 상세. CR-147: 화면 이름 마감 전 공고, 속페이지 틀, 숫자 칸은 검색어와 상관없는 마감 전 공고 전체 건수, 빈 상태 두 가지. CR-187: 검색어가 있으면 `latestOnly=true&sort=OPEN_FIRST&q=` 로 모은 공고 전부(BIZ-098), 제목 검색 결과, 발주처 칸과 상태 칸을 뺌. 머리말 추천 검색어는 `GET /opportunities/stats/bases` 의 공고 많은 기지 5곳. CR-188: 테스트 공고는 고객 목록, 건수, 최근 공고문, 신규 공고 알림에서 뺀다(BIZ-099) |
| 공고 상세 | `GET /opportunities/{id}`, `/requirements`, `/attachments` | 관심 공고는 응답의 `opportunityId` 로(CR-155) |
| 원본 공고 상세 | `GET /opportunities/origin/{opportunityId}` | 한글 본문(`descriptionKo`) 먼저, 원문 본문은 접어 둔다(CR-152, CR-155) |
| 회원 구분 (CR-157) | `GET /members/me` 의 `membership` | 원본 공고 상세의 공고문 이동과 회원 전용 안내, 공고 상세 회원 안내, 판정 칸, 적격성 진단, 공고별 판정, 요금 안내 지금 단계, 내 프로필이 이 값으로 가른다. 서버는 공고문 조회, 적격성, 입찰 신청을 BIZ-071 로 다시 막는다 |
| 관리자 회원 관리 (CR-157, CR-183, CR-227) | `GET /admin/members`, `GET /admin/members/{memberId}`(회원 상세, CR-183), `PATCH /admin/members/{memberId}`(회원 정보 수정, CR-183), `GET /admin/members/{memberId}/memberships`, `POST /admin/members/{memberId}/memberships`, `DELETE /admin/members/{memberId}/memberships/{membershipId}`, `GET /admin/members/{memberId}/documents`(회원 서류함 목록, CR-227), `GET /admin/members/{memberId}/documents/{documentId}/file`(서류 원본, CR-227) | 회원 여부와 끝일, 회원 기간 넣기, 지우기, 이력(BIZ-072), 회원 서류 원본 열기(BIZ-173) |
| 관리자 가입 승인 (CR-228) | `GET /admin/members?approvalStatus=PENDING`, `GET /admin/members/{memberId}/signup-check`, `POST /admin/members/{memberId}/signup-check/recheck`, `POST /admin/members/{memberId}/signup-approval` | 회원 상세 창의 가입 확인 영역. 등록증 원본은 공통 서류함에서 연다 (BIZ-175) |
| 입찰 신청 | `POST /bid-requests` | 서비스 레벨 선택 |
| 내 입찰 현황 | `GET /bid-requests/my`, `/{id}`, `/{id}/history` | 자기 입찰 건만, 남의 건 404 (BIZ-060) |
| 문서 업로드 | `POST /bid-requests/{id}/client-documents` | multipart, 자기 입찰 건만 (BIZ-060) |
| 즐겨찾기 | `GET/POST/DELETE /bookmarks/{id}` | 번호는 모은 공고 번호. 줄을 누르면 원본 공고 상세 주소로(CR-155) |
| Admin 대시보드 | `GET /admin/bid-requests/stats` | |
| Admin 입찰 관리 | `GET/POST /admin/bid-requests/*` | FSM 전이 |
| Admin 문서 편집 | `GET/POST /bid-documents/{id}/*` | TipTap + 잠금 |
| Admin 수집 관리 | `POST /admin/collection/trigger` | |
| **Admin 공고 관리** | `GET/POST /admin/opportunities/*` | **CR-003**: 첨부 업로드, 분석, 승인 |
| Admin 양식 관리 | `GET/POST/DELETE /admin/document-templates` | |
| 메뉴 속 화면 (CR-133) | 없음 | 화면 정의 파일. 상담·참가 신청은 1:1 문의 화면으로 이동. CR-147: 무료 입찰 교실과 참가 신청 폐기, 메뉴 7묶음 34항목 |
| 사전 공고, 변경 공고, 공고문 예시, 최근 낙찰, 월별 동향, 업종별 발주 (CR-135) | `GET /opportunities/collected`, `/amendments`, `/sample`, `/awards`, `/stats/monthly`, `/stats/naics` | 로그인 없이. 모은 원본 공고를 읽기만 |
| 낙찰 업체, 기지별 지도 (CR-136) | `GET /opportunities/awardees`, `/stats/bases`, `/stats/bases/{baseId}/opportunities` | 로그인 없이. 기지 목록이 비면 빈 상태 |
| 유효기간 알림 (CR-136) | `GET /member-documents/expiry`, `PATCH /member-documents/{id}/expiry` | 로그인. 메일은 매일 09:00 Asia/Seoul 스케줄러 |
| 공통 서류함 원본 (CR-230) | `GET /member-documents/{id}/file` | 로그인, 본인 서류만. PDF, JPG, PNG 는 새 탭, 그 밖은 내려받기 (BIZ-173) |
| Admin 기지 관리, 지난 낙찰 공지 다시 받기 (CR-136) | `GET/POST/PUT/DELETE /admin/bases`, `GET /admin/bases/unmatched`, `POST /admin/opportunities/award-backfill` | 다시 받기는 SAM 검색 1회 |
| 요금 안내 | `GET /pricing` | CR-129. CR-133 에서 속페이지 틀 안 |
| 적격성 진단, 공고별 진단 (CR-137) | `GET /eligibility/notices`, `GET /eligibility/notices/{noticeId}`, `PUT /eligibility/notices/{noticeId}/answers/{itemNo}` | 로그인. 자격은 공고문 분석 결과를 읽고, 답만 저장(BIZ-032, BIZ-033) |
| 공고별 판정, 공고 검색 판정 칸, 공고 상세 판정 상자, 증빙 서류 붙이기 (CR-140) | `GET /eligibility/notices`, `GET /eligibility/notices/{noticeId}`, `PUT /eligibility/notices/{noticeId}/answers/{itemNo}/document`, `GET /member-documents` | 로그인. 판정은 답과 붙인 서류로만 조회 때 낸다(BIZ-040~044). 저장하지 않는다 |
| ~~다음 달 공고, 재발주 달력 (CR-142)~~ | ~~`GET /federal-contracts/recompete`, `/recompete/calendar`, `/naics`~~ | ~~로그인. 구분은 조회 때 BIZ-050 으로 낸 예측. 자료 기준일과 90일 늦음을 밝힌다~~ **폐기 (CR-147)** |
| ~~옵션 연장 알림 (CR-142)~~ | ~~`GET /member-contracts`, `GET /member-contracts/lookup`, `POST /member-contracts`, `PATCH/DELETE /member-contracts/{id}`~~ | ~~로그인, 본인 계약만. 찾기는 표에 없을 때만 USAspending 1회. 메일은 매일 09:00 Asia/Seoul 스케줄러~~ **폐기 (CR-147)** |
| 낙찰가 범위 (CR-142) | `GET /federal-contracts/award-range`, `/naics` | 로그인. 금액 0 이하 제외, 건수가 설정값 미만이면 범위를 내지 않음(BIZ-054) |
| 관리자 미 연방 계약 받기 (CR-142) | `POST /admin/federal-contracts/sync`, `GET /admin/federal-contracts/sync-runs` | 화면 없음. 매일 05:00 Asia/Seoul 스케줄러와 같은 처리 |
| 제출 전 검사, 입찰 건별 제출 전 검사, 입찰 상세 제출 서류 (CR-141) | `GET /bid-requests/my/pre-check`, `GET /bid-requests/{id}/pre-check`, `POST/DELETE /bid-requests/{id}/required-document-slots/{itemId}[/upload, /from-vault]`, `GET /member-documents`, `PATCH /bid-requests/{id}/state` | 로그인, 자기 입찰 건만(BIZ-049). 필수 서류 빠지면 서류 접수 전환을 막고 형식·쪽수는 경고만(BIZ-046~048) |
| 고객 화면 사진 자리(홈, 로그인, 회원가입, SNS 가입, 서비스 안내, 준비 안내) (CR-153) | `GET /site-photos`, `GET /site-photos/{id}/image` | 로그인 없이. 앱 시작 때 한 번 받고 브라우저에 남겨 둔다. 사진이 없거나 못 받으면 사진 없이(BIZ-067) |
| 관리자 고객 화면 사진 (CR-153) | `GET/POST /admin/site-photos`, `PATCH/DELETE /admin/site-photos/{id}` | 올린 사진은 가로 1600, 400KB 안팎 JPEG 로 다시 저장(BIZ-068, POL-039) |
| Admin 공고문 관리 상세의 컴플라이언스 매트릭스 (CR-159) | `GET /admin/notices/{id}/compliance-matrix` | 읽기만. 매트릭스 줄은 공고 분석이 내고 서버가 REQ ID 를 맞춰 준다(BIZ-073~075). 워크플로우는 Aimbase 범용 스킬 묶음 뒤 |
| Admin 제안서 Section 관리 (CR-030, CR-159) | `GET /admin/bid-documents/{documentId}/chapters`, `/sections/{sectionId}[/verification]`, `POST .../regenerate, /lock, /unlock, /reverify`, `GET .../coverage` | 커버리지 검증은 볼 때 계산, 경고만 하고 막지 않는다(BIZ-078). CR-169: 절 상세에 근거 서류 |
| Admin 입찰 상세 관리의 고객 서류 읽기 (CR-169) | `GET /admin/bid-requests/{id}/document-readings`, `GET /admin/document-readings/{readingId}`, `POST /admin/bid-requests/{id}/document-readings/run` | 읽는 중이면 10초마다 다시 부르고 문서 작성 중 전환을 막는다(BIZ-087) |
| Admin 입찰 상세 관리의 입찰 분석 (CR-170) | `GET /admin/bid-requests/{id}/bid-analysis`, `POST /admin/bid-requests/{id}/bid-analysis/run`, `POST /admin/bid-requests/{id}/bid-analysis/decision` | 분석 중이거나 읽는 중이면 10초마다 다시 부른다. Go, 조건부 Go 가 아니면 문서 작성 중 전환을 막는다(BIZ-092). PDF 다운로드는 서버 호출 없이 불러온 회차로 인쇄용 문서를 그린다(CR-181) |
| Admin 입찰 상세 관리의 목차와 절 기획 (CR-172) | `GET /admin/bid-requests/{id}/proposal-planning`, `POST .../proposal-planning/confirm, /rerun` | 기획 중이면 10초마다 다시 부른다. 목차 확정 전에는 절 작성을 시작하지 않는다(BIZ-125, 129) |
| Admin 입찰 상세 관리의 수주 전략 (CR-171) | `GET /admin/bid-requests/{id}/win-strategy`, `POST .../win-strategy/rerun, /supplement, /method, /approve, /confirmations` | 작성 중이면 10초마다 다시 부른다. 승인된 전략이 없으면 문서 작성 중 전환을 막는다(BIZ-120). 시작과 승인 막힘 사유는 서버가 내려 준다 |
| 입찰 상세 관리 제출 검사 | `GET /admin/bid-requests/{id}/submission-check`, `PUT, DELETE .../lines/{reqId}`, `PUT, DELETE .../conditions/{key}` | CR-194 |
| 입찰 상세 가격 표 | `GET, PUT /bid-requests/{id}/price-table`, `GET .../export` | CR-194, 관리자는 조회와 내려받기 |
| 입찰 상세 정부 양식 (CR-229) | `GET, PUT /bid-requests/{id}/form-inputs` | 본인 건만. 저장하면 AI 없이 양식 절 본문을 다시 만들고 관리자 검토이면 다시 묶는다(BIZ-177) |

### 8-4. 리뷰 체크리스트

- [ ] 모듈 관계도에서 빠진 의존관계가 없는가?
- [ ] 데이터 흐름에서 누락된 단계가 없는가?
- [ ] 모든 화면이 필요한 API를 호출하고 있는가?
- [ ] FSM 상태 전이가 T1-5과 일치하는가?
- [ ] 이벤트 발행/수신이 T1-6과 일치하는가?
- [ ] MCP Tool 목록이 T3-2와 일치하는가?
- [ ] 비즈니스 규칙(T1-3)이 테스트 케이스(T3-5)에 반영되었는가?
