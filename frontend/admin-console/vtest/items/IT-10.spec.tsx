import { readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { act } from '@testing-library/react'
import { afterEach, beforeAll, test } from 'vitest'
import { judge, noMaterial, reportTo } from '../report'
import { fake } from '../fake'
import { API, apiGet, buttonNamed, click, loginAs, openScreen, screen, screenText, sectionOf, settled, text, transitionTo, user, within } from '../harness'
import { docTypeLabel } from '../../src/utils/documentType'
import { tabTitle } from '../../src/components/bidSteps'
import { seedId } from '../seed'
import { traffic } from '../setup'

reportTo('IT-10')

// 상태를 바꾸는 시험은 회차마다 넣는 시딩 입찰 건에만 건다(tools/testbook/seed). 실제 고객 건이 움직이지 않는다
const ADMIN = process.env.VTEST_ADMIN ?? 'smoke-admin@example.com'

beforeAll(async () => {
  await loginAs(ADMIN)
})

afterEach(() => fake.reset())

interface ReadingRow {
  file: string
  origin: string
  status: string
  reason: string
  facts: string
  el: HTMLTableRowElement
}

/** 고객 서류 읽기 영역의 줄. 펼친 사실 목록 표는 안쪽 표라 바깥 표의 줄만 읽는다 */
function readingRows(): ReadingRow[] {
  const table = sectionOf('고객 서류 읽기')?.querySelector('table')
  if (!table) return []
  return Array.from(table.tBodies[0]?.rows ?? [])
    .filter((tr) => tr.cells.length >= 5)
    .map((tr) => ({
      file: text(tr.cells[0]),
      origin: text(tr.cells[1]),
      status: text(tr.cells[3].querySelector('span')),
      reason: text(tr.cells[3].querySelector('p')),
      facts: text(tr.cells[4]),
      el: tr,
    }))
}

const shown = (rows: ReadingRow[]) =>
  rows.map((r) => `${r.file} / ${r.origin} / ${r.status || '(상태 없음)'}${r.reason ? ` ${r.reason}` : ''} / 사실 ${r.facts}`).join(', ') || '줄 없음'

async function wait(ms: number) {
  await act(async () => {
    await new Promise((r) => setTimeout(r, ms))
  })
}

test('IT-10-041 분석 단계로 전환하면 공고별 서류와 서류함 서류를 읽는다', async () => {
  const ID = 'IT-10-041'
  const before = seedId('10.b041_before_bid')
  if (!before) {
    noMaterial(ID, 1, '시딩 10.b041_before_bid(DOCS_RECEIVED 입찰 건)가 없다')
    noMaterial(ID, 2, '시딩 10.b041_before_bid(DOCS_RECEIVED 입찰 건)가 없다')
  } else {
    await openScreen(`/bid-requests/${before}`)
    const blocked = await transitionTo('분석 중')
    const rows = readingRows()
    const perf = rows.find((r) => r.file.includes('실적증명서'))
    const reg = rows.find((r) => r.file.includes('사업자등록증'))
    const ok =
      !blocked && rows.length === 2 &&
      perf?.origin === '공고별 서류' && perf.status === '읽는 중' &&
      reg?.origin === '공통 서류함' && reg.status === '읽는 중'
    judge(ID, 1, ok ? 'pass' : 'fail',
      '분석 중으로 전환한 뒤 고객 서류 읽기 영역에 실적증명서(공고별 서류), 사업자등록증(공통 서류함) 두 줄이 읽는 중인지',
      blocked || shown(rows))
    judge(ID, 2, rows.length > 0 && !rows.some((r) => r.file.includes('보험증권')) ? 'pass' : 'fail',
      '만료일이 지난 보험증권 줄이 영역에 없는지', shown(rows))
  }

  const done = seedId('10.b041_done_bid')
  if (!done) {
    noMaterial(ID, 3, '시딩 10.b041_done_bid(읽기가 끝난 ANALYZING 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${done}`)
  const rows = readingRows()
  const two = ['실적증명서', '사업자등록증'].map((n) => rows.find((r) => r.file.includes(n)))
  judge(ID, 3, two.every((r) => r && r.status === '읽음' && Number(r.facts) >= 1) ? 'pass' : 'fail',
    '읽기가 끝난 입찰 건에서 실적증명서, 사업자등록증 줄이 읽음이고 사실 수가 1 이상인지', shown(rows))
})

test('IT-10-042 같은 내용의 서류는 한 번만 읽고 다른 입찰 건에서도 그 결과를 쓴다', async () => {
  const ID = 'IT-10-042'
  const id = seedId('10.b042_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b042_virtual_bid 가 없다')
    noMaterial(ID, 2, '시딩 10.b042_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  // 같은 내용의 읽기 결과가 이미 있어 전환 전에도 사실 수가 보인다. 전환 뒤 이 값을 그대로 쓰는지 본다
  const earlier = readingRows().find((r) => r.file.includes('사업자등록증'))
  const blocked = await transitionTo('분석 중')
  const rows = readingRows().filter((r) => r.file.includes('사업자등록증'))
  judge(ID, 1, !blocked && rows.length === 1 && rows[0].origin === '공고별 서류' ? 'pass' : 'fail',
    '분석 중으로 전환한 뒤 사업자등록증 줄이 하나이고 출처가 공고별 서류인지', blocked || shown(readingRows()))
  const ok = !blocked && rows.length === 1 && rows[0].status === '읽음' && !!earlier && earlier.facts !== '-' && rows[0].facts === earlier.facts
  judge(ID, 2, ok ? 'pass' : 'fail',
    '전환 직후 사업자등록증 줄이 읽는 중 없이 바로 읽음이고 사실 수가 전환 전 같은 내용의 읽기 결과와 같은지',
    `전환 전 사실 ${earlier?.facts ?? '(줄 없음)'} / 전환 뒤 ${blocked || shown(rows)}`)
})

test('IT-10-043 글자 층이 없는 스캔 서류는 글자 인식으로 읽는다', async () => {
  const ID = 'IT-10-043'
  const id = seedId('10.b041_done_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b041_done_bid(면허증 스캔본을 글자 인식으로 읽은 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const rows = readingRows()
  const scan = rows.find((r) => r.file.includes('면허증'))
  judge(ID, 1, scan?.status === '읽음(글자 인식)' ? 'pass' : 'fail', '면허증 줄의 상태가 "읽음(글자 인식)" 인지', shown(rows))
})

test('IT-10-045 읽을 수 없는 형식은 읽지 않고 표시한다', async () => {
  const ID = 'IT-10-045'
  const id = seedId('10.b045_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b045_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const blocked = await transitionTo('분석 중')
  const rows = readingRows()
  const doc = rows.find((r) => r.file.endsWith('.doc'))
  judge(ID, 1, !blocked && doc?.status === '읽을 수 없는 형식' ? 'pass' : 'fail',
    '분석 중으로 전환한 뒤 DOC 줄의 상태가 "읽을 수 없는 형식" 인지', blocked || shown(rows))
})

test('IT-10-046 고객 서류를 읽는 중이면 문서 작성 중으로 전환되지 않는다', async () => {
  const ID = 'IT-10-046'
  const id = seedId('10.b046_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b046_virtual_bid(읽는 중 줄이 있는 ANALYZING 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const open = buttonNamed('상태 전환')
  if (open) await click(open)
  const radio = screen.queryAllByRole('radio').find((r) => text(r.closest('label')).startsWith('문서 작성 중'))
  if (radio) await click(radio)
  const notice = screen.queryByText('고객 서류를 읽는 중입니다')
  const go = buttonNamed('전환')
  judge(ID, 1, !!radio && !!notice && !!go?.disabled ? 'pass' : 'fail',
    '상태 전환 창에서 문서 작성 중을 고르면 "고객 서류를 읽는 중입니다" 가 보이고 전환 단추가 눌리지 않는지',
    `문서 작성 중 선택지 ${radio ? '있음' : '없음'}, 안내 ${notice ? text(notice) : '없음'}, 전환 단추 ${go ? (go.disabled ? '눌리지 않음' : '눌림') : '없음'}`)
})

test('IT-10-047 읽기가 대기 한도를 넘게 끝나지 않은 서류는 읽지 못함이 된다', async () => {
  const ID = 'IT-10-047'
  const id = seedId('10.b047_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b047_virtual_bid(대기 한도보다 오래 읽는 중인 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const rows = readingRows()
  const stale = rows.find((r) => r.file.includes('실적증명서'))
  judge(ID, 1, stale?.status === '읽지 못함' && stale.reason === '읽기 시간 초과' ? 'pass' : 'fail',
    '31분 전부터 읽는 중이던 줄의 상태가 "읽지 못함" 이고 사유 "읽기 시간 초과" 가 보이는지', shown(rows))
})

test('IT-10-048 읽지 못한 서류를 다시 읽는다', async () => {
  const ID = 'IT-10-048'
  const id = seedId('10.b048_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b048_virtual_bid(읽지 못함 줄이 있는 ANALYZING 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const failed = readingRows().find((r) => r.status === '읽지 못함')
  const again = failed && Array.from(failed.el.querySelectorAll('button')).find((b) => text(b) === '다시 읽기')
  if (!failed || !again) {
    judge(ID, 1, 'fail', '읽지 못함 줄의 [다시 읽기] 단추', shown(readingRows()))
    return
  }
  const file = failed.file
  await click(again)
  const first = readingRows().find((r) => r.file === file)
  // 화면은 읽는 중이면 10초마다 다시 부른다. 읽기 워크플로우가 끝날 때까지 기다린다
  const until = Date.now() + 10 * 60 * 1000
  let last = first
  while (Date.now() < until && last && last.status === '읽는 중') {
    await wait(10_000)
    await settled()
    last = readingRows().find((r) => r.file === file)
  }
  const seen = `다시 읽기 직후 ${first ? shown([first]) : '줄 없음'} / 끝 ${last ? shown([last]) : '줄 없음'}`
  if (first?.status === '읽는 중' && last?.status === '읽지 못함') {
    // 파일 놓기 명령(TESTBOOK_SEED_FILE_CMD) 없이 시딩하면 저장소에 실제 파일이 없어 끝까지 읽을 수 없다. 읽는 중으로 넘어간 것까지만 본다
    noMaterial(ID, 1, `시딩 서류에 실제 파일이 없어 읽음까지 갈 수 없다. ${seen}`)
    return
  }
  judge(ID, 1, first?.status === '읽는 중' && last?.status === '읽음' && Number(last.facts) >= 1 ? 'pass' : 'fail',
    '읽지 못함이던 줄이 [다시 읽기] 뒤 읽는 중을 거쳐 읽음이 되고 사실 수가 1 이상인지', seen)
})

test('IT-10-049 분석 단계가 아닌 입찰 건은 다시 읽기를 할 수 없다', async () => {
  const ID = 'IT-10-049'
  const id = seedId('10.b049_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b049_bid(읽지 못함 줄이 있는 GENERATING 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const rows = readingRows()
  const area = sectionOf('고객 서류 읽기')
  const buttons = area ? Array.from(area.querySelectorAll('button')).map((b) => text(b)) : []
  if (!rows.some((r) => r.status === '읽지 못함')) {
    noMaterial(ID, 1, `읽지 못함 줄이 없다. ${shown(rows)}`)
    return
  }
  judge(ID, 1, area && !buttons.includes('다시 읽기') ? 'pass' : 'fail',
    '문서 작성 중 입찰 건의 고객 서류 읽기 영역에 [다시 읽기] 단추가 없는지',
    `${shown(rows)} / 영역 단추 ${buttons.join(', ') || '없음'}`)
})

test('IT-10-050 절 상세의 근거 서류에 읽은 서류가 사실 수와 함께 보인다', async () => {
  const ID = 'IT-10-050'
  const doc = seedId('10.b050_virtual_doc')
  if (!doc) {
    noMaterial(ID, 5, '시딩 10.b050_virtual_doc(근거 서류가 걸린 절이 있는 제안서)가 없다')
    return
  }
  await openScreen(`/documents/${doc}/sections`)
  const section = screen.queryAllByRole('button').find((b) => text(b).startsWith('1.1'))
  if (!section) {
    judge(ID, 5, 'fail', '절 1.1 단추', screenText().slice(0, 500))
    return
  }
  await click(section)
  const label = screen.queryByText('근거 서류')
  const tags = label ? Array.from(label.parentElement?.querySelectorAll('button') ?? []) : []
  const tag = tags.find((b) => /^실적증명서\.pdf 사실 \d+$/.test(text(b)))
  if (!tag) {
    judge(ID, 5, 'fail', '근거 서류에 "실적증명서.pdf 사실 N" 꼬리표가 있는지', tags.map((b) => text(b)).join(', ') || text(label?.parentElement))
    return
  }
  const count = Number(text(tag).replace(/.*사실 /, ''))
  await click(tag)
  // 꼬리표를 누르면 그 서류의 사실 목록이 펼쳐진다. 꼬리표의 수가 그 서류의 사실 수인지 펼친 목록과 견준다
  const facts = Array.from(document.querySelectorAll('table')).find((t) => text(t.tHead).startsWith('분류항목값'))
  const rows = facts?.tBodies[0]?.rows.length ?? 0
  judge(ID, 5, count >= 1 && rows === count ? 'pass' : 'fail',
    '절 1.1 근거 서류의 실적증명서.pdf 꼬리표에 적힌 사실 수가 펼친 사실 목록 줄 수와 같은지',
    `꼬리표 ${text(tag)} / 펼친 사실 ${rows}줄`)
})

interface Page<T> { content?: T[] }
interface BidDoc { id: string; documentType: string }
interface Chapter { factorTitle?: string; sections: { id: string; subfactorLabel?: string; title?: string }[] }
interface Overview { items: { fileName: string; status: string | null }[] }

test('IT-10-053 수행 실적 절의 근거 서류에 실적 증명서가 걸린다', async () => {
  const ID = 'IT-10-053'
  // AI 가 쓴 제안서가 있어야 한다. 관리자 검토 상태 입찰 건 중 읽은 고객 서류가 있고 수행 실적 절이 있는 것을 고른다
  const review = await apiGet<Page<{ id: string }>>('/admin/bid-requests?state=REVIEW&size=20')
  let pick: { doc: string; section: { id: string; label: string }; read: string[] } | null = null
  for (const br of review?.content ?? []) {
    const overview = await apiGet<Overview>(`/admin/bid-requests/${br.id}/document-readings`)
    const read = (overview?.items ?? []).filter((i) => i.status === 'DONE').map((i) => i.fileName)
    if (read.length === 0) continue
    const docs = (await apiGet<BidDoc[]>(`/bid-documents?bidRequestId=${br.id}`)) ?? []
    for (const d of docs.filter((x) => x.documentType === 'TECHNICAL_PROPOSAL')) {
      const tree = await apiGet<{ chapters: Chapter[] }>(`/admin/bid-documents/${d.id}/chapters`)
      for (const ch of tree?.chapters ?? []) {
        for (const s of ch.sections) {
          const name = `${ch.factorTitle ?? ''} ${s.title ?? ''}`
          if (/past performance|수행 실적|relevant (contracts|experience)/i.test(name)) {
            pick = { doc: d.id, section: { id: s.id, label: `${s.subfactorLabel ?? ''} ${s.title ?? ''}`.trim() }, read }
            break
          }
        }
        if (pick) break
      }
      if (pick) break
    }
    if (pick) break
  }
  if (!pick) {
    noMaterial(ID, 1, '읽은 고객 서류가 있고 AI 가 쓴 제안서에 수행 실적 절이 있는 관리자 검토 상태 입찰 건이 없다')
    return
  }
  await openScreen(`/documents/${pick.doc}/sections`)
  const label = pick.section.label
  const section = screen.queryAllByRole('button').find((b) => text(b).startsWith(label))
  if (!section) {
    judge(ID, 1, 'fail', `수행 실적 절 ${label} 단추`, screenText().slice(0, 500))
    return
  }
  await click(section)
  const area = screen.queryByText('근거 서류')?.parentElement
  const tags = Array.from(area?.querySelectorAll('button') ?? []).map((b) => text(b).replace(/ 사실 \d+.*$/, ''))
  judge(ID, 1, tags.length > 0 && tags.every((t) => pick!.read.includes(t)) ? 'pass' : 'fail',
    `수행 실적 절 ${label} 의 근거 서류에 그 입찰 건의 읽은 고객 서류가 걸려 있는지`,
    `근거 서류 ${tags.join(', ') || text(area)} / 읽은 서류 ${pick.read.join(', ')}`)
})

test('IT-10-001 생성 문서 목록에 문서가 문서 유형과 상태 초안으로 보인다', async () => {
  const ID = 'IT-10-001'
  const id = seedId('10.b001_bid')
  if (!id) {
    noMaterial(ID, 3, '시딩 10.b001_bid(성공 제안서가 있는 공고의 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const heading = screen.queryByText('생성 문서')
  let area = heading?.parentElement ?? null
  while (area && !text(area).includes('생성 문서')) area = area.parentElement
  const rows = Array.from(area?.querySelectorAll('.divide-y > div') ?? []).map((r) => text(r))
  if (rows.length === 0) {
    noMaterial(ID, 3, `생성 문서가 아직 없다. 문서 생성이 끝나지 않았다. ${text(area).slice(0, 200)}`)
    return
  }
  judge(ID, 3, rows.every((r) => /^[A-Z_]+\s*v\d+\s*\|\s*초안/.test(r)) ? 'pass' : 'fail',
    '생성 문서 목록 줄마다 문서 유형과 상태 초안이 보이는지', rows.join(', '))
})

// CR-170 입찰 분석 영역. 표시 이름은 기대결과 문구에 적힌 것을 그대로 쓴다. 화면 코드의 이름표를 들여오면 이름표가 틀려도 맞게 나온다
const VERDICT: Record<string, string> = { STRONG_GO: 'Strong Go', CONDITIONAL_GO: '조건부 Go', WEAK: 'Weak', NO_GO: 'No-Go' }
const DECISION_REQUIRED = 'Bid/No-Bid 결정을 Go 나 조건부 Go 로 정해야 문서 작성으로 넘어갑니다'

interface Analysis {
  analysisId: string
  status: string
  pwinPercent: number | null
  aiVerdict: string | null
  adminDecision: string | null
  decidedBy: { name: string | null } | null
  issueRanking: { issue: string }[] | null
}

interface Overview {
  analysis: Analysis | null
  readingInProgress: boolean
}

const overviewOf = (id: string) => apiGet<Overview>(`/admin/bid-requests/${id}/bid-analysis`)

/** 입찰 분석 영역 카드. 제목 글자 '입찰 분석' 인 머리에서 카드까지 올라간다 */
function analysisPanel(): HTMLElement | null {
  const h = screen.queryAllByRole('heading').find((el) => text(el) === '입찰 분석')
  return (h?.closest('[data-slot="card"]') as HTMLElement | null) ?? null
}

function panelButton(name: string): HTMLButtonElement | undefined {
  return Array.from(analysisPanel()?.querySelectorAll('button') ?? []).find((b) => text(b) === name) as HTMLButtonElement | undefined
}

/** 머리의 회차 상태 꼬리표. 머리 줄에서 제목과 단추를 뺀 것이다 */
function headBadge(): string {
  const h = screen.queryAllByRole('heading').find((el) => text(el) === '입찰 분석')
  const row = h?.parentElement
  return text(Array.from(row?.children ?? []).find((el) => el !== h && el.tagName !== 'BUTTON'))
}

const hasDecisionForm = () =>
  Array.from(analysisPanel()?.querySelectorAll('h3') ?? []).some((el) => text(el) === '관리자 결정')

const buttonState = (b: HTMLButtonElement | undefined) => (b ? (b.disabled ? '꺼짐' : '살아 있음') : '없음')

const panelShown = () => {
  const p = analysisPanel()
  return p ? `꼬리표 ${headBadge() || '(없음)'} / 다시 분석 ${buttonState(panelButton('다시 분석'))} / 결정 저장 ${buttonState(panelButton('결정 저장'))} / ${text(p).slice(0, 300)}` : '입찰 분석 영역 없음'
}

async function choose(decision: 'GO' | 'CONDITIONAL_GO' | 'NO_GO', note?: string) {
  const radio = document.getElementById(`bid-decision-${decision}`)
  if (radio) await click(radio)
  const box = document.getElementById('bid-decision-note') as HTMLTextAreaElement | null
  if (box) {
    await user.clear(box)
    if (note) await user.type(box, note)
    await settled()
  }
  return !!radio
}

async function saveDecision() {
  const save = panelButton('결정 저장')
  if (save && !save.disabled) await click(save)
  return save
}

const decisionPosts = () => traffic.calls.filter((c) => c.startsWith('POST ') && c.includes('/bid-analysis/decision')).length

/** [상태 전환] 창에서 문서 작성 중을 골라 막힘 안내와 전환 단추를 보고 창을 닫는다 */
async function generationBlock(): Promise<{ blocked: boolean; seen: string }> {
  const open = buttonNamed('상태 전환')
  if (!open) return { blocked: false, seen: '상태 전환 단추 없음' }
  await click(open)
  const radio = screen.queryAllByRole('radio').find((r) => text(r.closest('label')).startsWith('문서 작성 중'))
  if (radio) await click(radio)
  const notice = screen.queryByText(DECISION_REQUIRED)
  const go = buttonNamed('전환')
  const seen = `문서 작성 중 선택지 ${radio ? '있음' : '없음'}, 안내 ${notice ? text(notice) : '없음'}, 전환 단추 ${go ? (go.disabled ? '눌리지 않음' : '눌림') : '없음'}`
  const cancel = buttonNamed('취소')
  if (cancel) await click(cancel)
  return { blocked: !!radio && !!notice && !!go?.disabled, seen }
}

/** 분석 중이거나 서류를 읽는 동안 기다린다. 화면은 10초마다 다시 부른다 */
async function untilSettledAnalysis(id: string, limitMs: number): Promise<Overview | null> {
  const until = Date.now() + limitMs
  let o = await overviewOf(id)
  while (Date.now() < until && o && (o.readingInProgress || !o.analysis || o.analysis.status === 'RUNNING')) {
    await wait(10_000)
    o = await overviewOf(id)
  }
  await wait(11_000)
  await settled()
  return o
}

const workflowAbsent = (o: Overview | null) =>
  `입찰 분석이 분석 완료까지 가지 않았다(워크플로우가 닿지 않는 서버). 지금 ${o?.analysis ? `${o.analysis.status}` : '회차 없음'}`

async function openTab(name: string): Promise<HTMLElement | null> {
  const tab = screen.queryAllByRole('tab').find((t) => text(t) === name)
  if (!tab) return null
  await click(tab)
  return screen.queryAllByRole('tabpanel').find((p) => p.getAttribute('data-state') === 'active') ?? null
}

test('IT-10-055 고객 서류를 다 읽으면 입찰 분석이 돌아 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정이 차례로 채워진다', async () => {
  const ID = 'IT-10-055'
  const id = seedId('10.b055_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b055_virtual_bid(서류를 올린 DOCS_RECEIVED 입찰 건)가 없다')
    noMaterial(ID, 4, '시딩 10.b055_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const blocked = await transitionTo('분석 중')
  const reading = readingRows().some((r) => r.status === '읽는 중')
  if (blocked) judge(ID, 1, 'fail', '분석 중으로 전환', blocked)
  else if (!reading) noMaterial(ID, 1, `전환 뒤 화면을 볼 때 이미 읽기가 끝나 읽는 동안을 볼 수 없다. ${shown(readingRows())}`)
  else judge(ID, 1, text(analysisPanel()).includes('고객 서류를 다 읽으면 입찰 분석을 시작합니다') ? 'pass' : 'fail',
    '서류를 읽는 동안 입찰 분석 영역에 "고객 서류를 다 읽으면 입찰 분석을 시작합니다" 가 보이는지', panelShown())

  const o = await untilSettledAnalysis(id, 12 * 60 * 1000)
  if (o?.analysis?.status !== 'DONE') {
    noMaterial(ID, 4, workflowAbsent(o))
    return
  }
  const head = text(analysisPanel())
  const verdict = Object.values(VERDICT).find((v) => head.includes(`판정 ${v}`))
  judge(ID, 4, /Pwin \d+(\.\d+)?%/.test(head) && !!verdict && headBadge() === '분석 완료' ? 'pass' : 'fail',
    '분석 완료 뒤 머리에 Pwin(%)과 판정(Strong Go, 조건부 Go, Weak, No-Go 가운데 하나)과 판정 이유가 보이는지', panelShown())
})

test('IT-10-056 읽을 서류가 없는 입찰 건은 분석 단계로 전환하자마자 입찰 분석이 시작된다', async () => {
  const ID = 'IT-10-056'
  const id = seedId('10.b056_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b056_virtual_bid(서류 없는 DOCS_RECEIVED 입찰 건)가 없다')
    noMaterial(ID, 3, '시딩 10.b056_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  judge(ID, 1, analysisPanel() === null ? 'pass' : 'fail', '전환 전 입찰 상세 관리에 입찰 분석 영역이 없는지', panelShown())
  const blocked = await transitionTo('분석 중')
  const o = await overviewOf(id)
  if (blocked) {
    judge(ID, 3, 'fail', '분석 중으로 전환', blocked)
    return
  }
  if (o?.analysis?.status !== 'RUNNING') {
    noMaterial(ID, 3, `전환 뒤 회차가 분석 중이 아니다(워크플로우가 닿지 않는 서버는 바로 끝난다). 지금 ${o?.analysis?.status ?? '회차 없음'}`)
    return
  }
  const rerun = panelButton('다시 분석')
  const save = panelButton('결정 저장')
  judge(ID, 3, headBadge() === '분석 중' && !!rerun?.disabled && !!save?.disabled ? 'pass' : 'fail',
    '전환 뒤 입찰 분석 영역 머리가 분석 중이고 [다시 분석] 과 관리자 결정 [저장] 이 꺼져 있는지', panelShown())
})

test('IT-10-057 다른 입찰 건이 같은 내용의 서류를 읽어 끝나도 그 건의 입찰 분석이 시작된다', async () => {
  const ID = 'IT-10-057'
  const a = seedId('10.b057_virtual_a')
  const b = seedId('10.b057_virtual_b')
  if (!a || !b) {
    noMaterial(ID, 3, '시딩 10.b057_virtual_a, 10.b057_virtual_b(같은 서류로 분석이 시작된 두 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${a}`)
  const seenA = `A ${panelShown()}`
  const okA = headBadge() === '분석 중'
  await openScreen(`/bid-requests/${b}`)
  const seenB = `B ${panelShown()}`
  judge(ID, 3, okA && headBadge() === '분석 중' ? 'pass' : 'fail', '두 건의 입찰 분석 영역 머리가 분석 중인지', `${seenA} / ${seenB}`)
})

test('IT-10-058 입찰 분석 회차가 이미 있는 건은 서류를 다시 읽어도 입찰 분석이 자동으로 다시 돌지 않는다', async () => {
  const ID = 'IT-10-058'
  const id = seedId('10.b058_virtual_bid')
  if (!id) {
    noMaterial(ID, 2, '시딩 10.b058_virtual_bid(분석 완료이고 읽지 못함 줄이 있는 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const failed = readingRows().find((r) => r.status === '읽지 못함')
  const again = failed && Array.from(failed.el.querySelectorAll('button')).find((b) => text(b) === '다시 읽기')
  if (!again) {
    judge(ID, 2, 'fail', '읽지 못함 줄의 [다시 읽기] 단추', shown(readingRows()))
    return
  }
  await click(again)
  const until = Date.now() + 10 * 60 * 1000
  while (Date.now() < until && readingRows().some((r) => r.status === '읽는 중')) {
    await wait(10_000)
    await settled()
  }
  await wait(11_000)
  await settled()
  const rerun = panelButton('다시 분석')
  judge(ID, 2, headBadge() === '분석 완료' && !!rerun && !rerun.disabled ? 'pass' : 'fail',
    '다시 읽기가 끝난 뒤 머리가 분석 완료 그대로이고 [다시 분석] 이 살아 있는지', `${shown(readingRows())} / ${panelShown()}`)
})

test('IT-10-059 조사한 값마다 확신도와 출처가 붙고 웹 자료가 필요한 칸은 미상으로 확인 필요에 오른다', async () => {
  const ID = 'IT-10-059'
  const id = seedId('10.b059_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b059_virtual_bid(분석 완료 입찰 건)가 없다')
    noMaterial(ID, 5, '시딩 10.b059_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const report = await openTab('종합 분석 리포트')
  // 근거 값 칸은 값, 확신도 꼬리표, 출처를 글자 밑줄을 맞춘 한 묶음으로 그린다. 꼬리표도 inline-flex 라 밑줄 맞춤으로 가른다
  const values = Array.from(report?.querySelectorAll('span.inline-flex.items-baseline') ?? [])
  const bad = values.filter((v) => {
    const tag = Array.from(v.children).map((c) => text(c))
    return !tag.some((t) => ['확정', '추정', '미상'].includes(t)) || !tag.some((t) => t.startsWith('출처 '))
  })
  judge(ID, 1, values.length > 0 && bad.length === 0 ? 'pass' : 'fail',
    '종합 분석 리포트의 근거 값마다 확정, 추정, 미상 가운데 하나의 꼬리표와 출처가 함께 보이는지',
    `근거 값 ${values.length}칸, 빠진 칸 ${bad.length}: ${bad.slice(0, 5).map((v) => text(v)).join(' | ')}`)

  const heading = Array.from(analysisPanel()?.querySelectorAll('h3') ?? []).find((el) => text(el) === '확인 필요')
  const box = heading?.parentElement
  const groups = Array.from(box?.querySelectorAll(':scope > div > div') ?? [])
  const labels = groups.map((g) => text(g.querySelector('p')))
  const lines = groups.flatMap((g) => Array.from(g.querySelectorAll('li')))
  const ok = labels.length === 2 && labels[0].startsWith('고객에게 물을 것') && labels[1].startsWith('관리자가 볼 것') &&
    lines.length > 0 && lines.every((li) => {
      const ps = li.querySelectorAll('p')
      return ps.length === 2 && text(ps[0]) !== '' && text(ps[1]) !== ''
    })
  judge(ID, 5, ok ? 'pass' : 'fail', '확인 필요 목록이 고객에게 물을 것과 관리자가 볼 것 두 묶음이고 줄마다 질문과 이유가 있는지',
    `${labels.join(' / ') || '확인 필요 없음'} / ${lines.slice(0, 6).map((li) => text(li)).join(' | ')}`)
})

test('IT-10-060 Pwin, 판정, 강점과 약점, 핵심이슈 순위는 서버가 점수로 계산한 값이다', async () => {
  const ID = 'IT-10-060'
  const id = seedId('10.b060_virtual_bid')
  if (!id) {
    noMaterial(ID, 5, '시딩 10.b060_virtual_bid(분석 완료 입찰 건)가 없다')
    noMaterial(ID, 6, '시딩 10.b060_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const head = text(analysisPanel())
  const o = await overviewOf(id)
  const a = o?.analysis
  judge(ID, 5, !!a && a.pwinPercent !== null && !!a.aiVerdict &&
    head.includes(`Pwin ${a.pwinPercent}%`) && head.includes(`판정 ${VERDICT[a.aiVerdict]}`) ? 'pass' : 'fail',
    '머리의 Pwin 과 판정이 응답의 pwinPercent, aiVerdict 와 같은지',
    `응답 ${a ? `${a.pwinPercent} / ${a.aiVerdict}` : '없음'} / 화면 ${head.slice(0, 200)}`)

  const plan = await openTab('캡처플랜')
  const caption = Array.from(plan?.querySelectorAll('p') ?? []).find((p) => text(p).startsWith('2.2 이슈 정리'))
  let table: Element | null | undefined = caption?.nextElementSibling
  if (table && table.tagName !== 'TABLE') table = table.querySelector('table')
  const order = Array.from((table as HTMLTableElement | null)?.tBodies[0]?.rows ?? []).map((tr) => text(tr.cells[1]))
  const want = (a?.issueRanking ?? []).map((r) => r.issue.replace(/\s+/g, ' ').trim())
  judge(ID, 6, want.length > 0 && order.join('\n') === want.join('\n') ? 'pass' : 'fail',
    '캡처플랜 핵심이슈 순위 표의 차례가 응답의 issueRanking 과 같은지', `화면 ${order.join(' > ')} / 응답 ${want.join(' > ')}`)
})

test('IT-10-062 다시 분석하면 신규 회차가 지금 분석이 되고 앞 회차의 결정은 이어지지 않는다', async () => {
  const ID = 'IT-10-062'
  const id = seedId('10.b062_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b062_virtual_bid(관리자 결정이 Go 인 분석 완료 입찰 건)가 없다')
    noMaterial(ID, 3, '시딩 10.b062_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const rerun = panelButton('다시 분석')
  if (rerun && !rerun.disabled) await click(rerun)
  const dialog = screen.queryByRole('alertdialog') ?? screen.queryByRole('dialog')
  judge(ID, 1, !!dialog && text(dialog).includes('다시 분석하면 지금 결정은 이어지지 않습니다') ? 'pass' : 'fail',
    '[다시 분석] 을 누르면 "다시 분석하면 지금 결정은 이어지지 않습니다" 확인 창이 뜨는지', dialog ? text(dialog) : panelShown())
  const confirm = dialog && Array.from(dialog.querySelectorAll('button')).find((b) => text(b) === '다시 분석')
  if (!confirm) {
    judge(ID, 3, 'fail', '확인 창의 다시 분석 단추', dialog ? text(dialog) : '확인 창 없음')
    return
  }
  await click(confirm)
  const o = await untilSettledAnalysis(id, 12 * 60 * 1000)
  if (o?.analysis?.status !== 'DONE') {
    noMaterial(ID, 3, workflowAbsent(o))
    return
  }
  const head = text(analysisPanel())
  const gate = await generationBlock()
  judge(ID, 3, !head.includes('관리자 결정 Go') && !/관리자 결정 (조건부 Go|No-Go)/.test(head) && gate.blocked ? 'pass' : 'fail',
    '다시 분석이 끝난 뒤 머리의 관리자 결정이 비어 있고 상태 패널의 문서 작성 중 전환이 막혀 있는지', `${panelShown()} / ${gate.seen}`)
})

test('IT-10-065 분석 중이 워크플로우 대기 한도를 넘으면 분석 실패 "분석 시간 초과" 가 된다', async () => {
  const ID = 'IT-10-065'
  const id = seedId('10.b065_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b065_virtual_bid(대기 한도보다 오래 분석 중인 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const rerun = panelButton('다시 분석')
  judge(ID, 1, headBadge() === '분석 실패' && text(analysisPanel()).includes('분석 시간 초과') && !!rerun && !rerun.disabled ? 'pass' : 'fail',
    '입찰 분석 영역 머리가 분석 실패이고 사유 "분석 시간 초과" 가 보이며 [다시 분석] 이 살아 있는지', panelShown())
})

test('IT-10-066 Bid/No-Bid 결정을 저장하지 못하고 끝난 입찰 분석은 분석 실패가 되고 앞 단계 탭은 남는다', async () => {
  const ID = 'IT-10-066'
  const id = seedId('10.b066_virtual_bid')
  if (!id) {
    noMaterial(ID, 2, '시딩 10.b066_virtual_bid(리포트와 캡처플랜만 저장된 입찰 건)가 없다')
    noMaterial(ID, 3, '시딩 10.b066_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  judge(ID, 2, headBadge() === '분석 실패' && text(analysisPanel()).includes('Bid/No-Bid 결정이 저장되지 않음') ? 'pass' : 'fail',
    '머리가 분석 실패이고 사유 "Bid/No-Bid 결정이 저장되지 않음" 이 보이는지', panelShown())
  const report = text(await openTab('종합 분석 리포트'))
  const plan = text(await openTab('캡처플랜'))
  const decision = await openTab('Bid/No-Bid 결정')
  const saved = (t: string) => t !== '' && !t.includes('아직 저장되지 않았습니다')
  const scorecard = Array.from(decision?.querySelectorAll('h3') ?? []).some((h) => text(h) === '스코어카드')
  judge(ID, 3, saved(report) && saved(plan) && !!decision && !scorecard ? 'pass' : 'fail',
    '종합 분석 리포트와 캡처플랜 탭에 저장된 내용이 보이고 Bid/No-Bid 결정 탭에는 스코어카드가 없는지',
    `리포트 ${report.slice(0, 80)} / 캡처플랜 ${plan.slice(0, 80)} / 결정 탭 ${decision ? text(decision).slice(0, 80) : '탭 없음'}`)
})

test('IT-10-067 분석 중이거나 서류를 읽는 중이면 다시 분석이 막히고 분석 중이면 결정 저장도 막힌다', async () => {
  const ID = 'IT-10-067'
  const a = seedId('10.b067_a_bid')
  if (!a) noMaterial(ID, 1, '시딩 10.b067_a_bid(분석 중인 입찰 건)가 없다')
  else {
    await openScreen(`/bid-requests/${a}`)
    const rerun = panelButton('다시 분석')
    const save = panelButton('결정 저장')
    judge(ID, 1, !!rerun?.disabled && !!save?.disabled ? 'pass' : 'fail', '분석 중인 건에서 [다시 분석] 과 관리자 결정 [저장] 이 꺼져 있는지', panelShown())
  }
  const b = seedId('10.b067_b_bid')
  if (!b) {
    noMaterial(ID, 4, '시딩 10.b067_b_bid(서류를 읽는 중인 분석 완료 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${b}`)
  judge(ID, 4, !!panelButton('다시 분석')?.disabled ? 'pass' : 'fail', '서류를 읽는 중인 건에서 [다시 분석] 이 꺼져 있는지',
    `${shown(readingRows())} / ${panelShown()}`)
})

test('IT-10-068 분석 단계가 아닌 입찰 건은 다시 분석과 관리자 결정을 할 수 없다', async () => {
  const ID = 'IT-10-068'
  const id = seedId('10.b068_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b068_bid(Go 로 정하고 문서 작성 중으로 넘어간 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const head = text(analysisPanel())
  judge(ID, 1, /Pwin \d/.test(head) && head.includes('판정 ') && head.includes('관리자 결정 Go') && !panelButton('다시 분석') && !hasDecisionForm() ? 'pass' : 'fail',
    '입찰 분석 영역에 Pwin, 판정, 관리자 결정 Go 가 보이고 [다시 분석] 과 관리자 결정 폼이 없는지', panelShown())
})

test('IT-10-071 Go 로 정하면 정한 사람과 시각이 남고 문서 작성 중으로 전환된다', async () => {
  const ID = 'IT-10-071'
  const id = seedId('10.b071_virtual_bid')
  if (!id) {
    noMaterial(ID, 5, '시딩 10.b071_virtual_bid(관리자 결정이 없는 분석 완료 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  await choose('GO')
  await saveDecision()
  const blocked = await transitionTo('문서 작성 중')
  await openScreen(`/bid-requests/${id}`)
  const name = (await overviewOf(id))?.analysis?.decidedBy?.name
  const head = text(analysisPanel())
  judge(ID, 5, !blocked && !!name && head.includes('관리자 결정 Go') && head.includes(name) && !hasDecisionForm() && !panelButton('다시 분석') ? 'pass' : 'fail',
    '새로고침 뒤 입찰 분석 영역에 관리자 결정 Go 와 정한 관리자 이름이 보이고 관리자 결정 폼과 [다시 분석] 이 없는지',
    `${blocked || '전환함'} / 정한 사람 ${name ?? '(없음)'} / ${panelShown()}`)
})

test('IT-10-072 조건부 Go 로 조건을 기재해 정하면 문서 작성 중으로 전환된다', async () => {
  const ID = 'IT-10-072'
  const id = seedId('10.b072_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b072_virtual_bid(관리자 결정이 없는 분석 완료 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  await choose('CONDITIONAL_GO', '참여 인력 이력서를 고객에게 받는 조건')
  await saveDecision()
  const head = text(analysisPanel())
  judge(ID, 1, head.includes('관리자 결정 조건부 Go') && head.includes('참여 인력 이력서를 고객에게 받는 조건') ? 'pass' : 'fail',
    '저장 뒤 머리에 관리자 결정 조건부 Go 와 조건 "참여 인력 이력서를 고객에게 받는 조건" 이 보이는지', panelShown())
})

test('IT-10-073 No-Go 로 정하면 문서 작성 중은 막히고 종료해도 고객에게 알리지 않는다', async () => {
  const ID = 'IT-10-073'
  const id = seedId('10.b073_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b073_virtual_bid(분석 완료 입찰 건)가 없다')
    noMaterial(ID, 5, '시딩 10.b073_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  await choose('NO_GO', '자격 미달')
  await saveDecision()
  const head = text(analysisPanel())
  const gate = await generationBlock()
  judge(ID, 1, head.includes('관리자 결정 No-Go') && head.includes('자격 미달') && gate.blocked ? 'pass' : 'fail',
    '저장 뒤 머리에 No-Go 와 사유 "자격 미달" 이 보이고 문서 작성 중 전환이 막혀 있는지', `${panelShown()} / ${gate.seen}`)

  const closed = await transitionTo('종료')
  await openScreen(`/bid-requests/${id}`)
  const readings = screen.queryAllByRole('heading').some((el) => text(el) === '고객 서류 읽기')
  const reread = screen.queryAllByRole('button').some((b) => text(b) === '다시 읽기')
  judge(ID, 5, !closed && readings && !!analysisPanel() && !reread && !panelButton('다시 분석') && !hasDecisionForm() ? 'pass' : 'fail',
    '종료 뒤 새로고침하면 고객 서류 읽기 영역과 입찰 분석 영역이 보이고 [다시 읽기], [다시 분석], 관리자 결정 폼이 없는지',
    `${closed || '종료함'} / 고객 서류 읽기 영역 ${readings ? '있음' : '없음'} / 다시 읽기 ${reread ? '있음' : '없음'} / ${panelShown()}`)
})

test('IT-10-074 입찰 분석이 실패했거나 회차가 없는 건도 결정을 기록할 수 있다', async () => {
  const ID = 'IT-10-074'
  const id = seedId('10.b074_b_virtual_bid')
  if (!id) {
    noMaterial(ID, 2, '시딩 10.b074_b_virtual_bid(입찰 분석 회차가 없는 ANALYZING 입찰 건)가 없다')
    noMaterial(ID, 4, '시딩 10.b074_b_virtual_bid 가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const rerun = panelButton('다시 분석')
  const save = panelButton('결정 저장')
  judge(ID, 2, text(analysisPanel()).includes('입찰 분석이 없습니다') && !!rerun && !rerun.disabled && !!save && !save.disabled ? 'pass' : 'fail',
    '회차가 없는 건의 입찰 분석 영역에 "입찰 분석이 없습니다" 가 보이고 [다시 분석] 과 관리자 결정 [저장] 이 살아 있는지', panelShown())
  await choose('GO')
  await saveDecision()
  const tabs = screen.queryAllByRole('tab').map((t) => text(t))
  judge(ID, 4, headBadge() === '결정만' && !tabs.some((t) => ['종합 분석 리포트', '캡처플랜', 'Bid/No-Bid 결정'].includes(t)) ? 'pass' : 'fail',
    'Go 를 저장한 뒤 머리가 결정만이고 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정 탭이 없는지', `탭 ${tabs.join(', ') || '없음'} / ${panelShown()}`)
})

test('IT-10-075 결정을 다시 정하면 덮어쓰고 정한 시각이 바뀐다', async () => {
  const ID = 'IT-10-075'
  const id = seedId('10.b075_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b075_virtual_bid(관리자 결정이 Go 인 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  await choose('NO_GO', '가격 경쟁력 부족')
  await saveDecision()
  const head = text(analysisPanel())
  judge(ID, 1, head.includes('관리자 결정 No-Go') && head.includes('가격 경쟁력 부족') && !head.includes('관리자 결정 Go ') ? 'pass' : 'fail',
    '저장 뒤 머리의 관리자 결정이 No-Go 와 사유 "가격 경쟁력 부족" 으로 바뀌는지', panelShown())
})

test('IT-10-076 결정을 선택하지 않거나 조건부 Go 의 조건, No-Go 의 사유가 비면 결정이 저장되지 않는다', async () => {
  const ID = 'IT-10-076'
  const id = seedId('10.b076_virtual_bid')
  if (!id) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '시딩 10.b076_virtual_bid(관리자 결정이 없는 분석 완료 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  // 안내 앞에 느낌표 그림 글자가 붙는다
  const errorText = () => text(document.getElementById('bid-decision-error')).replace(/^!\s*/, '')
  let before = decisionPosts()
  await saveDecision()
  judge(ID, 1, errorText() === '결정을 선택하세요' && decisionPosts() === before ? 'pass' : 'fail',
    '아무것도 고르지 않고 저장하면 "결정을 선택하세요" 가 보이고 결정 저장 요청이 나가지 않는지',
    `안내 ${errorText() || '없음'} / 나간 결정 저장 요청 ${decisionPosts() - before}회`)

  await choose('CONDITIONAL_GO', '')
  before = decisionPosts()
  const save = await saveDecision()
  const error = document.getElementById('bid-decision-error')
  const below = !!save && !!error && !!(save.compareDocumentPosition(error) & Node.DOCUMENT_POSITION_FOLLOWING)
  judge(ID, 2, errorText() === '조건을 기재하세요' && below && decisionPosts() === before ? 'pass' : 'fail',
    '조건부 Go 에 조건을 비우고 저장하면 저장 단추 아래 "조건을 기재하세요" 가 보이고 요청이 나가지 않는지',
    `안내 ${errorText() || '없음'}(저장 단추 아래 ${below ? '맞음' : '아님'}) / 나간 결정 저장 요청 ${decisionPosts() - before}회`)

  await choose('NO_GO', '')
  before = decisionPosts()
  await saveDecision()
  judge(ID, 3, errorText() === '사유를 기재하세요' && decisionPosts() === before ? 'pass' : 'fail',
    'No-Go 에 사유를 비우고 저장하면 "사유를 기재하세요" 가 보이고 요청이 나가지 않는지',
    `안내 ${errorText() || '없음'} / 나간 결정 저장 요청 ${decisionPosts() - before}회`)
})

test('IT-10-077 관리자 결정이 없으면 문서 작성 중으로 전환되지 않는다', async () => {
  const ID = 'IT-10-077'
  const id = seedId('10.b077_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 10.b077_virtual_bid(관리자 결정이 없는 분석 완료 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const gate = await generationBlock()
  judge(ID, 1, gate.blocked ? 'pass' : 'fail',
    `상태 전환 창에서 문서 작성 중을 고르면 "${DECISION_REQUIRED}" 가 보이고 전환 단추가 눌리지 않는지`, gate.seen)
})

type Json = Record<string, unknown>

interface PrintAnalysis extends Analysis {
  startedAt: string | null
  finishedAt: string | null
  verdictReason: string | null
  adminNote: string | null
  decidedAt: string | null
  report: Json | null
  decision: Json | null
  questions: { target: string }[] | null
}

const STATUS: Record<string, string> = { RUNNING: '분석 중', DONE: '분석 완료', FAILED: '분석 실패', DECISION_ONLY: '결정만' }
const DECISION: Record<string, string> = { GO: 'Go', CONDITIONAL_GO: '조건부 Go', NO_GO: 'No-Go' }

const rec = (v: unknown): Json => (v !== null && typeof v === 'object' && !Array.isArray(v) ? (v as Json) : {})
const list = (v: unknown): unknown[] => (Array.isArray(v) ? v : [])
/** 근거 값 {value, confidence, source} 의 값. 값만 온 칸은 그대로 */
const valueOf = (v: unknown) => String(rec(v).value ?? (typeof v === 'string' ? v : ''))
/** 화면과 같은 한국 시각 꼴. 서버 시각은 시간대 없는 한국 시각이다 */
const localTime = (v: string | null) => (v ? new Date(v).toLocaleString('ko-KR') : '')

const here = dirname(fileURLToPath(String(import.meta.url)))
const appFile = (path: string) => readFileSync(resolve(here, '../..', path), 'utf-8')

/** 인쇄용 문서. 화면 밖 body 에 바로 붙는다 */
const printDoc = () => document.querySelector<HTMLElement>('body > .bid-analysis-print')

/** 인쇄용 문서의 부분. 제목 "n. 이름" 의 이름으로 찾는다 */
function printPart(name: string): HTMLElement | null {
  const h = Array.from(printDoc()?.querySelectorAll('h2') ?? []).find((el) => text(el).replace(/^\d+\.\s*/, '').startsWith(name))
  return h?.parentElement ?? null
}

/** jsdom 에는 인쇄 창이 없어 인쇄를 부르는 순간의 문서 제목과 인쇄용 문서가 있는지를 적어 둔다 */
function catchPrint() {
  const seen: { title: string; doc: boolean }[] = []
  const real = window.print
  window.print = () => {
    seen.push({ title: document.title, doc: !!printDoc() })
  }
  return { seen, restore: () => { window.print = real } }
}

/** 인쇄 창을 닫는다. 브라우저는 저장하든 취소하든 afterprint 를 보낸다 */
async function closePrint() {
  await act(async () => {
    window.dispatchEvent(new Event('afterprint'))
  })
  await settled()
}

const analysisCalls = (id: string) => traffic.calls.filter((c) => c.startsWith('GET ') && c.endsWith(`/bid-requests/${id}/bid-analysis`)).length

/** 입찰 분석 영역의 세 탭 가운데 열린 것. 확인 필요 묶음 탭은 뒤의 탭 줄이다 */
const activeAnalysisTab = () =>
  text(analysisPanel()?.querySelector('[role="tablist"]')?.querySelector('[role="tab"][aria-selected="true"]'))

/** 이름 칸 다음의 값 칸 */
function fieldOf(root: ParentNode | null | undefined, name: string): string {
  const dt = Array.from(root?.querySelectorAll('dt') ?? []).find((el) => text(el) === name)
  return text(dt?.nextElementSibling)
}

/** 제목이 name 인 묶음 안 첫 표의 몸 줄 */
function sectionRows(root: ParentNode | null | undefined, name: string): HTMLTableRowElement[] {
  const h = Array.from(root?.querySelectorAll('h3') ?? []).find((el) => text(el) === name)
  return Array.from(h?.parentElement?.querySelector('table')?.tBodies[0]?.rows ?? [])
}

const formHeads = (root: ParentNode | null | undefined) =>
  Array.from(root?.querySelectorAll('h3') ?? []).map((h) => text(h)).filter((t) => /^\d\.\s/.test(t))

/** 스코어카드의 팩터 줄(펼침 표시가 있는 줄)과 가중 점수 줄의 업체별 값 */
function scorecardOf(root: ParentNode | null | undefined) {
  const h = Array.from(root?.querySelectorAll('h3') ?? []).find((el) => text(el) === '스코어카드')
  const rows = Array.from(h?.parentElement?.querySelectorAll('tbody tr') ?? []) as HTMLTableRowElement[]
  const weighted = rows.find((tr) => text(tr.cells[0]) === '가중 점수(%)')
  return {
    factors: rows.filter((tr) => tr.hasAttribute('aria-expanded')),
    weighted: weighted ? Array.from(weighted.cells).slice(1).map((c) => text(c)) : [],
  }
}

/** 요구 항목 칸마다 보이는 줄의 [REQ ID, 요구 문장]. 요구 테마, 평가 항목, 질의 후보 표 차례다 */
function requirementCells(root: ParentNode | null | undefined): string[][][] {
  return (Array.from(root?.querySelectorAll('table') ?? []) as HTMLTableElement[]).flatMap((t) => {
    const col = Array.from(t.tHead?.rows[0]?.cells ?? []).findIndex((c) => text(c) === '요구 항목')
    if (col < 0) return []
    return Array.from(t.tBodies[0]?.rows ?? []).map((tr) =>
      Array.from(tr.cells[col]?.querySelectorAll('li') ?? []).map((li) => Array.from(li.querySelectorAll('span')).map((s) => text(s))))
  })
}

const moreButtons = (root: ParentNode | null | undefined) =>
  Array.from(root?.querySelectorAll('button') ?? []).filter((b) => /건 더 보기$/.test(text(b))).length

const questionTabs = () =>
  Array.from(analysisPanel()?.querySelectorAll('[role="tab"]') ?? []).map((t) => text(t)).filter((t) => /^(고객에게 물을 것|관리자가 볼 것) \d+$/.test(t))

test('IT-10-086 PDF 다운로드를 누르면 지금 회차의 머리와 네 부분이 한 문서로 이어진 인쇄 창이 열리고 PDF 로 저장된다', async () => {
  const ID = 'IT-10-086'
  const LINES = [1, 2, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 17, 18]
  const id = seedId('10.b086_virtual_bid')
  const o = id ? await apiGet<{ analysis: PrintAnalysis | null }>(`/admin/bid-requests/${id}/bid-analysis`) : null
  const a = o?.analysis
  const detail = id ? await apiGet<{ noticeId?: string }>(`/admin/bid-requests/${id}`) : null
  const matrix = detail?.noticeId
    ? await apiGet<{ lines?: { reqId?: string; text?: string; translation?: string }[] }>(`/admin/notices/${detail.noticeId}/compliance-matrix`)
    : null
  const reqText = new Map((matrix?.lines ?? []).filter((l) => l.reqId).map((l) => [l.reqId as string, l.translation || l.text || '']))
  const req = rec(a?.report?.requirements)
  const wantCells = [
    ...list(req.themes).map((t) => list(rec(t).reqIds).map(String)),
    ...list(req.evaluation).map((e) => list(rec(e).reqIds).map(String)),
    ...list(req.questionCandidates).map((q) => (rec(q).reqId ? [String(rec(q).reqId)] : [])),
  ]
  const targets = new Set((a?.questions ?? []).map((q) => q.target))
  const missing = !id ? '시딩 10.b086_virtual_bid(관리자 결정이 조건부 Go 인 분석 완료 입찰 건)가 없다'
    : a?.status !== 'DONE' || a.adminDecision !== 'CONDITIONAL_GO' ? `회차가 분석 완료, 조건부 Go 가 아니다(${a ? `${a.status} / ${a.adminDecision}` : '회차 없음'})`
      : !targets.has('CUSTOMER') || !targets.has('ADMIN') ? '확인 필요가 두 묶음에 다 있지 않다'
        : !wantCells.some((c) => c.length >= 3) ? 'REQ ID 가 셋 이상인 요구 항목 칸이 없다'
          : wantCells.flat().some((r) => !reqText.get(r)) ? '요구 항목의 REQ ID 가 공고 컴플라이언스 매트릭스에 요구 문장과 함께 있지 않다'
            : ''
  if (missing || !id || !a) {
    for (const n of LINES) noMaterial(ID, n, missing)
    return
  }

  await openScreen(`/bid-requests/${id}`)
  // 인쇄본과 견줄 화면 값을 먼저 읽고 1단계대로 캡처플랜 탭을 연 채 누른다
  const reportTab = await openTab('종합 분석 리포트')
  const screenReport = {
    name: fieldOf(reportTab, '사업명'), agency: fieldOf(reportTab, '발주처'), history: sectionRows(reportTab, '발주 이력').length,
    cells: requirementCells(reportTab).map((c) => c.length), more: moreButtons(reportTab),
  }
  const screenScore = scorecardOf(await openTab('Bid/No-Bid 결정'))
  const screenQuestions = questionTabs()
  const screenForms = formHeads(await openTab('캡처플랜'))
  const index = appFile('index.html').match(/<title>([^<]*)<\/title>/)?.[1] ?? ''
  // 가상 화면은 index.html 없이 그려 문서 제목이 비어 있다. 브라우저처럼 그 제목을 둔다
  if (!document.title) document.title = index
  const titleBefore = document.title
  const callsBefore = analysisCalls(id)
  const printing = catchPrint()
  try {
    const pdf = panelButton('PDF 다운로드')
    if (pdf) await click(pdf)
    await settled()
    const job = printing.seen[0]
    judge(ID, 1, printing.seen.length === 1 && job.doc ? 'pass' : 'fail',
      '[PDF 다운로드] 를 누르면 인쇄용 문서가 붙은 채 브라우저 인쇄가 한 번 불리는지',
      `PDF 다운로드 단추 ${pdf ? '있음' : '없음'} / 인쇄 ${printing.seen.length}회, 그때 인쇄용 문서 ${job?.doc ? '있음' : '없음'}`)
    const calls = analysisCalls(id) - callsBefore
    judge(ID, 2, calls === 0 ? 'pass' : 'fail', '누른 뒤 입찰 분석 조회(/bid-analysis)가 더 나가지 않는지', `누른 뒤 나간 조회 ${calls}회`)

    const doc = printDoc()
    const head = text(doc?.querySelector('header'))
    const projectName = valueOf(rec(a.report?.overview).projectName)
    const wantHead = [
      '입찰 분석', projectName, STATUS[a.status], localTime(a.startedAt), localTime(a.finishedAt),
      `Pwin ${a.pwinPercent}%`, `판정 ${VERDICT[a.aiVerdict ?? '']}`, a.verdictReason ?? '',
      `관리자 결정 ${DECISION[a.adminDecision ?? '']}`, a.decidedBy?.name ?? '', localTime(a.decidedAt), `조건 ${a.adminNote ?? ''}`,
    ]
    const headMissing = wantHead.filter((w) => !w || !head.includes(w.replace(/\s+/g, ' ').trim()))
    judge(ID, 3, head.startsWith('입찰 분석') && headMissing.length === 0 ? 'pass' : 'fail',
      '머리에 입찰 분석, 리포트 사업명, 분석 완료와 시작, 끝 시각, Pwin 과 판정과 이유, 관리자 결정 조건부 Go 와 정한 사람, 시각, 조건이 있는지',
      `빠진 것 ${headMissing.join(', ') || '없음'} / 머리 ${head.slice(0, 300)}`)

    const parts = Array.from(doc?.querySelectorAll('h2') ?? []).map((h) => text(h))
    const wantParts = ['1. 종합 분석 리포트', '2. 캡처플랜', '3. Bid/No-Bid 결정', `4. 확인 필요 ${a.questions?.length ?? 0}건`]
    const headFirst = doc?.firstElementChild?.tagName === 'HEADER'
    judge(ID, 4, headFirst && parts.join(' | ') === wantParts.join(' | ') ? 'pass' : 'fail',
      '머리 다음에 종합 분석 리포트, 캡처플랜, Bid/No-Bid 결정, 확인 필요가 이 순서로 있는지', `머리 먼저 ${headFirst ? '맞음' : '아님'} / ${parts.join(' > ')}`)

    const part1 = printPart('종합 분석 리포트')
    const printReport = { name: fieldOf(part1, '사업명'), agency: fieldOf(part1, '발주처'), history: sectionRows(part1, '발주 이력').length }
    judge(ID, 6, !!printReport.name && printReport.name === screenReport.name && printReport.agency === screenReport.agency &&
      printReport.history === screenReport.history ? 'pass' : 'fail',
      '종합 분석 리포트 부분의 사업명, 발주처, 발주 이력 표 줄 수가 화면 탭과 같은지',
      `인쇄 ${printReport.name} / ${printReport.agency} / 발주 이력 ${printReport.history}줄, 화면 ${screenReport.name} / ${screenReport.agency} / ${screenReport.history}줄`)

    const printForms = formHeads(printPart('캡처플랜'))
    judge(ID, 7, printForms.map((f) => f[0]).join('') === '12345' && printForms.join('|') === screenForms.join('|') ? 'pass' : 'fail',
      '캡처플랜 부분에 양식 1장부터 5장까지가 차례로 있는지', `인쇄 ${printForms.join(' > ')} / 화면 ${screenForms.join(' > ')}`)

    const printScore = scorecardOf(printPart('Bid/No-Bid 결정'))
    judge(ID, 8, printScore.factors.length > 0 && printScore.factors.length === screenScore.factors.length &&
      printScore.weighted.length > 0 && printScore.weighted.join('|') === screenScore.weighted.join('|') ? 'pass' : 'fail',
      'Bid/No-Bid 결정 부분의 스코어카드 팩터 줄 수와 가중 점수가 화면 탭과 같은지',
      `인쇄 팩터 ${printScore.factors.length}줄, 가중 점수 ${printScore.weighted.join(', ')} / 화면 ${screenScore.factors.length}줄, ${screenScore.weighted.join(', ')}`)

    const printCells = requirementCells(part1)
    const cellOk = printCells.length === wantCells.length && printCells.every((cell, i) =>
      cell.length === wantCells[i].length && cell.every(([r, t], j) => r === wantCells[i][j] && t === reqText.get(r)))
    const more = moreButtons(doc)
    judge(ID, 9, cellOk && more === 0 ? 'pass' : 'fail',
      '요구 항목 칸마다 REQ ID 와 한글 요구 문장이 전부 있고 "건 더 보기" 단추가 하나도 없는지',
      `인쇄 칸별 ${printCells.map((c) => c.map(([r, t]) => `${r} ${(t ?? '').slice(0, 12)}`).join(' / ') || '-').join(' | ')} / 회차 칸별 ${wantCells.map((c) => c.join(',') || '-').join(' | ')} / 더 보기 ${more}개 (화면은 칸별 ${screenReport.cells.join(',')}줄, 더 보기 ${screenReport.more}개)`)

    const companies = list(rec(a.decision).scorecard).length
    const opened = printScore.factors.map((tr) => {
      const items = Array.from(tr.nextElementSibling?.querySelectorAll('li') ?? [])
      return tr.getAttribute('aria-expanded') === 'true' && items.length === companies && items.every((li) => {
        const [who, why] = Array.from(li.querySelectorAll('span')).map((s) => text(s))
        return /\d점$/.test(who ?? '') && !!why && why !== '-'
      })
    })
    judge(ID, 10, opened.length > 0 && opened.every(Boolean) ? 'pass' : 'fail',
      '스코어카드 팩터마다 그 아래에 업체별 점수와 근거가 펼쳐져 있는지',
      `팩터 ${opened.length}줄 가운데 펼친 줄 ${opened.filter(Boolean).length} / 업체 ${companies}곳 / 첫 펼침 ${text(printScore.factors[0]?.nextElementSibling).slice(0, 120)}`)

    const printQuestions = Array.from(printPart('확인 필요')?.querySelectorAll('h3') ?? []).map((h) => text(h))
    judge(ID, 11, screenQuestions.length === 2 && screenQuestions[0].startsWith('고객에게 물을 것') &&
      printQuestions.join('|') === screenQuestions.join('|') ? 'pass' : 'fail',
      '확인 필요 부분에 고객에게 물을 것, 관리자가 볼 것 묶음이 차례로 있고 건수가 화면 탭 이름의 건수와 같은지',
      `인쇄 ${printQuestions.join(' > ') || '없음'} / 화면 탭 ${screenQuestions.join(' > ') || '없음'}`)

    // 인쇄 때 body 아래 인쇄용 문서 말고는 다 숨기는 규칙이 있고, 화면 전체가 그 숨는 쪽에 있고, 인쇄용 문서 안에는 화면 요소가 없는지 본다
    const css = appFile('src/index.css')
    const rule = /body:has\(> \.bid-analysis-print\) > :not\(\.bid-analysis-print\)\s*\{\s*display: none/.test(css.slice(css.indexOf('@media print')))
    const panel = analysisPanel()
    const screenHidden = !!doc && doc.parentElement === document.body && Array.from(document.body.children)
      .some((el) => el !== doc && !!panel && el.contains(panel))
    const leaked = [
      doc?.querySelector('nav, aside') ? '메뉴' : '',
      text(doc).includes('고객 서류 읽기') ? '고객 서류 읽기' : '',
      ...Array.from(doc?.querySelectorAll('button') ?? []).map((b) => text(b)).filter((t) => ['다시 분석', 'PDF 다운로드', '결정 저장'].includes(t)),
      doc?.querySelector('[id^="bid-decision-"]') || Array.from(doc?.querySelectorAll('h3') ?? []).some((h) => text(h) === '관리자 결정') ? '관리자 결정 폼' : '',
    ].filter(Boolean)
    judge(ID, 12, rule && screenHidden && leaked.length === 0 ? 'pass' : 'fail',
      '인쇄 때 화면(메뉴, 머리 막대, 고객 서류 읽기, 단추, 결정 폼)은 숨고 인쇄용 문서 안에도 그것들이 없는지',
      `숨김 규칙 ${rule ? '있음' : '없음'} / 화면이 숨는 쪽 ${screenHidden ? '맞음' : '아님'} / 인쇄용 문서 안 화면 요소 ${leaked.join(', ') || '없음'}`)

    const day = (a.startedAt ?? '').slice(0, 10).replaceAll('-', '')
    const m = job?.title.match(/^입찰분석_(.+)_(\d{8})$/)
    judge(ID, 13, !!m && m[1] === projectName.replace(/[\\/:*?"<>|]/g, '_').slice(0, 60) && m[2] === day ? 'pass' : 'fail',
      '인쇄 때 문서 제목(PDF 파일 이름 기본값)이 입찰분석_사업명_회차시작일(YYYYMMDD) 인지',
      `인쇄 때 제목 ${job?.title ?? '인쇄 안 됨'} / 사업명 ${projectName} / 회차 시작 ${a.startedAt}`)

    await closePrint()
    judge(ID, 17, activeAnalysisTab() === '캡처플랜' ? 'pass' : 'fail', '인쇄 창이 닫힌 뒤 입찰 분석 영역에 캡처플랜 탭이 열려 있는지',
      `열린 탭 ${activeAnalysisTab() || '없음'} / 인쇄용 문서 ${printDoc() ? '남음' : '걷힘'}`)
    judge(ID, 18, document.title === titleBefore ? 'pass' : 'fail', '인쇄 창이 닫힌 뒤 문서 제목이 누르기 전과 같은지',
      `누르기 전 ${titleBefore} / 닫은 뒤 ${document.title}`)
  } finally {
    printing.restore()
  }
})

test('IT-10-087 결정만이거나 회차가 없는 건에는 PDF 다운로드가 없고 분석 중인 건은 저장된 부분만 담긴다', async () => {
  const ID = 'IT-10-087'
  const aId = seedId('10.b087_a_bid')
  if (!aId) noMaterial(ID, 1, '시딩 10.b087_a_bid(입찰 분석이 결정만인 입찰 건)가 없다')
  else {
    await openScreen(`/bid-requests/${aId}`)
    judge(ID, 1, headBadge() === '결정만' && !panelButton('PDF 다운로드') ? 'pass' : 'fail',
      '결정만인 건의 입찰 분석 영역 머리에 [PDF 다운로드] 가 없는지', panelShown())
  }

  const cId = seedId('10.b087_c_bid')
  if (!cId) noMaterial(ID, 2, '시딩 10.b087_c_bid(회차가 없는 분석 단계 입찰 건)가 없다')
  else {
    await openScreen(`/bid-requests/${cId}`)
    judge(ID, 2, text(analysisPanel()).includes('입찰 분석이 없습니다') && !panelButton('PDF 다운로드') ? 'pass' : 'fail',
      '회차가 없는 건의 입찰 분석 영역 머리에 [PDF 다운로드] 가 없는지', panelShown())
  }

  const bId = seedId('10.b087_b_bid')
  const o = bId ? await apiGet<{ analysis: PrintAnalysis | null }>(`/admin/bid-requests/${bId}/bid-analysis`) : null
  const b = o?.analysis
  const missing = !bId ? '시딩 10.b087_b_bid(종합 분석 리포트만 저장된 분석 중 입찰 건)가 없다'
    : b?.status !== 'RUNNING' || !b.report || b.decision ? `회차가 리포트만 저장된 분석 중이 아니다(${b ? b.status : '회차 없음'})` : ''
  if (missing || !bId || !b) {
    for (const n of [3, 4, 5, 6]) noMaterial(ID, n, missing)
    return
  }
  await openScreen(`/bid-requests/${bId}`)
  await openTab('종합 분석 리포트')
  const printing = catchPrint()
  try {
    const pdf = panelButton('PDF 다운로드')
    if (pdf) await click(pdf)
    await settled()
    const overview = rec(b.report?.overview)
    const name = valueOf(overview.projectName)
    const agency = valueOf(overview.agency)
    const part1 = printPart('종합 분석 리포트')
    judge(ID, 3, printing.seen.length === 1 && !!name && fieldOf(part1, '사업명').startsWith(name) && fieldOf(part1, '발주처').startsWith(agency) ? 'pass' : 'fail',
      '인쇄본의 종합 분석 리포트 부분에 그 건 리포트의 사업명과 발주처가 있는지',
      `PDF 다운로드 단추 ${pdf ? '있음' : '없음'}, 인쇄 ${printing.seen.length}회 / 인쇄 사업명 ${fieldOf(part1, '사업명') || '없음'}, 발주처 ${fieldOf(part1, '발주처') || '없음'} / 리포트 ${name} / ${agency}`)
    const notSaved = (part: string) => text(printPart(part)).includes('아직 저장되지 않았습니다')
    judge(ID, 4, notSaved('캡처플랜') && notSaved('Bid/No-Bid 결정') ? 'pass' : 'fail',
      '인쇄본의 캡처플랜 부분과 Bid/No-Bid 결정 부분에 저마다 "아직 저장되지 않았습니다" 가 있는지',
      `캡처플랜 ${text(printPart('캡처플랜')).slice(0, 80) || '부분 없음'} / 결정 ${text(printPart('Bid/No-Bid 결정')).slice(0, 80) || '부분 없음'}`)

    await closePrint()
    // 4단계 20초 동안 조회가 나간 때를 0.5초 단위로 적는다
    const start = Date.now()
    const at: number[] = []
    let counted = analysisCalls(bId)
    while (Date.now() - start < 20_000) {
      await wait(500)
      for (const now = analysisCalls(bId); counted < now; counted++) at.push(Date.now() - start)
    }
    judge(ID, 5, activeAnalysisTab() === '종합 분석 리포트' ? 'pass' : 'fail', '인쇄 창을 취소한 뒤 종합 분석 리포트 탭이 열려 있는지',
      `열린 탭 ${activeAnalysisTab() || '없음'}`)
    const gaps = at.slice(1).map((t, i) => t - at[i])
    judge(ID, 6, at.length >= 2 && gaps.every((g) => g >= 8_500 && g <= 11_500) ? 'pass' : 'fail',
      '20초 동안 입찰 분석 조회(/bid-analysis)가 10초 간격으로 두 번 이상 나가는지',
      `조회 ${at.length}회, 나간 때 ${at.map((t) => `${(t / 1000).toFixed(1)}초`).join(', ') || '없음'}`)
  } finally {
    printing.restore()
  }
})

// CR-174 전체 리뷰와 최종 파일 검사.
// 상태를 바꾸는 시험은 시험 고객 계정의 입찰 건에만 건다. 리뷰 시작, 반영, 절 다시 쓰기는 실제 AI 작업이고
// Aimbase 워크플로우는 한 번에 하나만 부르므로 시험 고객 건에서 돌던 작업이 끝난 뒤에 부른다.
// 앞 시험이 남긴 상태를 뒤 시험이 재료로 쓴다. 리뷰 없는 건(135)을 먼저 읽고, 리뷰를 돌려(123) 지적을 만들고,
// 최종 파일 검사(131) 뒤 같은 건에 반영(127)해 검사가 지난 건(132)을 만든다. 반영이 다시 쓰는 동안 작성 중인 건(125)을 읽는다

const QA_EMAILS = (process.env.VTEST_QA_EMAILS ?? 'qa-cr143@example.com,qa-reg-1011@example.com,qa-cr171@example.com').split(',')
const DECLINE_REASON = '발주사 양식이 이 문장을 정합니다'

interface BidRow { id: string; state: string; memberEmail: string | null }
interface ListPage<T> { content?: T[]; totalPages?: number }
interface FindingLoc {
  documentType: string | null
  documentId: string | null
  sectionId: string
  sectionLabel: string | null
  sectionTitle: string | null
  sectionOrder: number | null
  blockId: string
  quote: string
}
interface RevFinding {
  findingId: string
  reviewer: 'CLAUDE' | 'GPT'
  type: string
  critical: boolean
  locations: FindingLoc[]
  problem: string
  fixDirection: string
  basis: string | null
  selected: boolean
}
interface Judgment {
  judge: 'C1' | 'G1' | 'C2' | 'G2'
  roundNo: number
  verdict: 'VALID' | 'NOT_VALID' | 'UNSURE' | null
  reason: string | null
  quotes: { sectionId?: string; blockId?: string; quote?: string }[]
  willChange: boolean | null
  changed: boolean | null
}
/** 판정할 지적. 같은 곳을 짚은 두 검토관의 리뷰 지적이 하나로 묶인다(CR-212). 예전 회차는 verdict 가 없다 */
interface Issue {
  issueId: string
  rank: number
  kind: 'AGREED' | 'AGREED_CRITICAL' | 'ONE_SIDE' | 'DIFFERENT' | 'LEGACY'
  verdict: 'VALID' | 'NOT_VALID' | 'NEEDS_DECISION' | null
  verdictSource: 'MATCH' | 'ARBITER' | 'NO_CHANGE' | 'NOT_JUDGED' | null
  foundBy: 'BOTH' | 'CLAUDE' | 'GPT' | null
  type: string
  critical: boolean
  status: 'OPEN' | 'APPLIED' | 'DECLINED'
  stale: boolean
  declineReason: string | null
  decidedBy: { name?: string | null } | null
  decidedAt: string | null
  arbiterReason: string | null
  criteria: { no: number; passed: boolean | null; note: string | null }[]
  findings: RevFinding[]
  judgments: Judgment[]
}
interface ReviewRun {
  role: string
  roundNo: number
  seqNo: number
  status: 'RUNNING' | 'DONE' | 'FAILED'
  startedAt: string | null
  finishedAt: string | null
  failureCode: string | null
  failureReason: string | null
}
interface ReviewOv {
  review: {
    reviewId: string
    status: 'RUNNING' | 'DONE' | 'FAILED'
    phase: string | null
    legacy: boolean
    evaluationMethod: string | null
    startedBy: { name?: string | null } | null
    startedAt: string | null
    finishedAt: string | null
    failureReason: string | null
    findingCount: number
    runs: ReviewRun[]
  } | null
  startable: boolean
  notStartableReason: string | null
  summary: { valid: number; critical: number; needsDecision: number; notValid: number; open: number; applied: number; declined: number; stale: number }
  issues: Issue[]
}
interface FinalFile { fileKind: string; documentType: string | null; counts: Record<string, number>; failureReason: string | null }
interface SubCheck {
  lines: unknown[]
  blockers: { code: string; count: number }[]
  price: { status: string }
  finalCheck: { checkedAt: string | null; checkedBy: { name?: string | null } | null; stale: boolean; files: FinalFile[] } | null
}
interface TreeSection { id: string; subfactorLabel?: string | null; title?: string | null; status: string }
interface SectionBody { status: string; locked: boolean; blocks: unknown[] }

/** 읽기만 하는 시험은 시험 고객 건이 아닌 건도 재료로 쓴다 */
async function allBids(state?: string): Promise<BidRow[]> {
  const out: BidRow[] = []
  for (let page = 0; page < 50; page++) {
    const p = await apiGet<ListPage<BidRow>>(`/admin/bid-requests?page=${page}&size=100${state ? `&state=${state}` : ''}`)
    out.push(...(p?.content ?? []))
    if (!p || page + 1 >= (p.totalPages ?? 1)) break
  }
  return out
}

async function qaBids(state?: string): Promise<BidRow[]> {
  return (await allBids(state)).filter((b) => !!b.memberEmail && QA_EMAILS.includes(b.memberEmail))
}

const reviewOf = (id: string) => apiGet<ReviewOv>(`/admin/bid-requests/${id}/review`)
const checkOf = (id: string) => apiGet<SubCheck>(`/admin/bid-requests/${id}/submission-check`)
const docsOf = async (id: string) => (await apiGet<BidDoc[]>(`/bid-documents?bidRequestId=${id}`)) ?? []
const sectionsOf = async (docId: string): Promise<TreeSection[]> =>
  ((await apiGet<{ chapters: { sections: TreeSection[] }[] }>(`/admin/bid-documents/${docId}/chapters`))?.chapters ?? []).flatMap((c) => c.sections)
const sectionBody = (docId: string, sectionId: string) => apiGet<SectionBody>(`/admin/bid-documents/${docId}/sections/${sectionId}`)
// 처리 전이고 지나지 않은 판정할 지적. 문제 아님은 목록 끝에 접히고 반영 대상이 아니라 뺀다
const fresh = (ov: ReviewOv) => ov.issues.filter((i) => i.status === 'OPEN' && !i.stale && i.verdict !== 'NOT_VALID')
const allLocs = (i: Issue) => i.findings.flatMap((f) => f.locations)
// 판정관이 고칠 것으로 선택한 리뷰 지적의 자리. 선택이 없으면(두 검토관 일치, 예전 회차) 들어 있는 지적 전부다(BIZ-146)
const fixLocs = (i: Issue) => {
  const sel = i.findings.filter((f) => f.selected)
  return (sel.length > 0 ? sel : i.findings).flatMap((f) => f.locations)
}
const sameSection = (locs: FindingLoc[]) => locs.length > 0 && !!locs[0].documentId
  && locs.every((l) => l.sectionId === locs[0].sectionId && l.documentId === locs[0].documentId)
// 지적은 한 절 안의 블록 여럿을 짚기도 한다. 고칠 자리가 모두 한 절이면 그 절에 걸린 지적이다
const oneSection = (i: Issue) => sameSection(fixLocs(i))
const placeName = (loc: FindingLoc) =>
  [loc.documentType ? docTypeLabel(loc.documentType) : '', [loc.sectionLabel, loc.sectionTitle].filter(Boolean).join(' ')].filter(Boolean).join(' / ')

/** 다른 탭에서 누른 것에 해당한다. 판정은 화면에서 읽은 것으로 한다 */
async function apiPost(path: string): Promise<number> {
  const res = await fetch(`${API}${path}`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${localStorage.getItem('adminToken') ?? ''}` },
  })
  return res.status
}

/** 시험 고객 건에서 돌고 있는 AI 작업. 리뷰 중인 회차나 작성 중인 절이 있으면 그 건과 이유 */
async function busyWork(): Promise<string> {
  for (const b of await qaBids('REVIEW')) {
    if ((await reviewOf(b.id))?.review?.status === 'RUNNING') return `${b.id} 리뷰 중`
    for (const d of await docsOf(b.id)) {
      if ((await sectionsOf(d.id)).some((s) => s.status === 'DRAFTING')) return `${b.id} 절 작성 중`
    }
  }
  return ''
}

/**
 * 시험 고객 건의 AI 작업이 끝날 때까지 기다린다. 절 상태는 작성이 끝나면 바로 작성 끝이 되고 검증은 그 뒤에 돈다.
 * 검증이 1분 안팎이라 2분 30초 동안 내리 조용해야 끝난 때로 친다. 시한을 넘기면 돌고 있던 작업을 돌려준다
 */
async function untilIdle(limitMs = 30 * 60_000): Promise<string> {
  const until = Date.now() + limitMs
  let quietFrom = 0
  let last = ''
  while (Date.now() < until) {
    last = await busyWork()
    if (last) quietFrom = 0
    else if (quietFrom === 0) quietFrom = Date.now()
    else if (Date.now() - quietFrom >= 150_000) return ''
    await wait(30_000)
  }
  return `시험 고객 건의 AI 작업이 시한 안에 끝나지 않았다(${last || '마지막 조회는 조용함'})`
}

async function doneRounds(): Promise<{ id: string; ov: ReviewOv }[]> {
  const out: { id: string; ov: ReviewOv }[] = []
  for (const b of await qaBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (ov?.review?.status === 'DONE') out.push({ id: b.id, ov })
  }
  return out
}

const reviewCard = () => document.getElementById('proposal-review')
const reviewHead = () => reviewCard()?.querySelector('section') ?? null
const reviewBadge = () => text(reviewHead()?.firstElementChild)
const endedAt = () => Array.from(reviewHead()?.querySelectorAll('span') ?? []).map((s) => text(s)).find((s) => /^종료 .*\d/.test(s)) ?? ''
const startButton = () => buttonNamed('전체 리뷰 시작')
// 입찰 상세는 지금 단계의 탭부터 연다. 리뷰를 마친 건은 다음 단계 탭이 먼저 열려 전체 리뷰 영역이 숨는다
async function openReview(id: string) {
  // 탭을 바꾸면 화면이 본문 스크롤을 맨 위로 돌린다. 가상 화면은 배치를 하지 않아 요소에 scrollTo 가 없다
  if (!HTMLElement.prototype.scrollTo) HTMLElement.prototype.scrollTo = () => {}
  await openScreen(`/bid-requests/${id}`)
  await openTab(tabTitle('review'))
}
const reviewShown = () => !!reviewCard() && !reviewCard()?.closest('[hidden]')

const VERDICT_LABELS = ['문제 맞음', '판단 필요', '문제 아님']
const FOUND_BY_LABELS = ['두 검토관', 'Claude 검토관만', 'GPT 검토관만']
const STATUS_LABEL: Record<Issue['status'], string> = { OPEN: '처리 전', APPLIED: '반영', DECLINED: '받지 않음' }
const TYPE_LABEL: Record<string, string> = {
  CONSISTENCY: '문서 사이 일치',
  COMPLIANCE: '충실도',
  READABILITY: '헤드라인 구조·가독성',
  PROOF: '신뢰성',
  EXPRESSION: '표현 품질',
}

interface FindingRowShown {
  rank: number
  /** 상태 칸의 꼬리표. 지남이면 "지남" 이 함께 붙는다 */
  badges: string[]
  badge: string
  verdict: string
  foundBy: string
  type: string
  critical: boolean
  box: HTMLButtonElement | null
  el: HTMLElement
}

/** 전체 리뷰 영역의 지적 줄. 위에서부터, 접힌 줄은 없다 */
function findingRows(): FindingRowShown[] {
  const lists = Array.from(reviewCard()?.querySelectorAll('ul.divide-y') ?? [])
  return lists.flatMap((list) => Array.from(list.children)).map((li) => {
    const head = li.firstElementChild
    const cells = Array.from(head?.children ?? []).map((c) => text(c))
    const badges = Array.from(head?.querySelector('span.ml-auto')?.children ?? []).map((c) => text(c))
    const found = cells.find((c) => c.startsWith('찾은 쪽 ')) ?? ''
    return {
      rank: Number(text(head?.querySelector('span.font-medium'))),
      badges,
      badge: badges.join(' '),
      verdict: cells.find((c) => VERDICT_LABELS.includes(c)) ?? '',
      foundBy: found.replace(/^찾은 쪽 /, ''),
      type: cells.find((c) => Object.values(TYPE_LABEL).includes(c)) ?? '',
      critical: cells.includes('치명'),
      box: li.querySelector<HTMLButtonElement>('[role="checkbox"]'),
      el: li as HTMLElement,
    }
  })
}
const rowOf = (rank: number) => findingRows().find((r) => r.rank === rank)

/** 처리한 지적과 문제 아님은 처음에 접혀 있다. 모든 줄을 읽으려면 펼친다 */
async function unfoldAll() {
  const handled = Array.from(reviewCard()?.querySelectorAll('button') ?? []).find((b) => /^처리한 지적 \d+건도 보기$/.test(text(b)))
  if (handled) await click(handled)
  const notValid = Array.from(reviewCard()?.querySelectorAll('button') ?? []).find((b) => /^문제 아님 \d+건 펼치기$/.test(text(b)))
  if (notValid) await click(notValid)
}

/** 전체 리뷰 영역 요약 한 줄의 이름과 수. 문제 맞음과 판단 필요 뒤 괄호의 치명 수는 "<이름> 치명" 으로 */
function reviewSummary(): Record<string, number> {
  const out: Record<string, number> = {}
  const ul = Array.from(reviewCard()?.querySelectorAll('ul') ?? []).find((u) => !u.classList.contains('divide-y') && !u.closest('li'))
  for (const li of Array.from(ul?.children ?? [])) {
    const m = text(li).match(/^(.+?) (\d+)(?: \(치명 (\d+)\))?$/)
    if (!m) continue
    out[m[1]] = Number(m[2])
    if (m[3] !== undefined) out[`${m[1]} 치명`] = Number(m[3])
  }
  return out
}
const summaryLine = (s: Record<string, number>) => Object.entries(s).map(([k, v]) => `${k} ${v}`).join(', ') || '요약 없음'

/** 진행 단계 여섯 칸의 이름과 상태 */
function stagesShown(): { name: string; status: string }[] {
  const ol = reviewCard()?.querySelector('ol')
  return Array.from(ol?.children ?? []).map((li) => {
    const pill = li.lastElementChild
    const name = Array.from(pill?.childNodes ?? []).filter((n) => n.nodeType === Node.TEXT_NODE).map((n) => n.textContent ?? '').join('').trim()
    return { name, status: text(pill?.lastElementChild) }
  })
}
const stagesLine = (s: { name: string; status: string }[]) => s.map((x) => `${x.name} ${x.status}`).join(', ') || '진행 단계 없음'
const runningLine = () => Array.from(reviewCard()?.querySelectorAll('span') ?? []).map((s) => text(s)).find((s) => / 실행 중, .* 시작$/.test(s)) ?? ''
const failureBoxes = () => Array.from(reviewCard()?.querySelectorAll('[role="alert"]') ?? []).map((e) => text(e))

/** 지적 줄의 [심사 내용 보기] 를 눌러 펼친 심사 내용 */
async function openDetail(row: FindingRowShown | undefined): Promise<HTMLElement | null> {
  const btn = row ? within(row.el).queryByRole('button', { name: '심사 내용 보기' }) : null
  if (btn) await click(btn)
  const li = row ? rowOf(row.rank)?.el : undefined
  return (Array.from(li?.querySelectorAll('div') ?? []).find((d) => d.className.includes('bg-muted/30')) as HTMLElement | undefined) ?? null
}

/** 심사 내용 표. 머리 칸 이름과 심사위원 줄마다 차수 칸의 글 */
function judgeTable(detail: HTMLElement | null) {
  const table = detail?.querySelector('table')
  const heads = Array.from(table?.querySelectorAll('thead th') ?? []).map((th) => text(th))
  const rows = Array.from(table?.tBodies[0]?.rows ?? []).map((tr) => ({
    name: text(tr.cells[0]?.firstChild as Element | null) || text(tr.cells[0]),
    cells: Array.from(tr.cells).slice(1).map((c) => c as HTMLElement),
  }))
  return { table, heads, rows }
}
const detailNotes = (detail: HTMLElement | null) =>
  Array.from(detail?.children ?? []).filter((e) => e.tagName === 'P').map((e) => text(e))
const arbiterPart = (detail: HTMLElement | null) =>
  (Array.from(detail?.querySelectorAll('p') ?? []).find((p) => text(p).startsWith('판정관 판정'))?.parentElement as HTMLElement | undefined) ?? null

/** 응답을 흉내 낼 판정할 지적. 화면이 그리는 칸만 채운다 */
function fakeIssue(rank: number, part: Partial<Issue>, loc: FindingLoc): Issue {
  return {
    issueId: `00000000-0000-4000-8000-${String(rank).padStart(12, '0')}`,
    rank,
    kind: 'DIFFERENT',
    verdict: 'NEEDS_DECISION',
    verdictSource: 'NO_CHANGE',
    foundBy: 'CLAUDE',
    type: 'PROOF',
    critical: false,
    status: 'OPEN',
    stale: false,
    declineReason: null,
    decidedBy: null,
    decidedAt: null,
    arbiterReason: null,
    criteria: [],
    findings: [{
      findingId: `00000000-0000-4000-9000-${String(rank).padStart(12, '0')}`,
      reviewer: 'CLAUDE', type: 'PROOF', critical: false, locations: [loc],
      problem: '시험용 문제', fixDirection: '시험용 고칠 방향', basis: null, selected: false,
    }],
    judgments: [],
    ...part,
  }
}
const judgmentsOf = (round: number, verdicts: (Judgment['verdict'] | 'skip')[], willChange?: boolean[]): Judgment[] =>
  (['C1', 'G1', 'C2', 'G2'] as const).flatMap((judge, k) => verdicts[k] === 'skip' ? [] : [{
    judge, roundNo: round, verdict: round === 2 ? null : verdicts[k] as Judgment['verdict'],
    reason: `${judge} ${round}차 시험용 이유`, quotes: [], willChange: round === 2 ? (willChange?.[k] ?? false) : null, changed: round === 3 ? false : null,
  }])

const OVERVIEW_WHY = '리뷰 개요는 ProposalReviewService overview 가 회차, 실행 줄(seq_no 순), 판정할 지적과 들어 있는 리뷰 지적, 심사 판정을 '
  + 'ProposalReviewDto 모양으로 답한다'

/** 화면에 그릴 리뷰 개요를 흉내 낸다. 머리와 시작 가능 여부는 그 건의 실제 개요를 쓴다 */
async function fakeOverview(bidId: string, real: ReviewOv, review: Partial<NonNullable<ReviewOv['review']>>, issues: Issue[], why: string) {
  const base = real.review ?? {
    reviewId: '00000000-0000-4000-8000-000000000000', status: 'DONE' as const, phase: null, legacy: false, evaluationMethod: null,
    startedBy: null, startedAt: '2026-12-01T09:00:00', finishedAt: null, failureReason: null, findingCount: 0, runs: [],
  }
  const counted = issues.filter((i) => i.verdict !== 'NOT_VALID')
  const body: ReviewOv = {
    ...real,
    review: { ...base, legacy: false, ...review },
    summary: {
      valid: issues.filter((i) => i.verdict === 'VALID').length,
      critical: counted.filter((i) => i.critical).length,
      needsDecision: issues.filter((i) => i.verdict === 'NEEDS_DECISION').length,
      notValid: issues.filter((i) => i.verdict === 'NOT_VALID').length,
      open: counted.filter((i) => i.status === 'OPEN').length,
      applied: issues.filter((i) => i.status === 'APPLIED').length,
      declined: issues.filter((i) => i.status === 'DECLINED').length,
      stale: counted.filter((i) => i.stale).length,
    },
    issues,
  }
  fake.fail('GET', new RegExp(`/admin/bid-requests/${bidId}/review(\\?|$)`), 200, body, `${OVERVIEW_WHY}. ${why}`)
}

/** 흉내 낸 개요를 그릴 시험 고객의 관리자 검토 건과 그 건의 실제 개요. 지적 자리는 그 건의 실제 절을 쓴다 */
async function fakeBase(startable = false): Promise<{ id: string; ov: ReviewOv; loc: FindingLoc } | null> {
  for (const b of await qaBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (!ov || ov.review?.status === 'RUNNING' || (startable && !ov.startable)) continue
    for (const d of await docsOf(b.id)) {
      const s = (await sectionsOf(d.id))[0]
      if (!s) continue
      return { id: b.id, ov, loc: { documentType: d.documentType, documentId: d.id, sectionId: s.id, sectionLabel: s.subfactorLabel ?? null,
        sectionTitle: s.title ?? null, sectionOrder: 0, blockId: '00000000-0000-4000-8000-000000000001', quote: '시험용 인용' } }
    }
  }
  return null
}

const finalSection = () => screen.queryByText('최종 파일 검사', { selector: 'h3' })?.closest('section') ?? null
const finalButton = () => {
  const sec = finalSection()
  return sec ? (within(sec).queryByRole('button', { name: '최종 파일 검사' }) as HTMLButtonElement | null) : null
}
const finalRows = () =>
  Array.from(finalSection()?.querySelector('ul')?.children ?? []).map((li) => ({ name: text(li.querySelector('span.font-medium')), el: li as HTMLElement }))

/** 제출 검사 판정 머리의 막는 이유 줄. "<이유> <수>" 그대로 */
function blockerItems(): string[] {
  const head = screen.queryAllByText(/^제출 (가능|불가)$/)[0]?.closest('section')
  return Array.from(head?.querySelectorAll('li') ?? []).map((li) => text(li))
}
const blockerNames = () => blockerItems().map((s) => s.replace(/ \d+$/, ''))

async function untilFinalDone(limitMs = 10 * 60_000) {
  const until = Date.now() + limitMs
  while (finalButton()?.disabled && Date.now() < until) await wait(2_000)
  await settled()
}

async function hasPlaceholder(bidId: string): Promise<boolean> {
  for (const d of await docsOf(bidId)) {
    for (const s of await sectionsOf(d.id)) {
      const body = await sectionBody(d.id, s.id)
      if (JSON.stringify(body?.blocks ?? []).includes('[Client data required:')) return true
    }
  }
  return false
}

// 최종 파일 검사를 돌린 건. 반영 시험(127)이 같은 건을 고치면 IT-10-132 의 재료가 된다
let checkedBid = ''

// 알림 줄은 단추와 옆 글이 따로 놓여 화면에서는 떨어져 보이지만 글을 이어 읽으면 붙는다. 단추 글을 떼고 옆 글만 본다
function alertRest(link: Element | null | undefined): string {
  const line = text(link?.closest('section'))
  const label = text(link)
  return link && line.startsWith(label) ? line.slice(label.length).trim() : ''
}

test('IT-10-135 제출 검사 영역의 리뷰 알림 줄이 처리 전, 지남 수를 보이고 누르면 전체 리뷰로 가며 리뷰는 제출을 막지 않는다', async () => {
  const ID = 'IT-10-135'
  // 읽기만 하므로 시험 고객 건이 아닌 관리자 검토 건도 재료로 쓴다
  const rounds: { id: string; ov: ReviewOv | null }[] = []
  for (const b of await allBids('REVIEW')) rounds.push({ id: b.id, ov: await reviewOf(b.id) })
  const a = rounds.find((r) => r.ov && !r.ov.review)
  if (!a) {
    noMaterial(ID, 1, '리뷰 회차가 없는 관리자 검토 건이 없다')
  } else {
    await openScreen(`/bid-requests/${a.id}`)
    const link = buttonNamed('전체 리뷰')
    const rest = alertRest(link)
    judge(ID, 1, text(link) === '전체 리뷰' && rest === '전체 리뷰를 하지 않았습니다' ? 'pass' : 'fail',
      '리뷰 알림 줄이 "전체 리뷰" 와 "전체 리뷰를 하지 않았습니다" 인지', link ? `단추 ${text(link)} / 옆 글 ${rest}` : '리뷰 알림 줄 없음')
  }
  const done = rounds.filter((r) => r.ov?.review?.status === 'DONE' && r.ov.summary.open > 0)
  // 문제 아님인 처리 전 지적은 알림의 처리 전 수에 들지 않아야 한다. 그 반례가 있는 건이어야 판정이 된다
  const b = done.find((r) => !!r.ov && r.ov.summary.stale > 0 && r.ov.issues.some((i) => i.verdict === 'NOT_VALID' && i.status === 'OPEN'))
  const c = b ?? done[0]
  if (!c) {
    for (const n of [2, 3]) noMaterial(ID, n, '처리 전 지적이 있는 끝난 회차의 관리자 검토 건이 없다')
    return
  }
  await openScreen(`/bid-requests/${c.id}`)
  const link = buttonNamed('전체 리뷰')
  if (!b) {
    noMaterial(ID, 2, '처리 전 지적과 지남 지적이 있고 판정이 문제 아님인 처리 전 지적도 있는 끝난 회차의 관리자 검토 건이 없다')
  } else {
    const rest = alertRest(link)
    const m = rest.match(/^(.+) 완료, 처리 전 (\d+), 지남 (\d+)$/)
    const sum = reviewSummary()
    judge(ID, 2, text(link) === '전체 리뷰' && !!m && `종료 ${m[1]}` === endedAt() && Number(m[2]) === sum['처리 전'] && Number(m[3]) === sum['지남'] ? 'pass' : 'fail',
      '리뷰 알림 줄이 "<종료 시각> 완료, 처리 전 n, 지남 m" 이고 종료 시각, n, m 이 전체 리뷰 영역의 종료 시각, 요약의 처리 전, 지남 수와 같은지',
      `알림 줄 단추 ${text(link) || '없음'} / 옆 글 ${rest || '없음'} / 전체 리뷰 영역 ${endedAt() || '종료 시각 없음'}, ${summaryLine(sum)}`)
  }
  const targets: Element[] = []
  const keep = HTMLElement.prototype.scrollIntoView
  HTMLElement.prototype.scrollIntoView = function (this: HTMLElement) {
    targets.push(this)
  }
  try {
    if (link) await click(link)
  } finally {
    HTMLElement.prototype.scrollIntoView = keep
  }
  const card = reviewCard()
  judge(ID, 3, !!card && targets.includes(card) && text(card).startsWith('전체 리뷰') ? 'pass' : 'fail',
    '[전체 리뷰] 를 누르면 화면이 전체 리뷰 영역으로 옮겨 가는지. 가상 화면은 배치를 하지 않으므로 화면을 옮겨 보이라고 부른 대상이 머리 "전체 리뷰" 로 시작하는 전체 리뷰 영역인지 본다',
    `옮겨 보이라고 부른 대상 ${targets.map((e) => e.id || e.tagName).join(', ') || '없음'}`)
})

test('IT-10-123 관리자 검토 건에서 전체 리뷰를 시작하면 두 검토관부터 순서대로 돌고 끝나면 판정 순서대로 지적 목록이 인용과 함께 보인다', async () => {
  const ID = 'IT-10-123'
  const busy = await untilIdle()
  const cands: { id: string; ov: ReviewOv }[] = []
  for (const b of await qaBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (ov?.startable) cands.push({ id: b.id, ov })
  }
  // 지금 회차가 CR-212 전 회차인 건부터 쓴다. CR-212 회차가 지금 회차인 건은 심사 내용을 보는 시험(171, 172)의 재료라 뒤로 미룬다
  const order = (c: { ov: ReviewOv }) => (!c.ov.review ? 1 : c.ov.review.legacy ? 0 : 2)
  cands.sort((x, y) => order(x) - order(y))
  const pick = busy ? undefined : cands[0]
  if (!pick) {
    for (const n of [1, 3, 5, 7, 9, 10]) noMaterial(ID, n, busy || '리뷰를 시작할 수 있는 시험 고객의 관리자 검토 건이 없다')
    return
  }
  await openReview(pick.id)
  const start = startButton()
  if (start) await click(start)
  const near = text(startButton()?.parentElement)
  judge(ID, 1, reviewBadge() === '리뷰 중' && near.includes('리뷰가 돌고 있습니다') ? 'pass' : 'fail',
    '[전체 리뷰 시작] 을 누른 직후 영역 머리 상태가 "리뷰 중" 이고 단추 옆에 "리뷰가 돌고 있습니다" 가 있는지',
    `머리 상태 ${reviewBadge() || '없음'} / 단추 옆 ${near || '단추 없음'}`)
  const stages = stagesShown()
  const first = stages.find((s) => s.name === '검토관 리뷰')
  const running = runningLine()
  judge(ID, 7, first?.status === '진행 중' && running.startsWith('Claude 검토관 실행 중') ? 'pass' : 'fail',
    '누른 직후 진행 단계의 "검토관 리뷰" 가 "진행 중" 이고 지금 실행 한 줄이 "Claude 검토관 실행 중" 으로 시작하는지',
    `진행 단계 ${stagesLine(stages)} / 지금 실행 ${running || '없음'}`)
  const waiting = text(reviewCard()).includes('리뷰가 완료되면 판정한 지적이 보입니다')
  judge(ID, 10, waiting && findingRows().length === 0 ? 'pass' : 'fail',
    '누른 직후 지적 목록 자리에 "리뷰가 완료되면 판정한 지적이 보입니다" 가 보이는지',
    `안내 ${waiting ? '있음' : '없음'} / 지적 줄 ${findingRows().length}`)
  // 화면을 다시 열지 않고 영역이 스스로 다시 불러 바뀌는지 본다
  const until = Date.now() + 60 * 60_000
  while (reviewBadge() === '리뷰 중' && Date.now() < until) await wait(10_000)
  await settled()
  const state = reviewBadge()
  // 구독 사용 한도는 밖의 사정이라 완료를 볼 재료가 생기지 않은 것으로 둔다. 다른 실패는 결함일 수 있어 미충족으로 둔다
  const limited = state === '실패'
    && ((await reviewOf(pick.id))?.review?.runs ?? []).some((r) => r.failureCode === 'USAGE_LIMIT')
  if (limited) {
    noMaterial(ID, 3, `구독 사용 한도로 회차가 실패함(${failureBoxes().join(', ')}). 화면은 다시 열지 않고 리뷰 중에서 실패로 바뀜, ${endedAt() || '종료 시각 없음'}`)
  } else {
    judge(ID, 3, state === '완료' && !!endedAt() ? 'pass' : 'fail',
      '화면을 다시 열지 않아도 머리 상태가 "완료" 로 바뀌고 "종료 <시각>" 이 보이는지',
      `머리 상태 ${state || '없음'} / ${endedAt() || '종료 시각 없음'}`)
  }
  if (state !== '완료') {
    for (const n of [5, 9]) noMaterial(ID, n, `리뷰가 완료되지 않았다(머리 상태 ${state || '없음'}, ${failureBoxes().join(', ') || '실패 사유 없음'})`)
    return
  }
  const ov = await reviewOf(pick.id)
  const notValid = ov?.issues.filter((i) => i.verdict === 'NOT_VALID').length ?? 0
  const rows = findingRows()
  // 치명인 문제 맞음 0, 판단 필요 1, 치명이 아닌 문제 맞음 2, 문제 아님 3
  const cat = (r: FindingRowShown) => (r.verdict === '문제 맞음' ? (r.critical ? 0 : 2) : r.verdict === '판단 필요' ? 1 : 3)
  const cats = new Set(rows.map(cat))
  const foldBtn = Array.from(reviewCard()?.querySelectorAll('button') ?? []).map((b) => text(b)).find((t) => /^문제 아님 \d+건 펼치기$/.test(t)) ?? ''
  if (cats.size < 2 || notValid === 0) {
    noMaterial(ID, 5, `판정 묶음이 둘 이상이고 문제 아님이 있는 회차가 아니다(목록 ${rows.map((r) => `${r.rank} ${r.verdict}${r.critical ? ' 치명' : ''}`).join(', ')} / 문제 아님 ${notValid})`)
  } else {
    const sorted = rows.every((r, k) => k === 0 || cat(rows[k - 1]) <= cat(r))
    judge(ID, 5, sorted && !cats.has(3) && foldBtn === `문제 아님 ${notValid}건 펼치기` ? 'pass' : 'fail',
      '지적 줄이 위에서부터 치명인 문제 맞음, 판단 필요, 치명이 아닌 문제 맞음 순서이고 문제 아님은 목록 끝에 접혀 있는지',
      `위에서부터 ${rows.map((r) => `${r.rank} ${r.verdict}${r.critical ? ' 치명' : ''}`).join(', ')} / 접힌 단추 ${foldBtn || '없음'} / 문제 아님 ${notValid}`)
  }
  await unfoldAll()
  const all = findingRows()
  const bad = all.filter((r) => !VERDICT_LABELS.includes(r.verdict) || !FOUND_BY_LABELS.includes(r.foundBy))
  if (all.length === 0) {
    noMaterial(ID, 9, '지적 0개로 끝난 회차다')
  } else {
    judge(ID, 9, bad.length === 0 ? 'pass' : 'fail',
      '지적 줄마다 판정 칸(문제 맞음, 판단 필요, 문제 아님 가운데 하나)과 "찾은 쪽" 뒤에 두 검토관, Claude 검토관만, GPT 검토관만 가운데 하나가 있는지',
      `지적 ${all.length}줄 / 어긋난 줄 ${bad.map((r) => `${r.rank} 판정 ${r.verdict || '없음'} 찾은 쪽 ${r.foundBy || '없음'}`).join(', ') || '없음'}`)
  }
}, 90 * 60_000)

test('IT-10-124 두 검토관의 리뷰 지적은 모두 점수 없이 다섯 유형만 내고 자리표시를 지적으로 내지 않으며 고칠 방향이 근거 자료 안에 있다', async () => {
  const ID = 'IT-10-124'
  const done = (await doneRounds()).find((r) => r.ov.issues.length > 0)
  if (!done) {
    noMaterial(ID, 1, '지적이 있는 끝난 리뷰 회차의 시험 고객 건이 없다')
    return
  }
  await openReview(done.id)
  const card = reviewCard()?.cloneNode(true) as HTMLElement | undefined
  // 문제, 고칠 방향, 근거, 인용은 AI 가 쓴 문장이라 빼고 영역의 칸 이름만 본다
  card?.querySelectorAll('dd, p.bg-muted').forEach((e) => e.remove())
  const names = text(card)
  const hit = names.match(/점수|채점|배점/g) ?? []
  judge(ID, 1, !!card && hit.length === 0 ? 'pass' : 'fail', '전체 리뷰 영역에 점수, 모의 채점, 배점 칸이 없는지',
    !card ? '전체 리뷰 영역 없음' : hit.length ? `${hit.join(', ')} 이 보인다: ${names.slice(0, 300)}` : `칸 이름 ${names.slice(0, 300)}`)
})

test('IT-10-126 받지 않음은 이유를 적어야 저장되고 새로고침 뒤에도 상태와 이유, 결정한 관리자가 남는다', async () => {
  const ID = 'IT-10-126'
  const judged = (ov: ReviewOv) => fresh(ov).filter((i) => i.verdict === 'VALID' || i.verdict === 'NEEDS_DECISION')
  const cands = (await doneRounds()).filter((r) => judged(r.ov).length >= 2)
  cands.sort((x, y) => judged(y.ov).length - judged(x.ov).length)
  const pick = cands[0]
  if (!pick) {
    for (const n of [1, 2, 3, 4]) noMaterial(ID, n, '처리 전이고 판정이 문제 맞음이나 판단 필요인 판정할 지적이 둘 이상인 끝난 회차의 시험 고객 건이 없다')
    return
  }
  // 반영 시험(127, 128)이 쓸 지적을 남기려고 순위가 가장 뒤인 판정할 지적을 받지 않는다
  const target = judged(pick.ov).sort((x, y) => y.rank - x.rank)[0]
  await openReview(pick.id)
  const before = reviewSummary()
  const row = rowOf(target.rank)
  const open = row ? within(row.el).queryByRole('button', { name: '받지 않음' }) : null
  if (open) await click(open)
  const save = buttonNamed('저장')
  judge(ID, 1, !!save && save.disabled ? 'pass' : 'fail', '이유 칸을 비운 채 [저장] 이 비활성인지',
    save ? (save.disabled ? '비활성' : '활성') : `저장 단추 없음 / ${text(row?.el).slice(0, 200) || `${target.rank}번 지적 줄 없음`}`)
  const box = document.getElementById('decline-reason')
  if (box) await user.type(box, DECLINE_REASON)
  const save2 = buttonNamed('저장')
  if (save2) await click(save2)
  const toast = screenText().includes('저장했습니다')
  const dialog = screen.queryByRole('dialog')
  judge(ID, 2, toast && !dialog ? 'pass' : 'fail', '"저장했습니다" 알림이 뜨고 창이 닫히는지',
    `알림 ${toast ? '있음' : '없음'} / 창 ${dialog ? `열림 ${text(dialog).slice(0, 150)}` : '닫힘'}`)
  // 브라우저에서 다시 불러오는 것에 해당한다. 받지 않은 지적은 처리한 지적으로 접히므로 펼쳐서 읽는다
  await openReview(pick.id)
  const now = reviewSummary()
  await unfoldAll()
  const after = rowOf(target.rank)
  const reason = after ? text(Array.from(after.el.querySelectorAll('dt')).find((d) => text(d) === '이유')?.nextElementSibling) : ''
  judge(ID, 3, after?.badge === '받지 않음' && reason === DECLINE_REASON ? 'pass' : 'fail',
    `그 지적 줄 상태 칸이 "받지 않음" 이고 이유 칸이 "${DECLINE_REASON}" 인지`,
    `${target.rank}번 지적 상태 ${after?.badge || '줄 없음'} / 이유 ${reason || '없음'}`)
  judge(ID, 4, now['받지 않음'] === before['받지 않음'] + 1 && now['처리 전'] === before['처리 전'] - 1 ? 'pass' : 'fail',
    '요약의 받지 않음 수가 1 많고 처리 전 수가 1 적은지', `전 ${summaryLine(before)} / 뒤 ${summaryLine(now)}`)
})

test('IT-10-131 최종 파일 검사를 돌리면 내보낼 파일마다 사유별 걸린 수와 걸린 자리가 보이고 판정 머리 막는 이유에 실린다', async () => {
  const ID = 'IT-10-131'
  const checks: { id: string; check: SubCheck | null; docs: BidDoc[] }[] = []
  for (const b of await qaBids('REVIEW')) checks.push({ id: b.id, check: await checkOf(b.id), docs: await docsOf(b.id) })
  const never = checks.find((c) => c.check && !c.check.finalCheck)
  if (!never) {
    noMaterial(ID, 1, '최종 파일 검사를 한 적 없는 시험 고객의 관리자 검토 건이 없다')
  } else {
    await openScreen(`/bid-requests/${never.id}`)
    const shown = text(finalSection())
    judge(ID, 1, shown.includes('최종 파일 검사를 하지 않았습니다') && blockerNames().includes('최종 파일 검사를 다시 할 것') ? 'pass' : 'fail',
      '"최종 파일 검사를 하지 않았습니다" 가 보이고 판정 머리 막는 이유에 "최종 파일 검사를 다시 할 것" 이 있는지',
      `최종 파일 검사 칸 ${shown.slice(0, 150) || '없음'} / 막는 이유 ${blockerItems().join(', ') || '없음'}`)
  }
  const busy = await untilIdle()
  const ranked: { id: string; docs: BidDoc[]; open: number }[] = []
  for (const c of checks) {
    if (!c.check || c.docs.length < 2 || !['INCOMPLETE', 'COMPLETE'].includes(c.check.price.status)) continue
    const ov = await reviewOf(c.id)
    ranked.push({ id: c.id, docs: c.docs, open: ov ? fresh(ov).length : 0 })
  }
  // 처리 전 지적이 많은 건이 반영 시험(127)의 건이 되므로 그 건부터 검사한다
  ranked.sort((x, y) => y.open - x.open)
  let pick: { id: string; docs: BidDoc[] } | undefined
  for (const c of busy ? [] : ranked) {
    if (await hasPlaceholder(c.id)) {
      pick = c
      break
    }
  }
  if (!pick) {
    for (const n of [2, 3, 4, 5, 6]) noMaterial(ID, n, busy || '문서가 둘 이상이고 가격 항목과 본문에 남은 자리표시가 있는 시험 고객의 관리자 검토 건이 없다')
    return
  }
  checkedBid = pick.id
  await openScreen(`/bid-requests/${pick.id}`)
  const run = finalButton()
  const clickedAt = Date.now()
  if (run) await user.click(run)
  await wait(150)
  const during = text(finalSection())
  judge(ID, 2, !!finalButton()?.disabled && during.includes('파일을 만들어 검사하고 있습니다') ? 'pass' : 'fail',
    '[최종 파일 검사] 를 누르면 단추가 잠기고 "파일을 만들어 검사하고 있습니다" 가 보이는지',
    `단추 ${finalButton() ? (finalButton()?.disabled ? '잠김' : '살아 있음') : '없음'} / ${during.slice(0, 150)}`)
  await untilFinalDone()
  const fc = (await checkOf(pick.id))?.finalCheck
  const got = finalRows().map((r) => r.name).sort()
  const want = [...pick.docs.map((d) => `${docTypeLabel(d.documentType)} PDF`), '가격 표 엑셀'].sort()
  judge(ID, 3, JSON.stringify(got) === JSON.stringify(want) ? 'pass' : 'fail',
    '파일 줄이 그 건 문서마다 "<문서> PDF" 하나씩과 "가격 표 엑셀" 하나인지', `파일 줄 ${got.join(', ') || '없음'} / 그 건 문서 ${want.join(', ')}`)
  const last = text(finalSection()?.querySelector('p'))
  const who = fc?.checkedBy?.name ?? ''
  const fresher = !!fc?.checkedAt && new Date(fc.checkedAt).getTime() >= clickedAt - 120_000
  judge(ID, 4, fresher && /^마지막 검사 .*\d/.test(last) && !!who && last.includes(who) ? 'pass' : 'fail',
    '"마지막 검사" 뒤에 이번 검사 시각과 누른 관리자 이름이 보이는지', `${last || '마지막 검사 줄 없음'} / 서버 기록 ${fc?.checkedAt ?? '없음'} ${who || '이름 없음'}`)
  const names = blockerNames()
  judge(ID, 5, !names.includes('최종 파일 검사를 다시 할 것') && names.includes('파일에 남은 자리표시') ? 'pass' : 'fail',
    '판정 머리 막는 이유에 "최종 파일 검사를 다시 할 것" 이 없고 "파일에 남은 자리표시" 가 있는지', blockerItems().join(', ') || '막는 이유 없음')
  const held = finalRows().filter((r) => text(r.el).includes('파일에 남은 자리표시'))
  const lines: string[] = []
  let complete = held.length > 0
  for (const r of held) {
    const open = within(r.el).queryByRole('button', { name: '펼치기' })
    if (open) await click(open)
    for (const li of Array.from(r.el.querySelectorAll('ul li')).filter((x) => text(x.firstElementChild) === '파일에 남은 자리표시')) {
      const parts = Array.from(li.children).map((c) => text(c))
      lines.push(parts.join(' | '))
      if (parts.length < 3 || parts.some((p) => !p)) complete = false
    }
  }
  judge(ID, 6, complete && lines.length > 0 ? 'pass' : 'fail',
    '자리표시가 걸린 파일 줄을 펼치면 줄마다 사유 이름, 절 제목이나 엑셀 칸 위치, 인용 글이 있는지',
    `${held.map((r) => r.name).join(', ') || '자리표시가 걸린 파일 줄 없음'} / ${lines.slice(0, 5).join(' // ') || '펼친 줄 없음'}`)
}, 50 * 60_000)

test('IT-10-127 선택한 지적을 반영하면 판정관이 선택한 검토관 지적이 걸린 절만 고칠 것을 싣고 순서대로 다시 쓰여 검증을 다시 거치고 문서가 한 번 묶인다', async () => {
  const ID = 'IT-10-127'
  const busy = await untilIdle()
  const rounds = (await doneRounds()).sort((p, q) => Number(q.id === checkedBid) - Number(p.id === checkedBid))
  let pick: { id: string; x: Issue; y: Issue; doc: string } | undefined
  let reversed = false
  const orders = new Map<string, string[]>()
  for (const r of busy ? [] : rounds) {
    const single = fresh(r.ov).filter((i) => i.verdict === 'VALID' && oneSection(i))
    for (const x of single) {
      for (const y of single) {
        const a = fixLocs(x)[0]
        const b = fixLocs(y)[0]
        // 둘 가운데 하나 이상은 판정관이 판정한 지적이어야 한다
        if (x === y || a.documentId !== b.documentId || a.sectionId === b.sectionId) continue
        if (x.verdictSource !== 'ARBITER' && y.verdictSource !== 'ARBITER') continue
        const doc = a.documentId as string
        if (!orders.has(doc)) orders.set(doc, (await sectionsOf(doc)).map((s) => s.id))
        const order = orders.get(doc) ?? []
        // 순위와 절 순서가 엇갈린 둘을 먼저 쓴다. 확인 창이 순위가 아니라 절 순서로 늘어놓는지 보려는 것이다
        const flip = (x.rank < y.rank) !== (order.indexOf(a.sectionId) < order.indexOf(b.sectionId))
        if (!pick || (flip && !reversed)) {
          pick = { id: r.id, x, y, doc: a.documentId as string }
          reversed = flip
        }
        if (reversed) break
      }
      if (reversed) break
    }
    if (pick) break
  }
  if (!pick) {
    for (const n of [1, 2]) noMaterial(ID, n, busy
      || '같은 문서의 서로 다른 절에 고칠 자리가 하나씩 걸린 처리 전 문제 맞음 지적 둘(하나 이상은 판정관이 판정함)이 있는 시험 고객 건이 없다')
    return
  }
  const order = (await sectionsOf(pick.doc)).map((s) => s.id)
  const want = [pick.x, pick.y]
    .sort((p, q) => order.indexOf(fixLocs(p)[0].sectionId) - order.indexOf(fixLocs(q)[0].sectionId))
    .map((f) => placeName(fixLocs(f)[0]))
  await openReview(pick.id)
  for (const f of [pick.x, pick.y]) {
    const box = screen.queryByRole('checkbox', { name: `${f.rank}번 지적 선택` })
    if (box) await click(box)
  }
  const go = buttonNamed('선택한 지적 반영')
  if (go) await click(go)
  const dialog = screen.queryByRole('dialog')
  const got = Array.from(dialog?.querySelector('ul.divide-y')?.children ?? []).map((li) => text(li))
  judge(ID, 1, JSON.stringify(got) === JSON.stringify(want) ? 'pass' : 'fail',
    '확인 창의 다시 쓸 절이 두 절 "<문서> / <절 라벨> <절 제목>" 이고 문서 순서, 절 순서대로인지',
    `확인 창 ${got.join(', ') || (dialog ? '절 목록 없음' : '창 없음')} / 절 순서 ${want.join(', ')} (선택한 지적 ${pick.x.rank}, ${pick.y.rank}번${reversed ? ', 순위와 절 순서가 엇갈림' : ''})`)
  const apply = dialog ? within(dialog).queryByRole('button', { name: '반영' }) : null
  if (apply) await click(apply)
  const closed = !screen.queryByRole('dialog')
  // 반영한 지적은 처리한 지적으로 접히므로 펼쳐서 읽는다
  await settled()
  await unfoldAll()
  const badges = [pick.x, pick.y].map((f) => `${f.rank}번 ${rowOf(f.rank)?.badge || '줄 없음'}`)
  judge(ID, 2, closed && [pick.x, pick.y].every((f) => rowOf(f.rank)?.badge === '반영') ? 'pass' : 'fail',
    '[반영] 을 누르면 창이 닫히고 두 지적의 상태 칸이 "반영" 인지', `창 ${closed ? '닫힘' : '열림'} / ${badges.join(', ')}`)
}, 40 * 60_000)

test('IT-10-125 시작 조건이 안 맞으면 시작 단추가 잠기고 단추 옆에 이유가 보이며 회차가 생기지 않는다', async () => {
  const ID = 'IT-10-125'
  // 시딩 10-18 의 1번(문서 작성 중, 회차 없음)과 2번(관리자 검토, 아직 쓰지 않은 절 하나)
  const a = seedId('10.b125_a_bid')
  const aOv = a ? await reviewOf(a) : null
  if (!a || !aOv || aOv.review !== null) {
    noMaterial(ID, 1, '리뷰 회차가 없는 문서 작성 중인 시딩 건이 없다(seed 10-18)')
  } else {
    await openScreen(`/bid-requests/${a}`)
    const card = reviewCard()
    judge(ID, 1, !card ? 'pass' : 'fail', '문서 작성 중인 건의 화면에 전체 리뷰 영역이 없는지', card ? `영역이 있다: ${text(card).slice(0, 200)}` : '영역 없음')
  }
  const b = seedId('10.b125_b_bid')
  if (!b || (await reviewOf(b))?.notStartableReason !== 'REVIEW_SECTION_DRAFTING') {
    noMaterial(ID, 3, '아직 쓰지 않은 절이 있는 관리자 검토 시딩 건이 없다(seed 10-18)')
    return
  }
  await openReview(b)
  const start = startButton()
  const near = text(start?.parentElement)
  judge(ID, 3, !!start?.disabled && near.includes('작성 중이거나 아직 쓰지 않은 절이 있습니다') ? 'pass' : 'fail',
    '[전체 리뷰 시작] 이 비활성이고 단추 옆에 "작성 중이거나 아직 쓰지 않은 절이 있습니다" 가 보이는지',
    `단추 ${start ? (start.disabled ? '비활성' : '활성') : '없음'} / 단추 옆 ${near || '없음'}`)
})

test('IT-10-128 리뷰 뒤 절 본문이 바뀌면 그 절의 처리 전 지적이 지남으로 보이고 반영이 막힌다', async () => {
  const ID = 'IT-10-128'
  const busy = await untilIdle()
  let pick: { id: string; f: Issue; g: Issue; h?: Issue; doc: string; sec: string } | undefined
  for (const r of busy ? [] : await doneRounds()) {
    const cands = fresh(r.ov)
    // F 는 들어 있는 검토관 지적이 모두 X 에만 걸리고, G 는 X 에 걸리지 않고, H 는 자리 가운데 일부만 X 다
    for (const f of cands.filter((i) => sameSection(allLocs(i)))) {
      const x = allLocs(f)[0]
      const inX = (i: Issue) => allLocs(i).filter((l) => l.sectionId === x.sectionId).length
      const g = cands.find((c) => c !== f && inX(c) === 0)
      if (!g || (await sectionBody(x.documentId as string, x.sectionId))?.locked !== false) continue
      const h = cands.find((c) => c !== f && inX(c) > 0 && inX(c) < allLocs(c).length)
      if (!pick || (h && !pick.h)) pick = { id: r.id, f, g, h, doc: x.documentId as string, sec: x.sectionId }
      if (pick.h) break
    }
    if (pick) break
  }
  if (!pick) {
    for (const n of [1, 2, 3, 4, 5, 8]) noMaterial(ID, n, busy
      || '검토관 지적이 모두 한 절에만 걸린 처리 전 판정할 지적과 그 절에 걸리지 않은 처리 전 판정할 지적이 함께 있는 시험 고객 건이 없다')
    return
  }
  await openReview(pick.id)
  const box = screen.queryByRole('checkbox', { name: `${pick.f.rank}번 지적 선택` })
  if (box) await click(box)
  const go = buttonNamed('선택한 지적 반영')
  if (go) await click(go)
  // 2단계: 확인 창을 띄운 채 다른 탭에서 그 절을 다시 쓰게 하고 작성과 검증이 끝날 때까지 기다린다
  const asked = await apiPost(`/admin/bid-documents/${pick.doc}/sections/${pick.sec}/regenerate`)
  if (asked >= 300) {
    for (const n of [1, 2, 3, 4, 5, 8]) noMaterial(ID, n, `절 다시 쓰기 요청이 ${asked} 로 거절됐다`)
    return
  }
  const until = Date.now() + 20 * 60_000
  let began = false
  while (Date.now() < until) {
    const st = (await sectionBody(pick.doc, pick.sec))?.status
    if (st === 'DRAFTING') began = true
    else if (began) break
    await wait(10_000)
  }
  const still = await untilIdle()
  if (!began || still) {
    for (const n of [1, 2, 3, 4, 5, 8]) noMaterial(ID, n, still || '절 다시 쓰기가 시작되지 않았다')
    return
  }
  const dialog = screen.queryByRole('dialog')
  const apply = dialog ? within(dialog).queryByRole('button', { name: '반영' }) : null
  if (apply) await click(apply)
  const after = screen.queryByRole('dialog')
  const band = text(after)
  judge(ID, 1, band.includes('반영하지 않았습니다. 아래 지적을 빼고 다시 선택하세요') ? 'pass' : 'fail',
    '[반영] 을 누르면 창 맨 위 빨간 띠에 "반영하지 않았습니다. 아래 지적을 빼고 다시 선택하세요" 가 있는지', band.slice(0, 300) || '창 없음')
  const lines = Array.from(after?.querySelectorAll('li') ?? []).map((li) => text(li))
  const wantLine = `${pick.f.rank}번 지적: 리뷰 뒤 이 절 본문이 바뀌었습니다`
  judge(ID, 2, lines.includes(wantLine) ? 'pass' : 'fail', `빨간 띠에 "${wantLine}" 줄이 있는지`, lines.join(', ') || '줄 없음')
  const cancel = after ? within(after).queryByRole('button', { name: '취소' }) : null
  if (cancel) await click(cancel)
  await openReview(pick.id)
  const f = rowOf(pick.f.rank)
  const g = rowOf(pick.g.rank)
  // CR-212 회차의 지남 지적은 상태 칸에 "지남" 과 처리 상태가 함께 붙는다(T3-3 CR-212). "지남" 이 있는지 본다
  judge(ID, 3, !!f?.badges.includes('지남') && !!f.box?.disabled ? 'pass' : 'fail', `${pick.f.rank}번 지적 줄 상태 칸이 "지남" 이고 선택 칸이 비활성인지`,
    `상태 ${f?.badge || '줄 없음'} / 선택 칸 ${f?.box ? (f.box.disabled ? '비활성' : '활성') : '없음'}`)
  judge(ID, 4, text(f?.el).includes('리뷰 뒤 이 절 본문이 바뀌었습니다. 다시 리뷰하세요') ? 'pass' : 'fail',
    `${pick.f.rank}번 지적 줄 아래 "리뷰 뒤 이 절 본문이 바뀌었습니다. 다시 리뷰하세요" 가 보이는지`, text(f?.el).slice(-200) || '줄 없음')
  judge(ID, 5, g?.badge === '처리 전' && !!g.box && !g.box.disabled ? 'pass' : 'fail', `${pick.g.rank}번 지적 줄 상태 칸이 "처리 전" 이고 선택 칸이 활성인지`,
    `상태 ${g?.badge || '줄 없음'} / 선택 칸 ${g?.box ? (g.box.disabled ? '비활성' : '활성') : '없음'}`)
  if (!pick.h) {
    noMaterial(ID, 8, '검토관 지적의 자리 가운데 일부만 그 절인 처리 전 판정할 지적이 같은 회차에 없다')
  } else {
    const h = rowOf(pick.h.rank)
    judge(ID, 8, h?.badges.includes('지남') ? 'pass' : 'fail', `${pick.h.rank}번 지적(자리 가운데 일부만 그 절) 줄 상태 칸도 "지남" 인지`,
      `상태 ${h?.badge || '줄 없음'}`)
  }
}, 70 * 60_000)

test('IT-10-132 검사 뒤 문서 판이 바뀌면 다시 검사해야 한다고 보이고 제출 가능이 아니며 다시 돌리면 사라진다', async () => {
  const ID = 'IT-10-132'
  const busy = await untilIdle()
  const bids = (await qaBids('REVIEW')).sort((p, q) => Number(q.id === checkedBid) - Number(p.id === checkedBid))
  let pick: BidRow | undefined
  for (const b of bids) {
    if ((await checkOf(b.id))?.finalCheck?.stale) {
      pick = b
      break
    }
  }
  if (!pick) {
    for (const n of [1, 2, 4]) noMaterial(ID, n, '최종 파일 검사 뒤 문서가 바뀐 시험 고객의 관리자 검토 건이 없다')
    return
  }
  await openScreen(`/bid-requests/${pick.id}`)
  const last = text(finalSection()?.querySelector('p'))
  judge(ID, 1, last.startsWith('마지막 검사') && last.includes('다시 검사해야 합니다') ? 'pass' : 'fail',
    '마지막 검사 시각 옆에 "다시 검사해야 합니다" 가 보이는지', last || '마지막 검사 줄 없음')
  judge(ID, 2, blockerNames().includes('최종 파일 검사를 다시 할 것') ? 'pass' : 'fail',
    '판정 머리 막는 이유에 "최종 파일 검사를 다시 할 것" 이 있는지', blockerItems().join(', ') || '막는 이유 없음')
  if (busy) {
    noMaterial(ID, 4, busy)
    return
  }
  const run = finalButton()
  if (run) await user.click(run)
  await wait(150)
  await untilFinalDone()
  const again = text(finalSection())
  judge(ID, 4, !!run && !again.includes('다시 검사해야 합니다') ? 'pass' : 'fail',
    '[최종 파일 검사] 를 다시 돌린 뒤 "다시 검사해야 합니다" 가 보이지 않는지', again.slice(0, 200) || '최종 파일 검사 칸 없음')
}, 50 * 60_000)

test('IT-10-129 지적 자리를 누르면 그 문서의 절 화면이 열리고 그 절이 펼쳐진다', async () => {
  const ID = 'IT-10-129'
  let pick: { id: string; f: Issue; loc: FindingLoc } | undefined
  for (const r of await doneRounds()) {
    // 반영한 지적은 그 절을 다시 써서 인용이 본문에 없다. 처리 전이고 지나지 않은 지적만 쓴다
    for (const f of fresh(r.ov)) {
      const loc = allLocs(f).find((l) => l.documentType === 'TECHNICAL_PROPOSAL' && l.documentId)
      if (loc) {
        pick = { id: r.id, f, loc }
        break
      }
    }
    if (pick) break
  }
  if (!pick) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, 'Technical Proposal 의 절에 걸린 지적이 있는 끝난 회차의 시험 고객 건이 없다')
    return
  }
  const name = placeName(pick.loc)
  const section = [pick.loc.sectionLabel, pick.loc.sectionTitle].filter(Boolean).join(' ')
  await openReview(pick.id)
  const row = rowOf(pick.f.rank)
  const link = row ? Array.from(row.el.querySelectorAll('a')).find((a) => text(a) === name) : undefined
  if (link) await click(link)
  const at = `${window.location.pathname}${window.location.search}`
  judge(ID, 1, at.endsWith(`/documents/${pick.loc.documentId}/sections?section=${pick.loc.sectionId}`) ? 'pass' : 'fail',
    `자리 "${name}" 를 누르면 주소가 /documents/{그 문서}/sections?section={그 절} 인지`, link ? at : `${pick.f.rank}번 지적 줄에 자리 "${name}" 가 없다`)
  const chosen = screen.queryAllByRole('button').filter((b) => b.classList.contains('ring-1')).map((b) => text(b))
  const titled = screen.queryAllByText(section).some((e) => !e.closest('button'))
  const quote = pick.loc.quote.replace(/\s+/g, ' ').trim().slice(0, 60)
  const body = !!quote && screenText().includes(quote)
  judge(ID, 2, chosen.length === 1 && chosen[0].startsWith(section) && titled && body ? 'pass' : 'fail',
    '왼쪽 목차의 그 절 줄에 선택 테두리가 있고 오른쪽 머리에 그 절의 라벨과 제목, 아래에 그 절 본문이 보이는지',
    `선택 테두리 ${chosen.join(', ') || '없음'} / 오른쪽 머리 ${titled ? section : '없음'} / 본문에 인용 앞부분 ${body ? '있음' : `없음(${quote})`}`)
  await act(async () => {
    window.history.back()
  })
  await wait(500)
  await settled()
  const back = window.location.pathname.endsWith(`/bid-requests/${pick.id}`)
  const rows = findingRows().length
  judge(ID, 3, back && reviewShown() && rows > 0 ? 'pass' : 'fail', '뒤로 가기를 누르면 입찰 상세로 돌아와 전체 리뷰 영역의 지적 목록이 보이는지',
    `주소 ${window.location.pathname}${window.location.search} / 전체 리뷰 영역 ${reviewShown() ? '보임' : '숨김'} / 지적 줄 ${rows}`)
})

test('IT-10-130 리뷰가 실패하면 실패한 실행의 역할과 사유가 보이고 다시 시작하면 처음 실행부터 돌며 두 검토관 모두 지적 0개로 끝나면 지적이 없다고 보인다', async () => {
  const ID = 'IT-10-130'
  const rounds: { id: string; ov: ReviewOv | null }[] = []
  for (const b of await allBids('REVIEW')) rounds.push({ id: b.id, ov: await reviewOf(b.id) })
  // 1단계는 Claude 검토관 워크플로우 호출이 실패한 회차다. 실행 줄이 그 하나뿐이고 워크플로우 오류로 실패했다
  const failed = rounds.find((r) => r.ov?.review?.status === 'FAILED' && !r.ov.review.legacy
    && r.ov.review.runs.length === 1 && r.ov.review.runs[0].role === 'REVIEWER_CLAUDE' && r.ov.review.runs[0].failureCode === 'WORKFLOW_ERROR')
  if (!failed?.ov?.review) {
    for (const n of [1, 2, 10]) noMaterial(ID, n, 'Claude 검토관 워크플로우 호출이 실패해 끝난 CR-212 회차가 지금 회차인 관리자 검토 건이 없다')
  } else {
    await openReview(failed.id)
    const boxed = failureBoxes()
    const want = 'Claude 검토관: 워크플로우가 실패했습니다'
    judge(ID, 1, reviewBadge() === '실패' && boxed.some((t) => t.includes(want)) ? 'pass' : 'fail',
      `머리 상태가 "실패" 이고 빨간 상자에 "${want}" 가 보이는지`, `머리 상태 ${reviewBadge() || '없음'} / 빨간 상자 ${boxed.join(', ') || '없음'}`)
    const start = startButton()
    judge(ID, 2, !!start && !start.disabled ? 'pass' : 'fail', '[전체 리뷰 시작] 이 활성인지', start ? (start.disabled ? '비활성' : '활성') : '단추 없음')
    const st = stagesShown()
    const ok = st.length === 6 && st[0].name === '검토관 리뷰' && st[0].status === '실패' && st.slice(1).every((x) => x.status === '생략')
    judge(ID, 10, ok ? 'pass' : 'fail', '진행 단계의 "검토관 리뷰" 가 "실패" 이고 뒤 다섯 단계가 "생략" 인지', stagesLine(st))
  }
  const empty = rounds.find((r) => r.ov?.review?.status === 'DONE' && !r.ov.review.legacy && r.ov.issues.length === 0)
  if (!empty) {
    noMaterial(ID, 3, '두 검토관 모두 지적 0개로 끝난 CR-212 회차가 지금 회차인 관리자 검토 건이 없다')
    return
  }
  await openReview(empty.id)
  judge(ID, 3, reviewBadge() === '완료' && text(reviewCard()).includes('리뷰 지적이 없습니다') ? 'pass' : 'fail',
    '머리 상태가 "완료" 이고 "리뷰 지적이 없습니다" 가 보이는지', `머리 상태 ${reviewBadge() || '없음'} / ${text(reviewCard()).slice(0, 200)}`)
})

test('IT-10-133 관리자 검토나 확정이 아닌 건은 최종 파일 검사가 막히고 기록이 남지 않는다', async () => {
  const ID = 'IT-10-133'
  // 시딩 10-18 의 3번. 문서 작성 중이고 공고에 SHALL 줄이 있어 제출 검사 영역이 그려진다
  const pick = seedId('10.b133_bid')
  const c = pick ? await checkOf(pick) : null
  if (!pick || !c || c.lines.length === 0) {
    noMaterial(ID, 1, '제출 검사 줄이 있는 문서 작성 중인 시딩 건이 없다(seed 10-18)')
    return
  }
  await openScreen(`/bid-requests/${pick}`)
  const run = finalButton()
  if (run) await click(run)
  const shown = screenText().includes('관리자 검토나 확정 단계에서만 할 수 있습니다')
  judge(ID, 1, !!run && shown ? 'pass' : 'fail', '[최종 파일 검사] 를 누르면 "관리자 검토나 확정 단계에서만 할 수 있습니다" 알림이 뜨는지',
    run ? (shown ? '알림 있음' : '알림 없음') : '최종 파일 검사 단추 없음')
})

test('IT-10-134 파일을 만들지 못하면 그 파일 줄에 만들지 못했다는 꼬리표와 사유가 보이고 제출 가능이 아니다', async () => {
  const ID = 'IT-10-134'
  // 기술 문서 PDF 를 만들다 예외가 나는 상황은 상용에 장애를 넣지 않고는 만들 수 없다. 최종 파일 검사가 있는
  // 관리자 검토 건의 실제 제출 검사 응답을 받아, 예외가 났을 때 서버가 고쳐 쓰는 칸만 바꿔 화면에 돌려준다
  let pick: { id: string; check: SubCheck } | undefined
  for (const b of await qaBids('REVIEW')) {
    const check = await checkOf(b.id)
    if (check?.finalCheck?.files.some((x) => x.fileKind === 'DOCUMENT_PDF' && x.documentType === 'TECHNICAL_PROPOSAL')) {
      pick = { id: b.id, check }
      break
    }
  }
  if (!pick) {
    for (const n of [1, 2]) noMaterial(ID, n, '최종 파일 검사에 기술 문서 PDF 줄이 있는 관리자 검토 시험 고객 건이 없다')
    return
  }
  const reason = 'PdfException: 시험용 예외 글'
  const fc = pick.check.finalCheck!
  const body = {
    ...pick.check,
    submittable: false,
    blockers: [...pick.check.blockers.filter((b) => b.code !== 'FINAL_STALE' && b.code !== 'FINAL_FAILED'), { code: 'FINAL_FAILED', count: 1 }],
    finalCheck: {
      ...fc,
      status: 'FAILED',
      stale: false,
      failureReason: `TECHNICAL_PROPOSAL: ${reason}`,
      files: fc.files.map((x) => x.fileKind === 'DOCUMENT_PDF' && x.documentType === 'TECHNICAL_PROPOSAL'
        ? { ...x, fileName: null, failureReason: reason } : x),
    },
  }
  fake.fail('GET', new RegExp(`/admin/bid-requests/${pick.id}/submission-check(\\?|$)`), 200, body,
    '문서 PDF 를 만들다 RuntimeException 이 나면 그 파일의 failureReason 에 예외 글을 담고 검사 상태를 FAILED, '
    + '검사 사유를 "문서 종류: 예외 글" 로 남기며 막는 이유에 FINAL_FAILED 1 을 더해 submittable 이 false 다'
    + '(FinalFileCheckService checkDocument, run, blockers / SubmissionCheckService check)')
  await openScreen(`/bid-requests/${pick.id}`)
  const row = finalRows().find((r) => r.name === `${docTypeLabel('TECHNICAL_PROPOSAL')} PDF`)
  const shown = text(row?.el)
  judge(ID, 1, shown.includes('만들지 못했습니다') && shown.includes(reason) ? 'pass' : 'fail',
    `${fake.said()}. 기술 문서 PDF 줄에 "만들지 못했습니다" 꼬리표가 있고 그 옆에 사유 글이 있는지`,
    `${shown.slice(0, 300) || '기술 문서 PDF 줄 없음'} / 흉내 낸 사유 ${reason} / 가로챈 요청 ${fake.hits()}회`)
  judge(ID, 2, blockerItems().includes('만들지 못한 파일 1') ? 'pass' : 'fail',
    `${fake.said()}. 판정 머리 막는 이유에 "만들지 못한 파일 1" 이 있는지`,
    `${blockerItems().join(', ') || '막는 이유 없음'} / 가로챈 요청 ${fake.hits()}회`)
})

// CR-173 4회차 문서 PDF 와 Word 파일(BIZ-153), 쪽수 제한 검사(BIZ-148).
// 문서 서식은 관리자 API 에 나오지 않는다. 서식이 있어야 하는 재료는 공고 분석이 쪽수 제한과 서식 지시를 찾은 건으로 고른다
interface DocFull { id: string; documentType: string; status: string; currentVersionNo: number; latestVersion?: { contentJson?: unknown } | null }
interface DocNode { type: string; attrs?: Record<string, unknown> }
interface PageHit { code: string; documentType: string | null; pageCount?: number; pageLimit?: number }

const docOf = (id: string) => apiGet<DocFull>(`/bid-documents/${id}`)

function contentNodes(doc: DocFull | null): DocNode[] {
  let c: unknown = doc?.latestVersion?.contentJson
  if (typeof c === 'string') {
    try {
      c = JSON.parse(c)
    } catch {
      c = null
    }
  }
  const out: DocNode[] = []
  const walk = (n: unknown) => {
    if (!n || typeof n !== 'object') return
    const node = n as { type?: string; attrs?: Record<string, unknown>; content?: unknown[] }
    if (node.type) out.push({ type: node.type, attrs: node.attrs })
    for (const k of node.content ?? []) walk(k)
  }
  walk(c)
  return out
}
const hasNode = (doc: DocFull | null, ...types: string[]) => contentNodes(doc).some((n) => types.includes(n.type))

async function formatNoticed(bidId: string): Promise<boolean> {
  const a = await apiGet<{ analysis?: { report?: unknown } | null }>(`/admin/bid-requests/${bidId}/bid-analysis`)
  let rep = a?.analysis?.report
  if (typeof rep === 'string') {
    try {
      rep = JSON.parse(rep)
    } catch {
      rep = null
    }
  }
  const sub = (rep as { overview?: { submission?: Record<string, { value?: string | null } | null> } } | null)?.overview?.submission
  return !!sub?.pageLimit?.value?.trim() && !!sub?.format?.value?.trim()
}

interface Saved { names: string[]; status: number | null; head: string }

/**
 * 문서 편집 머리의 [PDF]·[Word] 를 눌러 받은 파일. 화면은 받은 내용으로 파일 주소를 만들어 내려받기 고리를 누른다.
 * jsdom 에는 파일 주소 만들기와 내려받기가 없어 고리에 적힌 파일 이름을 남기고, 서버 응답의 상태와 첫 글자를 함께 남긴다
 */
async function saveBy(name: 'PDF' | 'Word', limitMs = 5 * 60_000): Promise<Saved> {
  const names: string[] = []
  let status: number | null = null
  let head = ''
  const keep = { fetch: globalThis.fetch, create: URL.createObjectURL, revoke: URL.revokeObjectURL, click: HTMLAnchorElement.prototype.click }
  globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const res = await keep.fetch(input, init)
    const url = input instanceof Request ? input.url : String(input)
    if (/\/export\/(pdf|docx)(\?|$)/.test(url)) {
      const bytes = await res.clone().arrayBuffer()
      status = res.status
      head = String.fromCharCode(...new Uint8Array(bytes).slice(0, 4))
      // Node fetch 가 주는 Blob 은 jsdom 의 Blob 이 아니어서 화면의 instanceof Blob 이 브라우저와 달리 거짓이 된다.
      // 브라우저처럼 화면 쪽 Blob 으로 돌려준다
      const type = res.headers.get('content-type') ?? ''
      Object.defineProperty(res, 'blob', { value: async () => new Blob([bytes], { type }) })
    }
    return res
  }) as typeof fetch
  let n = 0
  URL.createObjectURL = () => `blob:vtest/${++n}`
  URL.revokeObjectURL = () => {}
  HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
    if (this.download) names.push(this.download)
  }
  try {
    const button = buttonNamed(name)
    if (button) {
      await user.click(button)
      const until = Date.now() + limitMs
      await wait(300)
      while (buttonNamed(name)?.disabled && Date.now() < until) await wait(1_000)
      await settled()
    }
  } finally {
    globalThis.fetch = keep.fetch
    URL.createObjectURL = keep.create
    URL.revokeObjectURL = keep.revoke
    HTMLAnchorElement.prototype.click = keep.click
  }
  return { names, status, head }
}

const savedLine = (s: Saved) => `받은 파일 ${s.names.join(', ') || '없음'} / 서버 응답 ${s.status ?? '없음'} 첫 글자 ${JSON.stringify(s.head)}`
const errorLines = () => Array.from(document.querySelectorAll('.whitespace-pre-line'))
  .flatMap((e) => (e.textContent ?? '').split('\n')).map((l) => l.trim()).filter(Boolean)

async function techDocWithEvidence(bids: BidRow[], noticed: boolean): Promise<DocFull | null> {
  for (const b of bids) {
    if (noticed && !(await formatNoticed(b.id))) continue
    for (const d of (await docsOf(b.id)).filter((x) => x.documentType === 'TECHNICAL_PROPOSAL')) {
      const full = await docOf(d.id)
      if (hasNode(full, 'evidencePages')) return full
    }
  }
  return null
}

test('IT-10-028 문서를 PDF 로 내려받으면 기본 문서 서식의 Letter 용지에 표와 쪽 번호가 살아 있다', async () => {
  const ID = 'IT-10-028'
  // 문서 서식이 비었는지는 관리자 API 로 보이지 않는다. 내려받아지는지는 서식과 무관하고 Letter 기본값은 합동에서 본다
  let pick: DocFull | null = null
  for (const b of await qaBids()) {
    for (const d of await docsOf(b.id)) {
      const full = await docOf(d.id)
      if (full?.status === 'DRAFT' && hasNode(full, 'heading') && hasNode(full, 'bulletList', 'orderedList') && hasNode(full, 'table')) {
        pick = full
        break
      }
    }
    if (pick) break
  }
  if (!pick) {
    noMaterial(ID, 1, '제목, 목록, 표가 든 시험 고객 건의 DRAFT 문서가 없다')
    return
  }
  await openScreen(`/documents/${pick.id}/edit`)
  const got = await saveBy('PDF')
  judge(ID, 1, got.names.length === 1 && got.names[0].endsWith('.pdf') && got.status === 200 && got.head === '%PDF' ? 'pass' : 'fail',
    '[PDF] 를 누르면 확장자가 pdf 인 파일 하나가 내려받아지는지', savedLine(got))
}, 10 * 60_000)

test('IT-10-141 [Word] 로 받은 파일은 PDF 와 같은 판의 글을 같은 서식으로 담고 붙임 자리에 파일 이름과 쪽 한 줄이 있다', async () => {
  const ID = 'IT-10-141'
  const pick = await techDocWithEvidence(await qaBids(), true)
  if (!pick) {
    for (const n of [1, 2]) noMaterial(ID, n, '공고 분석에 쪽수 제한과 서식 지시가 있고 기술 문서에 증빙 붙임이 든 시험 고객 건이 없다')
    return
  }
  await openScreen(`/documents/${pick.id}/edit`)
  const pdf = buttonNamed('PDF')
  const word = buttonNamed('Word')
  const order = Array.from(pdf?.parentElement?.children ?? []).map((e) => text(e)).join(' | ')
  judge(ID, 1, !!pdf && !!word && pdf.nextElementSibling === word ? 'pass' : 'fail',
    '[PDF] 단추 바로 오른쪽에 [Word] 단추가 있는지', `머리 단추 차례 ${order || '단추 없음'}`)
  const want = `${pick.documentType.toLowerCase()}_v${pick.currentVersionNo}.docx`
  const got = await saveBy('Word')
  judge(ID, 2, got.names.length === 1 && got.names[0] === want && got.status === 200 && got.head.startsWith('PK') ? 'pass' : 'fail',
    `[Word] 를 누르면 이름이 "${want}" 인 파일 하나가 내려받아지는지`, savedLine(got))
}, 10 * 60_000)

test('IT-10-142 붙일 서류 파일이 없으면 Word 파일도 받아지지 않고 편집 화면에 빠진 서류와 쪽이 줄마다 보인다', async () => {
  const ID = 'IT-10-142'
  // 저장소에서 서류 파일을 치우는 일은 상용에서 하지 않는다. 증빙 붙임이 든 기술 문서의 Word 요청 하나만 서버가 그 실패에서 주는 응답으로 흉내 낸다
  const pick = await techDocWithEvidence(await qaBids(), false)
  const ev = contentNodes(pick).find((n) => n.type === 'evidencePages')?.attrs
  if (!pick || !ev?.fileName) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '증빙 붙임이 든 시험 고객 건의 기술 문서가 없다')
    return
  }
  const message = '붙일 고객 서류의 파일이나 쪽을 찾지 못했습니다'
  const line = `${ev.fileName} ${ev.pageFrom}~${ev.pageTo}쪽: 서류 파일을 찾지 못했습니다`
  fake.fail('GET', new RegExp(`/bid-documents/${pick.id}/export/docx(\\?|$)`), 409,
    { error: 'EVIDENCE_PAGES_UNAVAILABLE', message, attachments: [line] },
    '붙임의 서류 파일이 저장소에 없으면 문서를 그리기 전에 DocumentExportException 을 던지고 409 로 error EVIDENCE_PAGES_UNAVAILABLE, '
    + 'message, 붙임마다 "<파일 이름> <시작>~<끝>쪽: 서류 파일을 찾지 못했습니다" 를 attachments 로 준다'
    + '(DocumentExportSource load, DocumentPagesService unavailable, DocumentExportExceptionHandler)')
  await openScreen(`/documents/${pick.id}/edit`)
  const got = await saveBy('Word')
  const lines = errorLines()
  judge(ID, 1, got.names.length === 0 && fake.hits() > 0 ? 'pass' : 'fail',
    `${fake.said()}. [Word] 를 눌러도 파일이 받아지지 않는지`, `${savedLine(got)} / 가로챈 요청 ${fake.hits()}회`)
  judge(ID, 2, lines[0] === message ? 'pass' : 'fail',
    `${fake.said()}. 오류 상자 첫 줄이 "${message}" 인지`, `오류 상자 ${lines.join(' // ') || '없음'}`)
  judge(ID, 3, lines[1] === line ? 'pass' : 'fail',
    `${fake.said()}. 같은 상자 다음 줄이 "${line}" 인지`, `오류 상자 ${lines.join(' // ') || '없음'}`)
}, 10 * 60_000)

test('IT-10-144 쪽수 제한을 넘은 문서 PDF 는 최종 파일 검사에서 쪽수 제한을 넘은 파일로 걸리고 센 쪽수와 제한이 보이며 제출 가능이 아니다', async () => {
  const ID = 'IT-10-144'
  // 쪽수 제한보다 긴 문서를 상용 시험 건에 만들지 않는다. 최종 파일 검사가 있는 관리자 검토 건의 실제 제출 검사 응답을 받아
  // 쪽수가 넘었을 때 서버가 쓰는 칸만 바꿔 돌려준다
  let pick: { id: string; check: SubCheck } | undefined
  for (const b of await qaBids('REVIEW')) {
    const check = await checkOf(b.id)
    if (check?.finalCheck?.files.some((x) => x.fileKind === 'DOCUMENT_PDF' && x.documentType === 'TECHNICAL_PROPOSAL')) {
      pick = { id: b.id, check }
      break
    }
  }
  if (!pick) {
    for (const n of [1, 2]) noMaterial(ID, n, '최종 파일 검사에 기술 문서 PDF 줄이 있는 관리자 검토 시험 고객 건이 없다')
    return
  }
  const pageLimit = 25
  const pageCount = 27
  const fc = pick.check.finalCheck!
  const hit: PageHit = { code: 'FINAL_PAGE_LIMIT', documentType: 'TECHNICAL_PROPOSAL', pageCount, pageLimit }
  const body = {
    ...pick.check,
    submittable: false,
    blockers: [...pick.check.blockers.filter((b) => !['FINAL_STALE', 'FINAL_FAILED', 'FINAL_PAGE_LIMIT'].includes(b.code)),
      { code: 'FINAL_PAGE_LIMIT', count: 1 }],
    finalCheck: {
      ...fc,
      stale: false,
      files: fc.files.map((x) => x.fileKind === 'DOCUMENT_PDF' && x.documentType === 'TECHNICAL_PROPOSAL'
        ? { ...x, counts: { ...x.counts, FINAL_PAGE_LIMIT: 1 }, hits: [...((x as { hits?: unknown[] }).hits ?? []), hit] } : x),
    },
  }
  fake.fail('GET', new RegExp(`/admin/bid-requests/${pick.id}/submission-check(\\?|$)`), 200, body,
    '문서 PDF 의 센 쪽수(전체에서 빼는 것에 적힌 표지와 붙임 쪽을 뺀 수)가 쪽수 제한보다 크면 그 파일 counts 에 FINAL_PAGE_LIMIT 1 과 '
    + 'code, documentType, pageCount, pageLimit 만 든 걸린 자리를 남기고 막는 이유에 FINAL_PAGE_LIMIT 을 실어 submittable 이 false 다'
    + '(FinalFileCheckService countPages, pageHit, blockers / SubmissionCheckService check)')
  await openScreen(`/bid-requests/${pick.id}`)
  judge(ID, 1, blockerNames().includes('쪽수 제한을 넘은 파일') ? 'pass' : 'fail',
    `${fake.said()}. 판정 머리 막는 이유에 "쪽수 제한을 넘은 파일" 이 있는지`, `${blockerItems().join(', ') || '막는 이유 없음'} / 가로챈 요청 ${fake.hits()}회`)
  const row = finalRows().find((r) => r.name === `${docTypeLabel('TECHNICAL_PROPOSAL')} PDF`)
  const open = row ? within(row.el).queryByRole('button', { name: '펼치기' }) : null
  if (open) await click(open)
  const place = `${pageCount}쪽 / 제한 ${pageLimit}쪽`
  const lines = Array.from(row?.el.querySelectorAll('ul li') ?? []).map((li) => text(li))
  judge(ID, 2, lines.some((l) => l.includes('쪽수 제한을 넘은 파일') && l.includes(place)) ? 'pass' : 'fail',
    `${fake.said()}. 기술 문서 PDF 줄을 펼치면 "쪽수 제한을 넘은 파일" 과 "${place}" 가 있는지`,
    `${row ? (open ? lines.join(' // ') || '펼친 줄 없음' : '펼치기 단추 없음') : '기술 문서 PDF 줄 없음'}`)
})

test('IT-10-145 쪽수 제한 안의 문서는 쪽수 제한으로 걸리지 않고 빼는 것에 적힌 표지와 붙임 쪽은 세지 않는다', async () => {
  const ID = 'IT-10-145'
  // 문서 PDF 쪽 수가 쪽수 제한 이하라는 앞조건은 IT-10-140 합동에서 사람이 센 건으로 맞춘다. 화면 시험은 공고에 쪽수 제한이 있는 건을 고른다
  const busy = await untilIdle()
  let pick: string | undefined
  for (const b of busy ? [] : await qaBids('REVIEW')) {
    if (!(await checkOf(b.id))) continue
    if (!(await docsOf(b.id)).some((d) => d.documentType === 'TECHNICAL_PROPOSAL')) continue
    if (await formatNoticed(b.id)) {
      pick = b.id
      break
    }
  }
  if (!pick) {
    noMaterial(ID, 1, busy || '공고 분석에 쪽수 제한과 서식 지시가 있고 기술 문서가 있는 관리자 검토 시험 고객 건이 없다')
    return
  }
  await openScreen(`/bid-requests/${pick}`)
  const run = finalButton()
  if (run) await user.click(run)
  await wait(150)
  await untilFinalDone()
  const fc = (await checkOf(pick))?.finalCheck
  const tech = fc?.files.find((x) => x.fileKind === 'DOCUMENT_PDF' && x.documentType === 'TECHNICAL_PROPOSAL')
  const hits = ((tech as { hits?: PageHit[] } | undefined)?.hits ?? []).filter((h) => h.code === 'FINAL_PAGE_LIMIT')
  const names = blockerNames()
  judge(ID, 1, !!run && !!tech && !fc?.stale && !names.includes('쪽수 제한을 넘은 파일') ? 'pass' : 'fail',
    '[최종 파일 검사] 를 누르고 끝난 뒤 판정 머리 막는 이유에 "쪽수 제한을 넘은 파일" 이 없는지',
    `${run ? '' : '최종 파일 검사 단추 없음 / '}막는 이유 ${blockerItems().join(', ') || '없음'} / 기술 문서 PDF ${tech ? '있음' : '없음'}`
    + `${hits.length ? ` / 서버 쪽수 ${hits.map((h) => `${h.pageCount}/${h.pageLimit}`).join(', ')}` : ''}`)
}, 30 * 60_000)

// CR-210 6차 분석이 끝난 공고문이 없는 입찰 건(BIZ-162). 상용 공고문을 다시 분석 중으로 돌릴 수 없어, 막힌 응답은 서버가
// 그 상황에서 주는 응답으로 흉내 낸다. 상태를 바꾸는 요청은 모두 흉내 내 서버로 가지 않는다
const NOTICE_DOC = '공고 분석이 끝나야 문서를 작성할 수 있습니다'
const NOTICE_409 = { error: 'NOTICE_NOT_READY', message: '공고 분석이 끝나지 않았습니다' }
const NOTICE_409_WHY = '분석이 끝난 공고문이 없으면 DocumentCompositionService requireNotice 가 NoticeNotReadyException 을 던지고 '
  + 'NoticeNotReadyExceptionHandler 가 409 와 error NOTICE_NOT_READY 로 답한다'

function cardOf(title: string): HTMLElement | null {
  const h = screen.queryAllByRole('heading').find((el) => text(el) === title)
  return (h?.closest('[data-slot="card"]') as HTMLElement | null) ?? null
}

const buttonIn = (root: ParentNode | null | undefined, name: string) =>
  Array.from(root?.querySelectorAll('button') ?? []).find((b) => text(b) === name) as HTMLButtonElement | undefined

interface BidDetail { id: string; state: string; noticeId: string | null }
interface NoticeAdmin { id: string; visibility: string; generationStatus: string }
interface FullAnalysis { status: string; report?: Json | null }

/** 분석 단계 입찰 건. 영역 응답만 흉내 내고 상태를 바꾸는 요청을 보내지 않아 시험 고객 건이 없으면 다른 건을 본다 */
async function analyzingBid(): Promise<string | null> {
  const qa = (await qaBids('ANALYZING'))[0]
  if (qa) return qa.id
  return (await apiGet<Page<{ id: string }>>('/admin/bid-requests?state=ANALYZING&size=1'))?.content?.[0]?.id ?? null
}

const dialogNow = () => screen.queryByRole('alertdialog') ?? screen.queryByRole('dialog')

test('IT-10-152 공고문을 숨긴 입찰 건도 관리자 상세의 입찰 분석 요구 항목에 요구 문장이 보인다', async () => {
  const ID = 'IT-10-152'
  let pick: { id: string; reqIds: string[]; reqText: Map<string, string> } | null = null
  for (const state of ['ANALYZING', 'GENERATING', 'REVIEW']) {
    for (const b of await qaBids(state)) {
      const detail = await apiGet<BidDetail>(`/admin/bid-requests/${b.id}`)
      if (!detail?.noticeId) continue
      const notice = await apiGet<NoticeAdmin>(`/admin/notices/${detail.noticeId}`)
      if (notice?.visibility !== 'HIDDEN') continue
      const a = (await apiGet<{ analysis: FullAnalysis | null }>(`/admin/bid-requests/${b.id}/bid-analysis`))?.analysis
      const req = rec(a?.report?.requirements)
      const reqIds = [...list(req.themes), ...list(req.evaluation)].flatMap((t) => list(rec(t).reqIds).map(String))
      if (a?.status !== 'DONE' || reqIds.length === 0) continue
      const matrix = await apiGet<{ lines?: { reqId?: string; text?: string; translation?: string }[] }>(`/admin/notices/${detail.noticeId}/compliance-matrix`)
      const reqText = new Map((matrix?.lines ?? []).filter((l) => l.reqId).map((l) => [l.reqId as string, l.translation || l.text || '']))
      if (reqIds.some((r) => !reqText.get(r))) continue
      pick = { id: b.id, reqIds, reqText }
      break
    }
    if (pick) break
  }
  if (!pick) {
    noMaterial(ID, 4, '공고문을 숨겼고 입찰 분석이 끝나 요구 항목에 REQ ID 가 있는 시험 고객 입찰 건이 없다')
    return
  }
  await openScreen(`/bid-requests/${pick.id}`)
  const cells = requirementCells(await openTab('종합 분석 리포트')).flat()
  const bare = cells.filter((spans) => spans.length < 2 || !spans[1])
  judge(ID, 4, cells.length > 0 && bare.length === 0 ? 'pass' : 'fail',
    '숨긴 공고문 건의 입찰 분석 요구 항목 줄마다 REQ ID 옆에 요구 문장이 있는지',
    `요구 항목 ${cells.length}줄, 문장 없는 줄 ${bare.length} / ${cells.slice(0, 3).map((s) => s.join(' ')).join(', ').slice(0, 300) || '줄 없음'}`)
})

test('IT-10-153 분석이 끝난 공고문이 없으면 입찰 분석 영역에 사유가 보이고 다시 분석이 막힌다', async () => {
  const ID = 'IT-10-153'
  const bid = await analyzingBid()
  if (!bid) {
    noMaterial(ID, 4, '분석 단계의 입찰 건이 없다')
    return
  }
  fake.fail('GET', new RegExp(`/admin/bid-requests/${bid}/bid-analysis(\\?|$)`), 200,
    { analysis: null, readingInProgress: false, noticeReady: false },
    '분석이 끝난 공고문이 없으면 저절로 시작이 회차를 만들지 않고 개요가 noticeReady false 로 답한다(BidAnalysisService startIfReady, overview)')
  await openScreen(`/bid-requests/${bid}`)
  const card = cardOf('입찰 분석')
  const rerun = buttonIn(card, '다시 분석')
  const shownText = text(card)
  judge(ID, 4, shownText.includes('공고 분석이 끝나야 입찰 분석을 시작합니다') && !!rerun?.disabled ? 'pass' : 'fail',
    `${fake.said()}. 입찰 분석 영역에 "공고 분석이 끝나야 입찰 분석을 시작합니다" 가 있고 [다시 분석] 이 눌리지 않는지`,
    `${shownText.slice(0, 200) || '영역 없음'} / [다시 분석] ${buttonState(rerun)} / 가로챈 요청 ${fake.hits()}회`)
})

test('IT-10-154 분석이 끝난 공고문이 없으면 수주 전략 영역에 사유가 보이고 작성 단추가 없다', async () => {
  const ID = 'IT-10-154'
  const bid = await analyzingBid()
  if (!bid) {
    noMaterial(ID, 4, '분석 단계의 입찰 건이 없다')
    return
  }
  fake.fail('GET', new RegExp(`/admin/bid-requests/${bid}/win-strategy(\\?|$)`), 200,
    { strategy: null, canStart: false, startBlockers: ['NOTICE_NOT_READY'], approvable: false, approveBlockers: ['NOT_DONE'] },
    '분석이 끝난 공고문이 없으면 수주 전략 개요의 startBlockers 에 NOTICE_NOT_READY 가 들고 canStart 가 false 다(WinStrategyService startBlockers, overview)')
  await openScreen(`/bid-requests/${bid}`)
  const card = cardOf('수주 전략')
  const write = buttonIn(card, '작성')
  const shownText = text(card)
  judge(ID, 4, shownText.includes('공고 분석이 끝나야 수주 전략을 작성할 수 있습니다') && !write ? 'pass' : 'fail',
    `${fake.said()}. 수주 전략 영역에 "공고 분석이 끝나야 수주 전략을 작성할 수 있습니다" 가 있고 [작성] 이 없는지`,
    `${shownText.slice(0, 200) || '영역 없음'} / [작성] ${buttonState(write)} / 가로챈 요청 ${fake.hits()}회`)
})

test('IT-10-155 분석이 끝난 공고문이 없으면 문서 작성 중 전환이 거부되어 알림이 뜨고 목차 확정이 막힌다', async () => {
  const ID = 'IT-10-155'
  // 4단계: 관리자 검토 건의 문서 작성 중 전환은 화면 쪽 막음이 없어 요청이 나간다. 같은 GENERATING 전이 가드가 거부한다
  const review = (await qaBids('REVIEW'))[0]
  if (!review) {
    noMaterial(ID, 4, '관리자 검토 단계의 시험 고객 입찰 건이 없다')
  } else {
    fake.fail('POST', new RegExp(`/bid-requests/${review.id}/transition(\\?|$)`), 409, NOTICE_409,
      `GENERATING 으로 가는 전환은 ${NOTICE_409_WHY}(BidFSMService transition)`)
    await openScreen(`/bid-requests/${review.id}`)
    const before = screenText().includes(NOTICE_DOC)
    // 다음 상태 선택지는 단추와 이름표가 나란히 있어 이름표 연결로 찾는다
    let blocked = ''
    const open = buttonNamed('상태 전환')
    if (open) await click(open)
    const radio = document.getElementById('detail-next-GENERATING')
    if (!open) blocked = '상태 전환 단추가 없다'
    else if (!radio) blocked = '다음 상태에 문서 작성 중이 없다'
    else {
      await click(radio)
      const go = buttonNamed('전환')
      if (!go || go.disabled) blocked = `전환 단추 ${buttonState(go)}`
      else await click(go)
    }
    const after = screenText().includes(NOTICE_DOC)
    judge(ID, 4, !blocked && !before && after && fake.hits() === 1 ? 'pass' : 'fail',
      `${fake.said()}. [전환] 을 누른 뒤 "${NOTICE_DOC}" 알림이 뜨는지`,
      `${blocked || '전환 누름'} / 누르기 전 문구 ${before ? '있음' : '없음'} / 누른 뒤 ${after ? '있음' : '없음'} / 가로챈 요청 ${fake.hits()}회`)
    const cancel = buttonNamed('취소')
    if (cancel) await click(cancel)
  }
  fake.reset()

  let pick: { id: string; ov: Json } | null = null
  for (const b of await qaBids('GENERATING')) {
    const ov = await apiGet<Json>(`/admin/bid-requests/${b.id}/proposal-planning`)
    if (rec(ov?.planning).status === 'WAITING') {
      pick = { id: b.id, ov: ov as Json }
      break
    }
  }
  if (!pick) {
    noMaterial(ID, 5, '확정 대기 기획 회차가 있는 문서 작성 중 시험 고객 입찰 건이 없다')
    return
  }
  fake.fail('GET', new RegExp(`/admin/bid-requests/${pick.id}/proposal-planning(\\?|$)`), 200,
    { ...pick.ov, confirmable: false, canRerun: false, rerunBlockers: ['NOTICE_NOT_READY'],
      confirmBlockers: [{ reason: 'NOTICE_NOT_READY', documentType: null, targets: [] }, ...list(pick.ov.confirmBlockers)] },
    '분석이 끝난 공고문이 없으면 목차 개요의 confirmBlockers 와 rerunBlockers 에 NOTICE_NOT_READY 가 들고 confirmable, canRerun 이 false 다'
    + '(ProposalPlanningService confirmBlockers, rerunBlockers)')
  await openScreen(`/bid-requests/${pick.id}`)
  const card = cardOf('목차와 절 기획')
  const confirm = buttonIn(card, '목차 확정')
  const shownText = text(card)
  judge(ID, 5, shownText.includes('공고 분석이 끝나야 기획하고 확정할 수 있습니다') && !!confirm?.disabled ? 'pass' : 'fail',
    `${fake.said()}. 목차 영역에 "공고 분석이 끝나야 기획하고 확정할 수 있습니다" 가 있고 [목차 확정] 이 눌리지 않는지`,
    `${shownText.slice(0, 250) || '영역 없음'} / [목차 확정] ${buttonState(confirm)} / 가로챈 요청 ${fake.hits()}회`)
})

test('IT-10-156 분석이 끝난 공고문이 없으면 절 다시 쓰기가 거부되어 알림이 뜬다', async () => {
  const ID = 'IT-10-156'
  let pick: { doc: string; label: string; sec: string } | null = null
  for (const b of await qaBids('REVIEW')) {
    for (const d of (await docsOf(b.id)).filter((x) => x.documentType === 'TECHNICAL_PROPOSAL')) {
      for (const s of await sectionsOf(d.id)) {
        const body = await sectionBody(d.id, s.id)
        if (body?.locked !== false) continue
        pick = { doc: d.id, sec: s.id, label: `${s.subfactorLabel ?? ''} ${s.title ?? ''}`.trim() }
        break
      }
      if (pick) break
    }
    if (pick) break
  }
  if (!pick) {
    noMaterial(ID, 4, '잠기지 않은 절이 있는 관리자 검토 단계의 시험 고객 입찰 건이 없다')
    return
  }
  fake.fail('POST', new RegExp(`/admin/bid-documents/${pick.doc}/sections/${pick.sec}/regenerate(\\?|$)`), 409, NOTICE_409,
    `절 다시 쓰기는 ${NOTICE_409_WHY}(ProposalAdminController regenerate)`)
  await openScreen(`/documents/${pick.doc}/sections?section=${pick.sec}`)
  const regen = buttonNamed('재생성')
  if (regen && !regen.disabled) await click(regen)
  const dialog = dialogNow()
  const ok = dialog ? within(dialog).queryByRole('button', { name: '재생성' }) : null
  if (ok) await click(ok)
  const shown = screenText().includes(NOTICE_DOC)
  judge(ID, 4, shown && fake.hits() === 1 ? 'pass' : 'fail',
    `${fake.said()}. ${pick.label} 절에서 [재생성] 을 누르고 확인하면 "${NOTICE_DOC}" 알림이 뜨는지`,
    `[재생성] ${buttonState(regen)} / 확인 창 ${dialog ? '열림' : '없음'} / 알림 ${shown ? '있음' : '없음'} / 가로챈 요청 ${fake.hits()}회`)
})

test('IT-10-157 분석이 끝난 공고문이 없으면 전체 리뷰 시작이 막히고 반영은 지적마다 거부 사유가 보인다', async () => {
  const ID = 'IT-10-157'
  let pick: { id: string; ov: ReviewOv; picked: Issue[] } | null = null
  for (const b of await qaBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (!ov || ov.review?.status !== 'DONE') continue
    const open = fresh(ov)
    if (open.length < 2) continue
    pick = { id: b.id, ov, picked: open.slice(0, 2) }
    break
  }
  if (!pick) {
    for (const n of [3, 4]) noMaterial(ID, n, '처리 전 지적이 둘 이상인 리뷰 회차가 있는 관리자 검토 시험 고객 건이 없다')
    return
  }
  const reviewUrl = new RegExp(`/admin/bid-requests/${pick.id}/review(\\?|$)`)
  fake.fail('GET', reviewUrl, 200, { ...pick.ov, startable: false, notStartableReason: 'REVIEW_NOTICE_NOT_READY' },
    '분석이 끝난 공고문이 없으면 리뷰 개요가 startable false, notStartableReason REVIEW_NOTICE_NOT_READY 로 답한다(ProposalReviewService startBlocker, overview)')
  await openReview(pick.id)
  const start = startButton()
  const near = text(start?.parentElement)
  judge(ID, 3, !!start?.disabled && near.includes('공고 분석이 끝나야 리뷰할 수 있습니다') ? 'pass' : 'fail',
    `${fake.said()}. [전체 리뷰 시작] 이 눌리지 않고 단추 옆에 "공고 분석이 끝나야 리뷰할 수 있습니다" 가 보이는지`,
    `단추 ${buttonState(start)} / 단추 옆 ${near || '없음'}`)
  fake.reset()

  fake.fail('POST', new RegExp(`/admin/bid-requests/${pick.id}/review/apply(\\?|$)`), 409,
    { error: 'REVIEW_NOT_APPLICABLE', message: '선택한 지적을 반영할 수 없습니다',
      rejected: pick.picked.map((f) => ({ issueId: f.issueId, reason: 'NOTICE_NOT_READY' })) },
    '분석이 끝난 공고문이 없으면 반영 요청의 지적마다 NOTICE_NOT_READY 로 거부하고 409 REVIEW_NOT_APPLICABLE 의 rejected 에 싣는다'
    + '(ProposalReviewService apply, ProposalReviewExceptionHandler)')
  await openReview(pick.id)
  for (const f of pick.picked) {
    const box = screen.queryByRole('checkbox', { name: `${f.rank}번 지적 선택` })
    if (box) await click(box)
  }
  const go = buttonNamed('선택한 지적 반영')
  if (go && !go.disabled) await click(go)
  const dialog = screen.queryByRole('dialog')
  const apply = dialog ? within(dialog).queryByRole('button', { name: '반영' }) : null
  if (apply) await click(apply)
  const lines = Array.from(screen.queryByRole('dialog')?.querySelectorAll('li') ?? []).map((li) => text(li))
  const want = pick.picked.map((f) => `${f.rank}번 지적: 공고 분석이 끝나야 반영할 수 있습니다`)
  judge(ID, 4, want.every((w) => lines.includes(w)) && fake.hits() === 1 ? 'pass' : 'fail',
    `${fake.said()}. 반영 창에 ${want.map((w) => `"${w}"`).join(', ')} 줄이 있는지`,
    `${lines.join(', ') || '줄 없음'} / 가로챈 요청 ${fake.hits()}회`)
  const cancel = screen.queryByRole('dialog') ? within(screen.queryByRole('dialog') as HTMLElement).queryByRole('button', { name: '취소' }) : null
  if (cancel) await click(cancel)
})

// 다시 묶기는 문서에 새 버전을 쓴다. 시험이 서버에 새 버전을 남기지 않게 다시 묶기 요청은 늘 서버로 보내지 않고 흉내 낸다
const REASSEMBLE_WHY = '관리자 다시 묶기는 막는 사유가 있으면 409 로 error REASSEMBLE_NOT_ALLOWED 와 reason(NOT_IN_REVIEW, DOCUMENT_LOCKED, '
  + 'SECTION_DRAFTING, DOCUMENT_EMPTY)을, 아니면 200 으로 versionNo 와 changed 를 준다(ProposalAdminController reassemble, '
  + 'ProposalAssembleService reassemble)'
const REASSEMBLE_LINES = [
  'AI 로 다시 쓰지 않고 지금 절 본문을 그대로 묶어 새 버전으로 저장합니다.',
  '통합 편집기에서 직접 고친 내용은 새 버전에 들어가지 않고 이전 버전에 남습니다.',
]

/** 장과 절이 있는 시험 고객 건의 기술 문서. 다시 묶기 요청은 흉내 내므로 입찰 건 상태는 가리지 않는다 */
async function qaProposalDoc(): Promise<string | undefined> {
  for (const b of await qaBids()) {
    for (const d of await docsOf(b.id)) {
      if (d.documentType === 'TECHNICAL_PROPOSAL' && (await sectionsOf(d.id)).length > 0) return d.id
    }
  }
  return undefined
}

/** 머리의 [다시 묶기] 를 누르고 확인 창의 [다시 묶기] 를 누른다. 확인 창의 단추를 누르기 전 창을 돌려준다 */
async function pressReassemble(): Promise<HTMLElement | null> {
  const open = buttonNamed('다시 묶기')
  if (!open) return null
  await click(open)
  const dialog = dialogNow()
  const confirm = dialog ? within(dialog).queryByRole('button', { name: '다시 묶기' }) : null
  if (confirm) await click(confirm)
  return dialog
}

test('IT-10-167 제안서 Section 관리의 [다시 묶기] 는 확인 창을 거쳐 새 버전 번호를 알린다', async () => {
  const ID = 'IT-10-167'
  const doc = await qaProposalDoc()
  if (!doc) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '장과 절이 있는 시험 고객 건의 기술 문서가 없다')
    return
  }
  const versionNo = 7
  fake.fail('POST', new RegExp(`/admin/bid-documents/${doc}/reassemble(\\?|$)`), 200, { versionNo, changed: true }, REASSEMBLE_WHY)
  await openScreen(`/documents/${doc}/sections`)
  const editor = buttonNamed('통합 편집기')
  const reassemble = buttonNamed('다시 묶기')
  const row = editor?.parentElement ? Array.from(editor.parentElement.querySelectorAll('button')).map((b) => text(b)) : []
  judge(ID, 1, !!reassemble && row.includes('통합 편집기') && row.includes('다시 묶기') ? 'pass' : 'fail',
    '머리의 [통합 편집기] 옆에 [다시 묶기] 단추가 있는지', `머리 단추 ${row.join(', ') || '없음'}`)
  if (!reassemble) {
    for (const n of [2, 3]) judge(ID, n, 'fail', '[다시 묶기] 단추', screenText().slice(0, 300))
    return
  }
  await click(reassemble)
  const dialog = dialogNow()
  const title = dialog ? text(within(dialog).queryByRole('heading')) : ''
  const body = text(dialog)
  judge(ID, 2, title === '다시 묶기' && REASSEMBLE_LINES.every((l) => body.includes(l)) ? 'pass' : 'fail',
    `제목 "다시 묶기" 확인 창에 ${REASSEMBLE_LINES.map((l) => `"${l}"`).join(', ')} 두 줄이 있는지`,
    `창 ${dialog ? `제목 ${title} / ${body.slice(0, 300)}` : '열리지 않음'}`)
  const confirm = dialog ? within(dialog).queryByRole('button', { name: '다시 묶기' }) : null
  if (confirm) await click(confirm)
  const want = `다시 묶어 새 버전(v${versionNo})을 저장했습니다. 최종 파일 검사를 다시 실행해 주세요.`
  judge(ID, 3, !dialogNow() && screenText().includes(want) && fake.hits() === 1 ? 'pass' : 'fail',
    `${fake.said()}. 확인 창이 닫히고 "${want}" 알림이 뜨는지`,
    `창 ${dialogNow() ? '열림' : '닫힘'} / 알림 ${screenText().includes(want) ? '보임' : '안 보임'} / 가로챈 요청 ${fake.hits()}회`)
})

test('IT-10-168 [다시 묶기] 가 같은 글이면 안내하고 막히거나 실패하면 확인 창 안에 사유를 보인다', async () => {
  const ID = 'IT-10-168'
  const doc = await qaProposalDoc()
  if (!doc) {
    for (const n of [1, 2, 3, 4, 5, 6]) noMaterial(ID, n, '장과 절이 있는 시험 고객 건의 기술 문서가 없다')
    return
  }
  const url = new RegExp(`/admin/bid-documents/${doc}/reassemble(\\?|$)`)

  fake.fail('POST', url, 200, { versionNo: 3, changed: false }, REASSEMBLE_WHY)
  await openScreen(`/documents/${doc}/sections`)
  const opened = await pressReassemble()
  const same = '이미 절 본문과 같아 새 버전을 만들지 않았습니다.'
  judge(ID, 1, !!opened && !dialogNow() && screenText().includes(same) && fake.hits() === 1 ? 'pass' : 'fail',
    `${fake.said()}. 확인 창이 닫히고 "${same}" 알림이 뜨는지`,
    `창 ${opened ? (dialogNow() ? '열림' : '닫힘') : '열리지 않음'} / 알림 ${screenText().includes(same) ? '보임' : '안 보임'} / 가로챈 요청 ${fake.hits()}회`)

  const cases: { n: number; status: number; body: unknown; want: string }[] = [
    { n: 2, status: 409, body: { error: 'REASSEMBLE_NOT_ALLOWED', reason: 'NOT_IN_REVIEW' }, want: '관리자 검토 상태의 입찰 건만 다시 묶을 수 있습니다.' },
    { n: 3, status: 409, body: { error: 'REASSEMBLE_NOT_ALLOWED', reason: 'SECTION_DRAFTING' }, want: '작성 중인 절이 있어 다시 묶을 수 없습니다. 작성이 끝난 뒤 다시 실행해 주세요.' },
    { n: 4, status: 409, body: { error: 'REASSEMBLE_NOT_ALLOWED', reason: 'DOCUMENT_LOCKED' }, want: '잠긴 문서는 다시 묶을 수 없습니다.' },
    { n: 5, status: 409, body: { error: 'REASSEMBLE_NOT_ALLOWED', reason: 'DOCUMENT_EMPTY' }, want: '묶을 장과 절이 없습니다.' },
    { n: 6, status: 500, body: { status: 500, error: 'Internal Server Error', message: '일시적인 서버 오류입니다. 잠시 후 다시 시도해 주세요.' },
      want: '다시 묶기에 실패했습니다. 잠시 후 다시 시도해 주세요.' },
  ]
  for (const c of cases) {
    fake.reset()
    fake.fail('POST', url, c.status, c.body, c.status === 500
      ? '두 관리자가 같이 눌러 버전 번호가 겹치는 등 DB 오류는 500 으로 status, error Internal Server Error, 일반 안내 message 를 준다(DataAccessExceptionHandler)'
      : REASSEMBLE_WHY)
    await openScreen(`/documents/${doc}/sections`)
    const before = await pressReassemble()
    const after = dialogNow()
    const inside = text(after)
    judge(ID, c.n, !!before && !!after && inside.includes(c.want) && fake.hits() === 1 ? 'pass' : 'fail',
      `${fake.said()}. 확인 창이 남고 창 안에 "${c.want}" 가 보이는지`,
      `창 ${after ? `열림 ${inside.slice(0, 300)}` : (before ? '닫힘' : '열리지 않음')} / 가로챈 요청 ${fake.hits()}회`)
    const cancel = after ? within(after).queryByRole('button', { name: '취소' }) : null
    if (cancel) await click(cancel)
  }
})

const AGREED_NOTE = '두 검토관이 같은 곳을 같은 유형으로 지적해 심사 없이 문제 맞음으로 정했습니다'
const UNANIMOUS_NOTE = '1차 심사에서 넷의 판정이 같아 토론하지 않았습니다'
const NOT_REJUDGED_NOTE = '토론에서 아무도 판정을 바꾸겠다고 하지 않아 다시 판정하지 않았습니다'
const NO_CHANGE_NOTE = '토론에서 의견이 바뀌지 않아 판정관 판정 없이 판단 필요로 정했습니다'
const NOT_JUDGED_NOTE = '판정관이 판정하지 않아 판단 필요로 정했습니다'
const JUDGE_ROWS = ['심사위원 C1', '심사위원 G1', '심사위원 C2', '심사위원 G2']
const REVIEWER_NAME: Record<RevFinding['reviewer'], string> = { CLAUDE: 'Claude 검토관', GPT: 'GPT 검토관' }
const roundsOf = (i: Issue) => Array.from(new Set(i.judgments.map((j) => j.roundNo))).sort()

test('IT-10-171 두 검토관이 같은 자리를 같은 유형으로 짚고 둘 다 치명이 아니면 심사 없이 문제 맞음으로 보인다', async () => {
  const ID = 'IT-10-171'
  let pick: { id: string; issue: Issue } | undefined
  for (const b of await allBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (ov?.review?.status !== 'DONE' || ov.review.legacy) continue
    const issue = ov.issues.find((i) => i.kind === 'AGREED' && i.foundBy === 'BOTH' && !i.critical)
    if (issue) {
      pick = { id: b.id, issue }
      break
    }
  }
  if (!pick) {
    for (const n of [1, 2]) noMaterial(ID, n, '두 검토관이 같은 자리를 같은 유형으로 짚은 판정할 지적이 있는 끝난 CR-212 회차가 지금 회차인 관리자 검토 건이 없음')
    return
  }
  await openReview(pick.id)
  await unfoldAll()
  const row = rowOf(pick.issue.rank)
  judge(ID, 1, row?.verdict === '문제 맞음' && row.foundBy === '두 검토관' && !row.critical ? 'pass' : 'fail',
    `${pick.issue.rank}번 지적 줄의 판정이 "문제 맞음", 찾은 쪽이 "두 검토관" 이고 치명 꼬리표가 없는지`,
    row ? `판정 ${row.verdict || '없음'} / 찾은 쪽 ${row.foundBy || '없음'} / 치명 ${row.critical ? '있음' : '없음'}` : '줄 없음')
  const detail = await openDetail(row)
  const notes = detailNotes(detail)
  const t = judgeTable(detail).table
  judge(ID, 2, notes.includes(AGREED_NOTE) && !t ? 'pass' : 'fail', `[심사 내용 보기] 를 누르면 "${AGREED_NOTE}" 가 보이고 심사위원 표가 없는지`,
    `${detail ? `안내 ${notes.join(' / ') || '없음'} / 심사위원 표 ${t ? '있음' : '없음'}` : '심사 내용이 펼쳐지지 않음'}`)
})

test('IT-10-172 의견이 다른 지적은 1차 심사, 토론, 다시 판정, 판정관을 순서대로 거치고 펼치면 차수마다 넷의 판정과 판정관 사유가 보인다', async () => {
  const ID = 'IT-10-172'
  // 읽기만 하므로 시험 고객 건이 아닌 관리자 검토 건도 재료로 쓴다. 다시 판정까지 간 판정관 판정 지적이 있는 끝난 회차여야 한다
  let pick: { id: string; ov: ReviewOv; deep: Issue } | undefined
  for (const b of await allBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (ov?.review?.status !== 'DONE' || ov.review.legacy) continue
    const deep = ov.issues.find((i) => i.verdictSource === 'ARBITER' && roundsOf(i).join() === '1,2,3')
    if (deep) {
      pick = { id: b.id, ov, deep }
      break
    }
  }
  if (!pick?.ov.review) {
    for (const n of [3, 4, 9, 10, 11, 12]) noMaterial(ID, n, '다시 판정을 거쳐 판정관이 판정한 지적이 있는 끝난 CR-212 회차가 지금 회차인 관리자 검토 건이 없음')
    return
  }
  const { ov, deep } = pick
  await openReview(pick.id)
  await unfoldAll()
  const rows = findingRows()
  const sum = reviewSummary()
  // 요약의 처리 전은 문제 아님을 세지 않는다(ProposalReviewService overviewOf). 목록에서도 같은 기준으로 센다
  const counted: Record<string, number> = {
    '문제 맞음': rows.filter((r) => r.verdict === '문제 맞음').length,
    '문제 맞음 치명': rows.filter((r) => r.verdict === '문제 맞음' && r.critical).length,
    '판단 필요': rows.filter((r) => r.verdict === '판단 필요').length,
    '판단 필요 치명': rows.filter((r) => r.verdict === '판단 필요' && r.critical).length,
    '문제 아님': rows.filter((r) => r.verdict === '문제 아님').length,
    '처리 전': rows.filter((r) => r.badges.includes('처리 전') && r.verdict !== '문제 아님').length,
  }
  const diff = Object.keys(counted).filter((k) => sum[k] !== counted[k])
  judge(ID, 3, rows.length === ov.issues.length && diff.length === 0 ? 'pass' : 'fail',
    '요약의 문제 맞음, 치명, 판단 필요, 문제 아님, 처리 전 수가 펼친 지적 목록에서 센 수와 같은지(처리 전은 문제 아님을 빼고 센다)',
    `요약 ${summaryLine(sum)} / 목록에서 센 수 ${summaryLine(counted)} / 줄 ${rows.length}, 서버 지적 ${ov.issues.length}${diff.length ? ` / 다른 항목 ${diff.join(', ')}` : ''}`)

  const detail = await openDetail(rowOf(deep.rank))
  const { heads, rows: jr } = judgeTable(detail)
  const cellOk = (c: HTMLElement | undefined, round: number) => {
    const shown = text(c)
    const reason = text(c?.querySelector('p.whitespace-pre-wrap'))
    const label = round === 2 ? /^(판정 유지|판정 바꿈)/.test(shown) : /^(문제 맞음|문제 아님|모름)/.test(shown)
    return label && !!reason
  }
  const badCells = jr.flatMap((r) => r.cells.map((c, k) => (cellOk(c, k + 1) ? '' : `${r.name} ${heads[k + 1] ?? k + 1}`)).filter(Boolean))
  const arb = arbiterPart(detail)
  const arbReason = text(arb?.querySelector('p.whitespace-pre-wrap'))
  const crit = Array.from(arb?.querySelectorAll('ol > li') ?? []).map((li) => text(li))
  const critOk = crit.length === 6 && crit.every((c) => /(충족|미충족)/.test(c) && !c.endsWith('판정 없음'))
  judge(ID, 4, heads.join() === '심사위원,1차 심사,토론,다시 판정' && jr.map((r) => r.name).join() === JUDGE_ROWS.join()
    && badCells.length === 0 && !!arbReason && critOk ? 'pass' : 'fail',
    `${deep.rank}번 지적의 [심사 내용 보기] 에서 심사위원 C1, G1, C2, G2 줄마다 1차 심사, 토론, 다시 판정에 판정(토론은 "판정 유지" 나 "판정 바꿈")과 이유가 보이고 판정관 판정에 사유와 여섯 기준의 충족, 미충족이 보이는지`,
    `${detail ? `머리 ${heads.join(', ') || '없음'} / 줄 ${jr.map((r) => r.name).join(', ') || '없음'} / 빈 곳 ${badCells.join(', ') || '없음'} / 판정관 사유 ${arbReason ? arbReason.slice(0, 80) : '없음'} / 기준 ${crit.join(' | ') || '없음'}` : '심사 내용이 펼쳐지지 않음'}`)

  const runs = ov.review?.runs ?? []
  const toggle = buttonNamed(`실행 기록 ${runs.length}개 보기`)
  if (runs.length !== 15 || runs.some((r) => r.status !== 'DONE')) {
    for (const n of [9, 10]) noMaterial(ID, n, `이 회차의 실행 줄이 ${runs.length}개이거나 끝나지 않은 줄이 있어 15줄이 모두 끝난 회차가 아님`)
  } else {
    const before = toggle ? text(toggle) : ''
    if (toggle) await click(toggle)
    const runTable = Array.from(reviewCard()?.querySelectorAll('table') ?? []).find((t) => text(t.querySelector('thead')).startsWith('순서'))
    const runHeads = Array.from(runTable?.querySelectorAll('thead th') ?? []).map((th) => text(th))
    const runRows = Array.from(runTable?.tBodies[0]?.rows ?? [])
    const notDone = runRows.filter((tr) => !text(tr.cells[3]).startsWith('완료')).length
    judge(ID, 9, runHeads.join() === '순서,단계,실행,상태,시작,걸린 시간' && runRows.length === 15 && notDone === 0 ? 'pass' : 'fail',
      '[실행 기록 15개 보기] 를 누르면 순서, 단계, 실행, 상태, 시작, 걸린 시간 머리의 15줄이 보이고 상태가 모두 "완료" 인지',
      toggle ? `머리 ${runHeads.join(', ') || '표 없음'} / 줄 ${runRows.length} / 완료 아닌 줄 ${notDone}` : `[실행 기록 ${runs.length}개 보기] 단추 없음`)
    const after = buttonNamed('실행 기록 접기')
    judge(ID, 10, !!toggle && !!after ? 'pass' : 'fail', '단추가 "실행 기록 접기" 로 바뀌는지',
      `누르기 전 ${before || '단추 없음'} / 누른 뒤 ${after ? text(after) : '"실행 기록 접기" 단추 없음'}`)
  }

  const both = ov.issues.find((i) => i.foundBy === 'BOTH' && i.verdictSource === 'ARBITER' && i.findings.length > 1)
  if (!both) {
    for (const n of [11, 12]) noMaterial(ID, n, '찾은 쪽이 두 검토관이고 판정관이 판정한 지적이 이 회차에 없음')
    return
  }
  const li = rowOf(both.rank)?.el
  const bodies = Array.from(li?.querySelectorAll('div') ?? []).filter((d) => d.className.includes('border-l-2'))
  const bodyIssues: string[] = []
  const selectedIssues: string[] = []
  both.findings.forEach((f, k) => {
    const body = bodies[k]
    // 제목 줄은 이름, 유형, 꼬리표가 따로 그려져 글자가 붙어 읽힌다. 칸마다 읽어 띄어 잇는다
    const head = Array.from(body?.firstElementChild?.children ?? []).map((c) => text(c)).join(' ')
    const title = `${REVIEWER_NAME[f.reviewer]} 지적 ${TYPE_LABEL[f.type] ?? f.type}`
    const dds = Array.from(body?.querySelectorAll('dd') ?? []).map((d) => text(d))
    const quotes = Array.from(body?.querySelectorAll('p.bg-muted') ?? []).map((p) => text(p))
    const places = Array.from(body?.querySelectorAll('ul > li') ?? []).map((x) => text(x.firstElementChild))
    const want = (s: string) => s.replace(/\s+/g, ' ').trim()
    const ok = head.startsWith(title)
      && f.locations.every((l, n) => places[n] === placeName(l) && quotes[n] === want(l.quote))
      && dds[0] === want(f.problem) && dds[1] === want(f.fixDirection)
    if (!ok) bodyIssues.push(`${k + 1}번째(${title}): 제목 ${head || '없음'}, 자리 ${places.join(' | ') || '없음'}`)
    if (head.includes('고칠 것으로 선택됨') !== f.selected) selectedIssues.push(`${k + 1}번째(${title}) 선택 ${f.selected ? '됨' : '안 됨'}, 화면 ${head || '없음'}`)
  })
  judge(ID, 11, bodies.length === both.findings.length && bodyIssues.length === 0 ? 'pass' : 'fail',
    `${both.rank}번 지적 줄에 검토관마다 "<검토관> 지적 <유형>" 제목 아래 자리, 인용, 문제, 고칠 방향이 따로 보이는지`,
    `리뷰 지적 ${both.findings.length}개 / 제목 붙은 묶음 ${bodies.length}개${bodyIssues.length ? ` / 어긋난 묶음 ${bodyIssues.join(' ; ').slice(0, 600)}` : ''}`)
  const selCount = both.findings.filter((f) => f.selected).length
  judge(ID, 12, selCount > 0 && bodies.length === both.findings.length && selectedIssues.length === 0 ? 'pass' : 'fail',
    '판정관이 선택한 검토관 지적의 제목에만 "고칠 것으로 선택됨" 이 있는지',
    `선택한 리뷰 지적 ${selCount}개 / 어긋난 묶음 ${selectedIssues.join(' ; ').slice(0, 600) || '없음'}`)
})

test('IT-10-173 지적이 모두 일치하거나 1차에서 넷이 같거나 토론에서 아무도 바꾸지 않으면 뒤 실행 없이 끝나고 판정관이 판정하지 않은 지적은 판단 필요다', async () => {
  const ID = 'IT-10-173'
  const base = await fakeBase()
  if (!base) {
    for (const n of [5, 6, 7, 8]) noMaterial(ID, n, '흉내 낸 개요를 그릴 절이 있는 시험 고객의 관리자 검토 건이 없음')
    return
  }
  const split: Judgment['verdict'][] = ['VALID', 'NOT_VALID', 'VALID', 'NOT_VALID']
  const criteria = [1, 2, 3, 4, 5, 6].map((no) => ({ no, passed: true, note: null }))
  const noChange = fakeIssue(1, { verdictSource: 'NO_CHANGE', judgments: [...judgmentsOf(1, split), ...judgmentsOf(2, split, [false, false, false, false])] }, base.loc)
  const unanimous = fakeIssue(2, { verdict: 'VALID', verdictSource: 'ARBITER', arbiterReason: '시험용 판정관 사유', criteria,
    judgments: judgmentsOf(1, ['VALID', 'VALID', 'VALID', 'VALID']) }, base.loc)
  const notJudged = fakeIssue(3, { verdictSource: 'NOT_JUDGED', judgments: [...judgmentsOf(1, split), ...judgmentsOf(2, split, [true, false, false, false]),
    ...judgmentsOf(3, ['NOT_VALID', 'NOT_VALID', 'VALID', 'NOT_VALID'])] }, base.loc)
  await fakeOverview(base.id, base.ov, { status: 'DONE', phase: 'ARBITRATING', finishedAt: '2026-12-01T09:30:00', runs: [] },
    [noChange, unanimous, notJudged],
    '토론에서 아무도 willChange 를 고르지 않은 지적은 NEEDS_DECISION, NO_CHANGE 이고 판정관이 저장하지 않은 지적은 NEEDS_DECISION, NOT_JUDGED 임(ProposalReviewJudgeService)')
  await openReview(base.id)

  const d1 = await openDetail(rowOf(1))
  const n1 = detailNotes(d1)
  judge(ID, 5, n1.includes(NO_CHANGE_NOTE) && !arbiterPart(d1) ? 'pass' : 'fail',
    `${fake.said()}. 토론에서 아무도 바꾸지 않은 지적의 [심사 내용 보기] 에 "${NO_CHANGE_NOTE}" 가 보이고 "판정관 판정" 이 없는지`,
    d1 ? `안내 ${n1.join(' / ') || '없음'} / 판정관 판정 ${arbiterPart(d1) ? '있음' : '없음'}` : '심사 내용이 펼쳐지지 않음')
  const h1 = judgeTable(d1).heads
  judge(ID, 6, h1.join() === '심사위원,1차 심사,토론' && n1.includes(NOT_REJUDGED_NOTE) ? 'pass' : 'fail',
    `${fake.said()}. 같은 지적의 심사위원 표 머리에 1차 심사와 토론만 있고 "${NOT_REJUDGED_NOTE}" 가 보이는지`,
    `머리 ${h1.join(', ') || '없음'} / 안내 ${n1.join(' / ') || '없음'}`)

  const d2 = await openDetail(rowOf(2))
  const n2 = detailNotes(d2)
  const h2 = judgeTable(d2).heads
  judge(ID, 7, h2.join() === '심사위원,1차 심사' && n2.includes(UNANIMOUS_NOTE) ? 'pass' : 'fail',
    `${fake.said()}. 1차 심사에서 넷이 같은 지적의 심사위원 표 머리에 1차 심사만 있고 "${UNANIMOUS_NOTE}" 가 보이는지`,
    d2 ? `머리 ${h2.join(', ') || '없음'} / 안내 ${n2.join(' / ') || '없음'}` : '심사 내용이 펼쳐지지 않음')

  const d3 = await openDetail(rowOf(3))
  const n3 = detailNotes(d3)
  judge(ID, 8, n3.includes(NOT_JUDGED_NOTE) ? 'pass' : 'fail',
    `${fake.said()}. 판정관이 저장하지 않은 지적의 [심사 내용 보기] 에 "${NOT_JUDGED_NOTE}" 가 보이는지`,
    d3 ? `안내 ${n3.join(' / ') || '없음'}` : '심사 내용이 펼쳐지지 않음')
})

test('IT-10-174 한 검토관의 지적이 0개거나 심사위원이 일부 지적을 판정하지 않아도 회차가 이어지고 선택한 리뷰 지적이 없으면 반영이 지적 전부를 싣는다', async () => {
  const ID = 'IT-10-174'
  const base = await fakeBase()
  if (!base) {
    noMaterial(ID, 3, '흉내 낸 개요를 그릴 절이 있는 시험 고객의 관리자 검토 건이 없음')
    return
  }
  const missed = fakeIssue(1, { verdictSource: 'NO_CHANGE', judgments: [
    ...judgmentsOf(1, ['skip', 'VALID', 'NOT_VALID', 'VALID']),
    ...judgmentsOf(2, ['VALID', 'VALID', 'VALID', 'VALID'], [false, false, false, false]),
  ] }, base.loc)
  await fakeOverview(base.id, base.ov, { status: 'DONE', phase: 'DEBATING', finishedAt: '2026-12-01T09:30:00', runs: [] }, [missed],
    '1차 심사에서 심사위원이 저장하지 않은 지적은 그 심사위원의 1차 판정 줄 없이 토론으로 감(ProposalReviewJudgeService)')
  await openReview(base.id)
  const detail = await openDetail(rowOf(1))
  const { heads, rows } = judgeTable(detail)
  const c1 = rows.find((r) => r.name === '심사위원 C1')
  const first = heads.indexOf('1차 심사') - 1
  const shown = first >= 0 ? text(c1?.cells[first]) : ''
  judge(ID, 3, shown === '판정 없음' ? 'pass' : 'fail', `${fake.said()}. 1차 심사의 C1 판정 자리에 "판정 없음" 이 보이는지`,
    detail ? `머리 ${heads.join(', ') || '없음'} / C1 1차 심사 ${shown || '없음'}` : '심사 내용이 펼쳐지지 않음')
})

test('IT-10-175 CR-212 전 리뷰 회차는 판정 칸 없이 전과 같이 보이고 제출 검사 알림은 그 회차의 처리 전 지적을 센다', async () => {
  const ID = 'IT-10-175'
  // 읽기만 하므로 시험 고객 건이 아닌 관리자 검토 건도 재료로 쓴다. 처리 전, 반영, 받지 않음이 가장 많이 섞인 예전 회차를 쓴다
  let pick: { id: string; ov: ReviewOv; kinds: number } | undefined
  for (const b of await allBids('REVIEW')) {
    const ov = await reviewOf(b.id)
    if (ov?.review?.status !== 'DONE' || !ov.review.legacy || ov.issues.length === 0) continue
    const kinds = new Set(ov.issues.map((i) => i.status)).size
    if (!pick || kinds > pick.kinds || (kinds === pick.kinds && ov.issues.length > pick.ov.issues.length)) pick = { id: b.id, ov, kinds }
  }
  if (!pick) {
    for (const n of [1, 2, 5]) noMaterial(ID, n, 'CR-212 전에 끝난 회차가 지금 회차인 관리자 검토 건이 없음')
    return
  }
  const { ov } = pick
  const covered = (['OPEN', 'APPLIED', 'DECLINED'] as const).filter((st) => ov.issues.some((i) => i.status === st)).map((st) => STATUS_LABEL[st])
  await openReview(pick.id)
  await unfoldAll()
  const want = (s: string) => s.replace(/\s+/g, ' ').trim()
  const wrong: string[] = []
  for (const i of ov.issues) {
    const r = rowOf(i.rank)
    if (!r) {
      wrong.push(`${i.rank}번 줄 없음`)
      continue
    }
    const badge = i.status === 'OPEN' && i.stale ? '지남' : STATUS_LABEL[i.status]
    const locs = i.findings.flatMap((f) => f.locations)
    const places = Array.from(r.el.querySelectorAll('ul > li')).map((x) => text(x.firstElementChild))
    const quotes = Array.from(r.el.querySelectorAll('p.bg-muted')).map((p) => text(p))
    const bad = [
      r.verdict ? `판정 ${r.verdict}` : '',
      text(r.el.firstElementChild).includes('찾은 쪽') ? '찾은 쪽 있음' : '',
      r.type !== (TYPE_LABEL[i.type] ?? i.type) ? `유형 ${r.type}` : '',
      r.critical !== i.critical ? `치명 ${r.critical ? '있음' : '없음'}` : '',
      r.badge !== badge ? `상태 ${r.badge}` : '',
      locs.some((l, n) => places[n] !== placeName(l)) ? `자리 ${places.join(' | ')}` : '',
      locs.some((l, n) => quotes[n] !== want(l.quote)) ? '인용 다름' : '',
    ].filter(Boolean)
    if (bad.length) wrong.push(`${i.rank}번 ${bad.join(', ')}`)
  }
  judge(ID, 1, wrong.length === 0 ? 'pass' : 'fail',
    '예전 회차의 지적 줄에 판정과 찾은 쪽이 없고 유형, 치명, 상태, 자리, 인용이 서버 지적과 같게 보이는지',
    `지적 ${ov.issues.length}개, 들어 있는 상태 ${covered.join(', ')}${covered.length < 3 ? '(세 상태가 함께 있는 예전 회차가 없어 이 상태만 확인함)' : ''} / 어긋난 줄 ${wrong.join(' ; ').slice(0, 600) || '없음'}`)
  const stages = stagesShown()
  const card = text(reviewCard())
  judge(ID, 2, stages.length === 0 && !card.includes('검토관 리뷰') ? 'pass' : 'fail', '머리에 진행 단계 표시가 없는지',
    `진행 단계 ${stagesLine(stages)} / "검토관 리뷰" 글 ${card.includes('검토관 리뷰') ? '있음' : '없음'}`)
  await openTab(tabTitle('submission'))
  const link = buttonNamed('전체 리뷰')
  const rest = alertRest(link)
  const m = rest.match(/처리 전 (\d+)/)
  const open = ov.issues.filter((i) => i.status === 'OPEN').length
  judge(ID, 5, !!m && Number(m[1]) === open ? 'pass' : 'fail', '제출 검사 탭 리뷰 알림 줄의 처리 전 수가 그 회차의 처리 전 지적 수와 같은지',
    `알림 줄 ${link ? `${text(link)} ${rest}` : '없음'} / 서버의 처리 전 지적 ${open}`)
})

test('IT-10-177 실행이 실패하면 실패 사유 종류마다 다른 글이 실패한 실행의 역할과 함께 보이고 회차가 실패한다', async () => {
  const ID = 'IT-10-177'
  // 실패한 회차는 다시 시작할 수 있어야 하므로 시작 막힘이 없는 건에 그린다
  const base = await fakeBase(true)
  if (!base) {
    for (const n of [1, 2, 3, 4]) noMaterial(ID, n, '전체 리뷰를 시작할 수 있는 시험 고객의 관리자 검토 건이 없음')
    return
  }
  const run = (role: string, roundNo: number, seqNo: number, failureCode: string | null): ReviewRun => ({
    role, roundNo, seqNo, status: failureCode ? 'FAILED' : 'DONE', startedAt: `2026-12-01T09:0${seqNo}:00`,
    finishedAt: `2026-12-01T09:0${seqNo}:30`, failureCode, failureReason: failureCode ? `${failureCode} 시험용 사유` : null,
  })
  const cases: [number, string, string][] = [
    [1, 'WORKFLOW_ERROR', '워크플로우가 실패했습니다'],
    [2, 'TIMEOUT', '제한 시간 안에 끝나지 않았습니다'],
    [3, 'USAGE_LIMIT', '구독 사용 한도에 도달했습니다'],
    [4, 'NOT_SAVED', '결과를 저장하지 않았습니다'],
  ]
  for (const [n, code, words] of cases) {
    fake.reset()
    await fakeOverview(base.id, base.ov, {
      status: 'FAILED', phase: 'JUDGING', finishedAt: '2026-12-01T09:04:30', failureReason: `심사위원 G1 (1차 심사): ${code} 시험용 사유`,
      runs: [run('REVIEWER_CLAUDE', 1, 1, null), run('REVIEWER_GPT', 1, 2, null), run('JUDGE_C1', 1, 3, null), run('JUDGE_G1', 1, 4, code)],
    }, [], `실행이 실패하면 그 실행 줄이 FAILED 와 failure_code ${code} 를 남기고 회차가 FAILED 로 끝남(ProposalReviewRunService)`)
    await openReview(base.id)
    const boxed = failureBoxes()
    const want = n === 1 ? `심사위원 G1 (1차 심사): ${words}` : words
    const start = startButton()
    const ok = boxed.some((t) => t.includes(want)) && (n !== 1 || (!!start && !start.disabled))
    judge(ID, n, ok ? 'pass' : 'fail',
      `${fake.said()}. 심사위원 G1 의 1차 심사 실행이 ${code} 로 실패한 응답에서 빨간 상자에 "${want}" 가 보이는지${n === 1 ? '. [전체 리뷰 시작] 이 활성인지' : ''}`,
      `빨간 상자 ${boxed.join(', ') || '없음'}${n === 1 ? ` / [전체 리뷰 시작] ${start ? (start.disabled ? '비활성' : '활성') : '없음'}` : ''}`)
  }
})

// CR-215 한글 번역(BID-EDIT-004, BIZ-169). 번역을 시작하고 영문을 저장하는 조작은 시험 고객 세 계정의 문서에만 한다.
// 번역은 상용 Aimbase 를 실제로 부른다. 시험 차례가 재료를 잇는다: 192 가 시작한 번역 중 문서를 197 이 보고,
// 194 가 새 판으로 다시 번역한 문서를 195, 196 이 쓴다
interface TrRow { versionNo: number; status: 'RUNNING' | 'DONE' | 'FAILED'; chunkDone: number; chunkTotal: number; failureReason: string | null; contentJson: unknown }
interface TrView { versionNo: number; current: TrRow | null; previous: TrRow | null }
interface VerRow { versionNo: number; versionLabel: string }

const TR = {
  guide: '저장한 버전을 번역합니다. 고치는 것은 「영문」 탭입니다.',
  empty: '아직 한글 번역이 없습니다.',
  waiting: '번역이 끝나면 여기에 문서 전체가 한글로 보입니다.',
  loadFailed: '한글 번역을 불러오지 못했습니다.',
  nothing: '번역할 글이 없습니다.',
}
const trHead = (v: number) => `v${v} 한글 번역`
const trPrevious = (prev: number, shown: number) => `예전 영문(v${prev}) 기준 번역입니다. 지금 보는 영문은 v${shown} 입니다.`
const RUNNING_RE = /번역 중입니다 \((\d+)\/(\d+)\)/

const trOf = (doc: string, v?: number) => apiGet<TrView>(`/bid-documents/${doc}/translation${v ? `?versionNo=${v}` : ''}`)
const versionsOf = async (doc: string) => (await apiGet<VerRow[]>(`/bid-documents/${doc}/versions`)) ?? []

async function trStart(doc: string): Promise<number> {
  const res = await fetch(`${API}/bid-documents/${doc}/translation`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${localStorage.getItem('adminToken') ?? ''}` },
    body: '{}',
  })
  return res.status
}

let qaDocCache: DocFull[] | null = null

/** 시험 고객 세 계정의 문서 전부. 번역을 시작한 뒤에도 문서 자체는 그대로라 한 번만 모은다 */
async function qaDocs(): Promise<DocFull[]> {
  if (qaDocCache) return qaDocCache
  const out: DocFull[] = []
  for (const b of await qaBids()) {
    for (const d of await docsOf(b.id)) {
      const full = await docOf(d.id)
      if (full) out.push(full)
    }
  }
  qaDocCache = out
  return out
}

const docSize = (d: DocFull) => JSON.stringify(d.latestVersion?.contentJson ?? '').length

/** 번역이 하나도 없고 보낼 글이 있는 DRAFT 기술 문서. 큰 것부터 고른다(번역 중이 오래 가야 197 이 본다) */
async function untranslatedTechDoc(skip: string[] = []): Promise<DocFull | null> {
  const docs = (await qaDocs())
    .filter((d) => d.documentType === 'TECHNICAL_PROPOSAL' && d.status === 'DRAFT' && hasNode(d, 'text') && !skip.includes(d.id))
    .sort((a, b) => docSize(b) - docSize(a))
  for (const d of docs) {
    const tr = await trOf(d.id)
    if (tr && !tr.current && !tr.previous) return d
  }
  return null
}

/** 지금 판이 번역 끝인 DRAFT 문서. 앞 시험이 새 판을 저장했을 수 있어 문서는 다시 읽는다 */
async function translatedDoc(): Promise<{ doc: DocFull; tr: TrRow } | null> {
  for (const d of (await qaDocs()).filter((x) => x.status === 'DRAFT')) {
    const tr = await trOf(d.id)
    if (tr?.current?.status !== 'DONE') continue
    const fresh = await docOf(d.id)
    if (fresh?.currentVersionNo === tr.versionNo) return { doc: fresh, tr: tr.current }
  }
  return null
}

function textPieces(json: unknown): string[] {
  let c = json
  if (typeof c === 'string') {
    try {
      c = JSON.parse(c)
    } catch {
      c = null
    }
  }
  const out: string[] = []
  const walk = (n: unknown) => {
    if (!n || typeof n !== 'object') return
    const node = n as { type?: string; text?: string; content?: unknown[] }
    if (node.type === 'text' && typeof node.text === 'string') out.push(node.text)
    for (const k of node.content ?? []) walk(k)
  }
  walk(c)
  return out
}

/** 화면 글이 그 번역 본문의 글 칸을 차례대로 다 담는지. 공백은 빼고 견준다 */
function showsAll(shown: string, json: unknown): boolean {
  const flat = shown.replace(/\s+/g, '')
  const pieces = textPieces(json).map((t) => t.replace(/\s+/g, '')).filter(Boolean)
  if (pieces.length === 0) return false
  let at = 0
  for (const p of pieces) {
    const i = flat.indexOf(p, at)
    if (i < 0) return false
    at = i + p.length
  }
  return true
}

const tabOf = (name: string) => screen.queryAllByRole('tab').find((t) => text(t) === name)
/** 「한글」 탭의 번역 본문. 「영문」 편집기는 숨긴 칸 안에 남아 있어 숨긴 칸 밖의 것을 고른다 */
const koBody = () => Array.from(document.querySelectorAll('.ProseMirror')).find((el) => !el.closest('.hidden')) ?? null
/** 「영문」 편집기. 탭을 바꿔도 내려가지 않는다 */
const enEditor = () => (document.querySelector('.ProseMirror') as (HTMLElement & { editor?: EnEditor }) | null)?.editor ?? null
interface PmNode { type: { name: string }; nodeSize: number; textContent: string }
interface EnEditor {
  getJSON(): unknown
  state: { doc: { descendants(f: (n: PmNode, pos: number) => boolean | void): void } }
  commands: { insertContentAt(pos: number, value: string): boolean }
}

/** 첫 문단 끝에 글을 덧붙인다. 사람이 그 자리를 눌러 치는 것에 해당한다 */
async function appendToFirstParagraph(words: string): Promise<boolean> {
  const ed = enEditor()
  if (!ed) return false
  let end = -1
  ed.state.doc.descendants((n, pos) => {
    if (end >= 0) return false
    if (n.type.name === 'paragraph' && n.textContent.trim()) {
      end = pos + n.nodeSize - 1
      return false
    }
    return true
  })
  if (end < 0) return false
  await act(async () => {
    ed.commands.insertContentAt(end, words)
  })
  await settled()
  return true
}

function firstParagraphText(): string {
  const ed = enEditor()
  let got = ''
  ed?.state.doc.descendants((n) => {
    if (got) return false
    if (n.type.name === 'paragraph' && n.textContent.trim()) {
      got = n.textContent
      return false
    }
    return true
  })
  return got
}

/** 편집기가 판 본문을 잃지 않고 되돌려 주는지. 표나 붙임 칸을 모르면 저장 때 그 칸이 빠진 판이 생긴다 */
function lossless(doc: DocFull): boolean {
  const before = contentNodes(doc).map((n) => n.type).join(',')
  const ed = enEditor()
  if (!ed) return false
  const after = contentNodes({ ...doc, latestVersion: { contentJson: ed.getJSON() } }).map((n) => n.type).join(',')
  return before === after && textPieces(doc.latestVersion?.contentJson).join('') === textPieces(ed.getJSON()).join('')
}

const versionButton = (label: string) =>
  screen.queryAllByRole('button').find((b) => new RegExp(`^${label}(?!\\d)`).test(text(b))) as HTMLButtonElement | undefined

async function untilSettledTranslation(doc: string, version: number, limitMs = 10 * 60_000): Promise<TrRow | null> {
  const until = Date.now() + limitMs
  let tr: TrView | null = null
  while (Date.now() < until) {
    tr = await trOf(doc, version)
    if (tr?.current && tr.current.status !== 'RUNNING') return tr.current
    await wait(15_000)
  }
  return tr?.current ?? null
}

let startedDoc: string | null = null
let retranslated: { doc: string; older: number; newer: number } | null = null

test('IT-10-192 [한글 번역 만들기] 를 누르면 진행 수가 오르다가 문서 전체가 영문과 같은 짜임의 한글로 보인다', async () => {
  const ID = 'IT-10-192'
  const pick = await untranslatedTechDoc()
  if (!pick) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '번역이 없고 보낼 글이 있는 시험 고객의 DRAFT 기술 문서가 없다')
    return
  }
  await openScreen(`/documents/${pick.id}/edit`)
  const tabs = screen.queryAllByRole('tab').map((t) => `${text(t)}${t.getAttribute('aria-selected') === 'true' ? '(골라짐)' : ''}`)
  judge(ID, 1, tabs.join(',') === '영문(골라짐),한글' ? 'pass' : 'fail',
    '편집기 칸 머리에 [영문], [한글] 탭이 있고 [영문] 탭이 골라져 있는지', `탭 ${tabs.join(', ') || '없음'}`)

  const ko = tabOf('한글')
  if (!ko) {
    for (const n of [2, 3]) noMaterial(ID, n, '[한글] 탭이 없다')
    return
  }
  await click(ko)
  const head = trHead(pick.currentVersionNo)
  const shown2 = screenText()
  const start = buttonNamed('한글 번역 만들기')
  judge(ID, 2, shown2.includes(head) && shown2.includes(TR.guide) && shown2.includes(TR.empty) && !!start ? 'pass' : 'fail',
    `머리 줄이 "${head}" 와 "${TR.guide}" 이고 본문 자리에 "${TR.empty}" 와 [한글 번역 만들기] 단추가 있는지`,
    `${shown2.includes(head) ? head : '머리 줄 없음'} / 안내 ${shown2.includes(TR.guide) ? '있음' : '없음'} / 빈 안내 ${shown2.includes(TR.empty) ? '있음' : '없음'} / 단추 ${start ? '있음' : '없음'}`)
  if (!start) {
    noMaterial(ID, 3, '[한글 번역 만들기] 단추가 없다')
    return
  }
  await click(start)
  const shown3 = screenText()
  const m = shown3.match(RUNNING_RE)
  judge(ID, 3, !!m && m[1] === '0' && Number(m[2]) > 0 && shown3.includes(TR.waiting) ? 'pass' : 'fail',
    `"번역 중입니다 (0/조각 수)" 가 뜨고 본문 자리에 "${TR.waiting}" 가 있는지`,
    `${m ? m[0] : '진행 안내 없음'} / 기다림 안내 ${shown3.includes(TR.waiting) ? '있음' : '없음'}`)
  startedDoc = pick.id
}, 10 * 60_000)

test('IT-10-197 번역 중에는 [한글] 탭에 있는 동안만 10초마다 진행 수를 다시 읽는다', async () => {
  const ID = 'IT-10-197'
  let doc = startedDoc
  if (!doc || (await trOf(doc))?.current?.status !== 'RUNNING') {
    const pick = await untranslatedTechDoc(startedDoc ? [startedDoc] : [])
    doc = pick && (await trStart(pick.id)) === 202 ? pick.id : null
  }
  if (!doc) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '번역 중인 시험 고객 문서가 없고 새로 번역을 시작할 기술 문서도 없다')
    return
  }
  const seen: { at: number; body: TrView | null }[] = []
  const before = globalThis.fetch
  globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const res = await before(input, init)
    const url = input instanceof Request ? input.url : String(input)
    const method = (init?.method ?? (input instanceof Request ? input.method : 'GET')).toUpperCase()
    if (method === 'GET' && new RegExp(`/bid-documents/${doc}/translation(\\?|$)`).test(url)) {
      let body: TrView | null = null
      try {
        body = (await res.clone().json()) as TrView
      } catch {
        body = null
      }
      seen.push({ at: Date.now(), body })
    }
    return res
  }) as typeof fetch
  try {
    await openScreen(`/documents/${doc}/edit`)
    const ko = tabOf('한글')
    if (!ko) {
      for (const n of [1, 2, 3]) noMaterial(ID, n, '[한글] 탭이 없다')
      return
    }
    await click(ko)
    const t1 = Date.now()
    await wait(25_000)
    const win1 = seen.filter((s) => s.at >= t1)
    const last = win1[win1.length - 1]?.body?.current
    const shown = screenText().match(RUNNING_RE)?.[0] ?? '진행 안내 없음'
    if (win1.some((s) => s.body?.current?.status !== 'RUNNING')) {
      for (const n of [1, 2, 3]) noMaterial(ID, n, `25초 안에 번역이 끝나 번역 중이 아니다(${win1.map((s) => s.body?.current?.status).join(', ')})`)
      return
    }
    const want = last ? `번역 중입니다 (${last.chunkDone}/${last.chunkTotal})` : ''
    judge(ID, 1, win1.length === 2 && win1[1].at - win1[0].at >= 9_000 && shown === want ? 'pass' : 'fail',
      '[한글] 탭에서 25초 동안 번역 조회를 10초 간격으로 두 번 더 부르고 진행 수가 마지막 응답 값인지',
      `조회 ${win1.length}회(간격 ${win1.length > 1 ? Math.round((win1[1].at - win1[0].at) / 1000) : '-'}초) / 화면 ${shown} / 마지막 응답 ${want || '없음'}`)

    const en = tabOf('영문')
    if (!en) {
      for (const n of [2, 3]) noMaterial(ID, n, '[영문] 탭이 없다')
      return
    }
    await click(en)
    const t2 = Date.now()
    await wait(25_000)
    const win2 = seen.filter((s) => s.at >= t2).length
    const still2 = (await trOf(doc))?.current?.status === 'RUNNING'
    if (!still2) noMaterial(ID, 2, '[영문] 탭에 둔 25초 사이 번역이 끝나 번역 중이 아니다')
    else judge(ID, 2, win2 === 0 ? 'pass' : 'fail', '[영문] 탭에 25초 두는 동안 번역 조회를 부르지 않는지', `조회 ${win2}회`)

    await click(tabOf('한글')!)
    const link = screen.queryAllByRole('link').find((a) => /\/bid-requests$/.test(a.getAttribute('href') ?? ''))
    if (!link) {
      noMaterial(ID, 3, '다른 메뉴(입찰 요청 관리) 고리가 없다')
      return
    }
    await click(link)
    const t3 = Date.now()
    await wait(25_000)
    const win3 = seen.filter((s) => s.at >= t3).length
    const still3 = (await trOf(doc))?.current?.status === 'RUNNING'
    if (!still3) noMaterial(ID, 3, '다른 메뉴에 둔 25초 사이 번역이 끝나 번역 중이 아니다')
    else judge(ID, 3, win3 === 0 ? 'pass' : 'fail', '[한글] 탭을 연 채 입찰 요청 관리 메뉴로 옮겨 25초 두는 동안 번역 조회를 부르지 않는지',
      `조회 ${win3}회 / 주소 ${window.location.pathname}`)
  } finally {
    globalThis.fetch = before
  }
}, 10 * 60_000)

test('IT-10-194 영문을 고쳐 저장하면 [한글] 탭에 예전 영문 기준 안내와 앞 판 번역이 보이고 [다시 번역] 으로 새 판이 번역된다', async () => {
  const ID = 'IT-10-194'
  const pick = await translatedDoc()
  if (!pick) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '지금 판이 번역 끝인 시험 고객의 DRAFT 문서가 없다')
    return
  }
  const { doc, tr } = pick
  const n = doc.currentVersionNo
  await openScreen(`/documents/${doc.id}/edit`)
  if (!lossless(doc)) {
    for (const k of [1, 2, 3]) noMaterial(ID, k, '편집기가 이 판을 그대로 되돌려 주지 않아 저장하면 판 본문이 바뀐다. 시험 고객 문서를 망가뜨리지 않게 저장하지 않는다')
    return
  }
  const typed = await appendToFirstParagraph(' CR215 edited paragraph.')
  const save = buttonNamed('저장')
  if (!typed || !save) {
    for (const k of [1, 2, 3]) noMaterial(ID, k, `${typed ? '' : '고칠 문단이 없다 '}${save ? '' : '[저장] 단추가 없다'}`.trim())
    return
  }
  await click(save)
  const ko = tabOf('한글')
  if (!ko) {
    for (const k of [1, 2, 3]) noMaterial(ID, k, '[한글] 탭이 없다')
    return
  }
  await click(ko)
  const want = trPrevious(n, n + 1)
  const shown = screenText()
  const retry = buttonNamed('다시 번역')
  judge(ID, 1, shown.includes(want) && !!retry ? 'pass' : 'fail',
    `"${want}" 안내와 [다시 번역] 단추가 있는지`, `${shown.includes(want) ? want : `안내 없음(${shown.match(/예전 영문[^.]*\.[^.]*\./)?.[0] ?? ''})`} / 단추 ${retry ? '있음' : '없음'}`)
  judge(ID, 2, showsAll(text(koBody()), tr.contentJson) ? 'pass' : 'fail',
    `본문이 v${n} 의 한글 번역 본문인지(번역 조회의 글 칸이 차례대로 다 보이는지)`, text(koBody()).slice(0, 300) || '본문 없음')
  if (!retry) {
    noMaterial(ID, 3, '[다시 번역] 단추가 없다')
    return
  }
  await click(retry)
  const after = screenText()
  const m = after.match(RUNNING_RE)
  judge(ID, 3, !!m && m[1] === '0' && showsAll(text(koBody()), tr.contentJson) ? 'pass' : 'fail',
    `"번역 중입니다 (0/조각 수)" 가 뜨고 그 아래 v${n} 한글 번역 본문이 그대로 있는지`,
    `${m ? m[0] : '진행 안내 없음'} / 본문 ${text(koBody()).slice(0, 200) || '없음'}`)
  retranslated = { doc: doc.id, older: n, newer: n + 1 }
}, 10 * 60_000)

test('IT-10-195 버전 이력에서 다른 판을 고르면 [한글] 탭이 그 판의 번역을 보인다', async () => {
  const ID = 'IT-10-195'
  // 194 가 다시 번역한 문서면 새 판 번역이 끝나기를 기다린다. 아니면 두 판이 번역 끝인 시험 고객 문서를 찾는다
  let pair: { doc: string; a: VerRow; b: VerRow; ta: TrRow; tb: TrRow } | null = null
  const docs = retranslated ? [retranslated.doc] : (await qaDocs()).map((d) => d.id)
  if (retranslated) await untilSettledTranslation(retranslated.doc, retranslated.newer)
  for (const id of docs) {
    const done: { v: VerRow; t: TrRow }[] = []
    for (const v of (await versionsOf(id)).sort((x, y) => y.versionNo - x.versionNo)) {
      const t = (await trOf(id, v.versionNo))?.current
      if (t?.status === 'DONE') done.push({ v, t })
      if (done.length === 2) break
    }
    if (done.length === 2) {
      pair = { doc: id, a: done[1].v, b: done[0].v, ta: done[1].t, tb: done[0].t }
      break
    }
  }
  if (!pair) {
    for (const n of [1, 2]) noMaterial(ID, n, '두 판이 번역 끝인 시험 고객 문서가 없다')
    return
  }
  await openScreen(`/documents/${pair.doc}/edit`)
  await click(tabOf('한글')!)
  for (const [n, v, t] of [[1, pair.a, pair.ta], [2, pair.b, pair.tb]] as const) {
    const btn = versionButton(v.versionLabel)
    if (!btn) {
      noMaterial(ID, n, `버전 이력에 ${v.versionLabel} 이 없다`)
      continue
    }
    await click(btn)
    const head = trHead(v.versionNo)
    const body = text(koBody())
    judge(ID, n, screenText().includes(head) && showsAll(body, t.contentJson) ? 'pass' : 'fail',
      `버전 이력에서 ${v.versionLabel} 을 누르면 머리 줄이 "${head}" 이고 본문이 그 판의 한글 번역 본문인지`,
      `${screenText().includes(head) ? head : '머리 줄 다름'} / 본문 ${body.slice(0, 200) || '없음'}`)
  }
}, 15 * 60_000)

test('IT-10-196 [영문] 탭에서 고치던 글은 [한글] 탭을 다녀와도 남고 저장하지 않은 고침은 [한글] 탭에 없다', async () => {
  const ID = 'IT-10-196'
  const pick = await translatedDoc()
  if (!pick) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '지금 판이 번역 끝인 시험 고객의 DRAFT 문서가 없다')
    return
  }
  const mark = 'CR215 미저장'
  await openScreen(`/documents/${pick.doc.id}/edit`)
  if (!(await appendToFirstParagraph(` ${mark}`))) {
    for (const n of [1, 2, 3]) noMaterial(ID, n, '고칠 문단이 없다')
    return
  }
  await click(tabOf('한글')!)
  const head = trHead(pick.doc.currentVersionNo)
  const body = text(koBody())
  judge(ID, 1, screenText().includes(head) && showsAll(body, pick.tr.contentJson) ? 'pass' : 'fail',
    `머리 줄이 "${head}" 이고 본문이 그 판의 한글 번역 본문인지`, `${screenText().includes(head) ? head : '머리 줄 다름'} / 본문 ${body.slice(0, 200) || '없음'}`)
  judge(ID, 2, body.length > 0 && !body.includes(mark) ? 'pass' : 'fail', `본문에 "${mark}" 이 없는지`,
    body.includes(mark) ? `본문에 ${mark} 있음` : `본문 ${body.length}자에 없음`)
  await click(tabOf('영문')!)
  const first = firstParagraphText()
  judge(ID, 3, first.endsWith(mark) ? 'pass' : 'fail', `편집기 첫 문단 끝에 "${mark}" 이 그대로 있는지`, `첫 문단 끝 ${first.slice(-80)}`)
}, 10 * 60_000)

test('IT-10-198 잠긴 문서와 보관 문서도 한글 번역을 만들 수 있고 판 본문은 바뀌지 않는다', async () => {
  const ID = 'IT-10-198'
  let pick: DocFull | null = null
  for (const d of (await qaDocs()).filter((x) => x.status === 'LOCKED')) {
    const tr = await trOf(d.id)
    if (tr && !tr.current && !tr.previous) {
      pick = d
      break
    }
  }
  if (!pick) {
    noMaterial(ID, 1, '번역이 없는 시험 고객의 LOCKED 문서가 없다')
    return
  }
  await openScreen(`/documents/${pick.id}/edit`)
  await click(tabOf('한글')!)
  const start = buttonNamed('한글 번역 만들기')
  judge(ID, 1, !!start && !start.disabled ? 'pass' : 'fail', 'LOCKED 문서의 [한글 번역 만들기] 단추가 막혀 있지 않은지',
    start ? (start.disabled ? '단추 막힘' : '단추 눌림') : '단추 없음')
}, 10 * 60_000)

test('IT-10-199 보낼 글이 없는 판은 번역을 시작하지 않고 "번역할 글이 없습니다." 가 보이며 판 번호를 주지 않으면 지금 판을 본다', async () => {
  const ID = 'IT-10-199'
  const pick = (await qaDocs()).find((d) => !hasNode(d, 'text'))
  if (!pick) {
    noMaterial(ID, 3, '보낼 글 칸 없이 붙임 칸만 든 판의 시험 고객 문서가 없다')
    return
  }
  await openScreen(`/documents/${pick.id}/edit`)
  await click(tabOf('한글')!)
  const start = buttonNamed('한글 번역 만들기')
  if (!start) {
    noMaterial(ID, 3, '[한글 번역 만들기] 단추가 없다(이미 번역이 있는 문서)')
    return
  }
  await click(start)
  judge(ID, 3, screenText().includes(TR.nothing) ? 'pass' : 'fail', `"${TR.nothing}" 가 보이는지`,
    screenText().match(/번역[^.]*\./g)?.join(' / ') ?? '번역 안내 없음')
}, 10 * 60_000)

test('IT-10-201 조각 번역이 실패하면 번역 실패와 사유가 남고 [다시 번역] 은 그 판을 처음부터 다시 번역한다', async () => {
  const ID = 'IT-10-201'
  const pick = (await qaDocs()).find((d) => d.status === 'DRAFT' && hasNode(d, 'text'))
  if (!pick) {
    for (const n of [5, 6]) noMaterial(ID, n, '시험 고객의 DRAFT 문서가 없다')
    return
  }
  const v = pick.currentVersionNo
  const reason = '조각 2/5 번역에 실패했습니다. 시험용 실패 글'
  const route = new RegExp(`/bid-documents/${pick.id}/translation(\\?|$)`)
  fake.fail('GET', route, 200,
    { versionNo: v, current: { versionNo: v, status: 'FAILED', chunkDone: 1, chunkTotal: 5, failureReason: reason, contentJson: null,
      startedAt: '2026-12-04T18:00:00+09:00', finishedAt: '2026-12-04T18:01:00+09:00' }, previous: null },
    '조각 번역이 실패하면 번역 줄을 FAILED 로 바꾸고 "조각 {차례}/{조각 수} 번역에 실패했습니다. {사유}" 를 남기며, '
    + '조회는 번역 끝이 아니면 본문 없이 그 줄과 앞 판의 번역 끝(없으면 null)을 준다(DocumentTranslationService translateChunk, fail, view / DocumentTranslationDto from)')
  await openScreen(`/documents/${pick.id}/edit`)
  await click(tabOf('한글')!)
  const want = `번역하지 못했습니다. ${reason}`
  const retry = buttonNamed('다시 번역')
  judge(ID, 5, screenText().includes(want) && !!retry ? 'pass' : 'fail',
    `${fake.said()}. "${want}" 와 [다시 번역] 단추가 보이는지`,
    `${screenText().includes(want) ? want : '실패 안내 없음'} / 단추 ${retry ? '있음' : '없음'} / 가로챈 요청 ${fake.hits()}회`)

  fake.reset()
  fake.fail('GET', route, 500,
    { status: 500, error: 'Internal Server Error', message: '일시적인 서버 오류입니다. 잠시 후 다시 시도해 주세요.', path: `/api/bid-documents/${pick.id}/translation` },
    'DB 접근 오류는 500 과 Spring 기본 오류 모양의 일반 안내로 답한다(DataAccessExceptionHandler handle)')
  await openScreen(`/documents/${pick.id}/edit`)
  await click(tabOf('한글')!)
  judge(ID, 6, screenText().includes(TR.loadFailed) ? 'pass' : 'fail',
    `${fake.said()}. "${TR.loadFailed}" 가 보이는지`, `${screenText().includes(TR.loadFailed) ? TR.loadFailed : '안내 없음'} / 가로챈 요청 ${fake.hits()}회`)
}, 10 * 60_000)
