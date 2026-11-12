import { Fragment, useState } from 'react'
import {
  Button,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@therecommerce-develop/ds-ui'
import { Card, ReqList, SimpleTable, joined } from './BidAnalysisSections'
import { arr, obj, str } from './bidAnalysis'
import type { Json } from './bidAnalysis'
import { ANSWER_FORM_LABEL, GRAPHIC_LABEL, pageRange, pageTotal, pagesOf } from './proposalPlanning'
import type { PlanningChapter, PlanningDocument, PlanningSection } from './proposalPlanning'

// 열 이름은 스킬 04 Part C 목차 전략표 원문 그대로
const OUTLINE_HEAD = ['목차 번호·제목', '대응 REQ ID', '평가 항목·배점', '적용 제안전략', '적용 수행전략', '주제문 초안', '배분 페이지']

function chapterTitle(chapter: PlanningChapter): string {
  return [chapter.factorLabel, chapter.factorTitle].filter(Boolean).join(' ') || '-'
}

function sectionTitle(section: PlanningSection): string {
  return [section.subfactorLabel, section.title].filter(Boolean).join(' ') || '-'
}

function Text({ value }: { value: unknown }) {
  const text = str(value)
  return text ? <span className="whitespace-pre-line">{text}</span> : <span className="text-muted-foreground">-</span>
}

function Lines({ value }: { value: unknown }) {
  const list = arr(value).map(str).filter(Boolean)
  if (list.length === 0) return <span className="text-muted-foreground">-</span>
  return (
    <ul className="list-disc space-y-0.5 pl-4">
      {list.map((t, i) => <li key={i}>{t}</li>)}
    </ul>
  )
}

/** 적용 제안전략. 배정한 Hot Button 과 그 위에 세운 제안전략 */
function ProposalStrategy({ outline, hotButtonTitles }: { outline: Json; hotButtonTitles: Record<string, string> }) {
  const ids = arr(outline.hotButtonIds).map(str).filter(Boolean)
  return (
    <div className="space-y-1">
      {ids.length > 0 && (
        <ul className="space-y-0.5">
          {ids.map((id) => (
            <li key={id} className="flex gap-2">
              <span className="flex-none text-xs tabular-nums text-muted-foreground">{id}</span>
              {hotButtonTitles[id] && <span>{hotButtonTitles[id]}</span>}
            </li>
          ))}
        </ul>
      )}
      <Text value={outline.proposalStrategy} />
    </div>
  )
}

/** 답의 형태. 증빙 줄은 기획이 정한 붙일 쪽과 원문과 다른 서류의 이유를 같이 보인다 (CR-173 2회차) */
function AnswerForm({ line }: { line: Json }) {
  const form = str(line.answerForm)
  const label = ANSWER_FORM_LABEL[form] ?? (form || '-')
  if (form !== 'EVIDENCE' || !Array.isArray(line.evidence)) return <>{label}</>
  const items = arr(line.evidence).map(obj)
  const equivalence = str(line.equivalenceReason)
  return (
    <div className="max-w-xs space-y-0.5">
      <div>{label}</div>
      {items.length === 0 ? (
        <p className="whitespace-normal text-xs text-muted-foreground">붙일 서류 없음: {str(line.reason) || '-'}</p>
      ) : (
        items.map((e, i) => (
          <p key={i} className="whitespace-normal text-xs text-muted-foreground">
            붙일 쪽: {str(e.fileName) || str(e.readingId)} {pageRange(e.pageFrom, e.pageTo)}
          </p>
        ))
      )}
      {equivalence && <p className="whitespace-normal text-xs text-amber-500">원문과 다른 서류: {equivalence}</p>}
    </div>
  )
}

/** 스킬 05 섹션 기획서 7요소. 칸 이름은 스킬 05 템플릿 원문 그대로 */
export function SectionPlanView({ plan }: { plan: Json }) {
  const strategy = obj(plan.sectionStrategy)
  const solution = obj(plan.solution)
  const execution = obj(plan.execution)
  const topic = obj(plan.topic)
  const graphic = obj(plan.graphic)
  const readings = arr(execution.readingIds).length
  return (
    <div className="space-y-4">
      <SimpleTable
        title="충실도 체크리스트"
        head={['REQ ID', '요구사항 원문', '요구 동사', '답의 형태', '사유', '근거']}
        rows={arr(plan.checklist).map((v) => {
          const line = obj(v)
          return [
            str(line.reqId) || '-',
            <Text value={line.original} />,
            str(line.verb) || '-',
            <AnswerForm line={line} />,
            <Text value={line.reason} />,
            <Text value={line.sourceRef} />,
          ]
        })}
      />
      <div className="grid gap-3 lg:grid-cols-2">
        <Card title="섹션전략" rows={[
          ['무엇을 제안할 것인가', <Text value={strategy.what} />],
          ['제안서에 어떻게 표현할 것인가', <Text value={strategy.how} />],
        ]} />
        <Card title="솔루션 · 효용 · 차별성" rows={[
          ['솔루션 정의', <Text value={solution.definition} />],
          ['고객 효용', <Text value={solution.benefit} />],
          ['차별성', <Text value={solution.differentiator} />],
        ]} />
        <Card title="수행 내용 구체화" rows={[
          ['수행 방법·절차', <Lines value={execution.methods} />],
          ['연결 사례/실적', <Lines value={execution.materials} />],
          ['근거 서류', readings > 0 ? `${readings}건` : '-'],
        ]} />
        <Card title="섹션 주제문" rows={[
          ['주제문', <Text value={topic.sentence} />],
          ['소제목', <Lines value={topic.subHeadings} />],
        ]} />
        <Card title="그래픽 기획" rows={[
          ['유형', GRAPHIC_LABEL[str(graphic.type)] ?? (str(graphic.type) || '-')],
          ['제목', <Text value={graphic.title} />],
          ['핵심 키워드·데이터', <Text value={graphic.content} />],
          ['Action Caption', <Text value={graphic.caption} />],
        ]} />
      </div>
      <SimpleTable
        title="목업"
        head={['페이지', '표제', '주제문', '그래픽 위치', '본문 포인트']}
        rows={arr(plan.mockup).map((v) => {
          const page = obj(v)
          return [
            str(page.page) || '-',
            <Text value={page.heading} />,
            <Text value={page.topicSentence} />,
            <Text value={page.graphicPosition} />,
            joined(page.bodyPoints),
          ]
        })}
      />
    </div>
  )
}

function OutlineRow({ section, reqTexts, hotButtonTitles }: {
  section: PlanningSection
  reqTexts: Record<string, string>
  hotButtonTitles: Record<string, string>
}) {
  const [open, setOpen] = useState(false)
  const outline = section.outline
  const plan = section.plan
  return (
    <>
      <TableRow className="align-top">
        <TableCell className="min-w-[12rem]">
          <div className="space-y-1">
            <div className="font-medium text-foreground">{sectionTitle(section)}</div>
            {plan ? (
              <Button variant="dim" size="sm" className="h-auto px-0 text-blue-600 hover:text-blue-700"
                onClick={() => setOpen(!open)}>
                {open ? '접기' : '펼치기'}
              </Button>
            ) : (
              <p className="text-xs text-muted-foreground">섹션 기획서가 없습니다.</p>
            )}
          </div>
        </TableCell>
        <TableCell className="min-w-[14rem]"><ReqList ids={section.requirementRefs} texts={reqTexts} /></TableCell>
        <TableCell>
          {outline ? <Text value={outline.evaluationItem} /> : <span className="text-muted-foreground">목차 전략표가 없습니다.</span>}
        </TableCell>
        <TableCell className="min-w-[12rem]">{outline ? <ProposalStrategy outline={outline} hotButtonTitles={hotButtonTitles} /> : '-'}</TableCell>
        <TableCell>{outline ? <Text value={outline.deliveryStrategy} /> : '-'}</TableCell>
        <TableCell className="min-w-[12rem]">{outline ? <Text value={outline.topicDraft} /> : '-'}</TableCell>
        <TableCell className="whitespace-nowrap text-right tabular-nums">{pagesOf(section) || '-'}</TableCell>
      </TableRow>
      {open && plan && (
        <TableRow>
          <TableCell colSpan={OUTLINE_HEAD.length} className="bg-muted/40">
            <SectionPlanView plan={plan} />
          </TableCell>
        </TableRow>
      )}
    </>
  )
}

/** 평가받는 문서의 목차 전략표. 장마다 머리 줄, 절마다 펼치는 섹션 기획서, 맨 아래 배분 페이지 합계 */
function OutlineTable({ document, reqTexts, hotButtonTitles }: {
  document: PlanningDocument
  reqTexts: Record<string, string>
  hotButtonTitles: Record<string, string>
}) {
  return (
    <Table className="text-sm">
      <TableHeader>
        <TableRow>
          {OUTLINE_HEAD.map((h) => <TableHead key={h} className="whitespace-nowrap">{h}</TableHead>)}
        </TableRow>
      </TableHeader>
      <TableBody>
        {document.chapters.map((chapter) => (
          <Fragment key={chapter.chapterId}>
            <TableRow>
              <TableCell colSpan={OUTLINE_HEAD.length} className="bg-muted font-semibold text-foreground">
                {chapterTitle(chapter)}
              </TableCell>
            </TableRow>
            {chapter.sections.map((section) => (
              <OutlineRow key={section.sectionId} section={section} reqTexts={reqTexts} hotButtonTitles={hotButtonTitles} />
            ))}
          </Fragment>
        ))}
        <TableRow>
          <TableCell colSpan={OUTLINE_HEAD.length - 1} className="text-right font-semibold">합계</TableCell>
          <TableCell className="whitespace-nowrap text-right font-semibold tabular-nums">{pageTotal(document)}</TableCell>
        </TableRow>
      </TableBody>
    </Table>
  )
}

/** 평가받지 않는 문서는 장과 절 제목만 */
function TitleList({ document }: { document: PlanningDocument }) {
  return (
    <ul className="space-y-2 text-sm">
      {document.chapters.map((chapter) => (
        <li key={chapter.chapterId}>
          <p className="font-semibold text-foreground">{chapterTitle(chapter)}</p>
          <ul className="mt-1 space-y-0.5 pl-4 text-foreground">
            {chapter.sections.map((s) => <li key={s.sectionId}>{sectionTitle(s)}</li>)}
          </ul>
        </li>
      ))}
    </ul>
  )
}

export function PlanningDocumentView({ document, reqTexts, hotButtonTitles }: {
  document: PlanningDocument
  reqTexts: Record<string, string>
  hotButtonTitles: Record<string, string>
}) {
  if (document.chapters.length === 0) {
    return <p className="text-sm text-muted-foreground">아직 장과 절이 없습니다.</p>
  }
  return document.evaluated
    ? <OutlineTable document={document} reqTexts={reqTexts} hotButtonTitles={hotButtonTitles} />
    : <TitleList document={document} />
}
