// CR-172 목차와 절 기획 응답 타입과 표시 이름 (BE ProposalPlanningDto 대응)

import type { Json, Person } from './bidAnalysis'
import { docTypeLabel } from '../utils/documentType'

export type PlanningStatus = 'RUNNING' | 'WAITING' | 'CONFIRMED' | 'FAILED'
export type RerunBlocker = 'NOT_GENERATING' | 'RUNNING' | 'CONFIRMED' | 'NOTICE_NOT_READY'
export type ConfirmBlockerReason =
  | 'NOT_GENERATING'
  | 'NOT_WAITING'
  | 'DOCUMENT_EMPTY'
  | 'REQ_UNASSIGNED'
  | 'HOT_BUTTON_UNASSIGNED'
  | 'OUTLINE_MISSING'
  | 'PLAN_MISSING'
  | 'NOTICE_NOT_READY'

export interface Planning {
  planningId: string
  status: PlanningStatus
  instruction: string | null
  startedBy: Person | null
  startedAt: string | null
  finishedAt: string | null
  failureReason: string | null
  confirmedBy: Person | null
  confirmedAt: string | null
  confirmNote: string | null
}

export interface PlanningSection {
  sectionId: string
  subfactorLabel: string | null
  title: string | null
  requirementRefs: string[] | null
  outline: Json | null
  plan: Json | null
  plannedAt: string | null
}

export interface PlanningChapter {
  chapterId: string
  factorLabel: string | null
  factorTitle: string | null
  sections: PlanningSection[]
}

export interface PlanningDocument {
  /** 아직 문서를 만들지 않았으면 비어 있다 */
  documentId: string | null
  documentType: string
  evaluated: boolean
  chapters: PlanningChapter[]
}

export interface ConfirmBlocker {
  reason: ConfirmBlockerReason
  /** 문서에 걸린 사유만 있다 */
  documentType: string | null
  /** REQ ID, Hot Button id, 절 제목 */
  targets: string[] | null
}

export interface PlanningOverview {
  planning: Planning | null
  documents: PlanningDocument[]
  confirmable: boolean
  confirmBlockers: ConfirmBlocker[]
  canRerun: boolean
  rerunBlockers: RerunBlocker[]
}

export const PLANNING_STATUS_LABEL: Record<PlanningStatus, string> = {
  RUNNING: '기획 중',
  WAITING: '확정 대기',
  CONFIRMED: '확정',
  FAILED: '기획 실패',
}

/** 다시 기획과 목차 확정을 함께 막는 사유 (CR-210, BIZ-162) */
export const NOTICE_NOT_READY_TEXT = '공고 분석이 끝나야 기획하고 확정할 수 있습니다'

/** 목차 확정을 막는 사유 (T3-4). {문서} 자리에 문서 종류 이름이 들어간다 */
const CONFIRM_BLOCKER_TEXT: Record<ConfirmBlockerReason, string> = {
  NOT_GENERATING: '문서 작성 중인 건만 확정할 수 있습니다',
  NOT_WAITING: '기획이 끝나야 확정할 수 있습니다',
  DOCUMENT_EMPTY: '{문서} 에 장과 절이 없습니다',
  REQ_UNASSIGNED: '{문서} 에 어느 절에도 걸리지 않은 요구 항목이 있습니다',
  HOT_BUTTON_UNASSIGNED: '어느 절에도 배정되지 않은 Hot Button 이 있습니다',
  OUTLINE_MISSING: '{문서} 에 목차 전략표가 없는 절이 있습니다',
  PLAN_MISSING: '{문서} 에 섹션 기획서가 없는 절이 있습니다',
  NOTICE_NOT_READY: NOTICE_NOT_READY_TEXT,
}

export function confirmBlockerText(blocker: ConfirmBlocker): string {
  const text = CONFIRM_BLOCKER_TEXT[blocker.reason] ?? blocker.reason
  return text.replace('{문서}', blocker.documentType ? docTypeLabel(blocker.documentType) : '문서')
}

// 스킬 05 충실도 체크리스트의 답의 형태 (CR-172 용어, 사용자 승인 11/10)
export const ANSWER_FORM_LABEL: Record<string, string> = {
  NARRATIVE: '서술',
  EVIDENCE: '증빙',
  FORM: '양식',
  PRICE: '가격',
  NOT_ANSWERED: '답하지 않음',
}

// 스킬 05 그래픽 기획의 유형
export const GRAPHIC_LABEL: Record<string, string> = {
  AS_IS_TO_BE: 'As-is To-be',
  VERSUS: 'VS',
  PROCESS: '프로세스',
  TIMELINE: '시계열',
  STRUCTURE: '구조도',
  PARALLEL: '병렬',
  NONE: '없음',
}

export const INSTRUCTION_MAX = 2000
export const NOTE_MAX = 1000

/** 목차 전략표의 배분 페이지. 없거나 숫자가 아니면 0 */
export function pagesOf(section: PlanningSection): number {
  const pages = section.outline?.pages
  return typeof pages === 'number' && Number.isFinite(pages) ? pages : 0
}

export function sectionsOf(document: PlanningDocument): PlanningSection[] {
  return document.chapters.flatMap((c) => c.sections)
}

export function pageTotal(document: PlanningDocument): number {
  return sectionsOf(document).reduce((sum, s) => sum + pagesOf(s), 0)
}

/** 붙일 쪽 (CR-173 2회차). 한 쪽이면 n쪽, 여러 쪽이면 n~m쪽 */
export function pageRange(from: unknown, to: unknown): string {
  const a = from === null || from === undefined ? '' : String(from)
  const b = to === null || to === undefined ? '' : String(to)
  return !b || a === b ? `${a}쪽` : `${a}~${b}쪽`
}
