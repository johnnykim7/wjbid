import { describe, expect, it } from 'vitest'
import { foldLines, pageOf, type LineRow, type LineStatus } from './submissionCheck'
import { foldIssues, foldNotValid, type FindingStatus, type ReviewIssue, type Verdict } from './proposalReview'

const line = (reqId: string, status: LineStatus): LineRow => ({
  reqId,
  text: null,
  translation: null,
  fulfillmentParty: null,
  status,
  evidenceQuote: null,
  reason: null,
  note: null,
})

const SIX = [
  line('R1', 'MET'),
  line('R2', 'NOT_MET'),
  line('R3', 'EQUIVALENT'),
  line('R4', 'UNVERIFIED'),
  line('R5', 'NOT_ANSWERED'),
  line('R6', 'CLIENT_INPUT'),
]

const ids = (rows: { reqId: string }[]) => rows.map((r) => r.reqId)

describe('TC-FOLD-001 요구 줄 전체 상태는 처리한 줄을 접는다', () => {
  it('충족, 동등 인정, 답하지 않는 줄을 빼고 원래 순서를 지킨다', () => {
    const { rows, handled } = foldLines(SIX, null, false)
    expect(ids(rows)).toEqual(['R2', 'R4', 'R6'])
    expect(handled).toBe(3)
  })
})

describe('TC-FOLD-002 처리한 줄도 보기', () => {
  it('여섯 줄 모두 원래 순서대로', () => {
    const { rows, handled } = foldLines(SIX, null, true)
    expect(ids(rows)).toEqual(['R1', 'R2', 'R3', 'R4', 'R5', 'R6'])
    expect(handled).toBe(3)
  })
})

describe('TC-FOLD-003 상태 하나를 선택하면 그 상태 줄을 모두 보인다', () => {
  it('충족을 선택하면 접혀 있어도 충족 줄이 보이고 펼치기 단추가 없다', () => {
    const { rows, handled } = foldLines(SIX, 'MET', false)
    expect(ids(rows)).toEqual(['R1'])
    expect(handled).toBe(0)
  })
})

describe('TC-FOLD-004 20줄씩 쪽을 나눈다', () => {
  const many = Array.from({ length: 45 }, (_, i) => line(`R${i + 1}`, 'NOT_MET'))

  it('45줄은 3쪽이고 첫 쪽은 1~20번째 줄', () => {
    const p = pageOf(many, 0)
    expect(p.totalPages).toBe(3)
    expect(ids(p.rows)).toEqual(ids(many.slice(0, 20)))
  })

  it('마지막 쪽은 41~45번째 5줄', () => {
    const p = pageOf(many, 2)
    expect(p.page).toBe(2)
    expect(ids(p.rows)).toEqual(['R41', 'R42', 'R43', 'R44', 'R45'])
  })

  it('쪽 수보다 큰 쪽은 마지막 쪽으로 맞춘다', () => {
    const p = pageOf(many, 5)
    expect(p.page).toBe(2)
    expect(p.rows).toHaveLength(5)
  })

  it('0줄이면 1쪽, 쪽 0', () => {
    const p = pageOf([], 3)
    expect(p).toEqual({ rows: [], page: 0, totalPages: 1 })
  })
})

const issue = (issueId: string, status: FindingStatus, verdict: Verdict | null = 'VALID'): ReviewIssue => ({
  issueId,
  rank: 0,
  kind: 'ONE_SIDE',
  verdict,
  verdictSource: 'ARBITER',
  foundBy: 'CLAUDE',
  type: 'CONSISTENCY',
  critical: false,
  status,
  stale: false,
  declineReason: null,
  decidedBy: null,
  decidedAt: null,
  arbiterReason: null,
  criteria: [],
  findings: [],
  judgments: [],
})

describe('TC-FOLD-005 전체 리뷰는 처리한 지적을 접는다', () => {
  const five = [
    issue('F1', 'OPEN'),
    issue('F2', 'APPLIED'),
    issue('F3', 'OPEN'),
    issue('F4', 'DECLINED'),
    issue('F5', 'APPLIED'),
  ]
  const ids = (rows: ReviewIssue[]) => rows.map((i) => i.issueId)

  it('펼치지 않으면 처리 전 지적만, 반영 2 와 받지 않음 1 을 센다', () => {
    const { rows, applied, declined } = foldIssues(five, false)
    expect(ids(rows)).toEqual(['F1', 'F3'])
    expect(applied).toBe(2)
    expect(declined).toBe(1)
  })

  it('펼치면 다섯 건 모두 원래 순서대로', () => {
    expect(ids(foldIssues(five, true).rows)).toEqual(['F1', 'F2', 'F3', 'F4', 'F5'])
  })
})

describe('TC-FOLD-006 전체 리뷰는 문제 아님을 목록 끝에 접는다', () => {
  const four = [
    issue('I1', 'OPEN', 'VALID'),
    issue('I2', 'OPEN', 'NOT_VALID'),
    issue('I3', 'OPEN', 'NEEDS_DECISION'),
    issue('I4', 'OPEN', 'NOT_VALID'),
  ]
  const ids = (rows: ReviewIssue[]) => rows.map((i) => i.issueId)

  it('펼치지 않으면 문제 맞음과 판단 필요만 보이고 문제 아님 2 건을 센다', () => {
    const { main, notValid, notValidCount } = foldNotValid(four, false)
    expect(ids(main)).toEqual(['I1', 'I3'])
    expect(notValid).toEqual([])
    expect(notValidCount).toBe(2)
  })

  it('펼치면 문제 아님 2 건이 끝에 붙어 넷 모두 보인다', () => {
    const { main, notValid } = foldNotValid(four, true)
    expect([...ids(main), ...ids(notValid)]).toEqual(['I1', 'I3', 'I2', 'I4'])
  })
})
