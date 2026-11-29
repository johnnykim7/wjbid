import { describe, expect, it } from 'vitest'
import { initialTab, stepViews, readingResult, type AreaReports, type StepResult } from './bidSteps'
import type { ReadingItem } from './documentReading'

const done = (text: string): StepResult => ({ done: true, error: false, text })
const open = (text: string): StepResult => ({ done: false, error: false, text })
const fail = (text: string): StepResult => ({ done: false, error: true, text })
const shown = (result: StepResult | null) => ({ shown: true, result })

const view = (reports: AreaReports) => stepViews(reports).map((v) => [v.status, v.text])

const FIRST_FOUR: AreaReports = {
  reading: shown(done('읽음 5건')),
  analysis: shown(done('Go')),
  strategy: shown(done('승인')),
  planning: shown(done('확정')),
}

const item = (status: ReadingItem['status']): ReadingItem => ({
  readingId: null,
  fileName: 'a.pdf',
  origin: 'BID_DOCUMENT',
  documentId: 'd',
  category: null,
  fulfills: [],
  status,
  readAs: null,
  factCount: 0,
  visionUsed: false,
  failureReason: null,
  readAt: null,
})

describe('TC-STEP-001 읽기 전이면 첫 단계가 지금', () => {
  it('1 지금 "분석 단계 전", 2~6 아직, 상태 글 없음', () => {
    const reading = readingResult({ readingStarted: false, inProgress: false, items: [] })
    expect(view({ reading: shown(reading) })).toEqual([
      ['current', '분석 단계 전'],
      ['pending', ''],
      ['pending', ''],
      ['pending', ''],
      ['pending', ''],
      ['pending', ''],
    ])
  })
})

describe('TC-STEP-002 분석은 끝났고 결정이 없으면 결정 대기', () => {
  it('1 완료 "읽음 5건", 2 지금 "결정 대기", 3~6 아직', () => {
    const v = view({ reading: shown(done('읽음 5건')), analysis: shown(open('결정 대기')) })
    expect(v.slice(0, 2)).toEqual([
      ['done', '읽음 5건'],
      ['current', '결정 대기'],
    ])
    expect(v.slice(2).every(([s]) => s === 'pending')).toBe(true)
  })
})

describe('TC-STEP-003 No-Go 는 오류', () => {
  it('2 오류 "No-Go", 3~6 아직', () => {
    const v = view({ reading: shown(done('읽음 5건')), analysis: shown(fail('No-Go')), strategy: shown(open('작성 전')) })
    expect(v[1]).toEqual(['error', 'No-Go'])
    expect(v.slice(2)).toEqual([['pending', ''], ['pending', ''], ['pending', ''], ['pending', '']])
  })
})

describe('TC-STEP-004 문서 작성 중으로 돌아간 건은 뒤 단계를 아직으로', () => {
  it('4 지금 "확정 대기", 앞 회차 리뷰 결과가 남아 있어도 5, 6 아직', () => {
    const v = view({
      ...FIRST_FOUR,
      planning: shown(open('확정 대기')),
      review: shown(done('처리 전 지적 없음')),
      submission: shown(open('제출 불가')),
    })
    expect(v.slice(3)).toEqual([
      ['current', '확정 대기'],
      ['pending', ''],
      ['pending', ''],
    ])
  })
})

describe('TC-STEP-005 처리 전 지적이 있으면 리뷰가 지금', () => {
  it('5 지금 "처리 전 지적 2건", 6 아직', () => {
    const v = view({ ...FIRST_FOUR, review: shown(open('처리 전 지적 2건')), submission: shown(open('제출 불가')) })
    expect(v.slice(4)).toEqual([
      ['current', '처리 전 지적 2건'],
      ['pending', ''],
    ])
  })
})

describe('TC-STEP-006 여섯 모두 완료', () => {
  it('모두 완료이고 6 은 "제출 가능"', () => {
    const v = view({ ...FIRST_FOUR, review: shown(done('처리 전 지적 없음')), submission: shown(done('제출 가능')) })
    expect(v.every(([s]) => s === 'done')).toBe(true)
    expect(v[5]).toEqual(['done', '제출 가능'])
  })
})

describe('TC-STEP-007 읽지 못한 서류가 있어도 읽기는 완료', () => {
  it('1 완료 "읽음 3건, 읽지 못함 2건"', () => {
    const items = [item('DONE'), item('DONE'), item('DONE'), item('FAILED'), item('UNSUPPORTED')]
    const reading = readingResult({ readingStarted: true, inProgress: false, items })
    expect(reading).toEqual(done('읽음 3건, 읽지 못함 2건'))
    expect(view({ reading: shown(reading) })[0]).toEqual(['done', '읽음 3건, 읽지 못함 2건'])
  })
})

describe('TC-STEP-008 결과가 없거나 부르기에 실패한 단계는 아직', () => {
  it('수주 전략은 알리지 않았고 기획은 실패: 두 단계 아직, 상태 글 없음', () => {
    const v = view({ reading: shown(done('읽음 5건')), analysis: shown(done('Go')), planning: shown(null) })
    expect(v[2]).toEqual(['pending', ''])
    expect(v[3]).toEqual(['pending', ''])
  })
})

describe('TC-STEP-009 처음 여는 탭', () => {
  const reports: AreaReports = { reading: shown(done('읽음 5건')), analysis: shown(open('결정 대기')) }

  it('주소 tab 이 analysis 면 analysis', () => {
    expect(initialTab('analysis', {})).toBe('analysis')
  })

  it('모르는 값이나 없으면 지금 단계 탭', () => {
    expect(initialTab('unknown', reports)).toBe('analysis')
    expect(initialTab(null, reports)).toBe('analysis')
  })

  it('지금 단계 영역이 아직 알리지 않았으면 정하지 않는다', () => {
    expect(initialTab(null, { reading: shown(done('읽음 5건')) })).toBeUndefined()
  })

  it('여섯 모두 완료면 info', () => {
    const all: AreaReports = { ...FIRST_FOUR, review: shown(done('처리 전 지적 없음')), submission: shown(done('제출 가능')) }
    expect(initialTab(null, all)).toBe('info')
  })
})
