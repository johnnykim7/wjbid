import { useState } from 'react'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@therecommerce-develop/ds-ui'
import { Card, Empty, Evidence, ReqList, Section, SimpleTable, Tag, joined, label } from './BidAnalysisSections'
import { Button } from '@therecommerce-develop/ds-ui'
import { QUESTION_TARGET_LABEL, arr, formatDateTime, obj, str } from './bidAnalysis'
import type { BidQuestion, Json } from './bidAnalysis'
import {
  AUDIENCE_LABEL,
  AXIS_LABEL,
  AXIS_ORDER,
  BLUE_TEAM_CHECKS,
  BLUE_TEAM_RESULT_LABEL,
  CONFIRMATION_RESULT_LABEL,
  CONFIRMATION_RESULT_TONE,
  DELIVERY_LABEL,
  DELIVERY_ORDER,
  POSITION_LABEL,
  RATING_LABEL,
  STRATEGY_QUESTION_PART_LABEL,
  isTradeoff,
} from './winStrategy'
import type { ConditionConfirmation, EvaluationMethod } from './winStrategy'

const NOT_WRITTEN_FOR_METHOD = '이 평가 방식에서는 작성하지 않습니다'

/** 칸이 글 하나일 수도, 글 목록일 수도 있다 */
function text(v: unknown): string {
  return Array.isArray(v) ? joined(v) : str(v) || '-'
}

function rows(v: unknown): Json[] {
  return arr(v).map(obj)
}

function orderOf(order: readonly string[], key: unknown): number {
  const i = order.indexOf(str(key))
  return i < 0 ? order.length : i
}

// ─── 평가 방식 판정 ────────────────────────────────────────────────

export function EvaluationView({ evaluation }: { evaluation: Json }) {
  const conflicts = rows(evaluation.conflicts)
  return (
    <div className="space-y-4">
      <SimpleTable
        head={['요소', '판정', '근거', '출처']}
        rows={rows(evaluation.factors).map((f) => [
          str(f.factor) || '-',
          label(RATING_LABEL, f.rating),
          str(f.basis) || '-',
          str(f.source) || '-',
        ])}
      />
      {conflicts.length > 0 && (
        <Section title="충돌 문구">
          <ul className="list-disc pl-5 space-y-1.5 text-sm">
            {conflicts.map((c, i) => (
              <li key={i}>
                <span className="text-foreground">{str(c.text)}</span>
                {str(c.basis) && <span className="ml-2 text-xs text-muted-foreground">{str(c.basis)}</span>}
              </li>
            ))}
          </ul>
        </Section>
      )}
      {str(evaluation.summary) && (
        <p className="text-sm leading-relaxed text-muted-foreground whitespace-pre-line">{str(evaluation.summary)}</p>
      )}
    </div>
  )
}

// ─── 수주 전략서 네 탭. 탭 이름은 스킬 03 산출물 구조의 장 이름 ────────────────

function hotButtonTitle(hotButtons: Json[], id: unknown): string {
  const hb = hotButtons.find((h) => str(h.id) === str(id))
  return hb ? `${str(hb.id)} ${str(hb.title)}` : str(id)
}

function StrategyTab({ body, reqTexts }: { body: Json; reqTexts: Record<string, string> }) {
  const theme = obj(body.winningTheme)
  const discriminators = rows(theme.discriminators)
  const hasTheme = Object.keys(theme).length > 0
  return (
    <div className="space-y-6">
      <Section title="의사결정 구조">
        <SimpleTable
          head={['유형', '대상', '핵심 관심사', '설득 키워드']}
          rows={rows(body.decisionStructure).map((d) => [
            label(AUDIENCE_LABEL, d.type),
            str(d.who) || '-',
            text(d.concerns),
            text(d.keywords),
          ])}
        />
      </Section>
      <Section title="Hot Button">
        <SimpleTable
          head={['HB', 'Hot Button', '근거', '관련 REQ ID', '주 청중']}
          rows={rows(body.hotButtons).map((h) => [
            str(h.id) || '-',
            str(h.title) || '-',
            str(h.basis) || '-',
            <ReqList ids={h.reqIds} texts={reqTexts} />,
            label(AUDIENCE_LABEL, h.audience),
          ])}
        />
      </Section>
      <Section title="Winning Theme">
        {hasTheme ? (
          <Card
            title={str(theme.theme)}
            badges={str(theme.position) ? <Tag tone="info">{label(POSITION_LABEL, theme.position)}</Tag> : undefined}
            rows={[
              ['슬로건', str(theme.slogan)],
              ['Discriminator', discriminators.length > 0 ? (
                <ol className="list-decimal pl-5 space-y-1">
                  {discriminators.map((d, i) => (
                    <li key={i}>
                      <span>{str(d.text)}</span>
                      <div className="mt-0.5"><Evidence value={d.basis} /></div>
                    </li>
                  ))}
                </ol>
              ) : ''],
            ]}
          />
        ) : <Empty />}
      </Section>
      <Section title="Why Us">
        <SimpleTable
          head={['Benefit', 'Proof', '대상']}
          rows={rows(body.whyUs).map((w) => [
            str(w.benefit) || '-',
            <Evidence value={w.proof} />,
            label(AUDIENCE_LABEL, w.audience),
          ])}
        />
      </Section>
    </div>
  )
}

function CompetitionTab({ body }: { body: Json }) {
  const competition = obj(body.competition)
  const hotButtons = rows(body.hotButtons)
  const positioning = rows(body.positioning)
  const hbIds = [...new Set(positioning.map((p) => str(p.hotButtonId)))]
  return (
    <div className="space-y-6">
      <Section title="경쟁 분석">
        <div className="space-y-4">
          <SimpleTable
            title="예상 전략"
            head={['경쟁사', '예상 솔루션', '메시지']}
            rows={rows(competition.expected).map((e) => [str(e.competitor) || '-', str(e.solution) || '-', str(e.message) || '-'])}
          />
          <SimpleTable
            title="Ghost"
            head={['Ghost 포인트', '재프레이밍']}
            rows={rows(competition.ghosts).map((g) => [str(g.point) || '-', str(g.framing) || '-'])}
          />
          <SimpleTable
            title="역Ghost"
            head={['공격할 포인트', '방어 논리']}
            rows={rows(competition.counterGhosts).map((c) => [str(c.attack) || '-', str(c.defense) || '-'])}
          />
          <SimpleTable
            title="격전지"
            head={['격전지', '근거']}
            rows={rows(competition.battlegrounds).map((b) => [str(b.area) || '-', str(b.reason) || '-'])}
          />
        </div>
      </Section>
      <Section title="포지셔닝">
        {hbIds.length === 0 ? <Empty /> : (
          <div className="space-y-4">
            {hbIds.map((id) => (
              <SimpleTable
                key={id}
                title={hotButtonTitle(hotButtons, id)}
                head={['축', '무엇을 제안할 것인가', '제안서에 어떻게 표현할 것인가']}
                rows={positioning
                  .filter((p) => str(p.hotButtonId) === id)
                  .sort((a, b) => orderOf(AXIS_ORDER, a.axis) - orderOf(AXIS_ORDER, b.axis))
                  .map((p) => str(p.solution)
                    ? [label(AXIS_LABEL, p.axis), str(p.solution), str(p.expression) || '-']
                    : [label(AXIS_LABEL, p.axis), <span className="text-muted-foreground">빈 축 사유 {str(p.emptyReason) || '-'}</span>, '-'])}
              />
            ))}
          </div>
        )}
      </Section>
    </div>
  )
}

/** 조건 해소 표에서 조건마다 고객 확인을 보이고, 기록할 수 있으면 버튼을 둔다 (CR-171 후속) */
export interface ConfirmationProps {
  confirmations: ConditionConfirmation[]
  onConfirm?: (condition: string) => void
}

function ConfirmationCell({ condition, confirmations, onConfirm }: ConfirmationProps & { condition: string }) {
  const found = confirmations.find((c) => c.condition === condition)
  return (
    <div className="space-y-1.5">
      {found && (
        <>
          {found.result && (
            <Tag tone={CONFIRMATION_RESULT_TONE[found.result]}>{CONFIRMATION_RESULT_LABEL[found.result]}</Tag>
          )}
          <p className="whitespace-pre-line">{found.note}</p>
          <p className="text-xs text-muted-foreground">{found.confirmedBy?.name ?? '-'} · {formatDateTime(found.confirmedAt)}</p>
        </>
      )}
      {!found && !onConfirm && '-'}
      {onConfirm && condition && (
        <Button variant="outline" size="sm" onClick={() => onConfirm(condition)}>고객 확인</Button>
      )}
    </div>
  )
}

function DeliveryTab({ body, reqTexts, confirmation }: {
  body: Json
  reqTexts: Record<string, string>
  confirmation: ConfirmationProps
}) {
  return (
    <div className="space-y-6">
      <Section title="수행전략">
        <SimpleTable
          head={['요소', '무엇을', '어떻게 표현', '근거']}
          rows={rows(body.delivery)
            .sort((a, b) => orderOf(DELIVERY_ORDER, a.element) - orderOf(DELIVERY_ORDER, b.element))
            .map((d) => [
              <div className="space-y-1">
                <div>{label(DELIVERY_LABEL, d.element)}</div>
                {d.commitment === true && <Tag tone="warning">수행 약속</Tag>}
              </div>,
              str(d.what) || '-',
              str(d.expression) || '-',
              <Evidence value={d.basis} />,
            ])}
        />
      </Section>
      <Section title="적합 증빙">
        <SimpleTable
          head={['요소', '요구', '증빙', '관련 REQ ID']}
          rows={rows(body.gateEvidence).map((g) => [
            str(g.factor) || '-',
            str(g.requirement) || '-',
            <Evidence value={g.evidence} />,
            <ReqList ids={g.reqIds} texts={reqTexts} />,
          ])}
        />
      </Section>
      <Section title="조건 해소">
        <SimpleTable
          head={['조건', '조건 해소', '상태', '고객 확인']}
          rows={rows(body.conditionResolutions).map((c) => [
            str(c.condition) || '-',
            str(c.resolution) || '-',
            <div className="flex flex-wrap gap-1">
              {str(c.status) === 'OPEN' ? <Tag tone="destructive">미해소</Tag> : <Tag tone="success">해소</Tag>}
              {c.needsCustomer === true && <Tag tone="neutral">{QUESTION_TARGET_LABEL.CUSTOMER}</Tag>}
            </div>,
            <ConfirmationCell condition={str(c.condition)} {...confirmation} />,
          ])}
        />
      </Section>
    </div>
  )
}

function BlueTeamTab({ body }: { body: Json }) {
  const blueTeam = rows(body.blueTeam).sort((a, b) => Number(a.no) - Number(b.no))
  return (
    <SimpleTable
      head={['순번', '점검', '결과', '메모']}
      rows={blueTeam.map((b) => {
        const result = str(b.result)
        return [
          str(b.no),
          BLUE_TEAM_CHECKS[Number(b.no)] ?? '-',
          result === 'NA'
            ? <span className="text-muted-foreground">{BLUE_TEAM_RESULT_LABEL.NA}</span>
            : <Tag tone={result === 'PASS' ? 'success' : 'destructive'}>{label(BLUE_TEAM_RESULT_LABEL, result)}</Tag>,
          str(b.note) || '-',
        ]
      })}
    />
  )
}

export function StrategyView({ body, method, reqTexts, confirmation }: {
  body: Json
  method: EvaluationMethod | null
  reqTexts: Record<string, string>
  confirmation: ConfirmationProps
}) {
  const [tab, setTab] = useState('strategy')
  return (
    <Tabs value={tab} onValueChange={setTab}>
      <TabsList variant="line">
        <TabsTrigger value="strategy">전략</TabsTrigger>
        <TabsTrigger value="competition">경쟁 분석</TabsTrigger>
        <TabsTrigger value="delivery">수행전략</TabsTrigger>
        <TabsTrigger value="blueTeam">Blue Team 검증</TabsTrigger>
      </TabsList>
      <TabsContent value="strategy" className="pt-4">
        <StrategyTab body={body} reqTexts={reqTexts} />
      </TabsContent>
      <TabsContent value="competition" className="pt-4">
        {isTradeoff(method)
          ? <CompetitionTab body={body} />
          : <p className="text-sm text-muted-foreground">{NOT_WRITTEN_FOR_METHOD}</p>}
      </TabsContent>
      <TabsContent value="delivery" className="pt-4">
        <DeliveryTab body={body} reqTexts={reqTexts} confirmation={confirmation} />
      </TabsContent>
      <TabsContent value="blueTeam" className="pt-4">
        <BlueTeamTab body={body} />
      </TabsContent>
    </Tabs>
  )
}

// ─── 승인 창에 다시 보이는 것 ────────────────────────────────────────────────

export function ApprovalSummary({ body }: { body: Json }) {
  const theme = obj(body.winningTheme)
  const commitments = rows(body.delivery).filter((d) => d.commitment === true)
  const conditions = rows(body.conditionResolutions)
  return (
    <div className="space-y-4 text-sm">
      <Section title="Hot Button">
        <ul className="list-disc pl-5 space-y-1">
          {rows(body.hotButtons).map((h, i) => <li key={i}>{str(h.id)} {str(h.title)}</li>)}
        </ul>
      </Section>
      <Section title="Winning Theme">
        {str(theme.theme)
          ? (
            <div className="space-y-0.5">
              <p className="text-foreground">{str(theme.theme)}</p>
              {str(theme.slogan) && <p className="text-muted-foreground">{str(theme.slogan)}</p>}
            </div>
          )
          : <Empty />}
      </Section>
      <Section title="수행 약속">
        {commitments.length === 0 ? <Empty /> : (
          <ul className="list-disc pl-5 space-y-1">
            {commitments.map((d, i) => <li key={i}>{label(DELIVERY_LABEL, d.element)}: {str(d.what)}</li>)}
          </ul>
        )}
      </Section>
      <Section title="조건 해소">
        {conditions.length === 0 ? <Empty /> : (
          <ul className="list-disc pl-5 space-y-1">
            {conditions.map((c, i) => (
              <li key={i}>
                {str(c.condition)}: {str(c.resolution)}
                {str(c.status) === 'OPEN' && <span className="ml-2"><Tag tone="destructive">미해소</Tag></span>}
              </li>
            ))}
          </ul>
        )}
      </Section>
    </div>
  )
}

// ─── 확인 필요 ────────────────────────────────────────────────

const QUESTION_TARGETS = ['CUSTOMER', 'ADMIN'] as const

export function StrategyQuestions({ questions }: { questions: BidQuestion[] }) {
  const [target, setTarget] = useState<string>('CUSTOMER')
  if (questions.length === 0) return null
  const of = (t: string) => questions.filter((q) => (q.target ?? 'ADMIN') === t)
  return (
    <div className="space-y-2">
      <h3 className="text-sm font-semibold text-foreground">
        확인 필요 <span className="ml-1 font-normal text-muted-foreground">{questions.length}건</span>
      </h3>
      <Tabs value={target} onValueChange={setTarget}>
        <TabsList variant="line">
          {QUESTION_TARGETS.map((t) => (
            <TabsTrigger key={t} value={t}>{QUESTION_TARGET_LABEL[t]} {of(t).length}</TabsTrigger>
          ))}
        </TabsList>
        {QUESTION_TARGETS.map((t) => (
          <TabsContent key={t} value={t}>
            {of(t).length === 0 ? <p className="py-3 text-sm text-muted-foreground">없음</p> : (
              <ol className="divide-y divide-border">
                {of(t).map((q, i) => (
                  <li key={i} className="py-3">
                    <p className="text-sm font-medium leading-relaxed text-foreground">{q.question}</p>
                    {(q.part || q.reason) && (
                      <div className="mt-1 flex items-baseline gap-2">
                        {q.part && (
                          <span className="flex-none rounded bg-muted px-1.5 text-[11px] leading-[18px] text-muted-foreground">
                            {label(STRATEGY_QUESTION_PART_LABEL, q.part)}
                          </span>
                        )}
                        {q.reason && <span className="text-xs text-muted-foreground">{q.reason}</span>}
                      </div>
                    )}
                  </li>
                ))}
              </ol>
            )}
          </TabsContent>
        ))}
      </Tabs>
    </div>
  )
}
