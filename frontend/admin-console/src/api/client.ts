import axios from 'axios'
import { toast } from '@therecommerce-develop/ds-ui'
import { handleAuthFailure, notifyAdminAccessChanged, setLoginNotice } from '../components/adminMenus'

const BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'

export const api = axios.create({
  baseURL: BASE_URL,
  headers: { 'Content-Type': 'application/json' },
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('adminToken')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

api.interceptors.response.use(
  (res) => res,
  (err) => {
    // 인증 실패(401)는 로그인 화면으로, 메뉴 권한(403 ADMIN_MENU_FORBIDDEN)은 토스트와 권한 다시 읽기,
    // 내 권한 읽기의 403 은 관리자가 아닌 계정이라 로그인 화면으로 보낸다 (CR-207). 그 밖의 403 은 화면이 다룬다
    handleAuthFailure(err.response?.status, err.response?.data?.error, err.config?.url ?? '', {
      toastError: (message) => toast.error(message, { id: 'admin-menu-forbidden' }),
      reloadAccess: notifyAdminAccessChanged,
      clearToken: () => localStorage.removeItem('adminToken'),
      goLogin: (notice) => {
        if (notice) setLoginNotice(notice)
        // admin은 /admin/ 서브경로로 서빙 → 절대경로로 로그인 화면 이동
        if (!window.location.pathname.endsWith('/login')) window.location.href = '/admin/login'
      },
    })
    return Promise.reject(err)
  }
)

// Auth
export const login = (email: string, password: string) =>
  api.post('/auth/login', { email, password })

// Dashboard stats
export const getBidRequestStats = () =>
  api.get('/admin/bid-requests/stats')

export const getOpportunityCount = () =>
  api.get('/opportunities', { params: { page: 0, size: 1 } })

// Members
export const getMembers = (page = 0, approvalStatus?: 'PENDING', size = 20) =>
  api.get('/admin/members', { params: { page, size, approvalStatus } })

/** 가입 때 견주는 네 값 (CR-228) */
export interface SignupValues {
  businessRegistrationNumber?: string
  companyName?: string
  representativeName?: string
  openedOn?: string
}

/** 회원의 가입 확인 기록 (CR-228). 그 전에 가입한 회원은 404 */
export interface SignupCheck {
  approvalStatus: 'PENDING' | 'APPROVED'
  reasons: string[]
  input: SignupValues
  read: SignupValues & { status: string; certificate?: boolean }
  nts: { result?: string; businessStatus?: string; checkedAt?: string }
  decision?: string
  decidedByEmail?: string
  decidedAt?: string
}

export const getSignupCheck = (memberId: string) =>
  api.get<SignupCheck>(`/admin/members/${memberId}/signup-check`)

export const recheckSignup = (memberId: string) =>
  api.post<SignupCheck>(`/admin/members/${memberId}/signup-check/recheck`)

export const decideSignup = (memberId: string, decision: 'APPROVED' | 'REJECTED', reason?: string) =>
  api.post(`/admin/members/${memberId}/signup-approval`, { decision, reason })

/** 회원 상세 (CR-183). 빈 칸은 싣지 않는다 */
export interface MemberDetail {
  id: string
  email: string
  emailVerifiedAt?: string
  companyName: string
  businessRegistrationNumber?: string
  contactPerson?: string
  phone?: string
  address?: string
  role: string
  createdAt: string
  lastLoginAt?: string
  member: boolean
  membershipEndsOn?: string
  adminGradeName?: string
}

/** 관리자가 고치는 다섯 칸. 통째로 보내고 빈 칸은 서버가 지운다 (CR-183) */
export interface MemberEdit {
  companyName: string
  businessRegistrationNumber: string
  contactPerson: string
  phone: string
  address: string
}

export const getMember = (memberId: string) =>
  api.get<MemberDetail>(`/admin/members/${memberId}`)

export const updateMember = (memberId: string, body: MemberEdit) =>
  api.patch<MemberDetail>(`/admin/members/${memberId}`, body)

/** 회원 기간 한 줄 (CR-157). current 는 오늘을 품은 기간 */
export interface MembershipLine {
  id: string
  startsOn: string
  endsOn: string
  memo: string | null
  createdByEmail: string | null
  createdAt: string
  current: boolean
}

export const getMemberships = (memberId: string) =>
  api.get<MembershipLine[]>(`/admin/members/${memberId}/memberships`)

export const grantMembership = (memberId: string, body: { startsOn: string; endsOn: string; memo: string }) =>
  api.post<MembershipLine>(`/admin/members/${memberId}/memberships`, body)

export const deleteMembership = (memberId: string, membershipId: string) =>
  api.delete(`/admin/members/${memberId}/memberships/${membershipId}`)

/** 회원 공통 서류함 한 줄 (CR-227). 올리지 않은 고정 칸은 category 와 title 만 온다. viewAs 는 새 탭으로 여는 형식이고 그 밖의 파일에는 없다 */
export interface MemberDocumentLine {
  documentId?: string
  category: string
  title: string
  fileName?: string
  fileSize?: number
  registeredOn?: string
  viewAs?: string
}

export const getMemberDocuments = (memberId: string) =>
  api.get<MemberDocumentLine[]>(`/admin/members/${memberId}/documents`)

export const downloadMemberDocument = (memberId: string, documentId: string) =>
  api.get<Blob>(`/admin/members/${memberId}/documents/${documentId}/file`, { responseType: 'blob' })

// Bid Requests (admin)
export const getAdminBidRequests = (state?: string, page = 0) =>
  api.get('/admin/bid-requests', { params: { state, page, size: 20 } })

export const transitionBidRequest = (id: string, toState: string, notes?: string) =>
  api.post(`/admin/bid-requests/${id}/transition`, { toState, notes })

// CR-017 ②: 개별 문서 재생성 (REVIEW 상태)
export const regenerateBidDocument = (id: string, documentType: string) =>
  api.post(`/admin/bid-requests/${id}/documents/${documentType}/regenerate`)

// Collection
export const triggerCollection = (daysBack = 30) =>
  api.post('/admin/collection/trigger', null, { params: { daysBack } })

export const getCollectionStatus = () =>
  api.get('/admin/collection/status')

// CR-203: SAM 키. 키는 앞 12자만 온다(BIZ-142)
export interface SamKeyStatus {
  registered: boolean
  maskedKey: string | null
  registeredAt: string | null
  registeredByName: string | null
  expiresOn: string | null
  daysRemaining: number | null
  alertFromDays: number | null
  issueUrl: string | null
}

export const getSamKey = () =>
  api.get<SamKeyStatus>('/admin/collection/sam-key')

export const replaceSamKey = (apiKey: string) =>
  api.put<SamKeyStatus>('/admin/collection/sam-key', { apiKey })

// Document Templates
export const getDocumentTemplates = (includeInactive = false) =>
  api.get('/admin/document-templates', { params: { includeInactive } })

export const getDocumentTemplatesByType = (documentType: string) =>
  api.get(`/admin/document-templates/${documentType}`)

export const createDocumentTemplate = (data: {
  templateName: string
  documentType: string
  contentJson: Record<string, unknown>
}) => api.post('/admin/document-templates', data)

export const deactivateDocumentTemplate = (id: string) =>
  api.delete(`/admin/document-templates/${id}`)

export const activateDocumentTemplate = (id: string) =>
  api.post(`/admin/document-templates/${id}/activate`)

export const updateDocumentTemplate = (id: string, data: {
  templateName?: string
  contentJson?: Record<string, unknown>
  description?: string
}) => api.patch(`/admin/document-templates/${id}`, data)

// Bid Documents (editing)
export const getBidDocument = (id: string) =>
  api.get(`/bid-documents/${id}`)

export const getBidDocumentVersions = (id: string) =>
  api.get(`/bid-documents/${id}/versions`)

export const getBidDocumentVersion = (id: string, versionNo: number) =>
  api.get(`/bid-documents/${id}/versions/${versionNo}`)

export const saveDocumentVersion = (id: string, data: {
  contentJson: Record<string, unknown>
  changeSummary?: string
}) => api.post(`/bid-documents/${id}/versions`, data)

export const lockDocument = (id: string) =>
  api.post(`/bid-documents/${id}/lock`)

export const unlockDocument = (id: string) =>
  api.post(`/bid-documents/${id}/unlock`)

export const exportDocumentPdf = (id: string) =>
  api.get(`/bid-documents/${id}/export/pdf`, { responseType: 'blob' })

// CR-173 4회차: 고쳐 쓰기용 Word 파일
export const exportDocumentDocx = (id: string) =>
  api.get(`/bid-documents/${id}/export/docx`, { responseType: 'blob' })

// CR-215: 판마다 관리자 검토용 한글 번역
export const getDocumentTranslation = (id: string, versionNo: number) =>
  api.get(`/bid-documents/${id}/translation`, { params: { versionNo } })

export const startDocumentTranslation = (id: string, versionNo: number) =>
  api.post(`/bid-documents/${id}/translation`, { versionNo })

// CR-173 2회차: 증빙 블록의 붙임 쪽만 담은 PDF
export const getEvidencePages = (blockId: string, index: number) =>
  api.get<Blob>(`/admin/proposal-blocks/${blockId}/attachments/${index}/pages`, { responseType: 'blob' })

// CR-030 — Proposal section tree
export const getProposalTree = (documentId: string) =>
  api.get(`/admin/bid-documents/${documentId}/chapters`)

export const getProposalSection = (documentId: string, sectionId: string) =>
  api.get(`/admin/bid-documents/${documentId}/sections/${sectionId}`)

export const regenerateProposalSection = (documentId: string, sectionId: string) =>
  api.post(`/admin/bid-documents/${documentId}/sections/${sectionId}/regenerate`)

/** 다시 묶기 (CR-210 13차). AI 없이 지금 절 본문을 묶어 마지막 버전과 다르면 새 버전으로 저장한다 */
export const reassembleProposalDocument = (documentId: string) =>
  api.post<{ versionNo: number; changed: boolean }>(`/admin/bid-documents/${documentId}/reassemble`)

export const lockProposalSection = (documentId: string, sectionId: string) =>
  api.post(`/admin/bid-documents/${documentId}/sections/${sectionId}/lock`)

export const unlockProposalSection = (documentId: string, sectionId: string) =>
  api.post(`/admin/bid-documents/${documentId}/sections/${sectionId}/unlock`)

// CR-031 — 충실성·분량 검증
export const getProposalSectionVerification = (documentId: string, sectionId: string) =>
  api.get(`/admin/bid-documents/${documentId}/sections/${sectionId}/verification`)

export const reverifyProposalSection = (documentId: string, sectionId: string) =>
  api.post(`/admin/bid-documents/${documentId}/sections/${sectionId}/reverify`)

// CR-159 커버리지 검증
export const getProposalCoverage = (documentId: string) =>
  api.get(`/admin/bid-documents/${documentId}/coverage`)

// Bid Request Detail (admin)
export const getAdminBidRequestDetail = (id: string) =>
  api.get(`/admin/bid-requests/${id}`)

// Bid Documents for a bid request
export const getBidDocumentsByBidRequest = (bidRequestId: string) =>
  api.get(`/bid-documents`, { params: { bidRequestId } })

// Client Documents
export const getClientDocuments = (bidRequestId: string) =>
  api.get(`/bid-requests/${bidRequestId}/client-documents`)

// CR-169 고객 서류 읽기
export const getDocumentReadings = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/document-readings`)

export const getDocumentReading = (readingId: string) =>
  api.get(`/admin/document-readings/${readingId}`)

export const rerunDocumentReadings = (bidRequestId: string, readingIds?: string[]) =>
  api.post(`/admin/bid-requests/${bidRequestId}/document-readings/run`, { readingIds: readingIds ?? null })

// CR-194 제출 검사와 가격 표
export const getSubmissionCheck = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/submission-check`)

export const saveSubmissionLineNote = (
  bidRequestId: string,
  reqId: string,
  body: { disposition: string; reason: string | null; sourceRef: string | null },
) => api.put(`/admin/bid-requests/${bidRequestId}/submission-check/lines/${encodeURIComponent(reqId)}`, body)

export const clearSubmissionLineNote = (bidRequestId: string, reqId: string) =>
  api.delete(`/admin/bid-requests/${bidRequestId}/submission-check/lines/${encodeURIComponent(reqId)}`)

export const resolveSubmissionCondition = (bidRequestId: string, key: string, reason: string) =>
  api.put(`/admin/bid-requests/${bidRequestId}/submission-check/conditions/${encodeURIComponent(key)}`, { reason })

export const clearSubmissionCondition = (bidRequestId: string, key: string) =>
  api.delete(`/admin/bid-requests/${bidRequestId}/submission-check/conditions/${encodeURIComponent(key)}`)

export const getAdminPriceTable = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/price-table`)

export const exportAdminPriceTable = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/price-table/export`, { responseType: 'blob' })

// CR-174 전체 리뷰와 최종 파일 검사
export const getProposalReview = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/review`)

export const startProposalReview = (bidRequestId: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/review`)

// CR-220 실패한 회차를 실패한 단계부터 이어 한다
export const resumeProposalReview = (bidRequestId: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/review/resume`)

// CR-212 반영과 받지 않음은 판정할 지적 단위다
export const applyReviewIssues = (bidRequestId: string, issueIds: string[]) =>
  api.post(`/admin/bid-requests/${bidRequestId}/review/apply`, { issueIds })

export const declineReviewIssue = (bidRequestId: string, issueId: string, reason: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/review/issues/${issueId}/decline`, { reason })

export const runFinalFileCheck = (bidRequestId: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/final-check`)

// CR-170 입찰 분석과 Bid/No-Bid 결정
export const getBidAnalysis = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/bid-analysis`)

export const rerunBidAnalysis = (bidRequestId: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/bid-analysis/run`)

export const saveBidDecision = (bidRequestId: string, decision: string, note: string | null) =>
  api.post(`/admin/bid-requests/${bidRequestId}/bid-analysis/decision`, { decision, note })

// CR-171 수주 전략과 승인 관문
export const getWinStrategy = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/win-strategy`)

export const rerunWinStrategy = (bidRequestId: string, instruction: string | null) =>
  api.post(`/admin/bid-requests/${bidRequestId}/win-strategy/rerun`, { instruction })

export const supplementWinStrategy = (bidRequestId: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/win-strategy/supplement`)

export const chooseWinStrategyMethod = (bidRequestId: string, choice: string, reason: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/win-strategy/method`, { choice, reason })

export const approveWinStrategy = (bidRequestId: string, note: string | null) =>
  api.post(`/admin/bid-requests/${bidRequestId}/win-strategy/approve`, { note })

export const confirmWinStrategyCondition = (bidRequestId: string, condition: string, result: 'MET' | 'NOT_MET',
  note: string) =>
  api.post(`/admin/bid-requests/${bidRequestId}/win-strategy/confirmations`, { condition, result, note })

// CR-172 목차와 절 기획과 목차 확정 관문
export const getProposalPlanning = (bidRequestId: string) =>
  api.get(`/admin/bid-requests/${bidRequestId}/proposal-planning`)

export const confirmProposalPlanning = (bidRequestId: string, note: string | null) =>
  api.post(`/admin/bid-requests/${bidRequestId}/proposal-planning/confirm`, { note })

export const rerunProposalPlanning = (bidRequestId: string, instruction: string | null) =>
  api.post(`/admin/bid-requests/${bidRequestId}/proposal-planning/rerun`, { instruction })

// Collection Runs
export const getCollectionRuns = (page = 0) =>
  api.get('/admin/collection/runs', { params: { page, size: 20 } })

// 원본 공고 Admin — 선별 풀 (CR-016)
// CR-118: keyword(제목·본문·공고번호) / type(공고유형) / hasAttachment(첨부유무) / hasNotice(생성여부) 검색·필터
export interface OpportunitySearchParams {
  keyword?: string
  type?: string
  hasAttachment?: boolean
  hasNotice?: boolean
}
export const getAdminOpportunities = (page = 0, filters: OpportunitySearchParams = {}) =>
  api.get('/admin/opportunities', {
    params: {
      page,
      size: 20,
      ...(filters.keyword ? { keyword: filters.keyword } : {}),
      ...(filters.type ? { type: filters.type } : {}),
      ...(filters.hasAttachment !== undefined ? { hasAttachment: filters.hasAttachment } : {}),
      ...(filters.hasNotice !== undefined ? { hasNotice: filters.hasNotice } : {}),
    },
  })

// CR-118: 공고유형 셀렉트 옵션
export const getAdminOpportunityTypes = () =>
  api.get<Array<{ type: string; typeKo: string }>>('/admin/opportunities/types')

export const getAdminOpportunityDetail = (id: string) =>
  api.get(`/admin/opportunities/${id}`)

// 게이트①: 공고문 만들기 (원본 선별 → 한글화 트리거)
export const createNotice = (opportunityId: string) =>
  api.post(`/admin/opportunities/${opportunityId}/create-notice`)

// CR-037: 다중 파일 업로드. ZIP은 BE가 자동 해제. files 파라미터로 여러 파일 전송.
export const uploadOpportunityAttachment = (id: string, files: File[]) => {
  const formData = new FormData()
  files.forEach((f) => formData.append('files', f))
  return api.post(`/admin/opportunities/${id}/attachments`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

// CR-019: 원본 공고 첨부 목록 (상태/외부 링크 포함)
export const getOpportunityAttachments = (id: string) =>
  api.get(`/admin/opportunities/${id}/attachments`)

// CR-034: 저장된 첨부 다운로드 (blob)
export const downloadOpportunityAttachment = (id: string, attachmentId: string) =>
  api.get(`/admin/opportunities/${id}/attachments/${attachmentId}/download`, {
    responseType: 'blob',
  })

// CR-034: 수동 업로드 첨부 삭제 (SAM 수집 첨부는 서버가 403 거부)
export const deleteOpportunityAttachment = (id: string, attachmentId: string) =>
  api.delete(`/admin/opportunities/${id}/attachments/${attachmentId}`)

// CR-022 (재구현): 본문 한글 번역 수동 트리거
export const retranslateOpportunityDescription = (id: string) =>
  api.post(`/admin/opportunities/${id}/retranslate-description`)

// 제목만 번역 (리스트 일괄 번역용 — SAM 쿼터 미소진)
export const translateOpportunityTitle = (id: string) =>
  api.post(`/admin/opportunities/${id}/translate-title`)

// CR-042: 원본 공고 소프트 삭제. 연결 공고문이 노출/분석 중이면 서버가 409 거부.
export const deleteOpportunity = (id: string) =>
  api.delete(`/admin/opportunities/${id}`)

// CR-043: PIEE 링크 오류 표식 토글. 관리자가 수동으로 "이 공고 PIEE 링크 오류" 표시/해제.
export const setOpportunityPieeLinkBroken = (id: string, broken: boolean) =>
  api.patch(`/admin/opportunities/${id}/piee-link-broken`, { broken })

// CR-120: 테스트용 수동 공고 등록. SAM 수집 없이 빈 원본 공고 1건 생성.
// noticeId 미입력 시 서버가 TEST-{timestamp} 자동 생성, 중복이면 409.
export const createManualOpportunity = (noticeId: string, title: string) =>
  api.post('/admin/opportunities/manual', { noticeId, title })

// 공고문(Notice) Admin (CR-016)
export const getAdminNotices = (page = 0) =>
  api.get('/admin/notices', { params: { page, size: 20 } })

export const getAdminNoticeDetail = (id: string) =>
  api.get(`/admin/notices/${id}`)

// 공고분석 진행 STEP 조회 — ANALYZING 동안 화면이 주기 폴링
export const getNoticeAnalysisProgress = (id: string) =>
  api.get(`/admin/notices/${id}/progress`)

// CR-159 컴플라이언스 매트릭스
export const getNoticeComplianceMatrix = (id: string) =>
  api.get(`/admin/notices/${id}/compliance-matrix`)

// 게이트②: 검수 후 노출/비노출
export const publishNotice = (id: string) =>
  api.post(`/admin/notices/${id}/publish`)

export const hideNotice = (id: string) =>
  api.post(`/admin/notices/${id}/hide`)

export const regenerateNotice = (id: string) =>
  api.post(`/admin/notices/${id}/regenerate`)

// CR-039: ANALYZING으로 멈춘(stuck) 공고문 강제 중단 → FAILED 전환
export const cancelNotice = (id: string) =>
  api.post(`/admin/notices/${id}/cancel`)

// CR-040: 공고문 삭제(hard). VISIBLE/ANALYZING이면 서버 409
export const deleteNotice = (id: string) =>
  api.delete(`/admin/notices/${id}`)

export const updateNoticeResult = (id: string, data: Record<string, unknown>) =>
  api.patch(`/admin/notices/${id}`, data)

// CR-033: 교정 채팅 위젯 BFF 토큰. ADMIN 인증 통과 시 Aimbase 단기 위젯 토큰(30분)을 대리 발급.
// 응답: { token, expires_at, refresh_after, scopes }
export const issueWidgetToken = () =>
  api.post('/admin/aimbase/widget-token')

// 성공 제안서 패턴 (CR-013)
export const getRfpSamples = (page = 0) =>
  api.get('/admin/rfp-samples', { params: { page, size: 20 } })

export const createRfpSample = (data: {
  opportunityNo: string
  industryType: string
  outcome: string
  company?: string
  agency?: string
  awardAmount?: number
  fiscalYear?: number
  note?: string
}) => api.post('/admin/rfp-samples', data)

export const getRfpSampleDetail = (id: string) =>
  api.get(`/admin/rfp-samples/${id}`)

export const uploadRfpSampleFile = (id: string, file: File, isPws = false) => {
  const formData = new FormData()
  formData.append('file', file)
  return api.post(`/admin/rfp-samples/${id}/files`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    params: { isPws },
  })
}

export const deleteRfpSample = (id: string) =>
  api.delete(`/admin/rfp-samples/${id}`)

export const deleteRfpSampleFile = (id: string, fileId: string) =>
  api.delete(`/admin/rfp-samples/${id}/files/${fileId}`)

// 패턴 가이드 (CR-013 재설계) — 공고유형 단위
export const getPatternGuides = () =>
  api.get('/admin/pattern-guides')

export const getPatternGuide = (industryType: string) =>
  api.get(`/admin/pattern-guides/${industryType}`)

export const extractPatternGuide = (industryType: string) =>
  api.post(`/admin/pattern-guides/${industryType}/extract`)

export const updatePatternGuide = (industryType: string, data: {
  guideJson?: Record<string, unknown>
  guideMarkdown?: string
}) => api.put(`/admin/pattern-guides/${industryType}`, data)

// 고객센터 1:1 문의 (CR-132)
export type InquiryStatus = 'RECEIVED' | 'ANSWERED'

export interface InquiryListItem {
  id: string
  createdAt: string
  typeCode: string
  typeLabel: string
  title: string
  name: string
  email: string
  member: boolean
  status: InquiryStatus
}

export interface InquiryCounts {
  all: number
  received: number
  answered: number
}

export interface InquiryDetail {
  id: string
  typeCode: string
  typeLabel: string
  title: string
  content: string
  name: string
  email: string
  memberId: string | null
  memberCompanyName: string | null
  status: InquiryStatus
  createdAt: string
  adminNotice: { total: number; success: number; lastSentAt: string | null }
  answer: string | null
  answeredAt: string | null
  answeredByEmail: string | null
  attachments: InquiryAttachment[]
}

/** 고객이 붙인 파일 (CR-202) */
export interface InquiryAttachment {
  id: string
  fileName: string
  sizeBytes: number
}

export const INQUIRY_ALREADY_ANSWERED = 'INQUIRY_ALREADY_ANSWERED'

export const getInquiryTypes = () =>
  api.get<{ code: string; label: string }[]>('/inquiries/types')

export const getAdminInquiries = (params: { status?: InquiryStatus; typeCode?: string; page?: number; size?: number }) =>
  api.get<{ content: InquiryListItem[]; totalElements: number; totalPages: number; number: number; size: number }>(
    '/admin/inquiries', { params })

export const getAdminInquiryCounts = () =>
  api.get<InquiryCounts>('/admin/inquiries/counts')

export const getAdminInquiry = (id: string) =>
  api.get<InquiryDetail>(`/admin/inquiries/${id}`)

export const answerAdminInquiry = (id: string, answer: string) =>
  api.post<InquiryDetail>(`/admin/inquiries/${id}/answer`, { answer })

export const downloadInquiryAttachment = (inquiryId: string, attachmentId: string) =>
  api.get<Blob>(`/admin/inquiries/${inquiryId}/attachments/${attachmentId}`, { responseType: 'blob' })

// ── CR-136: 기지 관리와 지난 낙찰 공지 다시 받기 ──

export interface AdminBase {
  id: string
  nameKo: string
  nameEn: string
  matchTerms: string[]
  region: string | null
  latitude: number | null
  longitude: number | null
  sortOrder: number
  matchedCount: number
}

export interface BaseInput {
  nameKo: string
  nameEn: string
  matchTerms: string[]
  region: string | null
  latitude: number | null
  longitude: number | null
  sortOrder: number | null
}

export interface UnmatchedRow {
  id: string
  noticeId: string
  solicitationNumber: string | null
  title: string
  titleKo: string | null
  postedDate: string | null
}

export interface AwardBackfillResult {
  samCalls: number
  fetched: number
  filled: number
  created: number
  withoutAwardee: number
}

export const getAdminBases = () => api.get<AdminBase[]>('/admin/bases')

export const createAdminBase = (body: BaseInput) => api.post<string>('/admin/bases', body)

export const updateAdminBase = (id: string, body: BaseInput) => api.put(`/admin/bases/${id}`, body)

export const deleteAdminBase = (id: string) => api.delete(`/admin/bases/${id}`)

export const getUnmatchedOpportunities = () =>
  api.get<{ count: number; rows: UnmatchedRow[] }>('/admin/bases/unmatched')

export const runAwardBackfill = (postedFrom: string, postedTo: string) =>
  api.post<AwardBackfillResult>('/admin/opportunities/award-backfill', { postedFrom, postedTo })

// ── CR-153: 고객 화면 사진 ──

/** 올리기 규칙(POL-039). 설정값에서 읽는다 */
export interface SitePhotoRules {
  allowedTypes: string[]
  maxUploadMb: number
  maxMegapixels: number
  minWidth: number
  saveWidth: number
  saveMaxKb: number
}

export interface AdminSitePhoto {
  id: string
  slotKey: string
  url: string
  fileName: string
  width: number
  height: number
  originalWidth: number | null
  originalHeight: number | null
  sizeBytes: number
  bundled: boolean
  visible: boolean
  createdAt: string
}

export interface AdminSitePhotoSlot {
  key: string
  name: string
  location: string
  photos: AdminSitePhoto[]
}

export const getAdminSitePhotos = () =>
  api.get<{ rules: SitePhotoRules; slots: AdminSitePhotoSlot[] }>('/admin/site-photos')

export const uploadAdminSitePhoto = (slotKey: string, file: File) => {
  const formData = new FormData()
  formData.append('slotKey', slotKey)
  formData.append('file', file)
  return api.post<AdminSitePhoto>('/admin/site-photos', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export const setAdminSitePhotoVisible = (id: string, visible: boolean) =>
  api.patch<AdminSitePhoto>(`/admin/site-photos/${id}`, { visible })

export const deleteAdminSitePhoto = (id: string) => api.delete(`/admin/site-photos/${id}`)

export interface SharedFileRules {
  maxUploadMb: number
  blockedExtensions: string[]
}

export interface SharedFileItem {
  id: string
  fileName: string
  secret: boolean
  sizeBytes: number
  uploadedByEmail: string
  createdAt: string
  lockedUntil: string | null
  mine: boolean
}

export interface SharedFileList {
  rules: SharedFileRules
  files: SharedFileItem[]
  page: number
  totalPages: number
  totalElements: number
}

export interface SharedFileLogItem {
  id: number
  createdAt: string
  memberEmail: string
  fileName: string
  action: string
  clientIp: string | null
}

export interface SharedFileLogPage {
  logs: SharedFileLogItem[]
  page: number
  totalPages: number
  totalElements: number
}

export const getSharedFiles = (page: number, q?: string) =>
  api.get<SharedFileList>('/admin/shared-files', { params: { page, q: q || undefined } })

export interface SharedFileUploaded {
  id: string
  fileName: string
  secret: boolean
  mailedTo: string | null
  password: string | null
}

interface SharedFileUploadStarted {
  uploadId: string
  partBytes: number
  partCount: number
}

export interface SharedFileUploadProgress {
  onSent: (sentBytes: number) => void
  onFinishing: () => void
}

const PART_RETRY_WAITS_MS = [1000, 2000, 4000]

// 연결이 끊긴 것과 서버 오류만 다시 보낸다. 4xx 는 다시 보내도 같은 답이다
const retryable = (e: unknown) => {
  const status = (e as { response?: { status?: number } } | null)?.response?.status
  return status === undefined || status >= 500
}

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

// 한 요청 상한(앱 multipart, nginx)을 넘는 파일도 올리도록 서버가 정한 크기로 잘라 차례로 보낸다 (CR-206)
export const uploadSharedFile = async (file: File, secret: boolean, progress: SharedFileUploadProgress) => {
  const { data: started } = await api.post<SharedFileUploadStarted>('/admin/shared-files/uploads', {
    fileName: file.name,
    sizeBytes: file.size,
    secret,
  })
  const base = `/admin/shared-files/uploads/${started.uploadId}`
  try {
    for (let index = 0; index < started.partCount; index++) {
      const from = index * started.partBytes
      const part = file.slice(from, Math.min(file.size, from + started.partBytes))
      for (let attempt = 0; ; attempt++) {
        try {
          await api.put(`${base}/parts/${index}`, part, {
            headers: { 'Content-Type': 'application/octet-stream' },
            onUploadProgress: (e) => progress.onSent(from + e.loaded),
          })
          break
        } catch (e) {
          if (attempt >= PART_RETRY_WAITS_MS.length || !retryable(e)) throw e
          await wait(PART_RETRY_WAITS_MS[attempt])
        }
      }
    }
    progress.onFinishing()
    return await api.post<SharedFileUploaded>(`${base}/complete`)
  } catch (e) {
    // 그만두기가 실패해도 서버가 지난 올리기를 지운다
    api.delete(base).catch(() => undefined)
    throw e
  }
}

// 일반자료는 비밀번호 없이 받는다 (CR-199). 받기표는 한 번만, 짧게 쓰인다 (CR-206)
export const issueSharedFileDownloadTicket = (id: string, password?: string) =>
  api.post<{ ticket: string }>(`/admin/shared-files/${id}/download-ticket`, password ? { password } : {})

export const sharedFileDownloadUrl = (ticket: string) =>
  `${BASE_URL}/admin/shared-files/download/${encodeURIComponent(ticket)}`

export const deleteSharedFile = (id: string) => api.delete(`/admin/shared-files/${id}`)

export const getSharedFileLogs = (page: number, q?: string) =>
  api.get<SharedFileLogPage>('/admin/shared-files/logs', { params: { page, q: q || undefined } })

// CR-207 관리자 등급별 메뉴 권한
export interface AdminMe {
  memberId: string
  email: string
  gradeId: string
  gradeName: string
  superAdmin: boolean
  menus: string[]
}

export interface AdminGrade {
  id: string
  name: string
  superAdmin: boolean
  menus: string[]
  adminCount: number
}

export interface AdminAccount {
  memberId: string
  email: string
  contactPerson?: string
  companyName?: string
  gradeId: string
  gradeName: string
  superAdmin: boolean
  lastLoginAt?: string
}

export interface AdminCandidate {
  memberId: string
  email: string
  companyName?: string
  contactPerson?: string
  createdAt: string
  admin: boolean
  hasPassword: boolean
}

export const getAdminMe = () => api.get<AdminMe>('/admin/me')

export const getAdminGrades = () => api.get<AdminGrade[]>('/admin/grades')

export const createAdminGrade = (body: { name: string; menus: string[] }) =>
  api.post<AdminGrade>('/admin/grades', body)

export const updateAdminGrade = (gradeId: string, body: { name: string; menus: string[] }) =>
  api.put<AdminGrade>(`/admin/grades/${gradeId}`, body)

export const deleteAdminGrade = (gradeId: string) => api.delete(`/admin/grades/${gradeId}`)

export const getAdminAccounts = () => api.get<AdminAccount[]>('/admin/admins')

export const findAdminCandidate = (email: string) =>
  api.get<AdminCandidate>('/admin/admins/candidate', { params: { email } })

export const addAdminAccount = (memberId: string, gradeId: string) =>
  api.post<AdminAccount>('/admin/admins', { memberId, gradeId })

export const changeAdminGrade = (memberId: string, gradeId: string) =>
  api.put<AdminAccount>(`/admin/admins/${memberId}/grade`, { gradeId })

export const revokeAdminAccount = (memberId: string) => api.delete(`/admin/admins/${memberId}`)
