import type { StateTone } from '../utils/bidState'
import type { Person } from './bidAnalysis'

/** 제출 검사 영역의 리뷰 알림이 이 영역으로 옮겨 온다 */
export const PROPOSAL_REVIEW_ANCHOR = 'proposal-review'

export type ReviewStatus = 'RUNNING' | 'DONE' | 'FAILED'
export type ReviewPhase = 'REVIEWING' | 'MATCHING' | 'JUDGING' | 'DEBATING' | 'REJUDGING' | 'ARBITRATING'
export type FindingType = 'CONSISTENCY' | 'COMPLIANCE' | 'READABILITY' | 'PROOF' | 'EXPRESSION'
export type FindingStatus = 'OPEN' | 'APPLIED' | 'DECLINED'
export type ReviewerSide = 'CLAUDE' | 'GPT'
export type FoundBy = 'BOTH' | ReviewerSide
export type IssueKind = 'AGREED' | 'AGREED_CRITICAL' | 'ONE_SIDE' | 'DIFFERENT' | 'LEGACY'
export type Verdict = 'VALID' | 'NOT_VALID' | 'NEEDS_DECISION'
export type VerdictSource = 'MATCH' | 'ARBITER' | 'NO_CHANGE' | 'NOT_JUDGED'
export type JudgeVerdict = 'VALID' | 'NOT_VALID' | 'UNSURE'
export type Judge = 'C1' | 'G1' | 'C2' | 'G2'
export type RunRole = 'REVIEWER_CLAUDE' | 'REVIEWER_GPT' | 'JUDGE_C1' | 'JUDGE_G1' | 'JUDGE_C2' | 'JUDGE_G2' | 'ARBITER'
export type RunStatus = 'RUNNING' | 'DONE' | 'FAILED'
export type RunFailure = 'WORKFLOW_ERROR' | 'TIMEOUT' | 'USAGE_LIMIT' | 'NOT_SAVED'

export interface ReviewRun {
  role: RunRole
  roundNo: number
  seqNo: number
  status: RunStatus
  startedAt: string | null
  finishedAt: string | null
  failureCode: RunFailure | null
  failureReason: string | null
  /** 구독 한도 실패에서 Aimbase 가 알려 준 한도가 풀리는 시각(CR-220). 알려 주지 않았으면 null */
  resetsAt: string | null
}

/** legacy 는 CR-212 전 회차다. 단계와 실행 기록이 없다 */
export interface ReviewRound {
  reviewId: string
  status: ReviewStatus
  phase: ReviewPhase | null
  legacy: boolean
  evaluationMethod: string | null
  startedBy: Person | null
  startedAt: string | null
  finishedAt: string | null
  failureReason: string | null
  findingCount: number
  runs: ReviewRun[]
  resumedBy: Person | null
  resumedAt: string | null
}

/** 판정할 지적 단위다. critical, open, stale 은 문제 아님을 세지 않는다 */
export interface ReviewSummary {
  valid: number
  critical: number
  needsDecision: number
  notValid: number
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

/** 검토관 한 명이 낸 리뷰 지적. selected 는 판정관이 고칠 것으로 선택한 쪽이다 */
export interface ReviewFinding {
  findingId: string
  reviewer: ReviewerSide
  type: FindingType
  critical: boolean
  locations: FindingLocation[]
  problem: string
  fixDirection: string
  basis: string | null
  selected: boolean
}

export interface JudgeQuote {
  sectionId?: string
  blockId?: string
  quote?: string
}

/** 1차 심사와 다시 판정은 verdict, 토론은 willChange 를 낸다. changed 는 다시 판정이 1차와 다를 때다 */
export interface Judgment {
  judge: Judge
  roundNo: number
  verdict: JudgeVerdict | null
  reason: string | null
  quotes: JudgeQuote[]
  willChange: boolean | null
  changed: boolean | null
}

export interface Criterion {
  no: number
  passed: boolean | null
  note: string | null
}

/** 판정할 지적. 같은 곳을 짚은 두 검토관의 지적이 하나로 묶인다. 예전 회차는 verdict 가 없다 */
export interface ReviewIssue {
  issueId: string
  rank: number
  kind: IssueKind
  verdict: Verdict | null
  verdictSource: VerdictSource | null
  foundBy: FoundBy | null
  type: FindingType
  critical: boolean
  status: FindingStatus
  stale: boolean
  declineReason: string | null
  decidedBy: Person | null
  decidedAt: string | null
  arbiterReason: string | null
  criteria: Criterion[]
  findings: ReviewFinding[]
  judgments: Judgment[]
}

export interface ReviewOverview {
  review: ReviewRound | null
  startable: boolean
  notStartableReason: string | null
  resumable: boolean
  notResumableReason: string | null
  summary: ReviewSummary
  issues: ReviewIssue[]
}

export interface ApplyRejection {
  issueId: string
  reason: string
}

export const REVIEW_STATUS: Record<ReviewStatus, { label: string; tone: StateTone }> = {
  RUNNING: { label: '리뷰 중', tone: 'info' },
  DONE: { label: '완료', tone: 'success' },
  FAILED: { label: '실패', tone: 'destructive' },
}

export const VERDICT: Record<Verdict, { label: string; tone: StateTone }> = {
  VALID: { label: '문제 맞음', tone: 'info' },
  NEEDS_DECISION: { label: '판단 필요', tone: 'warning' },
  NOT_VALID: { label: '문제 아님', tone: 'gray' },
}

export const JUDGE_VERDICT: Record<JudgeVerdict, { label: string; tone: StateTone }> = {
  VALID: { label: '문제 맞음', tone: 'info' },
  NOT_VALID: { label: '문제 아님', tone: 'gray' },
  UNSURE: { label: '모름', tone: 'gray' },
}

export const FOUND_BY: Record<FoundBy, string> = {
  BOTH: '두 검토관',
  CLAUDE: 'Claude 검토관만',
  GPT: 'GPT 검토관만',
}

export const REVIEWER_LABEL: Record<ReviewerSide, string> = {
  CLAUDE: 'Claude 검토관',
  GPT: 'GPT 검토관',
}

/** 심사위원은 이 순서로 부르고 이 순서로 보인다 (BIZ-147) */
export const JUDGES: readonly { judge: Judge; name: string; model: string }[] = [
  { judge: 'C1', name: '심사위원 C1', model: 'Claude' },
  { judge: 'G1', name: '심사위원 G1', model: 'GPT' },
  { judge: 'C2', name: '심사위원 C2', model: 'Claude' },
  { judge: 'G2', name: '심사위원 G2', model: 'GPT' },
]

export const ROUND_LABELS = ['1차 심사', '토론', '다시 판정'] as const

/** 판정관 여섯 기준. 번호가 criteria 의 no 다 (BIZ-165) */
export const ARBITER_CRITERIA = [
  '근거 인용이 블록 글에 그대로 있음',
  '근거가 주장과 직접 닿음',
  '논리가 성립함',
  '반대 의견이 왜 나왔는지 설명할 수 있음',
  '제안서 다른 곳과 부딪치지 않음',
  '확신이 충분함',
] as const

const ROLE_LABEL: Record<RunRole, string> = {
  REVIEWER_CLAUDE: 'Claude 검토관',
  REVIEWER_GPT: 'GPT 검토관',
  JUDGE_C1: '심사위원 C1',
  JUDGE_G1: '심사위원 G1',
  JUDGE_C2: '심사위원 C2',
  JUDGE_G2: '심사위원 G2',
  ARBITER: '판정관',
}

const isJudgeRole = (role: RunRole) => role.startsWith('JUDGE_')

/** 서버의 실패 사유 기록과 같은 이름이다. 심사위원은 차수를 붙인다 */
export function runLabel(run: Pick<ReviewRun, 'role' | 'roundNo'>): string {
  const name = ROLE_LABEL[run.role] ?? run.role
  const round = ROUND_LABELS[run.roundNo - 1]
  return isJudgeRole(run.role) && round ? `${name} (${round})` : name
}

export const RUN_STATUS: Record<RunStatus, { label: string; tone: StateTone }> = {
  DONE: { label: '완료', tone: 'success' },
  RUNNING: { label: '실행 중', tone: 'info' },
  FAILED: { label: '실패', tone: 'destructive' },
}

const RUN_FAILURE: Record<RunFailure, string> = {
  WORKFLOW_ERROR: '워크플로우가 실패했습니다',
  TIMEOUT: '제한 시간 안에 끝나지 않았습니다',
  USAGE_LIMIT: '구독 사용 한도에 도달했습니다',
  NOT_SAVED: '결과를 저장하지 않았습니다',
}

/** 종류가 없는 실패(서버가 다시 시작되어 멈춘 실행)는 서버가 남긴 사유를 그대로 보인다 */
function runFailureReason(run: ReviewRun): string | null {
  return (run.failureCode && RUN_FAILURE[run.failureCode]) || run.failureReason
}

/** 실행 기록 표 상태 칸. 한도가 풀리는 시각을 알면 뒤에 붙인다 */
export function runFailureText(run: ReviewRun): string | null {
  if (run.status !== 'FAILED') return null
  const reason = runFailureReason(run)
  return run.resetsAt ? `${reason}, ${formatResetTime(run.resetsAt)} 풀림` : reason
}

/** 머리 아래 실패 알림. 실행이 실패했으면 "<실행 이름>: <사유>", 실행 밖에서 실패했으면 서버 사유 */
export function reviewFailureText(review: ReviewRound): string | null {
  if (review.status !== 'FAILED') return null
  const failed = [...review.runs].reverse().find((r) => r.status === 'FAILED' && r.failureCode)
  if (!failed) return review.failureReason
  const text = `${runLabel(failed)}: ${runFailureReason(failed)}`
  return failed.resetsAt ? `${text}. 한도가 풀리는 시각 ${formatResetTime(failed.resetsAt)}` : text
}

export function doneRunCount(review: ReviewRound): number {
  return review.runs.filter((r) => r.status === 'DONE').length
}

export function currentRun(review: ReviewRound): ReviewRun | null {
  return review.runs.find((r) => r.status === 'RUNNING') ?? null
}

export type StageStatus = '완료' | '진행 중' | '실패' | '대기' | '생략'

export const STAGE_TONE: Record<StageStatus, StateTone> = {
  완료: 'success',
  '진행 중': 'info',
  실패: 'destructive',
  대기: 'gray',
  생략: 'gray',
}

export const STAGE_NAMES = ['검토관 리뷰', '대조', '1차 심사', '토론', '다시 판정', '판정'] as const

const STAGE_OF_PHASE: Record<ReviewPhase, number> = {
  REVIEWING: 0,
  MATCHING: 1,
  JUDGING: 2,
  DEBATING: 3,
  REJUDGING: 4,
  ARBITRATING: 5,
}

const MATCH_STAGE = 1

export function stageOfRun(run: Pick<ReviewRun, 'role' | 'roundNo'>): number {
  if (run.role === 'REVIEWER_CLAUDE' || run.role === 'REVIEWER_GPT') return 0
  if (run.role === 'ARBITER') return 5
  return 1 + run.roundNo
}

/**
 * 여섯 단계의 상태 (T3-3 CR-212 진행 단계). 회차의 phase 는 마지막으로 들어간 단계라 그 앞은 지나간 단계다.
 * 지나간 단계 가운데 실행이 없는 것은 맡을 지적이 없어 부르지 않은 것이다. 대조는 실행 없이 서버가 한다
 */
export function stageStatuses(review: ReviewRound): StageStatus[] {
  const current = review.phase ? STAGE_OF_PHASE[review.phase] : 0
  const ran = new Set(review.runs.map(stageOfRun))
  const passed = (i: number): StageStatus => (ran.has(i) || i === MATCH_STAGE ? '완료' : '생략')
  return STAGE_NAMES.map((_, i) => {
    if (review.status === 'DONE') return i <= current ? passed(i) : '생략'
    if (i < current) return passed(i)
    if (i > current) return review.status === 'RUNNING' ? '대기' : '생략'
    return review.status === 'RUNNING' ? '진행 중' : '실패'
  })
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

/** 이어 할 수 없는 사유. 시작 조건이 안 맞아 막힌 것은 시작 단추 옆 사유 글과 같다 */
const RESUME_BLOCKER: Record<string, string> = {
  RESUME_NO_REVIEW: '전체 리뷰를 하지 않았습니다',
  RESUME_NOT_FAILED: '실패한 회차만 이어 할 수 있습니다',
  RESUME_LEGACY: '예전 리뷰 회차는 이어 할 수 없습니다. 전체 리뷰를 다시 시작하세요',
  RESUME_BODY_CHANGED: '리뷰를 시작한 뒤 절 본문이 바뀌어 이어 할 수 없습니다. 전체 리뷰를 다시 시작하세요',
}

export function resumeBlockerLabel(code: string | null | undefined): string | null {
  if (!code) return null
  return RESUME_BLOCKER[code] ?? startBlockerLabel(code)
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

/** BIZ-146: 판정관이 선택한 리뷰 지적이 고칠 것이다. 선택이 없으면(두 검토관 일치, 예전 회차) 들어 있는 지적 전부다 */
export function fixFindings(issue: ReviewIssue): ReviewFinding[] {
  const selected = issue.findings.filter((f) => f.selected)
  return selected.length > 0 ? selected : issue.findings
}

/** 반영 확인 창에 보일 다시 쓸 절. 한 절에 지적이 여럿이어도 한 번만 다시 쓴다 */
export function rewriteTargets(issues: ReviewIssue[]): RewriteTarget[] {
  const seen = new Map<string, RewriteTarget>()
  for (const f of issues.flatMap(fixFindings)) {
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

export function selectable(issue: ReviewIssue): boolean {
  return issue.status === 'OPEN' && !issue.stale
}

/** 처리한 지적 (CR-211). 처음에 접어 둔다 */
export const HANDLED_FINDING_STATUSES: readonly FindingStatus[] = ['APPLIED', 'DECLINED']

/** 지적 목록에 보일 지적 (CR-211, T3-3 탭 안 줄이기 3). 순서는 그대로 두고, 펼치지 않으면 처리한 지적을 뺀다 */
export function foldIssues(issues: ReviewIssue[], showHandled: boolean) {
  const applied = issues.filter((f) => f.status === 'APPLIED').length
  const declined = issues.filter((f) => f.status === 'DECLINED').length
  const rows = showHandled ? issues : issues.filter((f) => !HANDLED_FINDING_STATUSES.includes(f.status))
  return { rows, applied, declined }
}

/**
 * 문제 아님은 목록 끝에 접어 둔다 (T3-3 CR-212 문제 아님 접기). main 은 처리한 지적 접기를 따로 거친다.
 * 처리 전, 처리한 지적 수는 main 으로 세어 문제 아님을 세지 않는다
 */
export function foldNotValid(issues: ReviewIssue[], showNotValid: boolean) {
  const main = issues.filter((i) => i.verdict !== 'NOT_VALID')
  const notValid = issues.filter((i) => i.verdict === 'NOT_VALID')
  return { main, notValid: showNotValid ? notValid : [], notValidCount: notValid.length }
}

/** 심사하지 않는 지적은 두 검토관 일치와 예전 회차에서 옮긴 지적이다 (BIZ-165) */
export function isJudged(issue: ReviewIssue): boolean {
  return issue.kind !== 'AGREED' && issue.kind !== 'LEGACY'
}

export function judgmentOf(issue: ReviewIssue, judge: Judge, roundNo: number): Judgment | undefined {
  return issue.judgments.find((j) => j.judge === judge && j.roundNo === roundNo)
}

/** 1차 심사에서 넷이 모두 판정했고 판정이 같은가. 판정 없음이 하나라도 있으면 같지 않다 (BIZ-165) */
function unanimous(issue: ReviewIssue): boolean {
  const first = issue.judgments.filter((j) => j.roundNo === 1)
  return first.length === JUDGES.length && first.every((j) => j.verdict !== null && j.verdict === first[0].verdict)
}

export interface JudgeView {
  /** 심사 표에 보일 차수(1 ~ 3). 비면 표를 그리지 않는다 */
  rounds: number[]
  notes: string[]
}

/** 심사 내용의 차수와 안내 (T3-4 CR-212 심사 내용). 차수는 서버가 그 지적을 어느 차수까지 맡겼는지와 같은 규칙으로 정한다 */
export function judgeView(issue: ReviewIssue): JudgeView {
  if (!isJudged(issue)) {
    return { rounds: [], notes: ['두 검토관이 같은 곳을 같은 유형으로 지적해 심사 없이 문제 맞음으로 정했습니다'] }
  }
  const debated = !unanimous(issue)
  const rejudged = debated && issue.judgments.some((j) => j.roundNo === 2 && j.willChange === true)
  const rounds = rejudged ? [1, 2, 3] : debated ? [1, 2] : [1]
  const notes: string[] = []
  if (!debated) notes.push('1차 심사에서 넷의 판정이 같아 토론하지 않았습니다')
  else if (!rejudged) notes.push('토론에서 아무도 판정을 바꾸겠다고 하지 않아 다시 판정하지 않았습니다')
  if (issue.verdictSource === 'NO_CHANGE') notes.push('토론에서 의견이 바뀌지 않아 판정관 판정 없이 판단 필요로 정했습니다')
  if (issue.verdictSource === 'NOT_JUDGED') notes.push('판정관이 판정하지 않아 판단 필요로 정했습니다')
  return { rounds, notes }
}

/** 서버 시각은 시간대 없는 한국 시각이다. 시간대를 붙여 읽어야 브라우저 시간대와 상관없이 지금과의 차가 맞다 */
const SERVER_ZONE = 'Asia/Seoul'
const SERVER_OFFSET = '+09:00'

export function serverInstant(local: string | null | undefined): number | null {
  if (!local) return null
  const zoned = /([zZ]|[+-]\d{2}:?\d{2})$/.test(local) ? local : `${local.replace(/(\.\d{3})\d+/, '$1')}${SERVER_OFFSET}`
  const t = Date.parse(zoned)
  return Number.isNaN(t) ? null : t
}

export function formatServerTime(local: string | null | undefined): string {
  const t = serverInstant(local)
  return t === null ? '' : new Date(t).toLocaleTimeString('ko-KR', { timeZone: SERVER_ZONE })
}

const RESET_TIME_FORMAT = new Intl.DateTimeFormat('en-US', {
  timeZone: SERVER_ZONE, month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})

/** 한도가 풀리는 시각은 하루를 넘길 수 있어 월일을 붙인다(MM-DD HH:mm) */
export function formatResetTime(local: string | null | undefined): string {
  const t = serverInstant(local)
  if (t === null) return ''
  const part = Object.fromEntries(RESET_TIME_FORMAT.formatToParts(new Date(t)).map((p) => [p.type, p.value]))
  return `${part.month}-${part.day} ${part.hour}:${part.minute}`
}

export function formatDuration(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000))
  const h = Math.floor(total / 3600)
  const m = Math.floor((total % 3600) / 60)
  const s = total % 60
  if (h > 0) return `${h}시간 ${m}분`
  return m > 0 ? `${m}분 ${s}초` : `${s}초`
}

/** 실행 기록의 걸린 시간. 실행 중이면 지금까지 흐른 시간이다 */
export function runDuration(run: ReviewRun, now: number): string {
  const start = serverInstant(run.startedAt)
  if (start === null) return ''
  if (run.status === 'RUNNING') return `${formatDuration(now - start)} 경과`
  const end = serverInstant(run.finishedAt)
  return end === null ? '' : formatDuration(end - start)
}
