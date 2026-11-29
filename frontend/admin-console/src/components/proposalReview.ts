import type { StateTone } from '../utils/bidState'
import type { Person } from './bidAnalysis'

/** 제출 검사 영역의 리뷰 알림이 이 영역으로 옮겨 온다 */
export const PROPOSAL_REVIEW_ANCHOR = 'proposal-review'

export type ReviewStatus = 'RUNNING' | 'DONE' | 'FAILED'
export type FindingType = 'CONSISTENCY' | 'COMPLIANCE' | 'READABILITY' | 'PROOF' | 'EXPRESSION'
export type FindingStatus = 'OPEN' | 'APPLIED' | 'DECLINED'

export interface ReviewRound {
  reviewId: string
  status: ReviewStatus
  evaluationMethod: string | null
  startedBy: Person | null
  startedAt: string | null
  finishedAt: string | null
  failureReason: string | null
  findingCount: number
}

export interface ReviewSummary {
  critical: number
  open: number
  applied: number
  declined: number
  stale: number
}

export interface FindingLocation {
  documentType: string | null
  documentId: string | null
  sectionId: string
  sectionLabel: string | null
  sectionTitle: string | null
  sectionOrder: number | null
  blockId: string
  quote: string
}

export interface ReviewFinding {
  findingId: string
  rank: number
  type: FindingType
  critical: boolean
  locations: FindingLocation[]
  problem: string
  fixDirection: string
  basis: string | null
  status: FindingStatus
  stale: boolean
  declineReason: string | null
  decidedBy: Person | null
  decidedAt: string | null
}

export interface ReviewOverview {
  review: ReviewRound | null
  startable: boolean
  notStartableReason: string | null
  summary: ReviewSummary
  findings: ReviewFinding[]
}

export interface ApplyRejection {
  findingId: string
  reason: string
}

export const REVIEW_STATUS: Record<ReviewStatus, { label: string; tone: StateTone }> = {
  RUNNING: { label: '리뷰 중', tone: 'info' },
  DONE: { label: '끝', tone: 'success' },
  FAILED: { label: '실패', tone: 'destructive' },
}

/** 유형 이름은 결정메모와 스킬 07 의 기준 이름이다 (CR-174 §2.2) */
export const FINDING_TYPE: Record<FindingType, string> = {
  CONSISTENCY: '문서 사이 일치',
  COMPLIANCE: '충실도',
  READABILITY: '헤드라인 구조·가독성',
  PROOF: '신뢰성',
  EXPRESSION: '표현 품질',
}

export const FINDING_STATUS: Record<FindingStatus, { label: string; tone: StateTone }> = {
  OPEN: { label: '처리 전', tone: 'warning' },
  APPLIED: { label: '반영', tone: 'success' },
  DECLINED: { label: '받지 않음', tone: 'gray' },
}

const START_BLOCKER: Record<string, string> = {
  REVIEW_NOT_IN_REVIEW: '관리자 검토 단계에서만 할 수 있습니다',
  REVIEW_NO_SECTION: '리뷰할 절이 없습니다',
  REVIEW_SECTION_DRAFTING: '작성 중이거나 아직 쓰지 않은 절이 있습니다',
  REVIEW_RUNNING: '리뷰가 돌고 있습니다',
  REVIEW_NOTICE_NOT_READY: '공고 분석이 끝나야 리뷰할 수 있습니다',
}

export function startBlockerLabel(code: string | null | undefined): string | null {
  if (!code) return null
  return START_BLOCKER[code] ?? code
}

const APPLY_REJECTION: Record<string, string> = {
  STALE: '리뷰 뒤 이 절 본문이 바뀌었습니다',
  NOT_OPEN: '처리 전 지적이 아닙니다',
  SECTION_LOCKED: '잠긴 절에 걸린 지적입니다',
  SECTION_DRAFTING: '작성 중인 절이 있습니다',
  REVIEW_RUNNING: '리뷰가 돌고 있습니다',
  NOT_IN_REVIEW: '관리자 검토 단계가 아닙니다',
  NOTICE_NOT_READY: '공고 분석이 끝나야 반영할 수 있습니다',
}

export function applyRejectionLabel(code: string): string {
  return APPLY_REJECTION[code] ?? code
}

export interface RewriteTarget {
  documentType: string | null
  sectionId: string
  sectionLabel: string | null
  sectionTitle: string | null
  sectionOrder: number | null
}

/** 반영 확인 창에 보일 다시 쓸 절. 한 절에 지적이 여럿이어도 한 번만 다시 쓴다 */
export function rewriteTargets(findings: ReviewFinding[]): RewriteTarget[] {
  const seen = new Map<string, RewriteTarget>()
  for (const f of findings) {
    for (const loc of f.locations) {
      if (!seen.has(loc.sectionId)) {
        seen.set(loc.sectionId, {
          documentType: loc.documentType,
          sectionId: loc.sectionId,
          sectionLabel: loc.sectionLabel,
          sectionTitle: loc.sectionTitle,
          sectionOrder: loc.sectionOrder,
        })
      }
    }
  }
  // 서버가 다시 쓰는 차례(문서 순서, 절 순서)대로 보인다. 차례를 모르는 절은 뒤에 둔다
  const order = (t: RewriteTarget) => t.sectionOrder ?? Number.MAX_SAFE_INTEGER
  return [...seen.values()].sort((a, b) => order(a) - order(b))
}

export function selectable(finding: ReviewFinding): boolean {
  return finding.status === 'OPEN' && !finding.stale
}

/** 처리한 지적 (CR-211). 처음에 접어 둔다 */
export const HANDLED_FINDING_STATUSES: readonly FindingStatus[] = ['APPLIED', 'DECLINED']

/** 지적 목록에 보일 지적 (CR-211, T3-3 탭 안 줄이기 3). 순서는 그대로 두고, 펼치지 않으면 처리한 지적을 뺀다 */
export function foldFindings(findings: ReviewFinding[], showHandled: boolean) {
  const applied = findings.filter((f) => f.status === 'APPLIED').length
  const declined = findings.filter((f) => f.status === 'DECLINED').length
  const rows = showHandled ? findings : findings.filter((f) => !HANDLED_FINDING_STATUSES.includes(f.status))
  return { rows, applied, declined }
}
