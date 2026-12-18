import axios from 'axios'
import type { EligibilityAnswerValue, EligibilityDetail, EligibilityNoticeRow, EligibilitySaved, OpportunityFile, VaultListResponse } from '../types'
import type { PreCheckClientItem, PreCheckDetail, PreCheckRow } from '../types/preCheck'
import type { PriceTable, UnitPriceInput } from '../types/priceTable'
import type { FormInputAnswer, FormInputs } from '../types/formInput'

const BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api'

export const api = axios.create({
  baseURL: BASE_URL,
  headers: { 'Content-Type': 'application/json' },
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('accessToken')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

api.interceptors.response.use(
  (res) => res,
  async (err) => {
    // 갱신 후 다시 보낸 요청이 또 401 이면 토큰 문제가 아니므로 더 갱신하지 않는다.
    // 횟수 제한이 없으면 갱신과 재요청이 끝없이 돈다(CR-130).
    // 로그인·가입 요청의 401 은 잘못 넣은 비밀번호라서 토큰을 갱신할 일이 아니다.
    // 갱신하러 가면 남은 옛 토큰 때문에 화면이 새로 열려 실패 안내가 사라진다(CR-131).
    if (err.response?.status === 401 && err.config && !err.config._retried && !err.config.url?.startsWith('/auth/')) {
      const refreshToken = localStorage.getItem('refreshToken')
      if (refreshToken) {
        try {
          const { data } = await axios.post(`${BASE_URL}/auth/refresh?refreshToken=${refreshToken}`)
          localStorage.setItem('accessToken', data.accessToken)
          err.config._retried = true
          err.config.headers.Authorization = `Bearer ${data.accessToken}`
          return api.request(err.config)
        } catch {
          localStorage.clear()
          window.location.href = '/login'
        }
      }
    }
    return Promise.reject(err)
  }
)

// Auth
export const login = (email: string, password: string) =>
  api.post('/auth/login', { email, password })

/** 이미 가입된 이메일로 가입하면 서버가 409 와 함께 주는 오류 코드 (CR-131) */
export const EMAIL_ALREADY_EXISTS = 'EMAIL_ALREADY_EXISTS'

export const register = (data: {
  email: string; password: string; companyName: string
  contactPerson: string; phone: string
  businessRegistrationNumber: string
  representativeName: string; openedOn: string
  businessCheckToken: string; requestApproval: boolean
  address?: string
  agreeTerms: boolean; agreePrivacy: boolean; agreeMarketing: boolean
}) => api.post<{ status?: string }>('/auth/register', data)

/** 사업자등록증을 올리면 서버가 읽기를 시작한다 (CR-228) */
export const uploadBusinessRegistration = (file: File, email: string, ticket?: string) => {
  const form = new FormData()
  form.append('file', file)
  form.append('email', email)
  if (ticket) form.append('ticket', ticket)
  return api.post<{ checkToken: string; readStatus: string; readWaitSeconds: number }>('/auth/business-registrations', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export const getBusinessRegistration = (token: string) =>
  api.get<{
    readStatus: 'READING' | 'READ' | 'FAILED'
    companyName: string | null
    businessRegistrationNumber: string | null
    representativeName: string | null
    openedOn: string | null
    address: string | null
  }>(`/auth/business-registrations/${encodeURIComponent(token)}`)

/** 인증번호, 비밀번호 재설정, SNS 가입에서 서버가 주는 오류 코드 (CR-146, CR-186) */
export const AUTH_ERROR = {
  EMAIL_CODE_TOO_SOON: 'EMAIL_CODE_TOO_SOON',
  EMAIL_CODE_DAILY_LIMIT: 'EMAIL_CODE_DAILY_LIMIT',
  EMAIL_SEND_FAILED: 'EMAIL_SEND_FAILED',
  EMAIL_CODE_MISMATCH: 'EMAIL_CODE_MISMATCH',
  EMAIL_CODE_EXPIRED: 'EMAIL_CODE_EXPIRED',
  EMAIL_CODE_LOCKED: 'EMAIL_CODE_LOCKED',
  EMAIL_NOT_VERIFIED: 'EMAIL_NOT_VERIFIED',
  EMAIL_NOT_REGISTERED: 'EMAIL_NOT_REGISTERED',
  SNS_TICKET_EXPIRED: 'SNS_TICKET_EXPIRED',
  SNS_ACCOUNT_IN_USE: 'SNS_ACCOUNT_IN_USE',
  BUSINESS_FILE_INVALID: 'BUSINESS_FILE_INVALID',
  BUSINESS_FILE_TOO_LARGE: 'BUSINESS_FILE_TOO_LARGE',
  BUSINESS_NOT_VERIFIED: 'BUSINESS_NOT_VERIFIED',
  BUSINESS_CHECK_EXPIRED: 'BUSINESS_CHECK_EXPIRED',
  BUSINESS_CHECK_DAILY_LIMIT: 'BUSINESS_CHECK_DAILY_LIMIT',
  SIGNUP_APPROVAL_PENDING: 'SIGNUP_APPROVAL_PENDING',
} as const

export type AuthErrorBody = { error?: string; retryAfterSeconds?: number; remainingAttempts?: number; reasons?: string[] }

/** 실패한 요청에서 상태 번호와 오류 코드만 꺼낸다. 서버 문장은 화면에 쓰지 않는다 */
export const authErrorOf = (err: unknown) => {
  const res = (err as { response?: { status?: number; data?: AuthErrorBody } }).response
  return { status: res?.status, body: res?.data ?? {} }
}

/** 인증번호의 쓰임. 가입 번호와 재설정 번호는 서로 쓰지 못한다 (CR-186, BIZ-097) */
export type EmailCodePurpose = 'SIGNUP' | 'PASSWORD_RESET'

export const sendEmailCode = (email: string, purpose: EmailCodePurpose = 'SIGNUP') =>
  api.post<{ expiresInSeconds: number; resendAfterSeconds: number }>('/auth/email-codes', { email, purpose })

export const verifyEmailCode = (email: string, code: string, purpose: EmailCodePurpose = 'SIGNUP') =>
  api.post<{ verified: boolean }>('/auth/email-codes/verify', { email, code, purpose })

/** 재설정 번호 확인을 마친 이메일만 바뀐다 (CR-186) */
export const resetPassword = (email: string, newPassword: string) =>
  api.post<{ reset: boolean }>('/auth/password-reset', { email, newPassword })

export type SnsProviderItem = { provider: string; startPath: string }

/** 키가 설정된 SNS 만 온다. 비어 있으면 SNS 단추를 숨긴다 (CR-146) */
export const getSnsProviders = () => api.get<{ providers: SnsProviderItem[] }>('/auth/sns/providers')

/** SNS 로그인은 화면 안 요청이 아니라 브라우저가 서버 주소로 옮겨 가서 시작한다 */
export const snsStartUrl = (startPath: string) => `${BASE_URL}${startPath}`

export const snsLogin = (ticket: string) => api.post('/auth/sns/login', { ticket })

export const getSnsSignup = (ticket: string) =>
  api.get<{ provider: string; email: string | null; emailVerifiedByProvider: boolean }>(
    `/auth/sns/signup/${encodeURIComponent(ticket)}`)

export const snsRegister = (data: {
  ticket: string; email: string; companyName: string
  businessRegistrationNumber: string; contactPerson: string; phone: string
  representativeName: string; openedOn: string
  businessCheckToken: string; requestApproval: boolean
  address?: string
  agreeTerms: boolean; agreePrivacy: boolean; agreeMarketing: boolean
}) => api.post('/auth/sns/register', data)

// Opportunities
export const getOpportunity = (id: string) =>
  api.get(`/opportunities/${id}`)

/** 원본 공고 상세 (CR-152). 공개 공고문이 있으면 publicNoticeId 가 온다 */
export const getOriginOpportunity = (opportunityId: string) =>
  api.get(`/opportunities/origin/${opportunityId}`)

/** 받아 둔 공고 첨부 (CR-168). id 는 모은 공고 id */
export const getOpportunityAttachments = (opportunityId: string) =>
  api.get<OpportunityFile[]>(`/opportunities/${opportunityId}/attachments`)

/** 로그인 토큰을 실어야 해서 주소를 바로 열지 않고 받아서 저장한다 (CR-168) */
export const downloadOpportunityAttachment = (opportunityId: string, attachmentId: string) =>
  api.get<Blob>(`/opportunities/${opportunityId}/attachments/${attachmentId}/download`, { responseType: 'blob' })

// Bid Requests
export const createBidRequest = (opportunityId: string) =>
  api.post('/bid-requests', { opportunityId })

export const getMyBidRequests = (page = 0) =>
  api.get('/bid-requests/my', { params: { page, size: 20 } })

export const getBidRequest = (id: string) =>
  api.get(`/bid-requests/${id}`)

export const transitionBidRequestState = (id: string, toState: string, notes?: string) =>
  api.patch(`/bid-requests/${id}/state`, { toState, notes })

export const getBidRequestNextStates = (id: string) =>
  api.get(`/bid-requests/${id}/next-states`)

export const getBidRequestHistory = (id: string) =>
  api.get(`/bid-requests/${id}/history`)

export const getBidRequestDocuments = (id: string) =>
  api.get(`/bid-requests/${id}/documents`)

// Bookmarks
export const getMyBookmarks = (page = 0) =>
  api.get('/bookmarks', { params: { page, size: 20 } })

export const checkBookmark = (opportunityId: string) =>
  api.get(`/bookmarks/${opportunityId}/status`)

export const addBookmark = (opportunityId: string) =>
  api.post(`/bookmarks/${opportunityId}`)

export const removeBookmark = (opportunityId: string) =>
  api.delete(`/bookmarks/${opportunityId}`)

// Pricing (CR-129)
export interface PricingInfo {
  /** 회원 월 요금(원, 부가세 별도). 미정이면 null */
  memberMonthlyPrice: number | null
}

export const getPricing = () =>
  api.get<PricingInfo>('/pricing')

// Members (Profile)
// 고객센터 1:1 문의 (CR-132). 비로그인도 쓸 수 있고, 토큰이 있으면 서버가 회원과 묶는다
export interface InquiryTypeItem {
  code: string
  label: string
}

export const getInquiryTypes = () =>
  api.get<InquiryTypeItem[]>('/inquiries/types')

export interface InquirySubmit {
  typeCode: string; title: string; content: string; name: string; email: string
}

/** 파일이 있으면 본문을 request 부분에 JSON 으로 싣고 파일을 files 로 붙인다(CR-202) */
export const submitInquiry = (data: InquirySubmit, files: File[] = []) => {
  if (files.length === 0) {
    return api.post<{ id: string; status: string; createdAt: string }>('/inquiries', data)
  }
  const formData = new FormData()
  formData.append('request', new Blob([JSON.stringify(data)], { type: 'application/json' }))
  files.forEach((f) => formData.append('files', f))
  return api.post<{ id: string; status: string; createdAt: string }>('/inquiries', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

/** 1:1 문의 파일 붙이기 제한(POL-043, CR-202) */
export interface InquiryAttachmentRules {
  maxFiles: number
  maxMb: number
  blockedExtensions: string[]
}

export const getInquiryAttachmentRules = () =>
  api.get<InquiryAttachmentRules>('/inquiries/attachment-rules')

export const getMyProfile = () =>
  api.get('/members/me')

// 사업자등록번호는 빈 글자면 서버가 지운다 (CR-183)
export const updateMyProfile = (data: {
  companyName: string; businessRegistrationNumber: string; contactPerson?: string; phone?: string; address?: string
}) => api.patch('/members/me', data)

// Client Documents
export const getClientDocuments = (bidRequestId: string) =>
  api.get(`/bid-requests/${bidRequestId}/client-documents`)

export const uploadClientDocument = (bidRequestId: string, file: File, category?: string) => {
  const formData = new FormData()
  formData.append('file', file)
  if (category) formData.append('category', category)
  return api.post(`/bid-requests/${bidRequestId}/client-documents`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export const deleteClientDocument = (bidRequestId: string, docId: string) =>
  api.delete(`/bid-requests/${bidRequestId}/client-documents/${docId}`)

// 제출 전 검사 (CR-141). 요구 서류 칸은 공고 분석의 제출 서류에서 채운 요구 항목이다
export const getMyPreCheck = () => api.get<PreCheckRow[]>('/bid-requests/my/pre-check')

export const getPreCheck = (bidRequestId: string) => api.get<PreCheckDetail>(`/bid-requests/${bidRequestId}/pre-check`)

export const uploadToSlot = (bidRequestId: string, requirementItemId: string, file: File) => {
  const formData = new FormData()
  formData.append('file', file)
  return api.post<PreCheckClientItem>(
    `/bid-requests/${bidRequestId}/required-document-slots/${requirementItemId}/upload`,
    formData,
    { headers: { 'Content-Type': 'multipart/form-data' } },
  )
}

// 공통 서류함 서류를 입찰 건 서류로 복사해 잇는다 (CR-141)
export const slotFromVault = (bidRequestId: string, requirementItemId: string, memberDocumentId: string) =>
  api.post<PreCheckClientItem>(
    `/bid-requests/${bidRequestId}/required-document-slots/${requirementItemId}/from-vault`,
    { memberDocumentId },
  )

export const unmapSlot = (bidRequestId: string, requirementItemId: string) =>
  api.delete(`/bid-requests/${bidRequestId}/required-document-slots/${requirementItemId}`)

// CR-125 2단계: 서류함에서 미충족 슬롯 일괄 자동채움
export const autoFillSlots = (bidRequestId: string) =>
  api.post(`/bid-requests/${bidRequestId}/required-document-slots/auto-fill`)

// Member Documents (CR-125: 회사 공통 서류함)
export const getMemberDocumentVault = () => api.get('/member-documents')

export const uploadMemberDocument = (
  file: File,
  category: string,
  displayName?: string,
  description?: string,
  expiresOn?: string,
  /** 국문·영문 칸만 보낸다 (CR-147, BIZ-065) */
  language?: 'KO' | 'EN',
) => {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('category', category)
  if (language) formData.append('language', language)
  if (displayName) formData.append('displayName', displayName)
  if (description) formData.append('description', description)
  if (expiresOn) formData.append('expiresOn', expiresOn)
  return api.post('/member-documents', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export const replaceMemberDocument = (
  id: string,
  opts: { file?: File; displayName?: string; description?: string; expiresOn?: string | null },
) => {
  const formData = new FormData()
  if (opts.file) formData.append('file', opts.file)
  if (opts.displayName) formData.append('displayName', opts.displayName)
  if (opts.description !== undefined) formData.append('description', opts.description)
  // CR-136: 칸을 안 보내면 만료일 그대로, 빈 값이면 지움
  if (opts.expiresOn !== undefined) formData.append('expiresOn', opts.expiresOn ?? '')
  return api.put(`/member-documents/${id}`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export const deleteMemberDocument = (id: string) =>
  api.delete(`/member-documents/${id}`)

/** 내가 올린 서류의 원본 (CR-230) */
export const downloadMemberDocument = (id: string) =>
  api.get<Blob>(`/member-documents/${id}/file`, { responseType: 'blob' })

// CR-136: 서류 만료일과 유효기간 알림
export const getDocumentExpiry = () => api.get('/member-documents/expiry')

export const changeDocumentExpiry = (id: string, expiresOn: string | null) =>
  api.patch(`/member-documents/${id}/expiry`, { expiresOn })

// Notifications (CR-006: 고객 인앱 알림)
export const getNotifications = (page = 0, size = 20) =>
  api.get('/notifications', { params: { page, size } })

export const getUnreadNotificationCount = () =>
  api.get('/notifications/unread-count')

export const markNotificationAsRead = (id: string) =>
  api.patch(`/notifications/${id}/read`)

// Eligibility (CR-137)
export const getEligibilityNotices = () =>
  api.get<EligibilityNoticeRow[]>('/eligibility/notices')

export const getEligibilityDetail = (noticeId: string) =>
  api.get<EligibilityDetail>(`/eligibility/notices/${noticeId}`)

export const saveEligibilityAnswer = (noticeId: string, itemNo: number, answer: EligibilityAnswerValue) =>
  api.put<EligibilitySaved>(`/eligibility/notices/${noticeId}/answers/${itemNo}`, { answer })

// 있음 답에 증빙 서류 붙이기와 떼기(null) (CR-140)
export const attachEligibilityDocument = (noticeId: string, itemNo: number, documentId: string | null) =>
  api.put<EligibilitySaved>(`/eligibility/notices/${noticeId}/answers/${itemNo}/document`, { documentId })

// 서류 고르기 창용. 서류함 화면은 자기 모양으로 받는다
export const getVaultDocuments = () => api.get<VaultListResponse>('/member-documents')

// CR-194 가격 표
export const getPriceTable = (bidRequestId: string) =>
  api.get<PriceTable>(`/bid-requests/${bidRequestId}/price-table`)

export const savePriceTable = (bidRequestId: string, unitPrices: UnitPriceInput[]) =>
  api.put<PriceTable>(`/bid-requests/${bidRequestId}/price-table`, { unitPrices })

export const exportPriceTable = (bidRequestId: string) =>
  api.get<Blob>(`/bid-requests/${bidRequestId}/price-table/export`, { responseType: 'blob' })

// CR-229 정부 양식 입력
export const getFormInputs = (bidRequestId: string) =>
  api.get<FormInputs>(`/bid-requests/${bidRequestId}/form-inputs`)

export const saveFormInputs = (bidRequestId: string, answers: FormInputAnswer[]) =>
  api.put<FormInputs>(`/bid-requests/${bidRequestId}/form-inputs`, { answers })
