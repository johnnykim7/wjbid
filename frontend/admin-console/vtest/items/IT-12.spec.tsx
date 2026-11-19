import { beforeAll, test } from 'vitest'
import { judge, noMaterial, reportTo } from '../report'
import { API, apiGet, buttonNamed, click, loginAs, openScreen, screen, screenText, text, transitionTo, user, within } from '../harness'
import { traffic } from '../setup'
import { seedId } from '../seed'

reportTo('IT-12')

// 전이 시험은 회차마다 넣는 시딩 입찰 건에만 건다(tools/testbook/seed/12-*.sql). 실제 고객 건이 움직이지 않는다
const ADMIN = process.env.VTEST_ADMIN ?? 'smoke-admin@example.com'

beforeAll(async () => {
  await loginAs(ADMIN)
})

/** 입찰 상세 머리(공고 제목 옆)의 현재 상태 표시 */
function detailState(): string {
  const head = document.querySelector('[data-slot="detail-header"]')
  return text(head?.querySelector('[data-slot="badge"]'))
}

/** 입찰 요청 관리 목록에서 그 공고 제목의 줄 */
function listRow(title: string): HTMLTableRowElement | undefined {
  return Array.from(document.querySelectorAll('tbody tr')).find((tr) => text((tr as HTMLTableRowElement).cells[0]) === title) as
    | HTMLTableRowElement
    | undefined
}

async function filterTab(label: string) {
  const tab = buttonNamed(label)
  if (tab) await click(tab)
}

/** 거른 목록을 쪽마다 넘기며 그 공고 제목의 줄을 찾는다. 그 상태 건이 한 쪽을 넘으면 첫 쪽에 없을 수 있다 */
async function findRow(title: string): Promise<HTMLTableRowElement | undefined> {
  for (;;) {
    const row = listRow(title)
    if (row) return row
    const next = buttonNamed('다음')
    if (!next || next.disabled) return undefined
    await click(next)
  }
}

test('IT-12-031 입찰 요청 관리 목록에서 DOCS_RECEIVED 를 ANALYZING 으로 전이한다', async () => {
  const ID = 'IT-12-031'
  const id = seedId('12.b031_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 12.b031_virtual_bid(DOCS_RECEIVED 입찰 건)가 없다')
    noMaterial(ID, 2, '시딩 12.b031_virtual_bid(DOCS_RECEIVED 입찰 건)가 없다')
    return
  }
  // 목록 줄은 공고 제목으로 찾는다. 제목은 시험 코드에 쓰지 않고 그 입찰 건을 서버에서 읽어 온다
  const title = (await apiGet<{ opportunityTitle?: string }>(`/admin/bid-requests/${id}`))?.opportunityTitle
  await openScreen('/bid-requests')
  await filterTab('문서 접수 완료')
  const row = title ? listRow(title) : undefined
  const opener = row && Array.from(row.querySelectorAll('button')).find((b) => text(b) === '상태 전환')
  if (!row || !opener) {
    noMaterial(ID, 1, `문서 접수 완료 목록 첫 쪽에 그 입찰 건(${title ?? '제목 없음'}) 줄이 없다`)
    noMaterial(ID, 2, `문서 접수 완료 목록 첫 쪽에 그 입찰 건(${title ?? '제목 없음'}) 줄이 없다`)
    return
  }
  const blocked = await transitionTo('분석 중', opener)
  // 문서 접수 완료로 거른 목록에서는 전이한 줄이 빠진다. 분석 중으로 걸러 그 줄의 상태를 본다
  await filterTab('분석 중')
  const after = await findRow(title!)
  const state = after ? text(after.cells[3]) : '(줄 없음)'
  judge(ID, 1, !blocked && state === '분석 중' ? 'pass' : 'fail',
    '목록에서 전이한 뒤 그 입찰 건 줄의 상태가 분석 중인지', blocked || `${title} / ${state}`)

  await openScreen(`/bid-requests/${id}`)
  const current = detailState()
  judge(ID, 2, current === '분석 중' ? 'pass' : 'fail', '입찰 상세 관리 머리의 현재 상태가 분석 중인지', current || '(상태 표시 없음)')
})

test('IT-12-034 ANALYZING 을 GENERATING 으로 전이하면 상태가 문서 작성 중이 된다', async () => {
  const ID = 'IT-12-034'
  const id = seedId('12.b034_virtual_bid')
  if (!id) {
    noMaterial(ID, 1, '시딩 12.b034_virtual_bid(ANALYZING 입찰 건)가 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const before = detailState()
  const blocked = await transitionTo('문서 작성 중')
  const after = detailState()
  judge(ID, 1, !blocked && after === '문서 작성 중' ? 'pass' : 'fail',
    '다음 상태 문서 작성 중으로 전이한 뒤 상태 표시가 문서 작성 중인지', blocked || `${before} 에서 ${after}`)
})

test('IT-12-051 ANALYZING 입찰 건의 허용 다음 상태는 GENERATING, CLOSED 둘이다', async () => {
  const ID = 'IT-12-051'
  // 다음 상태를 보기만 하고 전환하지 않아 시딩 건이 아닌 분석 중 입찰 건도 쓴다
  const list = await apiGet<{ content: { id: string }[] }>('/admin/bid-requests?state=ANALYZING&page=0&size=20')
  const id = list?.content?.[0]?.id
  if (!id) {
    noMaterial(ID, 1, '분석 중 입찰 건이 없다')
    return
  }
  await openScreen(`/bid-requests/${id}`)
  const open = buttonNamed('상태 전환')
  if (open) await click(open)
  const choices = screen.queryAllByRole('radio').map((r) => text(r.closest('label'))).filter(Boolean)
  const cancel = buttonNamed('취소')
  if (cancel) await click(cancel)
  judge(ID, 1, choices.length === 2 && choices.includes('문서 작성 중') && choices.includes('종료') ? 'pass' : 'fail',
    '상태 전환 창의 허용 다음 상태가 문서 작성 중(GENERATING), 종료(CLOSED) 둘인지', choices.join(', ') || '선택지 없음')
})

// ---------------------------------------------------------------------------
// CR-207 관리자 등급별 메뉴 권한 (IT-12-081~106). 재료는 시딩 12-3(tools/testbook/seed/12-3_admin_grades.sql).
// 시딩 키에는 번호만 있어 이름과 이메일은 수퍼관리자로 서버에서 읽어 온다. 상태를 바꾸는 시험은 화면 몫(_v) 재료만 쓴다

// 선택 칸과 체크는 포인터 잡기를 묻는다. jsdom 에 없어 비워 둔다
if (!Element.prototype.hasPointerCapture) Element.prototype.hasPointerCapture = () => false
if (!Element.prototype.setPointerCapture) Element.prototype.setPointerCapture = () => {}
if (!Element.prototype.releasePointerCapture) Element.prototype.releasePointerCapture = () => {}

interface Grade { id: string; name: string; superAdmin: boolean; menus: string[]; adminCount: number }
interface MemberInfo { id: string; email: string; role: string; companyName?: string; contactPerson?: string; createdAt?: string; adminGradeName?: string }

const asSuper = () => loginAs(ADMIN)

function none(item: string, lines: number[], why: string) {
  lines.forEach((n) => noMaterial(item, n, why))
}

async function seedGrade(key: string): Promise<Grade | null> {
  const id = seedId(key)
  if (!id) return null
  return (await apiGet<Grade[]>('/admin/grades'))?.find((g) => g.id === id) ?? null
}

async function seedMember(key: string): Promise<MemberInfo | null> {
  const id = seedId(key)
  return id ? apiGet<MemberInfo>(`/admin/members/${id}`) : null
}

/** 재료를 치우는 데만 쓴다. 판정은 화면에서 읽은 것으로 한다 */
async function apiSend(method: string, path: string) {
  return fetch(`${API}${path}`, { method, headers: { Authorization: `Bearer ${localStorage.getItem('adminToken') ?? ''}` } })
}

/** 표에서 첫 칸 글자가 같은 줄 */
function rowOf(first: string): HTMLTableRowElement | undefined {
  return Array.from(document.querySelectorAll('tbody tr')).find((tr) => text((tr as HTMLTableRowElement).cells[0]) === first) as
    | HTMLTableRowElement
    | undefined
}

/** 회원 관리 표를 쪽마다 넘기며 그 이메일 줄을 찾는다 */
async function memberRow(email: string): Promise<HTMLTableRowElement | undefined> {
  for (let i = 0; i < 100; i += 1) {
    const row = rowOf(email)
    if (row) return row
    const next = screen.queryByRole('link', { name: '다음 페이지로 이동' })
    if (!next || next.getAttribute('aria-disabled') === 'true') return undefined
    await click(next)
  }
  return undefined
}

/** 메뉴 띠의 메뉴 이름. 1:1 문의 옆 답변 대기 숫자는 뺀다 */
function navLabels(): string[] {
  return Array.from(document.querySelectorAll('aside nav a')).map((a) =>
    Array.from(a.childNodes)
      .filter((n) => n.nodeType === Node.TEXT_NODE)
      .map((n) => n.textContent ?? '')
      .join('')
      .trim(),
  )
}

/** 화면 읽기 프로그램이 읽는 글자. 오류 안내 앞 느낌표처럼 aria-hidden 으로 감춘 꾸밈은 뺀다 */
function spoken(el: Element | null | undefined): string {
  if (!el) return ''
  const copy = el.cloneNode(true) as Element
  copy.querySelectorAll('[aria-hidden="true"]').forEach((n) => n.remove())
  return text(copy)
}

const mainText = () => text(document.querySelector('main'))
const headerText = () => text(document.querySelector('header'))
const shown = (s: string) => screenText().includes(s)

async function openTab(name: string) {
  const tab = screen.queryByRole('tab', { name })
  if (tab) await click(tab)
}

const openDialog = () => screen.queryByRole('dialog') as HTMLElement | null
const openConfirm = () => screen.queryByRole('alertdialog') as HTMLElement | null

/** 창 안 체크의 이름(붙은 라벨 글자)과 체크 여부 */
function checks(root: HTMLElement) {
  return within(root).queryAllByRole('checkbox').map((cb) => ({
    el: cb,
    label: text(document.querySelector(`label[for="${cb.id}"]`)),
    on: cb.getAttribute('aria-checked') === 'true',
  }))
}

function rowButton(row: HTMLTableRowElement | undefined, name: string): HTMLButtonElement | undefined {
  return row ? (Array.from(row.querySelectorAll('button')).find((b) => text(b) === name) as HTMLButtonElement | undefined) : undefined
}

/** 관리자 추가 창을 열어 이메일로 찾는다 */
async function findCandidate(email: string): Promise<HTMLElement | null> {
  await openScreen('/admin-permissions')
  await openTab('관리자 계정')
  const add = buttonNamed('관리자 추가')
  if (!add) return null
  await click(add)
  const dialog = openDialog()
  const input = dialog?.querySelector<HTMLInputElement>('#admin-candidate-email')
  if (!dialog || !input) return null
  await user.type(input, email)
  const find = within(dialog).queryByRole('button', { name: '찾기' })
  if (find) await click(find)
  return openDialog()
}

const addButton = (dialog: HTMLElement | null) =>
  dialog ? (within(dialog).queryAllByRole('button').find((b) => text(b) === '추가') as HTMLButtonElement | undefined) : undefined

/** 등급 창 맨 아래 체크 목록이 보여야 할 순서. 수퍼관리자 메뉴 띠에서 관리자 권한을 뺀 것이다 */
let superNav: string[] = []

test('IT-12-085 수퍼관리자 내 권한은 모든 메뉴와 관리자 권한이다', async () => {
  const ID = 'IT-12-085'
  await asSuper()
  await openScreen('/')
  superNav = navLabels()
  const path = window.location.pathname
  const title = text(document.querySelector('header h1'))
  judge(ID, 2, superNav.length === 13 && superNav[12] === '관리자 권한' && title === '대시보드' ? 'pass' : 'fail',
    '메뉴 띠에 메뉴 12개와 맨 아래 관리자 권한이 보이고 첫 화면이 대시보드인지',
    `${superNav.join(', ')} / 첫 화면 ${title || '(제목 없음)'} ${path}`)
})

test('IT-12-081 수퍼관리자가 등급을 만들고 열 메뉴를 체크한다', async () => {
  const ID = 'IT-12-081'
  const NAME = '시험 영업'
  await asSuper()
  if (superNav.length === 0) {
    await openScreen('/')
    superNav = navLabels()
  }
  const before = await apiGet<Grade[]>('/admin/grades')
  await openScreen('/admin-permissions')
  const add = buttonNamed('등급 추가')
  if (!add) {
    judge(ID, 2, 'fail', '등급 탭에 [등급 추가] 가 있는지', '[등급 추가] 단추가 없다')
    noMaterial(ID, 3, '[등급 추가] 를 열지 못했다')
    return
  }
  await click(add)
  const dialog = openDialog()
  const name = dialog?.querySelector<HTMLInputElement>('#grade-name')
  const boxes = dialog ? checks(dialog) : []
  const want = superNav.filter((l) => l !== '관리자 권한')
  const order = boxes.map((b) => b.label)
  judge(ID, 2, !!name && want.length === 12 && order.join('|') === want.join('|') ? 'pass' : 'fail',
    '등급 창에 등급 이름 칸과 메뉴 12개 체크가 메뉴 띠 순서로 보이는지',
    `이름 칸 ${name ? '있음' : '없음'} / 체크 ${order.length}개 ${order.join(', ')} / 메뉴 띠 ${want.join(', ')}`)

  if (!dialog || !name) {
    noMaterial(ID, 3, '등급 창이 열리지 않았다')
    return
  }
  if (before?.some((g) => g.name === NAME)) {
    noMaterial(ID, 3, `이미 "${NAME}" 등급이 있어 새로 만들 수 없다`)
    return
  }
  try {
    await user.type(name, NAME)
    for (const label of ['회원 관리', '1:1 문의']) {
      const box = boxes.find((b) => b.label === label)
      if (box) await click(box.el)
    }
    const save = within(dialog).queryByRole('button', { name: '저장' })
    if (save) await click(save)
    const row = rowOf(NAME)
    const cells = row ? Array.from(row.cells).map((c) => text(c)) : []
    const closed = !openDialog()
    const toast = shown('등급을 저장했습니다')
    judge(ID, 3, closed && toast && cells[1] === '회원 관리, 1:1 문의' && cells[2] === '0' ? 'pass' : 'fail',
      '창이 닫히고 "등급을 저장했습니다" 가 뜨며 등급 표에 시험 영업, 회원 관리, 1:1 문의, 관리자 수 0 줄이 보이는지',
      `창 ${closed ? '닫힘' : '열림'} / 알림 ${toast ? '보임' : '안 보임'} / 줄 ${cells.join(' | ') || '(없음)'}`)
  } finally {
    // 회차마다 다시 만들 수 있게 이 시험이 만든 등급을 지운다. 관리자가 붙은 등급은 건드리지 않는다
    const made = (await apiGet<Grade[]>('/admin/grades'))?.find((g) => g.name === NAME && !g.superAdmin && g.adminCount === 0)
    if (made) await apiSend('DELETE', `/admin/grades/${made.id}`)
  }
})

test('IT-12-082 등급을 고치면 이름과 메뉴가 통째로 바뀐다', async () => {
  const ID = 'IT-12-082'
  await asSuper()
  const g = await seedGrade('12.c207_grade_edit_v')
  if (!g) return none(ID, [1, 2], '시딩 12.c207_grade_edit_v(회원 관리, 공고문 관리 등급)가 없다')
  if (g.menus.slice().sort().join(',') !== 'MEMBERS,NOTICES')
    return none(ID, [1, 2], `시딩 등급 메뉴가 이미 바뀌었다(${g.menus.join(',')}). 시딩을 다시 넣는다`)
  await openScreen('/admin-permissions')
  const edit = rowButton(rowOf(g.name), '수정')
  if (!edit) return none(ID, [1, 2], `등급 표에 ${g.name} 줄의 [수정] 이 없다`)
  await click(edit)
  const dialog = openDialog()
  const name = dialog?.querySelector<HTMLInputElement>('#grade-name')
  const boxes = dialog ? checks(dialog) : []
  const on = boxes.filter((b) => b.on).map((b) => b.label)
  judge(ID, 1, name?.value === g.name && on.join('|') === '회원 관리|공고문 관리' ? 'pass' : 'fail',
    '등급 창에 지금 이름과 회원 관리, 공고문 관리 체크가 채워져 열리는지', `이름 ${name?.value ?? '(칸 없음)'} / 체크 ${on.join(', ') || '없음'}`)
  if (!dialog || !name) return noMaterial(ID, 2, '등급 창이 열리지 않았다')
  await user.type(name, ' 2')
  for (const label of ['회원 관리', '공고문 관리', '1:1 문의']) {
    const box = boxes.find((b) => b.label === label)
    if (box) await click(box.el)
  }
  const save = within(dialog).queryByRole('button', { name: '저장' })
  if (save) await click(save)
  const row = rowOf(`${g.name} 2`)
  const menus = row ? text(row.cells[1]) : ''
  judge(ID, 2, !!row && menus === '1:1 문의' ? 'pass' : 'fail',
    '등급 표 그 줄의 이름 끝에 " 2" 가 붙고 열 수 있는 메뉴가 1:1 문의 하나인지', row ? `${text(row.cells[0])} / ${menus}` : `${g.name} 2 줄이 없다`)
})

test('IT-12-083 관리자가 쓰지 않는 등급을 지운다', async () => {
  const ID = 'IT-12-083'
  await asSuper()
  const g = await seedGrade('12.c207_grade_del_v')
  if (!g) return none(ID, [1, 2], '시딩 12.c207_grade_del_v(관리자 없는 등급)가 없다')
  await openScreen('/admin-permissions')
  const del = rowButton(rowOf(g.name), '삭제')
  if (!del) return none(ID, [1, 2], `등급 표에 ${g.name} 줄의 [삭제] 가 없다`)
  await click(del)
  const dialog = openConfirm()
  const confirm = dialog ? (within(dialog).queryAllByRole('button').find((b) => text(b) === '삭제') as HTMLButtonElement | undefined) : undefined
  const title = dialog ? text(within(dialog).queryByRole('heading')) : ''
  const desc = `${g.name} 등급을 삭제합니다. 되돌릴 수 없습니다.`
  const red = !!confirm && confirm.className.includes('bg-destructive')
  judge(ID, 1, title === '등급 삭제' && !!dialog && text(dialog).includes(desc) && red ? 'pass' : 'fail',
    `제목 "등급 삭제", 안내 "${desc}" 확인 창이 뜨고 [삭제] 가 빨간 단추인지`,
    `${dialog ? text(dialog) : '확인 창 없음'} / [삭제] ${confirm ? (red ? '빨간 단추' : `색 ${confirm.className}`) : '없음'}`)
  if (!confirm) return noMaterial(ID, 2, '확인 창의 [삭제] 가 없다')
  await click(confirm)
  const closed = !openConfirm()
  const toast = shown('등급을 삭제했습니다')
  const gone = !rowOf(g.name)
  judge(ID, 2, closed && toast && gone ? 'pass' : 'fail',
    '창이 닫히고 "등급을 삭제했습니다" 가 뜨며 등급 표에서 그 줄이 사라지는지',
    `창 ${closed ? '닫힘' : '열림'} / "등급을 삭제했습니다" ${toast ? '보임' : '안 보임'} / 줄 ${gone ? '사라짐' : '남음'} / 화면 ${screenText().slice(0, 300)}`)
})

test('IT-12-084 일반 등급 관리자는 등급이 여는 메뉴만 보고 연다', async () => {
  const ID = 'IT-12-084'
  await asSuper()
  const m = await seedMember('12.c207_admin_mi')
  if (!m || m.role !== 'ADMIN' || !m.adminGradeName) return none(ID, [2, 3], '시딩 12.c207_admin_mi(회원 관리, 1:1 문의 등급 관리자)가 없다')
  await loginAs(m.email)
  await openScreen('/')
  const labels = navLabels()
  const link = Array.from(document.querySelectorAll('aside nav a')).find((_, i) => labels[i] === '회원 관리')
  if (link) await click(link)
  const mail = Array.from(document.querySelectorAll('header span')).find((el) => text(el) === m.email)
  const beside = text(mail?.nextElementSibling)
  judge(ID, 2, beside === m.adminGradeName ? 'pass' : 'fail',
    `머리 오른쪽 이메일 옆에 등급 이름(${m.adminGradeName})이 보이는지`, `머리 ${headerText()} / 이메일 옆 ${mail ? beside || '(비어 있음)' : '이메일 없음'}`)
  const row = await memberRow(m.email)
  judge(ID, 3, row ? 'pass' : 'fail', '회원 관리 표에 시딩 관리자 자신의 이메일 줄이 보이는지', row ? text(row) : `${m.email} 줄이 없다`)
})

test('IT-12-088 가입한 회원을 이메일로 찾아 등급을 붙여 관리자로 추가한다', async () => {
  const ID = 'IT-12-088'
  await asSuper()
  const m = await seedMember('12.c207_cust_add_v')
  if (!m || m.role !== 'CUSTOMER') return none(ID, [1, 2], '시딩 12.c207_cust_add_v(비밀번호로 가입한 고객)가 없다')
  await openScreen('/admin-permissions')
  await openTab('관리자 계정')
  const add = buttonNamed('관리자 추가')
  if (!add) return none(ID, [1, 2], '관리자 계정 탭에 [관리자 추가] 가 없다')
  await click(add)
  const dialog = openDialog()
  const inputs = dialog ? Array.from(dialog.querySelectorAll('input')).map((i) => i.id) : []
  const findBtn = dialog ? within(dialog).queryByRole('button', { name: '찾기' }) : null
  const extra = dialog ? within(dialog).queryAllByRole('combobox').length + dialog.querySelectorAll('dl').length : 0
  judge(ID, 1, inputs.join() === 'admin-candidate-email' && !!findBtn && extra === 0 ? 'pass' : 'fail',
    '창 본문에 이메일 칸과 [찾기] 만 보이고 회원 정보와 등급 선택 칸이 없는지(바닥의 [취소] [추가] 는 따지지 않는다)',
    `${dialog ? text(dialog) : '창 없음'} / 칸 ${inputs.join(', ') || '없음'} / 찾기 ${findBtn ? '있음' : '없음'} / 회원 정보, 등급 칸 ${extra}`)
  if (!dialog) return noMaterial(ID, 2, '관리자 추가 창이 열리지 않았다')
  const input = dialog.querySelector<HTMLInputElement>('#admin-candidate-email')
  if (!input || !findBtn) return noMaterial(ID, 2, '이메일 칸이나 [찾기] 가 없다')
  await user.type(input, m.email)
  await click(findBtn)
  const after = openDialog()
  const info = after?.querySelector('dl')
  const pairs = info ? Array.from(info.querySelectorAll('dt')).map((dt) => `${text(dt)}=${text(dt.nextElementSibling)}`) : []
  const company = m.companyName || '-'
  const contact = m.contactPerson || '-'
  const joined = m.createdAt ? new Date(m.createdAt).toLocaleDateString('ko-KR') : '-'
  const gradeBox = after ? within(after).queryAllByRole('combobox').length : 0
  const addBtn = addButton(after)
  const ok = pairs.join('|') === `회사명=${company}|담당자=${contact}|가입일=${joined}` && gradeBox === 1 && !!addBtn?.disabled
  judge(ID, 2, ok ? 'pass' : 'fail',
    '그 회원의 회사명, 담당자, 가입일과 등급 선택 칸이 보이고 등급을 선택하기 전에는 [추가] 가 잠겨 있는지',
    `${pairs.join(', ') || '회원 정보 없음'} / 기대 회사명=${company}, 담당자=${contact}, 가입일=${joined} / 등급 칸 ${gradeBox} / [추가] ${addBtn ? (addBtn.disabled ? '잠김' : '눌림') : '없음'}`)
  const cancel = after ? within(after).queryByRole('button', { name: '취소' }) : null
  if (cancel) await click(cancel)
})

test('IT-12-089 관리자 표에서 등급을 바꾸면 그 관리자의 다음 요청부터 바뀐 권한이다', async () => {
  const ID = 'IT-12-089'
  await asSuper()
  const m = await seedMember('12.c207_admin_m_v')
  const to = await seedGrade('12.c207_grade_inq')
  if (!m || m.role !== 'ADMIN' || !to) return none(ID, [1], '시딩 12.c207_admin_m_v(회원 관리 등급 관리자)나 12.c207_grade_inq(1:1 문의 등급)가 없다')
  if (m.adminGradeName === to.name) return none(ID, [1], `시딩 관리자가 이미 ${to.name} 등급이다. 시딩을 다시 넣는다`)
  await openScreen('/admin-permissions')
  await openTab('관리자 계정')
  const row = rowOf(m.email)
  const trigger = row?.querySelector<HTMLElement>('[role="combobox"]')
  if (!trigger) return none(ID, [1], `관리자 표에 ${m.email} 줄의 등급 선택 칸이 없다`)
  await click(trigger)
  const option = screen.queryAllByRole('option').find((o) => text(o) === to.name)
  if (!option) return none(ID, [1], `등급 선택 목록에 ${to.name} 이 없다`)
  await click(option)
  const toast = shown('등급을 바꿨습니다')
  const now = text(rowOf(m.email)?.querySelector('[role="combobox"]'))
  judge(ID, 1, toast && now === to.name ? 'pass' : 'fail',
    `"등급을 바꿨습니다" 가 뜨고 선택 칸이 1:1 문의 등급(${to.name})인지`, `알림 ${toast ? '보임' : '안 보임'} / 선택 칸 ${now || '(비어 있음)'}`)
})

test('IT-12-090 관리자를 해제하면 고객으로 돌아간다', async () => {
  const ID = 'IT-12-090'
  await asSuper()
  const m = await seedMember('12.c207_admin_rel_v')
  if (!m || m.role !== 'ADMIN') return none(ID, [1, 2, 3], '시딩 12.c207_admin_rel_v(일반 등급 관리자)가 없거나 이미 해제됐다')
  await openScreen('/admin-permissions')
  await openTab('관리자 계정')
  const revoke = rowButton(rowOf(m.email), '관리자 해제')
  if (!revoke) return none(ID, [1, 2, 3], `관리자 표에 ${m.email} 줄의 [관리자 해제] 가 없다`)
  await click(revoke)
  const dialog = openConfirm()
  const confirm = dialog ? (within(dialog).queryAllByRole('button').find((b) => text(b) === '관리자 해제') as HTMLButtonElement | undefined) : undefined
  const title = dialog ? text(within(dialog).queryByRole('heading')) : ''
  const desc = `${m.email} 계정은 고객으로 돌아가고 관리자 콘솔에 들어올 수 없습니다.`
  const red = !!confirm && confirm.className.includes('bg-destructive')
  judge(ID, 1, title === '관리자 해제' && !!dialog && text(dialog).includes(desc) && red ? 'pass' : 'fail',
    `제목 "관리자 해제", 안내 "${desc}" 확인 창이 뜨고 [관리자 해제] 가 빨간 단추인지`,
    `${dialog ? text(dialog) : '확인 창 없음'} / [관리자 해제] ${confirm ? (red ? '빨간 단추' : `색 ${confirm.className}`) : '없음'}`)
  if (!confirm) return none(ID, [2, 3], '확인 창의 [관리자 해제] 가 없다')
  await click(confirm)
  const closed = !openConfirm()
  const toast = shown('관리자에서 해제했습니다')
  const gone = !rowOf(m.email)
  judge(ID, 2, closed && toast && gone ? 'pass' : 'fail',
    '창이 닫히고 "관리자에서 해제했습니다" 가 뜨며 관리자 표에서 그 줄이 사라지는지',
    `창 ${closed ? '닫힘' : '열림'} / 알림 ${toast ? '보임' : '안 보임'} / 줄 ${gone ? '사라짐' : '남음'}`)
  await openScreen('/members')
  const row = await memberRow(m.email)
  const role = row ? text(row.cells[3]) : ''
  judge(ID, 3, role === '고객' ? 'pass' : 'fail', '회원 관리에서 그 회원 역할이 고객으로 보이는지', row ? `${m.email} / 역할 ${role}` : `${m.email} 줄이 없다`)
})

test('IT-12-091 회원 관리 역할 칸은 관리자면 등급 이름을 함께 보인다', async () => {
  const ID = 'IT-12-091'
  await asSuper()
  const a = await seedMember('12.c207_admin_mi')
  const c = await seedMember('12.c207_cust')
  if (!a || a.role !== 'ADMIN' || !a.adminGradeName || !c) return none(ID, [1], '시딩 12.c207_admin_mi(등급 있는 관리자)나 12.c207_cust(고객)가 없다')
  await openScreen('/members')
  const aRow = await memberRow(a.email)
  const aRole = aRow ? text(aRow.cells[3]) : '(줄 없음)'
  await openScreen('/members')
  const cRow = await memberRow(c.email)
  const cRole = cRow ? text(cRow.cells[3]) : '(줄 없음)'
  judge(ID, 1, aRole === `관리자(${a.adminGradeName})` && cRole === '고객' ? 'pass' : 'fail',
    `시딩 관리자 줄 역할 칸이 "관리자(${a.adminGradeName})", 시딩 고객 줄은 고객인지`, `${a.email} ${aRole} / ${c.email} ${cRole}`)
})

test('IT-12-093 등급 이름이 비었거나 없는 이메일이거나 메뉴 없는 등급이면 안내를 보인다', async () => {
  const ID = 'IT-12-093'
  await asSuper()
  const e = await seedMember('12.c207_admin_nomenu')

  await openScreen('/admin-permissions')
  const add = buttonNamed('등급 추가')
  if (add) {
    await click(add)
    const save = openDialog() ? within(openDialog()!).queryByRole('button', { name: '저장' }) : null
    if (save) await click(save)
    const dialog = openDialog()
    const input = dialog?.querySelector('#grade-name')
    const err = dialog?.querySelector('#grade-name-error')
    const under = !!input && !!err && input.parentElement === err.parentElement
    judge(ID, 1, !!dialog && under && spoken(err) === '등급 이름을 넣으세요' ? 'pass' : 'fail',
      '이름 칸 아래 "등급 이름을 넣으세요" 가 보이고 창이 남는지', `창 ${dialog ? '남음' : '닫힘'} / 칸 아래 ${err ? spoken(err) : '안내 없음'}`)
    const cancel = dialog ? within(dialog).queryByRole('button', { name: '취소' }) : null
    if (cancel) await click(cancel)
  } else {
    judge(ID, 1, 'fail', '등급 탭에 [등급 추가] 가 있는지', '[등급 추가] 단추가 없다')
  }

  const nobody = `nobody.${Date.now()}@example.com`
  const dialog = await findCandidate(nobody)
  if (!dialog) {
    noMaterial(ID, 3, '관리자 추가 창이 열리지 않았다')
  } else {
    const err = text(dialog).includes('가입한 회원이 아닙니다')
    const addBtn = addButton(dialog)
    judge(ID, 3, err && addBtn?.disabled === true ? 'pass' : 'fail',
      '결과 자리에 "가입한 회원이 아닙니다" 가 보이고 [추가] 가 잠겨 눌리지 않는지',
      `안내 ${err ? '보임' : '없음'} / [추가] ${addBtn ? (addBtn.disabled ? '잠긴 채 보임' : '눌리는 채 보임') : '없음'} / 창 ${text(dialog)}`)
  }

  if (!e || e.role !== 'ADMIN') {
    noMaterial(ID, 4, '시딩 12.c207_admin_nomenu(메뉴 없는 등급 관리자)가 없다')
    return
  }
  await loginAs(e.email)
  await openScreen('/')
  const nav = navLabels()
  const main = document.querySelector('main')
  const logout = main ? within(main as HTMLElement).queryByRole('button', { name: '로그아웃' }) : null
  const body = mainText()
  judge(ID, 4, nav.length === 0 && body.includes('열 수 있는 메뉴가 없습니다. 수퍼관리자에게 요청하세요.') && !!logout ? 'pass' : 'fail',
    '메뉴 띠가 비고 본문에 "열 수 있는 메뉴가 없습니다. 수퍼관리자에게 요청하세요." 와 [로그아웃] 이 보이는지',
    `메뉴 띠 ${nav.join(', ') || '비어 있음'} / 본문 ${body} / 본문 [로그아웃] ${logout ? '있음' : '없음'}`)
})

test('IT-12-096 메뉴가 일부인 관리자도 함께 쓰는 화면 요소는 맞게 열리고 닫힌다', async () => {
  const ID = 'IT-12-096'
  await asSuper()
  const g = await seedMember('12.c207_admin_bid')
  if (!g || g.role !== 'ADMIN') return none(ID, [1], '시딩 12.c207_admin_bid(입찰 요청 관리 등급 관리자)가 없다')
  await loginAs(g.email)
  const from = traffic.calls.length
  await openScreen('/')
  const calls = traffic.calls.slice(from)
  const counts = calls.filter((c) => /\/admin\/inquiries\/counts(\?|$)/.test(c))
  const badge = Array.from(document.querySelectorAll('aside nav a span')).map((s) => text(s)).filter((t) => /^\d+$/.test(t))
  judge(ID, 1, counts.length === 0 && badge.length === 0 ? 'pass' : 'fail',
    '메뉴 띠에 1:1 문의 답변 대기 숫자가 없고 counts 요청이 나가지 않는지',
    `메뉴 띠 ${navLabels().join(', ')} / 숫자 ${badge.join(', ') || '없음'} / 나간 요청 ${calls.join(', ')}`)
})

test('IT-12-098 등급 기능은 수퍼관리자만 부른다(화면)', async () => {
  const ID = 'IT-12-098'
  await asSuper()
  const h = await seedMember('12.c207_admin_all')
  if (!h || h.role !== 'ADMIN') return none(ID, [4], '시딩 12.c207_admin_all(메뉴 12개 등급 관리자)가 없다')
  await loginAs(h.email)
  const from = traffic.calls.length
  await openScreen('/admin-permissions')
  const calls = traffic.calls.slice(from)
  const gradesCalls = calls.filter((c) => /\/admin\/grades(\?|$|\/)/.test(c))
  const body = mainText()
  judge(ID, 4, body.includes('이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요.') && gradesCalls.length === 0 ? 'pass' : 'fail',
    '본문에 "이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요." 가 보이고 등급 목록 요청이 나가지 않는지',
    `본문 ${body} / 나간 요청 ${calls.join(', ')}`)
})

test('IT-12-100 수퍼관리자 등급은 화면에 단추가 없다', async () => {
  const ID = 'IT-12-100'
  await asSuper()
  const sup = (await apiGet<Grade[]>('/admin/grades'))?.find((g) => g.superAdmin)
  if (!sup) return none(ID, [1], '수퍼관리자 등급을 읽지 못했다')
  await openScreen('/admin-permissions')
  const row = rowOf(sup.name)
  const menus = row ? text(row.cells[1]) : ''
  const buttons = row ? Array.from(row.querySelectorAll('button')).map((b) => text(b)) : []
  judge(ID, 1, !!row && menus === '모든 메뉴' && buttons.length === 0 ? 'pass' : 'fail',
    '수퍼관리자 줄의 열 수 있는 메뉴가 "모든 메뉴" 이고 [수정] [삭제] 가 없는지',
    row ? `${text(row.cells[0])} / ${menus} / 단추 ${buttons.join(', ') || '없음'}` : `${sup.name} 줄이 없다`)
})

test('IT-12-101 관리자가 쓰는 등급은 지울 수 없고 관리자 수를 알려 준다', async () => {
  const ID = 'IT-12-101'
  await asSuper()
  const g = await seedGrade('12.c207_grade_in_use')
  if (!g || g.adminCount !== 2) return none(ID, [1], `시딩 12.c207_grade_in_use(관리자 2명이 쓰는 등급)가 없다${g ? `(관리자 ${g.adminCount}명)` : ''}`)
  await openScreen('/admin-permissions')
  const del = rowButton(rowOf(g.name), '삭제')
  if (!del) return none(ID, [1], `등급 표에 ${g.name} 줄의 [삭제] 가 없다`)
  await click(del)
  const dialog = openConfirm()
  const confirm = dialog ? (within(dialog).queryAllByRole('button').find((b) => text(b) === '삭제') as HTMLButtonElement | undefined) : undefined
  if (!confirm) return none(ID, [1], '확인 창의 [삭제] 가 없다')
  await click(confirm)
  const after = openConfirm()
  const band = after?.querySelector('[data-testid="dialog-error"]')
  judge(ID, 1, !!after && text(band) === '이 등급을 쓰는 관리자 2명의 등급을 먼저 바꾸세요' ? 'pass' : 'fail',
    '확인 창 빨간 띠(오류 띠)에 "이 등급을 쓰는 관리자 2명의 등급을 먼저 바꾸세요" 가 보이고 창이 남는지',
    `창 ${after ? '남음' : '닫힘'} / 띠 ${band ? text(band) : '없음'} / 창 ${after ? text(after) : ''}`)
  const cancel = after ? within(after).queryByRole('button', { name: '취소' }) : null
  if (cancel) await click(cancel)
})

test('IT-12-102 권한 없는 주소를 직접 치면 막는다', async () => {
  const ID = 'IT-12-102'
  await asSuper()
  const k = await seedMember('12.c207_admin_mn')
  if (!k || k.role !== 'ADMIN') return none(ID, [1], '시딩 12.c207_admin_mn(회원 관리, 공고문 관리 등급 관리자)가 없다')
  await loginAs(k.email)
  const from = traffic.calls.length
  await openScreen('/collection')
  const calls = traffic.calls.slice(from)
  // 메뉴 띠는 내 권한만 읽는다(1:1 문의가 없는 등급이라 답변 대기 숫자도 읽지 않는다). 그 밖의 요청은 수집 화면이 보낸 것이다
  const screenCalls = calls.filter((c) => !/\/admin\/me(\?|$)/.test(c))
  const body = mainText()
  judge(ID, 1, body.includes('이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요.') && screenCalls.length === 0 ? 'pass' : 'fail',
    '본문에 "이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요." 가 보이고 수집 화면 요청이 나가지 않는지',
    `본문 ${body} / 나간 요청 ${calls.join(', ')}`)
})

test('IT-12-105 비밀번호 없이 SNS 로만 가입한 회원은 관리자로 추가하지 않는다', async () => {
  const ID = 'IT-12-105'
  await asSuper()
  const n = await seedMember('12.c207_cust_nopw')
  if (!n || n.role !== 'CUSTOMER') return none(ID, [1], '시딩 12.c207_cust_nopw(비밀번호 없는 고객)가 없다')
  const dialog = await findCandidate(n.email)
  if (!dialog) return none(ID, [1], '관리자 추가 창이 열리지 않았다')
  const msg = '비밀번호가 없어 관리자 콘솔에 로그인할 수 없습니다. 고객 화면에서 비밀번호 재설정을 먼저 하세요'
  const addBtn = addButton(dialog)
  judge(ID, 1, text(dialog).includes(msg) && !!addBtn?.disabled ? 'pass' : 'fail',
    `결과 자리에 "${msg}" 가 보이고 [추가] 가 잠기는지`, `${text(dialog)} / [추가] ${addBtn ? (addBtn.disabled ? '잠김' : '눌림') : '없음'}`)
})

test('IT-12-106 이미 관리자인 이메일을 찾으면 추가를 막는다', async () => {
  const ID = 'IT-12-106'
  await asSuper()
  const a = await seedMember('12.c207_admin_mi')
  if (!a || a.role !== 'ADMIN') return none(ID, [1], '시딩 12.c207_admin_mi(일반 등급 관리자)가 없다')
  const dialog = await findCandidate(a.email)
  if (!dialog) return none(ID, [1], '관리자 추가 창이 열리지 않았다')
  const addBtn = addButton(dialog)
  judge(ID, 1, text(dialog).includes('이미 관리자인 계정입니다') && !!addBtn?.disabled ? 'pass' : 'fail',
    '결과 자리에 "이미 관리자인 계정입니다" 가 보이고 [추가] 가 잠기는지', `${text(dialog)} / [추가] ${addBtn ? (addBtn.disabled ? '잠김' : '눌림') : '없음'}`)
})
