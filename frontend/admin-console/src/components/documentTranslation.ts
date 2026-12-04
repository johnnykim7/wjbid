// CR-215 문서 한글 번역(관리자 검토용, BIZ-169). 서버 조회 응답을 「한글」 탭에 보일 것으로 바꾼다

export type TranslationStatus = 'RUNNING' | 'DONE' | 'FAILED'

export interface DocumentTranslation {
  versionNo: number
  status: TranslationStatus
  chunkDone: number
  chunkTotal: number
  failureReason: string | null
  contentJson: Record<string, unknown> | null
  startedAt: string
  finishedAt: string | null
}

export interface DocumentTranslationView {
  versionNo: number
  current: DocumentTranslation | null
  previous: DocumentTranslation | null
}

export interface TranslationNote {
  tone: 'info' | 'destructive' | 'warning'
  text: string
}

export interface TranslationDisplay {
  action: 'start' | 'retry' | null
  notes: TranslationNote[]
  content: Record<string, unknown> | null
  placeholder: string | null
}

export const TRANSLATION_TEXT = {
  head: (versionNo: number) => `v${versionNo} 한글 번역`,
  guide: '저장한 버전을 번역합니다. 고치는 것은 「영문」 탭입니다.',
  empty: '아직 한글 번역이 없습니다.',
  waiting: '번역이 끝나면 여기에 문서 전체가 한글로 보입니다.',
  running: (done: number, total: number) => `번역 중입니다 (${done}/${total})`,
  failed: (reason: string | null) => `번역하지 못했습니다. ${reason ?? ''}`.trim(),
  previous: (previousNo: number, shownNo: number) =>
    `예전 영문(v${previousNo}) 기준 번역입니다. 지금 보는 영문은 v${shownNo} 입니다.`,
  loadFailed: '한글 번역을 불러오지 못했습니다.',
  nothingToTranslate: '번역할 글이 없습니다.',
  startFailed: '번역을 시작하지 못했습니다.',
  start: '한글 번역 만들기',
  retry: '다시 번역',
}

/** 번역 끝이면 그 본문, 아니면 진행이나 실패 안내와 함께 앞 판의 번역 끝 본문을 보인다(T3-3 문서 편집 「한글」) */
export function describeTranslation(view: DocumentTranslationView): TranslationDisplay {
  const { current, previous } = view
  if (current?.status === 'DONE') {
    return { action: null, notes: [], content: current.contentJson, placeholder: null }
  }
  if (!current && !previous) {
    return { action: 'start', notes: [], content: null, placeholder: TRANSLATION_TEXT.empty }
  }

  const notes: TranslationNote[] = []
  let action: TranslationDisplay['action'] = null
  if (current?.status === 'RUNNING') {
    notes.push({ tone: 'info', text: TRANSLATION_TEXT.running(current.chunkDone, current.chunkTotal) })
  } else if (current?.status === 'FAILED') {
    notes.push({ tone: 'destructive', text: TRANSLATION_TEXT.failed(current.failureReason) })
    action = 'retry'
  } else {
    action = 'retry'
  }

  if (previous) {
    notes.push({ tone: 'warning', text: TRANSLATION_TEXT.previous(previous.versionNo, view.versionNo) })
    return { action, notes, content: previous.contentJson, placeholder: null }
  }
  return {
    action,
    notes,
    content: null,
    placeholder: current?.status === 'RUNNING' ? TRANSLATION_TEXT.waiting : TRANSLATION_TEXT.empty,
  }
}
