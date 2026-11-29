// CR-211 관리자 입찰 상세의 단계 표시와 탭. 판정 기준은 T3-3 입찰 상세 관리의 CR-211 단계 판정 표다
import { useEffect, useRef } from 'react'
import { allowsGeneration, DECISION_LABEL, type BidAnalysisOverview } from './bidAnalysis'
import type { ReadingOverview } from './documentReading'
import { PLANNING_STATUS_LABEL, type PlanningOverview } from './proposalPlanning'
import type { ReviewOverview } from './proposalReview'
import type { SubmissionCheck } from './submissionCheck'
import type { WinStrategyOverview } from './winStrategy'

export const STEP_KEYS = ['reading', 'analysis', 'strategy', 'planning', 'review', 'submission'] as const
export type StepKey = (typeof STEP_KEYS)[number]

export const TAB_KEYS = ['info', ...STEP_KEYS, 'all'] as const
export type TabKey = (typeof TAB_KEYS)[number]

/** 단계 이름은 영역 제목 그대로다 (사용자 11/29 17:06) */
export const STEP_TITLE: Record<StepKey, string> = {
  reading: '고객 서류 읽기',
  analysis: '입찰 분석',
  strategy: '수주 전략',
  planning: '목차와 절 기획',
  review: '전체 리뷰',
  submission: '제출 검사',
}

export function tabTitle(key: TabKey): string {
  if (key === 'info') return '기본 정보'
  if (key === 'all') return '한 장 보기'
  return `${STEP_KEYS.indexOf(key) + 1} ${STEP_TITLE[key]}`
}

export const NOT_STARTED_TEXT = '아직 시작하지 않은 단계입니다'

export interface StepResult {
  done: boolean
  error: boolean
  text: string
}

/** 영역이 상세 화면에 알리는 것. result 가 null 이면 부르기에 실패했다 */
export interface AreaReport {
  shown: boolean
  result: StepResult | null
}

/** 영역이 아직 알리지 않은 단계는 키가 없다 */
export type AreaReports = Partial<Record<StepKey, AreaReport>>

export type StepStatus = 'done' | 'current' | 'pending' | 'error'

export interface StepView {
  key: StepKey
  status: StepStatus
  text: string
}

const result = (done: boolean, error: boolean, text: string): StepResult => ({ done, error, text })

const NOT_READ: ReadonlyArray<string | null> = ['FAILED', 'UNSUPPORTED']

// 읽지 못한 서류는 문서 작성 중 전환을 막지 않아(BIZ-087) 오류로 보지 않는다
export function readingResult(o: ReadingOverview): StepResult {
  if (!o.readingStarted) return result(false, false, '분석 단계 전')
  if (o.inProgress) return result(false, false, '읽는 중')
  if (o.items.length === 0) return result(true, false, '읽을 서류 없음')
  const read = o.items.filter((i) => i.status === 'DONE').length
  const notRead = o.items.filter((i) => NOT_READ.includes(i.status)).length
  return result(true, false, notRead > 0 ? `읽음 ${read}건, 읽지 못함 ${notRead}건` : `읽음 ${read}건`)
}

// 완료는 문서 작성 중 전환 막기(BIZ-092)와 같은 값이다
export function analysisResult(o: BidAnalysisOverview): StepResult {
  const a = o.analysis
  if (!a) return result(false, false, '분석 전')
  if (a.adminDecision && allowsGeneration(a.adminDecision)) return result(true, false, DECISION_LABEL[a.adminDecision])
  if (a.status === 'RUNNING') return result(false, false, '분석 중')
  if (a.status === 'FAILED') return result(false, true, '분석 실패')
  if (a.adminDecision === 'NO_GO') return result(false, true, DECISION_LABEL.NO_GO)
  return result(false, false, '결정 대기')
}

// 완료는 문서 작성 중 전환 막기(BIZ-120)와 같은 값이다
export function strategyResult(o: WinStrategyOverview): StepResult {
  const s = o.strategy
  if (!s) return result(false, false, '작성 전')
  if (s.approvedAt !== null) return result(true, false, '승인')
  if (s.status === 'RUNNING') return result(false, false, '작성 중')
  if (s.status === 'FAILED') return result(false, true, '작성 실패')
  return result(false, false, '승인 대기')
}

export function planningResult(o: PlanningOverview): StepResult {
  const p = o.planning
  if (!p) return result(false, false, '기획 전')
  return result(p.status === 'CONFIRMED', p.status === 'FAILED', PLANNING_STATUS_LABEL[p.status])
}

export function reviewResult(o: ReviewOverview): StepResult {
  const r = o.review
  if (!r) return result(false, false, '리뷰 전')
  if (r.status === 'RUNNING') return result(false, false, '리뷰 중')
  if (r.status === 'FAILED') return result(false, true, '리뷰 실패')
  const open = o.summary.open
  return open > 0 ? result(false, false, `처리 전 지적 ${open}건`) : result(true, false, '처리 전 지적 없음')
}

export function submissionResult(o: SubmissionCheck): StepResult {
  return o.submittable ? result(true, false, '제출 가능') : result(false, false, '제출 불가')
}

const isDone = (reports: AreaReports, key: StepKey) => reports[key]?.result?.done === true

/** 완료가 아닌 첫 단계. 여섯이 모두 완료면 null */
export function currentStep(reports: AreaReports): StepKey | null {
  return STEP_KEYS.find((k) => !isDone(reports, k)) ?? null
}

/**
 * 지금 = 완료가 아닌 첫 단계. 그 앞은 완료, 그 뒤는 앞 회차 결과가 남아 있어도 아직이다.
 * 결과를 아직 알리지 않았거나 부르기에 실패한 단계는 아직이고 상태 글이 없다.
 */
export function stepViews(reports: AreaReports): StepView[] {
  const current = currentStep(reports)
  const at = current === null ? STEP_KEYS.length : STEP_KEYS.indexOf(current)
  return STEP_KEYS.map((key, i): StepView => {
    const r = reports[key]?.result ?? null
    if (i < at) return { key, status: 'done', text: r?.text ?? '' }
    if (i > at || !r) return { key, status: 'pending', text: '' }
    return { key, status: r.error ? 'error' : 'current', text: r.text }
  })
}

export function isTabKey(value: string | null): value is TabKey {
  return value !== null && (TAB_KEYS as readonly string[]).includes(value)
}

/**
 * 처음 여는 탭. 주소의 tab 이 아는 값이면 그 탭, 아니면 지금 단계 탭, 여섯이 모두 완료면 기본 정보.
 * 지금 단계 영역이 아직 알리지 않았으면 정하지 않는다(undefined)
 */
export function initialTab(param: string | null, reports: AreaReports): TabKey | undefined {
  if (isTabKey(param)) return param
  const current = currentStep(reports)
  if (current === null) return 'info'
  return reports[current] === undefined ? undefined : current
}

/** 영역이 보이는지와 받은 결과를 상세 화면에 알린다. report 가 undefined 면 아직 부르는 중이라 알리지 않는다 */
export function useAreaReport(onReport: ((report: AreaReport) => void) | undefined, report: AreaReport | undefined) {
  // 영역이 알릴 함수를 바꿔 넘겨도 알리기를 다시 하지 않도록 최근 함수만 잡아 둔다. 아래 알리기보다 먼저 돈다
  const notify = useRef(onReport)
  useEffect(() => {
    notify.current = onReport
  })
  const shown = report?.shown
  const failed = report !== undefined && report.result === null
  const done = report?.result?.done ?? false
  const error = report?.result?.error ?? false
  const text = report?.result?.text ?? ''
  useEffect(() => {
    if (shown === undefined) return
    notify.current?.({ shown, result: failed ? null : { done, error, text } })
  }, [shown, failed, done, error, text])
}
