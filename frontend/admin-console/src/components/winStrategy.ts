// CR-171 수주 전략 응답 타입과 표시 이름 (BE WinStrategyDto 대응)

import type { BidDecision, BidQuestion, Json, Person } from './bidAnalysis'

export type WinStrategyStatus = 'RUNNING' | 'DONE' | 'FAILED'
export type EvaluationMethod = 'LPTA' | 'TRADEOFF' | 'UNKNOWN'
export type MethodChoice = 'LPTA' | 'TRADEOFF' | 'PROCEED_UNKNOWN'
export type ApproveBlocker = 'NOT_DONE' | 'DECISION_CHANGED' | 'METHOD_UNKNOWN' | 'CONDITION_OPEN' | 'ALREADY_APPROVED'

export interface WinStrategy {
  strategyId: string
  status: WinStrategyStatus
  startedAt: string | null
  finishedAt: string | null
  failureReason: string | null
  supplement: boolean
  instruction: string | null
  inputDecision: BidDecision | null
  inputDecidedAt: string | null
  goConditions: string[] | null
  evaluation: Json | null
  evaluationMethod: EvaluationMethod | null
  methodChoice: MethodChoice | null
  methodChoiceReason: string | null
  methodChosenBy: Person | null
  methodChosenAt: string | null
  effectiveMethod: EvaluationMethod | null
  strategy: Json | null
  questions: BidQuestion[] | null
  approvedBy: Person | null
  approvedAt: string | null
  approvalNote: string | null
  startedBy: Person | null
  /** 고객 확인 (CR-171 후속). 지금 회차의 입력 결정에 묶인 기록 */
  confirmations: ConditionConfirmation[] | null
  /** 그 가운데 지금 회차 시작 뒤에 기록해 아직 작성에 반영되지 않은 수 */
  unappliedConfirmations: number
}

/** 고객 확인 결과 (CR-221, BIZ-124) */
export type ConfirmationResult = 'MET' | 'NOT_MET'

export interface ConditionConfirmation {
  condition: string
  result: ConfirmationResult
  note: string
  confirmedBy: Person | null
  confirmedAt: string | null
}

export interface WinStrategyOverview {
  strategy: WinStrategy | null
  canStart: boolean
  startBlockers: string[]
  approvable: boolean
  approveBlockers: ApproveBlocker[]
}

export const STRATEGY_STATUS_LABEL: Record<WinStrategyStatus, string> = {
  RUNNING: '작성 중',
  DONE: '작성 완료',
  FAILED: '작성 실패',
}

export const METHOD_LABEL: Record<EvaluationMethod, string> = {
  LPTA: 'LPTA',
  TRADEOFF: 'Tradeoff',
  UNKNOWN: '미상',
}

export const METHOD_CHOICE_LABEL: Record<MethodChoice, string> = {
  LPTA: 'LPTA',
  TRADEOFF: 'Tradeoff',
  PROCEED_UNKNOWN: '미상인 채 진행',
}

/** 승인을 막는 사유 (T3-4). ALREADY_APPROVED 는 승인 버튼을 숨기므로 문구가 없다 */
export const APPROVE_BLOCKER_LABEL: Partial<Record<ApproveBlocker, string>> = {
  NOT_DONE: '작성이 완료되지 않았습니다',
  DECISION_CHANGED: '관리자 결정이 이 전략을 작성한 뒤 변경되었습니다. 다시 쓰기가 필요합니다',
  METHOD_UNKNOWN: '평가 방식을 선택하거나 미상인 채 진행을 표시하세요',
  CONDITION_OPEN: '해소되지 않은 조건이 있습니다',
}

export const RATING_LABEL: Record<string, string> = {
  PASS_FAIL: '적합 판정',
  COMPARATIVE: '비교 평가',
  PRICE: '가격',
  UNKNOWN: '미상',
}

// 스킬 03 STEP 1 표의 유형 이름
export const AUDIENCE_LABEL: Record<string, string> = {
  EB: 'Economic Buyer (EB)',
  TB: 'Technical Buyer (TB)',
  USER: 'User',
}

// 스킬 03 STEP 4-A 표의 축 방향
export const AXIS_ORDER = ['STRENGTH', 'WEAKNESS', 'GHOST', 'COMPETITOR_WEAKNESS'] as const
export const AXIS_LABEL: Record<string, string> = {
  STRENGTH: '자사 강점 강화',
  WEAKNESS: '자사 약점 극복',
  GHOST: '경쟁사 강점 약화 (Ghost)',
  COMPETITOR_WEAKNESS: '경쟁사 약점 부각',
}

// 스킬 03 STEP 4-B 표의 요소
export const DELIVERY_ORDER = ['METHOD', 'TEAM', 'PARTNER', 'SCHEDULE', 'QUALITY_RISK', 'EFFICIENCY'] as const
export const DELIVERY_LABEL: Record<string, string> = {
  METHOD: '수행 방법론·체계',
  TEAM: '팀 구성',
  PARTNER: '파트너링',
  SCHEDULE: '일정 전략',
  QUALITY_RISK: '품질·리스크 관리',
  EFFICIENCY: '투입 효율화',
}

// 스킬 03 STEP 4-A 의 포지션 판단
export const POSITION_LABEL: Record<string, string> = {
  LEADER: '1등 후보',
  CHALLENGER: '2등',
  DARK_HORSE: '다크호스',
}

// 스킬 03 STEP 6 의 여섯 점검. 순번이 서버 blueTeam.no 와 같다
export const BLUE_TEAM_CHECKS: Record<number, string> = {
  1: '모든 Hot Button에 대응 전략이 있는가',
  2: '4축이 HB별로 완전한가',
  3: 'Winning Theme이 Discriminator를 포괄하는가',
  4: '경쟁사 입장에서 우리 전략을 역공격해봤는가',
  5: '평가표의 고배점 항목이 전략에 누락되지 않았는가',
  6: '수행전략이 조건부 Go의 조건을 전부 해소했는가',
}

export const BLUE_TEAM_RESULT_LABEL: Record<string, string> = {
  PASS: '통과',
  FAIL: '미충족',
  NA: '이 평가 방식에서는 점검하지 않습니다',
}

export const STRATEGY_QUESTION_PART_LABEL: Record<string, string> = {
  EVALUATION: '평가 방식',
  STRATEGY: '수주 전략서',
}

export const INSTRUCTION_MAX = 2000
export const METHOD_REASON_MAX = 1000
export const APPROVAL_NOTE_MAX = 2000
export const CONFIRMATION_NOTE_MAX = 1000

export const unappliedConfirmationsMessage = (count: number) =>
  `고객 확인 ${count}건이 아직 반영되지 않았습니다. 다시 쓰기를 실행하세요`

export const CONFIRMATION_RESULTS: ConfirmationResult[] = ['MET', 'NOT_MET']

export const CONFIRMATION_RESULT_LABEL: Record<ConfirmationResult, string> = {
  MET: '충족',
  NOT_MET: '미충족',
}

export const CONFIRMATION_RESULT_TONE: Record<ConfirmationResult, 'success' | 'destructive'> = {
  MET: 'success',
  NOT_MET: 'destructive',
}

/** 고객 확인 창 설명. 미충족은 해소로 작성되지 않고 승인이 막힌다(T3-3 CR-221) */
export function confirmationDialogDescription(result: ConfirmationResult | null): string {
  return result === 'NOT_MET'
    ? '미충족으로 기록한 조건은 해소로 작성되지 않고 승인이 막힙니다. 다른 해소 방법이 있으면 다시 쓰기 지시에 적으세요'
    : '기록한 내용은 다음 회차 작성에 들어가고 충족으로 기록한 조건은 해소로 작성됩니다. 다시 쓰기를 실행해야 반영됩니다'
}

export function isTradeoff(method: EvaluationMethod | null | undefined): boolean {
  return method === 'TRADEOFF'
}
