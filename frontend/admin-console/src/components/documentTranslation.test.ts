import { describe, expect, it } from 'vitest'
import { describeTranslation, TRANSLATION_TEXT } from './documentTranslation'
import type { DocumentTranslation, DocumentTranslationView } from './documentTranslation'

const doc = (marker: string) => ({ type: 'doc', content: [{ type: 'paragraph', content: [{ type: 'text', text: marker }] }] })

const row = (versionNo: number, patch: Partial<DocumentTranslation>): DocumentTranslation => ({
  versionNo,
  status: 'DONE',
  chunkDone: 4,
  chunkTotal: 4,
  failureReason: null,
  contentJson: null,
  startedAt: '2026-12-04T09:00:00+09:00',
  finishedAt: null,
  ...patch,
})

const view = (current: DocumentTranslation | null, previous: DocumentTranslation | null): DocumentTranslationView => ({
  versionNo: 3,
  current,
  previous,
})

describe('TC-DOC-723 한글탭_상태별표시', () => {
  it('번역 없음은 빈 안내와 한글 번역 만들기', () => {
    const shown = describeTranslation(view(null, null))
    expect(shown.action).toBe('start')
    expect(shown.placeholder).toBe('아직 한글 번역이 없습니다.')
    expect(shown.content).toBeNull()
    expect(shown.notes).toEqual([])
  })

  it('번역 중은 진행 n/m 과 기다림 안내', () => {
    const shown = describeTranslation(view(row(3, { status: 'RUNNING', chunkDone: 2, chunkTotal: 5 }), null))
    expect(shown.action).toBeNull()
    expect(shown.notes).toEqual([{ tone: 'info', text: '번역 중입니다 (2/5)' }])
    expect(shown.placeholder).toBe('번역이 끝나면 여기에 문서 전체가 한글로 보입니다.')
  })

  it('번역 끝은 본문만', () => {
    const shown = describeTranslation(view(row(3, { contentJson: doc('v3') }), null))
    expect(shown.action).toBeNull()
    expect(shown.notes).toEqual([])
    expect(shown.content).toEqual(doc('v3'))
  })

  it('번역 실패는 사유와 다시 번역', () => {
    const shown = describeTranslation(view(row(3, { status: 'FAILED', failureReason: '조각 2/5 번역이 시한을 초과했습니다.' }), null))
    expect(shown.action).toBe('retry')
    expect(shown.notes).toEqual([{ tone: 'destructive', text: '번역하지 못했습니다. 조각 2/5 번역이 시한을 초과했습니다.' }])
    expect(shown.placeholder).toBe(TRANSLATION_TEXT.empty)
  })

  it('예전 버전 번역은 예전 영문 안내와 다시 번역과 앞 판 본문', () => {
    const shown = describeTranslation(view(null, row(2, { contentJson: doc('v2') })))
    expect(shown.action).toBe('retry')
    expect(shown.notes).toEqual([{ tone: 'warning', text: '예전 영문(v2) 기준 번역입니다. 지금 보는 영문은 v3 입니다.' }])
    expect(shown.content).toEqual(doc('v2'))
  })

  it('번역 중에도 예전 버전 번역 본문은 그대로', () => {
    const shown = describeTranslation(view(row(3, { status: 'RUNNING', chunkDone: 0, chunkTotal: 4 }), row(2, { contentJson: doc('v2') })))
    expect(shown.action).toBeNull()
    expect(shown.notes.map((n) => n.tone)).toEqual(['info', 'warning'])
    expect(shown.content).toEqual(doc('v2'))
  })
})
