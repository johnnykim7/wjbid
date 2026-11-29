import { createContext, Fragment, useContext, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { ChevronDown, ChevronRight } from 'lucide-react'
import {
  Button,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@therecommerce-develop/ds-ui'
import {
  AWARD_SOURCE_LABEL,
  COMPETITIVENESS_AXES,
  COMPETITIVENESS_LABEL,
  CONFIDENCE_LABEL,
  CONTRACT_TYPE_LABEL,
  ELIGIBILITY_LABEL,
  FACTORS,
  FAIRNESS_INDICATORS,
  FAIRNESS_LABEL,
  INDICATOR_VALUE_LABEL,
  LIKELIHOOD_LABEL,
  ORDER_VERDICT_LABEL,
  OUR_COMPANY,
  PrintMode,
  RISK_AREA_LABEL,
  arr,
  companyLabel,
  formatUsd,
  obj,
  str,
} from './bidAnalysis'
import type { CompanyScore, Json, RankedIssue, ThemeGap } from './bidAnalysis'
import { ToneBadge } from './StateBadge'

export type Tone = 'success' | 'warning' | 'destructive' | 'info' | 'neutral'

export function Tag({ tone, children }: { tone: Tone; children: ReactNode }) {
  return <ToneBadge size="sm" tone={tone === 'neutral' ? 'gray' : tone}>{children}</ToneBadge>
}

const CONFIDENCE_TONE: Record<string, Tone> = {
  CONFIRMED: 'success',
  ESTIMATED: 'warning',
  UNKNOWN: 'neutral',
}

const ELIGIBILITY_TONE: Record<string, Tone> = {
  MET: 'success',
  NOT_MET: 'destructive',
  CONDITIONAL: 'warning',
  UNKNOWN: 'neutral',
}

const LIKELIHOOD_TONE: Record<string, Tone> = {
  HIGH: 'destructive',
  MEDIUM: 'warning',
  LOW: 'neutral',
}

// 순번, 해당, 상태, 점수처럼 짧은 칸까지 줄을 바꾸면 글자가 세로로 쌓이므로 이 길이 이하인 칸은 줄을 바꾸지 않는다
const SHORT_CELL = 8

// REQ ID 가 많은 칸은 처음에 이만큼만 보이고 나머지는 펼쳐 본다
const REQ_SHOWN = 2

const NUMERIC_COL = 'text-right tabular-nums whitespace-nowrap'

export function label(map: Record<string, string>, v: unknown): string {
  const s = str(v)
  return map[s] ?? s
}

export function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold text-foreground">{title}</h3>
      {children}
    </section>
  )
}

export function Empty() {
  return <p className="text-sm text-muted-foreground">없음</p>
}

function Lines({ items }: { items: unknown[] }) {
  const lines = items.map(str).filter(Boolean)
  if (lines.length === 0) return <Empty />
  return (
    <ul className="list-disc pl-5 space-y-1 text-sm text-foreground">
      {lines.map((l, i) => <li key={i}>{l}</li>)}
    </ul>
  )
}

/** 근거 값 {value, confidence, source}. 값만 온 칸은 꼬리표 없이 보인다 */
export function Evidence({ value }: { value: unknown }) {
  const e = obj(value)
  if (!('confidence' in e) && !('value' in e)) {
    const s = str(value)
    return <span className="text-foreground">{s || '-'}</span>
  }
  const confidence = str(e.confidence)
  const shown = str(e.value)
  return (
    <span className="inline-flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
      <span className="text-foreground">{shown || '-'}</span>
      {confidence && (
        <Tag tone={CONFIDENCE_TONE[confidence] ?? 'neutral'}>{CONFIDENCE_LABEL[confidence] ?? confidence}</Tag>
      )}
      {str(e.source) && <span className="text-xs text-muted-foreground">출처 {str(e.source)}</span>}
    </span>
  )
}

function Fields({ rows }: { rows: [string, unknown][] }) {
  return (
    <dl className="grid grid-cols-[9rem_1fr] gap-x-4 gap-y-1.5 text-sm">
      {rows.map(([k, v]) => (
        <div key={k} className="contents">
          <dt className="text-muted-foreground">{k}</dt>
          <dd><Evidence value={v} /></dd>
        </div>
      ))}
    </dl>
  )
}

function Caption({ text }: { text?: string }) {
  return text ? <p className="text-xs font-medium text-muted-foreground">{text}</p> : null
}

function shortColumns(rows: ReactNode[][]): Set<number> {
  const out = new Set<number>()
  const cols = Math.max(0, ...rows.map((r) => r.length))
  for (let j = 0; j < cols; j++) {
    if (rows.every((r) => typeof r[j] === 'string' && (r[j] as string).length <= SHORT_CELL)) out.add(j)
  }
  return out
}

/** colClass 는 칸 번호별로 머리와 몸 칸에 함께 붙일 class */
export function SimpleTable({ title, head, rows, colClass = {} }: {
  title?: string
  head: string[]
  rows: ReactNode[][]
  colClass?: Record<number, string>
}) {
  if (rows.length === 0) {
    return title
      ? <p className="text-sm text-muted-foreground"><span className="text-xs font-medium text-muted-foreground mr-2">{title}</span>없음</p>
      : <Empty />
  }
  const short = shortColumns(rows)
  const classOf = (j: number) => [short.has(j) ? 'whitespace-nowrap' : '', colClass[j] ?? ''].filter(Boolean).join(' ')
  return (
    <div className="space-y-1">
    <Caption text={title} />
    <Table className="text-sm">
      <TableHeader>
        <TableRow>
          {head.map((h, j) => <TableHead key={h} className={classOf(j)}>{h}</TableHead>)}
        </TableRow>
      </TableHeader>
      <TableBody>
        {rows.map((cells, i) => (
          <TableRow key={i} className="align-top">
            {cells.map((c, j) => <TableCell key={j} className={classOf(j)}>{c}</TableCell>)}
          </TableRow>
        ))}
      </TableBody>
    </Table>
    </div>
  )
}

export function joined(v: unknown): string {
  return arr(v).map(str).filter(Boolean).join(', ') || '-'
}

function Muted({ text }: { text: string }) {
  return <span className="text-xs leading-relaxed text-muted-foreground">{text}</span>
}

/** 위에 본 값, 아래 회색 덧붙임 */
function Stacked({ main, sub }: { main: string; sub?: string }) {
  return (
    <div>
      <div className="text-foreground">{main || '-'}</div>
      {sub && <div className="mt-0.5 text-xs text-muted-foreground">{sub}</div>}
    </div>
  )
}

/** 계약 구분 아래 출처. 낙찰 공고는 구분과 출처가 같은 말이라 한 번만 */
function ContractKind({ type, source }: { type: string; source: string }) {
  return <Stacked main={type} sub={source === type ? undefined : source} />
}

/** "시작~끝" 기간을 두 줄로 */
function Period({ value }: { value: unknown }) {
  const [from, to] = str(value).split('~').map((s) => s.trim())
  return <span className="whitespace-nowrap">{from}{to !== undefined && <><br />~ {to}</>}</span>
}

/** REQ ID 와 그 요구 문장. 문장을 모르면 ID 만 보인다 */
export function ReqList({ ids, texts }: { ids: unknown; texts: Record<string, string> }) {
  const [open, setOpen] = useState(false)
  const printing = useContext(PrintMode)
  const list = arr(ids).map(str).filter(Boolean)
  if (list.length === 0) return <span className="text-muted-foreground">-</span>
  const shown = open || printing ? list : list.slice(0, REQ_SHOWN)
  return (
    <div className="space-y-1">
      <ul className="space-y-1">
        {shown.map((id) => (
          <li key={id} className="flex gap-2 leading-normal">
            <span className="flex-none pt-px text-xs tabular-nums text-muted-foreground">{id}</span>
            {texts[id] && <span className="text-foreground">{texts[id]}</span>}
          </li>
        ))}
      </ul>
      {list.length > REQ_SHOWN && !printing && (
        <Button variant="dim" size="sm" className="h-auto px-0 text-blue-600 hover:text-blue-700" onClick={() => setOpen(!open)}>
          {open ? '접기' : `${list.length - REQ_SHOWN}건 더 보기`}
        </Button>
      )}
    </div>
  )
}

export function Card({ title, badges, rows }: { title: string; badges?: ReactNode; rows: [string, ReactNode][] }) {
  const shown = rows.filter(([, v]) => v !== null && v !== undefined && v !== '')
  return (
    <div className="space-y-2.5 rounded-lg border border-border px-4 py-3.5 break-inside-avoid">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-sm font-semibold text-foreground">{title || '-'}</span>
        {badges}
      </div>
      {shown.length > 0 && (
        <dl className="grid grid-cols-[7rem_1fr] gap-x-4 gap-y-2 text-sm leading-relaxed">
          {shown.map(([k, v]) => (
            <div key={k} className="contents">
              <dt className="text-muted-foreground">{k}</dt>
              <dd className="min-w-0 text-foreground">{v}</dd>
            </div>
          ))}
        </dl>
      )}
    </div>
  )
}

// ─── 종합 분석 리포트 ────────────────────────────────────────────────

// CR-211 탭 안 줄이기: 핵심 시사점 밖의 절은 제목과 첫머리 한 줄만 보인다. 인쇄본은 접지 않는다
const FOLDED_REPORT_SECTIONS = [
  '과업 개요',
  '발주처',
  '발주 이력',
  '요구 테마와 평가 항목',
  '질의 후보',
  '자격',
  '경쟁사',
  '진입 공정성',
  '수면 아래 이슈',
] as const

export interface ReportFold {
  opened: ReadonlySet<string>
  onOpenedChange: (opened: ReadonlySet<string>) => void
}

const ReportFoldContext = createContext<ReportFold | null>(null)

const PEEK_CHARS = 120

// 접힌 본문도 그려 두므로 글자 마디를 이어 첫머리를 만든다. 표 칸 글이 붙지 않게 띄어 잇는다
function textPeek(el: HTMLElement): string {
  const parts: string[] = []
  let length = 0
  const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT)
  while (length < PEEK_CHARS && walker.nextNode()) {
    const text = walker.currentNode.textContent?.replace(/\s+/g, ' ').trim()
    if (text) {
      parts.push(text)
      length += text.length + 1
    }
  }
  return parts.join(' ').slice(0, PEEK_CHARS)
}

function ReportSection({ title, children }: { title: string; children: ReactNode }) {
  const fold = useContext(ReportFoldContext)
  const body = useRef<HTMLDivElement>(null)
  const peek = useRef<HTMLSpanElement>(null)
  // 본문이 바뀔 때마다 첫머리를 다시 만든다. 화면 글자만 바꾸므로 다시 그리지 않는다
  useEffect(() => {
    if (body.current && peek.current) peek.current.textContent = textPeek(body.current)
  })
  if (!fold) return <Section title={title}>{children}</Section>
  const open = fold.opened.has(title)
  const toggle = () => {
    const next = new Set(fold.opened)
    if (open) next.delete(title)
    else next.add(title)
    fold.onOpenedChange(next)
  }
  return (
    <section className="space-y-2">
      <Button variant="outline" className="w-full justify-start gap-2 overflow-hidden" aria-expanded={open} onClick={toggle}>
        {open ? <ChevronDown /> : <ChevronRight />}
        <span className="flex-none text-sm font-semibold text-foreground">{title}</span>
        <span ref={peek} hidden={open} className="min-w-0 flex-1 truncate text-left text-xs font-normal text-muted-foreground" />
      </Button>
      <div ref={body} hidden={!open} className="space-y-2">
        {children}
      </div>
    </section>
  )
}

function ReportFoldBar({ fold }: { fold: ReportFold }) {
  const allOpen = FOLDED_REPORT_SECTIONS.every((t) => fold.opened.has(t))
  return (
    <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
      <span>{`핵심 시사점을 맨 위에 두고 나머지 ${FOLDED_REPORT_SECTIONS.length}개 절은 제목과 첫 문장만 보입니다. 제목을 누르면 펼칩니다`}</span>
      <Button size="sm" variant="outline" onClick={() => fold.onOpenedChange(allOpen ? new Set() : new Set(FOLDED_REPORT_SECTIONS))}>
        {allOpen ? '모두 접기' : '모두 펼치기'}
      </Button>
    </div>
  )
}

/** fold 가 없거나 인쇄 중이면 접지 않고 지금 순서(핵심 시사점이 마지막) 그대로 보인다 */
export function ReportView({ report, reqTexts, fold }: { report: Json; reqTexts: Record<string, string>; fold?: ReportFold }) {
  const printing = useContext(PrintMode)
  const folding = !printing && fold ? fold : null
  const overview = obj(report.overview)
  const submission = obj(overview.submission)
  const agency = obj(report.agency)
  const decisionInfo = obj(agency.decisionInfo)
  const history = obj(report.orderHistory)
  const requirements = obj(report.requirements)
  const competitors = obj(report.competitors)
  const bcc = obj(competitors.bcc)
  const bccThemes = arr(bcc.themes).map(str)
  const bccScores = obj(bcc.scores)
  const fairness = obj(report.fairness)
  const indicators = new Map(arr(fairness.indicators).map((raw) => {
    const ind = obj(raw)
    return [Number(ind.no), ind] as const
  }))

  const insights = (
    <Section title="핵심 시사점">
      <Lines items={arr(report.insights)} />
    </Section>
  )

  return (
    <ReportFoldContext.Provider value={folding}>
    <div className={folding ? 'space-y-3' : 'space-y-6'}>
      {folding && <ReportFoldBar fold={folding} />}
      {folding && insights}
      <ReportSection title="과업 개요">
        <Fields rows={[
          ['사업명', overview.projectName],
          ['발주처', overview.agency],
          ['예산', overview.budget],
          ['기간', overview.period],
          ['계약 방식', overview.contractType],
        ]} />
        {str(overview.background) && <p className="text-sm text-foreground whitespace-pre-line">{str(overview.background)}</p>}
        <SimpleTable
          title="과업 분해"
          head={['과업', '세부 과업', '산출물']}
          rows={arr(overview.wbs).map((raw) => {
            const w = obj(raw)
            return [str(w.task), joined(w.subtasks), joined(w.deliverables)]
          })}
        />
        <Caption text="제출 지시" />
        <Fields rows={[
          ['분량', submission.pageLimit],
          ['서식', submission.format],
          ['제출 형식', submission.method],
          ['마감', submission.deadline],
          ['발표', submission.presentation],
        ]} />
        <SimpleTable
          title="일정"
          head={['단계', '날짜', '출처']}
          rows={arr(overview.schedule).map((raw) => {
            const s = obj(raw)
            return [str(s.step), str(s.date), str(s.source)]
          })}
        />
      </ReportSection>

      <ReportSection title="발주처">
        <Fields rows={[
          ['기관 개요', agency.overview],
          ['동향', agency.trends],
          ['사업 동기', agency.motive],
          ['담당 부서', decisionInfo.office],
          ['평가 방식', decisionInfo.evaluationMethod],
        ]} />
      </ReportSection>

      <ReportSection title="발주 이력">
        <p className="text-sm text-foreground">판정 <b>{label(ORDER_VERDICT_LABEL, history.verdict) || '-'}</b></p>
        <SimpleTable
          head={['기간', '계약', '낙찰사', '금액(USD)', '구분', '비고']}
          colClass={{ 1: 'min-w-56', 3: NUMERIC_COL, 4: 'whitespace-nowrap', 5: 'min-w-48' }}
          rows={arr(history.rows).map((raw) => {
            const r = obj(raw)
            return [
              <Period value={r.period} />,
              <Stacked main={str(r.title)} sub={[str(r.piid), str(r.solicitationNumber)].filter(Boolean).join(' · ')} />,
              str(r.awardee),
              formatUsd(r.amountUsd),
              <ContractKind type={label(CONTRACT_TYPE_LABEL, r.contractType)} source={label(AWARD_SOURCE_LABEL, r.source)} />,
              <Muted text={str(r.note)} />,
            ]
          })}
        />
        <Fields rows={[
          ['기존 수행사', history.incumbent],
          ['기존 수행사 이점', history.incumbentAdvantage],
        ]} />
      </ReportSection>

      <ReportSection title="요구 테마와 평가 항목">
        <SimpleTable
          title="요구 테마"
          head={['테마', '건수', '요구 항목']}
          colClass={{ 0: 'min-w-24' }}
          rows={arr(requirements.themes).map((raw) => {
            const t = obj(raw)
            return [str(t.theme), `${arr(t.reqIds).length}건`, <ReqList ids={t.reqIds} texts={reqTexts} />]
          })}
        />
        <SimpleTable
          title="평가 항목"
          head={['평가 항목', '요구 항목']}
          colClass={{ 0: 'w-1/3' }}
          rows={arr(requirements.evaluation).map((raw) => {
            const e = obj(raw)
            return [
              <div className="space-y-1">
                <div className="font-medium text-foreground">{str(e.factor) || '-'}</div>
                {str(e.importance) && <div className="text-xs text-muted-foreground">비중 {str(e.importance)}</div>}
                {str(e.method) && <div className="text-xs text-muted-foreground">평가 방식 {str(e.method)}</div>}
              </div>,
              <ReqList ids={e.reqIds} texts={reqTexts} />,
            ]
          })}
        />
      </ReportSection>

      <ReportSection title="질의 후보">
        <SimpleTable
          head={['요구 항목', '질의', '이유']}
          colClass={{ 0: 'min-w-64', 1: 'min-w-60' }}
          rows={arr(requirements.questionCandidates).map((raw) => {
            const q = obj(raw)
            return [<ReqList ids={str(q.reqId) ? [q.reqId] : []} texts={reqTexts} />, str(q.question), <Muted text={str(q.reason)} />]
          })}
        />
      </ReportSection>

      <ReportSection title="자격">
        {arr(report.eligibility).length === 0 ? <Empty /> : arr(report.eligibility).map((raw, i) => {
          const e = obj(raw)
          const status = str(e.status)
          return (
            <Card key={i} title={str(e.item)}
              badges={status && <Tag tone={ELIGIBILITY_TONE[status] ?? 'neutral'}>{label(ELIGIBILITY_LABEL, status)}</Tag>}
              rows={[
                ['공고 요구', str(e.requirement)],
                ['근거', e.evidence === null || e.evidence === undefined ? null : <Evidence value={e.evidence} />],
                ['해결 방안', str(e.remedy)],
              ]} />
          )
        })}
      </ReportSection>

      <ReportSection title="경쟁사">
        {arr(competitors.companies).length === 0 ? <Empty /> : arr(competitors.companies).map((raw, i) => {
          const c = obj(raw)
          const awards = arr(c.relevantAwards).map(obj)
          const likelihood = str(c.likelihood)
          return (
            <Card key={i} title={str(c.name)}
              badges={<>
                {str(c.uei) && <span className="text-xs text-muted-foreground">UEI {str(c.uei)}</span>}
                {c.isIncumbent === true && <Tag tone="info">기존 수행사</Tag>}
                {likelihood && (
                  <Tag tone={LIKELIHOOD_TONE[likelihood] ?? 'neutral'}>참여 가능성 {label(LIKELIHOOD_LABEL, likelihood)}</Tag>
                )}
              </>}
              rows={[
                ['관련 실적', awards.length === 0 ? null : (
                  <ul className="space-y-0.5 tabular-nums">
                    {awards.map((w, j) => (
                      <li key={j} className="flex flex-wrap gap-x-3">
                        <span className="min-w-32">{str(w.piid)}</span>
                        <span className="min-w-24 text-right">{formatUsd(w.amountUsd)}</span>
                        <span className="text-muted-foreground">{str(w.period)}</span>
                      </li>
                    ))}
                  </ul>
                )],
                ['발주처와의 관계', str(c.relationship)],
                ['예상 전략', str(c.expectedStrategy)],
                ['근거', str(c.basis) && <Muted text={str(c.basis)} />],
              ]} />
          )
        })}
        {bccThemes.length > 0 && (
          <SimpleTable
            title="BCC 테마별 점수(1~5)"
            head={['업체', ...bccThemes]}
            rows={Object.keys(bccScores).map((company) => {
              const scores = obj(bccScores[company])
              return [companyLabel(company), ...bccThemes.map((t) => str(scores[t]) || '-')]
            })}
          />
        )}
      </ReportSection>

      <ReportSection title="진입 공정성">
        <p className="text-sm text-foreground">판단 <b>{label(FAIRNESS_LABEL, fairness.judgement) || '-'}</b></p>
        <SimpleTable
          head={['순번', '징후', '해당', '근거']}
          rows={Object.entries(FAIRNESS_INDICATORS).map(([no, name]) => {
            const ind = indicators.get(Number(no)) ?? {}
            return [no, name, label(INDICATOR_VALUE_LABEL, ind.value) || '-', str(ind.basis)]
          })}
        />
      </ReportSection>

      <ReportSection title="수면 아래 이슈">
        <SimpleTable
          head={['이슈', '근거']}
          rows={arr(report.hiddenIssues).map((raw) => {
            const h = obj(raw)
            return [str(h.issue), str(h.basis)]
          })}
        />
      </ReportSection>

      {!folding && insights}
    </div>
    </ReportFoldContext.Provider>
  )
}

// ─── 캡처플랜 ────────────────────────────────────────────────────────

function Competitiveness({ value }: { value: unknown }) {
  const c = obj(value)
  return (
    <SimpleTable
      head={['구분', '수준', '근거']}
      rows={COMPETITIVENESS_AXES.map(({ key, label: axis }) => {
        const a = obj(c[key])
        return [axis, label(COMPETITIVENESS_LABEL, a.level) || '-', str(a.basis)]
      })}
    />
  )
}

function Solutions({ value, title = '해결 방안' }: { value: unknown; title?: string }) {
  return (
    <SimpleTable
      title={title}
      head={['이슈', '해결 방안', '근거', '차별점']}
      rows={arr(value).map((raw) => {
        const s = obj(raw)
        return [str(s.issue), str(s.solution), str(s.basis), str(s.differentiation)]
      })}
    />
  )
}

export function CapturePlanView({ plan, issueRanking }: { plan: Json; issueRanking: RankedIssue[] | null }) {
  const business = obj(plan.business)
  const basic = obj(business.basic)
  const team = obj(business.team)
  const agencyInfo = obj(business.agencyInfo)
  const project = obj(business.project)
  const issues = obj(plan.issues)
  const company = obj(plan.company)
  const other = obj(plan.other)

  return (
    <div className="space-y-6">
      <Section title="1. 사업">
        <p className="text-xs font-medium text-muted-foreground">1.1 기본 정보</p>
        <Fields rows={[
          ['발주처', basic.agency],
          ['사업명', basic.projectName],
          ['사업 규모', basic.scale],
          ['참여 경쟁사', basic.competitors],
          ['일정', basic.schedule],
          ['평가', basic.evaluation],
        ]} />
        <p className="text-xs font-medium text-muted-foreground">1.2 제안팀</p>
        <Fields rows={[['책임자', team.lead], ['구성원', team.members]]} />
        <p className="text-xs font-medium text-muted-foreground">1.3 발주처 정보</p>
        <Fields rows={[['담당 부서', agencyInfo.office], ['핵심 관련자', agencyInfo.keyPeople]]} />
        <p className="text-xs font-medium text-muted-foreground">1.4 사업 정보</p>
        <Fields rows={[
          ['배경', project.background],
          ['목표', project.goal],
          ['범위', project.scope],
          ['공식 요구', project.formalRequirements],
          ['비공식 요구', project.informalRequirements],
        ]} />
      </Section>

      <Section title="2. 이슈">
        <p className="text-xs font-medium text-muted-foreground">2.1 관련자 이슈</p>
        <SimpleTable
          head={['번호', '무리', '관련자', '영향력', '이슈', '중요도', '근거']}
          rows={arr(issues.stakeholderIssues).map((raw) => {
            const s = obj(raw)
            return [str(s.id), str(s.group), str(s.stakeholder), str(s.influence), str(s.issue), str(s.importance), str(s.basis)]
          })}
        />
        <p className="text-xs font-medium text-muted-foreground">2.2 이슈 정리 (영향력 x 중요도 합, 높은 순)</p>
        <SimpleTable
          head={['순위', '묶은 이슈', '점수', '관련자 이슈']}
          rows={(issueRanking ?? []).map((r, i) => [
            String(i + 1),
            r.issue,
            String(r.score),
            r.memberIssues.map((m) => `${m.id} ${m.issue} (${m.influence} x ${m.importance} = ${m.score})`).join(', ') || '-',
          ])}
        />
      </Section>

      <Section title="3. 경쟁사">
        {arr(plan.competitors).length === 0 ? <Empty /> : arr(plan.competitors).map((raw, i) => {
          const c = obj(raw)
          return (
            <div key={i} className="space-y-2 border-l-2 border-border pl-3">
              <p className="text-sm font-medium text-foreground">{str(c.name)} <span className="text-xs text-muted-foreground">(자사 대비 경쟁사)</span></p>
              <Competitiveness value={c.competitiveness} />
              <Fields rows={[['컨소시엄', c.consortium], ['경험', c.experience]]} />
              <Solutions value={c.solutions} />
            </div>
          )
        })}
      </Section>

      <Section title="4. 자사">
        <p className="text-xs font-medium text-muted-foreground">4.1 경쟁력</p>
        <Competitiveness value={company.competitiveness} />
        <Fields rows={[['컨소시엄', company.consortium], ['경험', company.experience]]} />
        <Solutions value={company.solutions} title="4.2 해결 방안" />
      </Section>

      <Section title="5. 기타">
        <Fields rows={[['리스크', other.risks], ['정치 변수', other.politics], ['시기', other.timing]]} />
      </Section>
    </div>
  )
}

// ─── Bid/No-Bid 결정 ─────────────────────────────────────────────────

function Gaps({ title, rows }: { title: string; rows: ThemeGap[] | null }) {
  return (
    <div className="space-y-1">
      <p className="text-xs font-medium text-muted-foreground">{title}</p>
      {(rows ?? []).length === 0 ? <Empty /> : (
        <ul className="text-sm text-foreground space-y-0.5">
          {(rows ?? []).map((g) => (
            <li key={g.theme}>{g.theme}: 자사 {g.our}, 경쟁사 최고 {g.bestCompetitor} ({g.diff > 0 ? `+${g.diff}` : g.diff})</li>
          ))}
        </ul>
      )}
    </div>
  )
}

// 점수 1~5 중 강점(4 이상)과 약점(2 이하)을 색으로 가른다
function scoreTone(score: unknown): string {
  const n = Number(str(score))
  if (str(score) === '' || Number.isNaN(n)) return 'text-muted-foreground'
  return n >= 4 ? 'text-green-700' : n <= 2 ? 'text-destructive' : 'text-foreground'
}

/** 팩터 줄에는 점수만 두고, 줄을 누르면 업체별 근거를 그 아래에 펼친다 */
function Scorecard({ scorecard, percentOf }: { scorecard: Json[]; percentOf: Map<string, number | null> }) {
  const [open, setOpen] = useState<Set<string>>(new Set())
  const printing = useContext(PrintMode)
  const toggle = (key: string) => setOpen((prev) => {
    const next = new Set(prev)
    if (next.has(key)) next.delete(key)
    else next.add(key)
    return next
  })
  const ours = (row: Json) => (str(row.company) === OUR_COMPANY ? 'bg-blue-50' : '')
  const scoreCell = 'text-center tabular-nums text-[15px] font-semibold'

  return (
    <div className="space-y-1">
      <p className="text-xs text-muted-foreground">{printing ? '점수는 1~5.' : '점수는 1~5, 줄을 누르면 업체별 근거가 펼쳐집니다.'}</p>
      <Table className="text-sm">
        <TableHeader>
          <TableRow>
            <TableHead className="whitespace-nowrap">팩터</TableHead>
            {scorecard.map((row, i) => (
              <TableHead key={i} className={`min-w-18 max-w-32 text-center ${ours(row)}`}>{companyLabel(str(row.company))}</TableHead>
            ))}
          </TableRow>
        </TableHeader>
        <TableBody>
          {FACTORS.map(({ key, label: factor }) => {
            const isOpen = printing || open.has(key)
            return (
              <Fragment key={key}>
                <TableRow className="cursor-pointer" tabIndex={0} aria-expanded={isOpen}
                  onClick={() => toggle(key)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault()
                      toggle(key)
                    }
                  }}>
                  <TableCell className="whitespace-nowrap">
                    {!printing && <span className="inline-block w-3.5 text-muted-foreground">{isOpen ? '-' : '+'}</span>}{factor}
                  </TableCell>
                  {scorecard.map((row, i) => {
                    const score = obj(obj(row.scores)[key]).score
                    return <TableCell key={i} className={`${scoreCell} ${scoreTone(score)} ${ours(row)}`}>{str(score) || '-'}</TableCell>
                  })}
                </TableRow>
                {isOpen && (
                  <TableRow className="bg-muted hover:bg-muted">
                    <TableCell colSpan={scorecard.length + 1} className="pb-3.5 pl-8">
                      <ul className="space-y-1.5 text-[13px] leading-relaxed">
                        {scorecard.map((row, i) => {
                          const f = obj(obj(row.scores)[key])
                          return (
                            <li key={i} className="grid grid-cols-[12rem_1fr] gap-3">
                              <span className="font-medium text-foreground">{companyLabel(str(row.company))} {str(f.score) || '-'}점</span>
                              <span className="text-muted-foreground">{str(f.basis) || '-'}</span>
                            </li>
                          )
                        })}
                      </ul>
                    </TableCell>
                  </TableRow>
                )}
              </Fragment>
            )
          })}
          <TableRow>
            <TableCell className="whitespace-nowrap font-semibold">가중 점수(%)</TableCell>
            {scorecard.map((row, i) => (
              <TableCell key={i} className={`${scoreCell} ${ours(row)}`}>{percentOf.get(str(row.company)) ?? '-'}</TableCell>
            ))}
          </TableRow>
        </TableBody>
      </Table>
    </div>
  )
}

export function DecisionView({ decision, scores, strengths, weaknesses }: {
  decision: Json
  scores: CompanyScore[] | null
  strengths: ThemeGap[] | null
  weaknesses: ThemeGap[] | null
}) {
  const scorecard = arr(decision.scorecard).map(obj)
  const percentOf = new Map((scores ?? []).map((s) => [s.company, s.percent]))
  const sensitivity = obj(decision.sensitivity)
  const profitability = obj(decision.profitability)
  const priceBasis = obj(profitability.priceBasis)

  return (
    <div className="space-y-6">
      <Section title="스코어카드">
        {scorecard.length === 0 ? <Empty /> : <Scorecard scorecard={scorecard} percentOf={percentOf} />}
      </Section>

      <Section title="민감도">
        <p className="text-sm text-foreground">
          {FACTORS.find((f) => f.key === str(sensitivity.factor))?.label ?? (str(sensitivity.factor) || '-')}
          {str(sensitivity.reason) && <span className="text-muted-foreground">: {str(sensitivity.reason)}</span>}
        </p>
      </Section>

      <Section title="강점과 약점">
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <Gaps title="강점(경쟁사 최고점보다 1 이상 높음)" rows={strengths} />
          <Gaps title="약점(경쟁사 최고점보다 1 이상 낮음)" rows={weaknesses} />
        </div>
      </Section>

      <Section title="자격 해결">
        <SimpleTable
          head={['자격 항목', '해결 방안', '해결 가능']}
          colClass={{ 2: 'whitespace-nowrap' }}
          rows={arr(decision.qualification).map((raw) => {
            const q = obj(raw)
            return [
              str(q.item),
              str(q.remedy),
              q.resolvable === false ? <span className="text-destructive font-medium">불가</span> : '가능',
            ]
          })}
        />
      </Section>

      <Section title="수익성">
        <Fields rows={[
          ['가격 기준', priceBasis.rangeUsd],
          ['비교 계약번호', joined(priceBasis.piids)],
          ['원가', profitability.costNote],
        ]} />
        <SimpleTable
          title="가격 시나리오"
          head={['기준 금액 대비', '가격(USD)', '이익률']}
          colClass={{ 0: 'whitespace-nowrap', 1: NUMERIC_COL }}
          rows={arr(profitability.scenarios).map((raw) => {
            const s = obj(raw)
            return [`${str(s.percent)}%`, formatUsd(s.priceUsd), str(s.margin) || '미상']
          })}
        />
      </Section>

      <Section title="리스크">
        <SimpleTable
          head={['영역', '리스크', '확률', '영향']}
          rows={arr(decision.risks).map((raw) => {
            const r = obj(raw)
            const severe = str(r.probability) === 'H' && str(r.impact) === 'H'
            return [
              label(RISK_AREA_LABEL, r.area),
              severe ? <span className="text-destructive font-medium">{str(r.risk)} (H x H)</span> : str(r.risk),
              str(r.probability),
              str(r.impact),
            ]
          })}
        />
      </Section>

      <Section title="조건">
        <Lines items={arr(decision.conditions)} />
      </Section>

      <Section title="결정 조언">
        <p className="text-sm text-foreground whitespace-pre-line">{str(decision.advice) || '-'}</p>
      </Section>
    </div>
  )
}
