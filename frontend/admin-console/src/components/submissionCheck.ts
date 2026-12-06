import type { StateTone } from '../utils/bidState'
import { docTypeLabel } from '../utils/documentType'
import type { Person } from './bidAnalysis'
import { CONFIRMATION_RESULT_LABEL } from './winStrategy'
import type { ConfirmationResult } from './winStrategy'

export type LineStatus =
  | 'MET'
  | 'NOT_MET'
  | 'UNVERIFIED'
  | 'NOT_CHECKED'
  | 'NOT_ANSWERED'
  | 'EQUIVALENCE_CHECK'
  | 'EQUIVALENT'
  | 'APPLICABILITY_UNCONFIRMED'
  | 'CLIENT_INPUT'

export type LineDisposition = 'NOT_ANSWERED' | 'EQUIVALENCE_CHECK' | 'EQUIVALENT' | 'APPLICABILITY_UNCONFIRMED'

export interface NoteView {
  disposition: string
  reason: string | null
  sourceRef: string | null
  decidedBy: string | null
  decidedAt: string | null
}

export interface SectionRow {
  documentId: string
  sectionId: string
  title: string
  verdict: 'PASS' | 'FAIL' | 'UNVERIFIED'
  inputChanged: boolean
}

export interface LineRow {
  reqId: string
  text: string | null
  translation: string | null
  fulfillmentParty: string | null
  status: LineStatus
  evidenceQuote: string | null
  reason: string | null
  note: NoteView | null
}

export interface ConditionRow {
  key: string
  text: string
  resolved: boolean
  note: NoteView | null
  confirmation: ConfirmationView | null
}

/** 승인된 수주 전략의 고객 확인 (CR-210, BIZ-109). 제출 검사에서는 지우지 않는다. 미충족은 해소가 아니다(CR-221) */
export interface ConfirmationView {
  result: ConfirmationResult
  note: string
  confirmedBy: string | null
  confirmedAt: string
}

export const confirmationLine = (c: ConfirmationView) =>
  `고객 확인(${CONFIRMATION_RESULT_LABEL[c.result]}): ${c.note}`

export const NOT_MET_UNRESOLVED_MESSAGE = '고객이 충족하지 못한다고 확인한 조건입니다. 해소 근거를 적어야 해소됩니다'

export type PriceStatus = 'NOT_READY' | 'NOT_APPLICABLE' | 'INCOMPLETE' | 'COMPLETE'

/** 수량 단위가 달인 가격 표 줄과 공고 계약 기간의 개월 수가 다른 줄 (CR-213, BIZ-168) */
export interface PeriodMismatch {
  clin: string
  period: string
  quantity: number
  unit: string
  periodStart: string
  periodEnd: string
  months: number
}

/** 하위 CLIN 을 거느린 머리 번호에 수량이 붙은 가격 표 줄 (CR-222, BIZ-171) */
export interface HeaderMismatch {
  clin: string
  period: string | null
  quantity: number
  unit: string | null
  subClins: string[]
}

export type SourceMismatchKind = 'MISSING' | 'EXTRA' | 'QUANTITY'

/** 공고 가격 표 원문 줄과 다른 가격 표 줄 (CR-222, BIZ-171) */
export interface SourceMismatch {
  kind: SourceMismatchKind
  clin: string
  period: string | null
  quantity: number | null
  unit: string | null
  sourceQuantity: number | null
  sourceUnit: string | null
  sourceRef: string | null
}

export interface PriceSummary {
  status: PriceStatus
  lineCount: number
  filledCount: number
  total: number | null
  periodMismatches: PeriodMismatch[]
  headerMismatches?: HeaderMismatch[]
  sourceMismatches?: SourceMismatch[]
}

export interface FinalCheckHit {
  code: string
  documentType: string | null
  sectionTitle: string | null
  quote: string | null
  cell: string | null
  /** FINAL_PAGE_LIMIT 일 때만. 센 쪽수와 문서 서식의 쪽수 제한 (CR-173 4회차) */
  pageCount?: number
  pageLimit?: number
}

export interface FinalCheckFile {
  /** CLIENT_DOCUMENTS 는 파일 하나가 아니라 입찰 건의 필수 서류 전체 줄이다 (CR-210 8차) */
  fileKind: 'DOCUMENT_PDF' | 'PRICE_XLSX' | 'CLIENT_DOCUMENTS'
  documentType: string | null
  fileName: string | null
  counts: Record<string, number>
  hits: FinalCheckHit[]
  failureReason: string | null
}

export interface FinalCheck {
  finalCheckId: string
  status: 'DONE' | 'FAILED'
  checkedBy: Person | null
  checkedAt: string | null
  stale: boolean
  failureReason: string | null
  files: FinalCheckFile[]
}

export interface ReviewNotice {
  done: boolean
  finishedAt: string | null
  open: number
  stale: number
}

export interface SubmissionCheck {
  submittable: boolean
  blockers: { code: string; count: number }[]
  sections: SectionRow[]
  lines: LineRow[]
  conditions: ConditionRow[]
  price: PriceSummary
  finalCheck: FinalCheck | null
  review: ReviewNotice | null
}

export interface PriceLine {
  clin: string
  description: string | null
  quantity: number | null
  unit: string | null
  sourceRef: string | null
  unitPrice: number | null
  amount: number | null
}

export interface PriceTable {
  status: PriceStatus
  editable: boolean
  periods: { period: string; lines: PriceLine[]; subtotal: number | null }[]
  total: number | null
}

export const LINE_STATUS: Record<LineStatus, { label: string; tone: StateTone }> = {
  MET: { label: '충족', tone: 'success' },
  NOT_MET: { label: '미충족', tone: 'destructive' },
  UNVERIFIED: { label: '검증 못 함', tone: 'warning' },
  NOT_CHECKED: { label: '확인 안 됨', tone: 'gray' },
  NOT_ANSWERED: { label: '답하지 않는 줄', tone: 'gray' },
  EQUIVALENCE_CHECK: { label: '동등 여부 확인', tone: 'warning' },
  EQUIVALENT: { label: '동등 인정', tone: 'success' },
  APPLICABILITY_UNCONFIRMED: { label: '적용 미확인', tone: 'warning' },
  CLIENT_INPUT: { label: '고객 작성 필요', tone: 'warning' },
}

export const LINE_DISPOSITIONS: LineDisposition[] = [
  'NOT_ANSWERED',
  'EQUIVALENCE_CHECK',
  'EQUIVALENT',
  'APPLICABILITY_UNCONFIRMED',
]

export const VERDICT: Record<SectionRow['verdict'], { label: string; tone: StateTone }> = {
  PASS: { label: '통과', tone: 'success' },
  FAIL: { label: '실패', tone: 'destructive' },
  UNVERIFIED: { label: '검증 못 함', tone: 'warning' },
}

export const PRICE_STATUS: Record<PriceStatus, { label: string; tone: StateTone }> = {
  NOT_READY: { label: '확인 안 됨', tone: 'gray' },
  NOT_APPLICABLE: { label: '가격 표 없음', tone: 'gray' },
  INCOMPLETE: { label: '미완료', tone: 'warning' },
  COMPLETE: { label: '완료', tone: 'success' },
}

const BLOCKER_LABEL: Record<string, string> = {
  NOT_READY: '공고 분석 전',
  SECTION_NOT_PASSED: '사실 검증을 지나지 못한 절',
  INPUT_CHANGED: '검증 뒤 입력이 바뀐 절',
  CONDITION_UNRESOLVED: '해소하지 않은 결정 조건',
  PRICE_INCOMPLETE: '단가가 없는 가격 표 줄',
  PRICE_PERIOD_MISMATCH: '계약 기간과 수량이 다른 가격 표 줄',
  PRICE_HEADER_QUANTITY: '수량이 붙은 머리 줄',
  PRICE_SOURCE_MISMATCH: '공고 가격 표와 다른 가격 표 줄',
  FINAL_PLACEHOLDER: '파일에 남은 자리표시',
  FINAL_MARKER: '파일에 남은 내부 표기',
  FINAL_EMPTY: '글이 없는 절이나 문서',
  FINAL_ATTACHMENT: '이어지지 않은 붙임',
  FINAL_UNATTACHED: '파일에 붙지 않은 필수 서류',
  FINAL_BEHIND: '절 본문과 다른 문서 버전',
  FINAL_FAILED: '만들지 못한 파일',
  FINAL_STALE: '최종 파일 검사를 다시 할 것',
  FINAL_PAGE_LIMIT: '쪽수 제한을 넘은 파일',
}

export function finalFileLabel(file: Pick<FinalCheckFile, 'fileKind' | 'documentType'>): string {
  if (file.fileKind === 'PRICE_XLSX') return '가격 표 엑셀'
  if (file.fileKind === 'CLIENT_DOCUMENTS') return '필수 서류'
  return `${file.documentType ? docTypeLabel(file.documentType) : '문서'} PDF`
}

export function finalHitPlace(hit: FinalCheckHit): string {
  if (hit.pageCount != null && hit.pageLimit != null) return `${hit.pageCount}쪽 / 제한 ${hit.pageLimit}쪽`
  if (hit.cell) return `${hit.cell} 칸`
  return hit.sectionTitle ?? ''
}

export function periodMismatchText(m: PeriodMismatch): string {
  return `${m.clin} (${m.period}): 수량 ${formatNumber(m.quantity)} ${m.unit}, 계약 기간 ${m.periodStart} ~ ${m.periodEnd} (${m.months}개월)`
}

function clinPlace(clin: string, period: string | null): string {
  return period ? `${clin} (${period})` : clin
}

function amount(quantity: number | null, unit: string | null): string {
  if (quantity == null) return '없음'
  return unit ? `${formatNumber(quantity)} ${unit}` : formatNumber(quantity)
}

export function headerMismatchText(m: HeaderMismatch): string {
  const subs = m.subClins.length > 0 ? `하위 줄 ${m.subClins.join(', ')} 가 있는 ` : ''
  return `${clinPlace(m.clin, m.period)}: 수량 ${amount(m.quantity, m.unit)}, ${subs}머리 줄`
}

export function sourceMismatchText(m: SourceMismatch): string {
  const ref = m.sourceRef ? `, ${m.sourceRef}` : ''
  if (m.kind === 'MISSING') {
    return `${m.clin}: 공고 가격 표에 있으나 가격 표에 없음 (${amount(m.sourceQuantity, m.sourceUnit)}${ref})`
  }
  if (m.kind === 'EXTRA') {
    return `${clinPlace(m.clin, m.period)}: 공고 가격 표에 없는 줄`
  }
  const where = m.sourceRef ? ` (${m.sourceRef})` : ''
  return `${clinPlace(m.clin, m.period)}: 수량 ${amount(m.quantity, m.unit)}, 공고 가격 표 ${amount(m.sourceQuantity, m.sourceUnit)}${where}`
}

const LINE_BLOCKER_PREFIX = 'LINE_'

export function blockerLabel(code: string): string {
  if (code.startsWith(LINE_BLOCKER_PREFIX)) {
    const status = LINE_STATUS[code.slice(LINE_BLOCKER_PREFIX.length) as LineStatus]
    if (status) return `요구 줄: ${status.label}`
  }
  return BLOCKER_LABEL[code] ?? code
}

const LINE_REASON: Record<string, string> = {
  SECTION_FAILED: '이 줄을 답한 절의 사실 검증이 실패했습니다',
  SECTION_UNVERIFIED: '이 줄을 답한 절을 검증하지 못했습니다',
  INPUT_CHANGED: '검증 뒤 입력이 바뀌었습니다',
  EVIDENCE_NONE: '붙일 증빙 서류가 없습니다',
  CLIENT_FIELDS_OPEN: '이 줄을 답한 정부 양식에 고객이 입력할 항목이 남아 있습니다',
}

export function lineReason(reason: string | null): string | null {
  if (!reason) return null
  return LINE_REASON[reason] ?? reason
}

export function formatNumber(value: number | null | undefined): string {
  if (value === null || value === undefined) return '-'
  const [whole, fraction] = String(value).split('.')
  const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return fraction ? `${grouped}.${fraction}` : grouped
}

/** 처리한 줄 (CR-211). 상태 거르기가 전체 상태이면 처음에 접어 둔다 */
export const HANDLED_LINE_STATUSES: readonly LineStatus[] = ['MET', 'EQUIVALENT', 'NOT_ANSWERED']

export const LINE_PAGE_SIZE = 20

/**
 * 요구 줄 표에 보일 줄 (CR-211, T3-3 탭 안 줄이기 1). filter 가 null 이면 전체 상태다.
 * 전체 상태에서 펼치지 않으면 처리한 줄을 빼고, handled 는 그때 뺀 줄 수다. 상태 하나를 선택하면 그 상태 줄을 모두 보인다
 */
export function foldLines(lines: LineRow[], filter: LineStatus | null, showHandled: boolean) {
  if (filter !== null) return { rows: lines.filter((l) => l.status === filter), handled: 0 }
  const handled = lines.filter((l) => HANDLED_LINE_STATUSES.includes(l.status)).length
  if (showHandled) return { rows: lines, handled }
  return { rows: lines.filter((l) => !HANDLED_LINE_STATUSES.includes(l.status)), handled }
}

/** page 는 0 부터 센다. 줄이 줄어 쪽 수보다 크면 마지막 쪽으로 맞춘다 */
export function pageOf<T>(rows: T[], page: number, size = LINE_PAGE_SIZE) {
  const totalPages = Math.max(1, Math.ceil(rows.length / size))
  const at = Math.min(Math.max(page, 0), totalPages - 1)
  return { rows: rows.slice(at * size, (at + 1) * size), page: at, totalPages }
}
