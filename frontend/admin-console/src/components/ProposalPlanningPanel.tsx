import { useCallback, useEffect, useRef, useState } from 'react'
import {
  Alert,
  AlertDescription,
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  CardToolbar,
  ConfirmDialog,
  Label,
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
  Textarea,
  toast,
} from '@therecommerce-develop/ds-ui'
import {
  confirmProposalPlanning,
  getNoticeComplianceMatrix,
  getProposalPlanning,
  getWinStrategy,
  rerunProposalPlanning,
} from '../api/client'
import { ReqList } from './BidAnalysisSections'
import { arr, formatDateTime, obj, requirementTexts, str } from './bidAnalysis'
import { PlanningDocumentView } from './ProposalPlanningSections'
import {
  INSTRUCTION_MAX,
  NOTE_MAX,
  PLANNING_STATUS_LABEL,
  confirmBlockerText,
  NOTICE_NOT_READY_TEXT,
  pageTotal,
  sectionsOf,
} from './proposalPlanning'
import type { ConfirmBlocker, Planning, PlanningOverview, PlanningStatus } from './proposalPlanning'
import { Loading } from './LoadState'
import { planningResult, useAreaReport, type AreaReport } from './bidSteps'
import { ToneBadge } from './StateBadge'
import type { StateTone } from '../utils/bidState'
import { docTypeLabel } from '../utils/documentType'

const POLL_INTERVAL_MS = 10_000
const NOT_CONFIRMABLE_MESSAGE = '목차를 확정할 수 없습니다'
const NOT_ALLOWED_MESSAGE = '지금은 다시 기획할 수 없습니다'
const TOO_LONG_MESSAGE = (max: number) => `${max}자까지 입력할 수 있습니다`
const NO_RUN_MESSAGE = '기획 회차가 없습니다. 다시 기획으로 시작하세요'

const STATUS_TONE: Record<PlanningStatus, StateTone> = {
  RUNNING: 'info',
  WAITING: 'warning',
  CONFIRMED: 'success',
  FAILED: 'destructive',
}

type ApiError = { response?: { status?: number; data?: { error?: string; reason?: string; message?: string } } }

function errorOf(err: unknown) {
  return (err as ApiError)?.response
}

function Summary({ planning }: { planning: Planning }) {
  return (
    <div className="space-y-1.5 text-sm">
      {planning.status === 'FAILED' && planning.failureReason && (
        <p className="text-destructive whitespace-pre-line">{planning.failureReason}</p>
      )}
      <p className="text-muted-foreground">
        {formatDateTime(planning.startedAt)}
        {planning.finishedAt && ` ~ ${formatDateTime(planning.finishedAt)}`}
        {planning.startedBy?.name && ` · ${planning.startedBy.name}`}
      </p>
      {planning.instruction && (
        <p className="text-muted-foreground whitespace-pre-line">지시 {planning.instruction}</p>
      )}
      {planning.confirmedAt && (
        <p className="text-foreground">
          <b>확정</b>
          <span className="text-muted-foreground"> · {planning.confirmedBy?.name ?? '-'} · {formatDateTime(planning.confirmedAt)}</span>
        </p>
      )}
      {planning.confirmedAt && planning.confirmNote && (
        <p className="text-muted-foreground whitespace-pre-line">메모 {planning.confirmNote}</p>
      )}
    </div>
  )
}

/** 막는 사유 아래의 대상. REQ ID 는 한글 요구 문장, Hot Button 은 제목을 함께 */
function BlockerTargets({ blocker, reqTexts, hotButtonTitles }: {
  blocker: ConfirmBlocker
  reqTexts: Record<string, string>
  hotButtonTitles: Record<string, string>
}) {
  const targets = blocker.targets ?? []
  if (targets.length === 0) return null
  if (blocker.reason === 'REQ_UNASSIGNED') {
    return <div className="mt-1 pl-1"><ReqList ids={targets} texts={reqTexts} /></div>
  }
  return (
    <ul className="mt-1 space-y-0.5 pl-1">
      {targets.map((t) => (
        <li key={t} className="flex gap-2">
          <span className="flex-none text-xs tabular-nums text-muted-foreground">{t}</span>
          {blocker.reason === 'HOT_BUTTON_UNASSIGNED' && hotButtonTitles[t] && <span>{hotButtonTitles[t]}</span>}
        </li>
      ))}
    </ul>
  )
}

/**
 * CR-172 입찰 상세 관리의 목차와 절 기획 영역. 수주 전략 영역 바로 아래에 둔다.
 * 입찰 건이 문서 작성 중이거나 기획 회차가 있을 때만 보인다. 기획 중이면 10초마다 다시 부른다.
 * 목차 전략표와 섹션 기획서는 화면에서 고치지 않고 다시 기획 지시로 고친다.
 */
export default function ProposalPlanningPanel({ bidRequestId, bidState, noticeId, reloadKey, onReport }: {
  bidRequestId: string
  bidState: string
  /** REQ ID 옆에 요구 문장을 붙일 공고. 없으면 REQ ID 만 보인다 */
  noticeId?: string
  reloadKey?: number
  /** 기획 상태와 영역이 보이는지를 상세 화면의 단계 표시에 알린다 (CR-211) */
  onReport?: (report: AreaReport) => void
}) {
  const [overview, setOverview] = useState<PlanningOverview | null>(null)
  const [loading, setLoading] = useState(true)
  const [failed, setFailed] = useState(false)
  const [busy, setBusy] = useState(false)
  const [tab, setTab] = useState('')

  const [rerunOpen, setRerunOpen] = useState(false)
  const [instruction, setInstruction] = useState('')
  const [instructionError, setInstructionError] = useState('')
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [note, setNote] = useState('')
  const [noteError, setNoteError] = useState('')

  const load = useCallback(async (quiet = false) => {
    if (!quiet) setLoading(true)
    setFailed(false)
    try {
      const { data } = await getProposalPlanning(bidRequestId)
      setOverview(data)
    } catch {
      setFailed(true)
    } finally {
      if (!quiet) setLoading(false)
    }
  }, [bidRequestId])

  useEffect(() => { load() }, [load, reloadKey, bidState])

  const planning = overview?.planning ?? null
  const running = planning?.status === 'RUNNING'
  const generating = bidState === 'GENERATING'
  const confirmed = planning?.status === 'CONFIRMED'
  const documents = overview?.documents ?? []

  // 영역이 보이는지는 아래 return null 조건과 같은 판단이다
  useAreaReport(
    onReport,
    loading
      ? undefined
      : failed
        ? { shown: true, result: null }
        : overview
          ? { shown: generating || planning !== null, result: planningResult(overview) }
          : undefined,
  )

  useEffect(() => {
    if (!running) return
    const timer = window.setInterval(() => load(true), POLL_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [running, load])

  // 요구 문장과 Hot Button 제목은 회차마다 바뀌지 않아 10초마다 다시 부를 때 함께 부르지 않는다
  const hasPlanning = planning !== null
  const [reqTexts, setReqTexts] = useState<Record<string, string>>({})
  const matrixOf = useRef<string | null>(null)
  useEffect(() => {
    if (!noticeId || !hasPlanning || matrixOf.current === noticeId) return
    matrixOf.current = noticeId
    getNoticeComplianceMatrix(noticeId)
      .then(({ data }) => setReqTexts(requirementTexts(data)))
      .catch(() => setReqTexts({}))
  }, [noticeId, hasPlanning])

  const [hotButtonTitles, setHotButtonTitles] = useState<Record<string, string>>({})
  const strategyOf = useRef<string | null>(null)
  useEffect(() => {
    if (!hasPlanning || strategyOf.current === bidRequestId) return
    strategyOf.current = bidRequestId
    getWinStrategy(bidRequestId)
      .then(({ data }) => {
        const titles: Record<string, string> = {}
        for (const h of arr(obj(obj(data?.strategy).strategy).hotButtons)) {
          const row = obj(h)
          if (str(row.id)) titles[str(row.id)] = str(row.title)
        }
        setHotButtonTitles(titles)
      })
      .catch(() => setHotButtonTitles({}))
  }, [bidRequestId, hasPlanning])

  const shownTab = documents.some((d) => d.documentType === tab) ? tab : (documents[0]?.documentType ?? '')

  /** 409 로 막히면 토스트와 다시 부르기. 처리했으면 true */
  const handleBlocked = (err: unknown, fallback: string) => {
    const res = errorOf(err)
    if (res?.status === 409 && res.data?.error === 'PROPOSAL_PLANNING_NOT_CONFIRMABLE') {
      toast.error(NOT_CONFIRMABLE_MESSAGE)
      load(true)
      return true
    }
    if (res?.status === 409 && res.data?.error === 'PROPOSAL_PLANNING_NOT_ALLOWED') {
      toast.error(res.data.reason === 'NOTICE_NOT_READY' ? NOTICE_NOT_READY_TEXT : NOT_ALLOWED_MESSAGE)
      load(true)
      return true
    }
    if (res?.status !== 400) toast.error(fallback)
    return false
  }

  const rerun = async () => {
    if (instruction.length > INSTRUCTION_MAX) {
      setInstructionError(TOO_LONG_MESSAGE(INSTRUCTION_MAX))
      return
    }
    setBusy(true)
    try {
      const { data } = await rerunProposalPlanning(bidRequestId, instruction.trim() || null)
      setOverview(data)
      setRerunOpen(false)
      setInstruction('')
    } catch (err) {
      if (handleBlocked(err, '다시 기획을 시작하지 못했습니다.')) setRerunOpen(false)
      else if (errorOf(err)?.status === 400) setInstructionError(TOO_LONG_MESSAGE(INSTRUCTION_MAX))
    } finally {
      setBusy(false)
    }
  }

  const confirm = async () => {
    if (note.length > NOTE_MAX) {
      setNoteError(TOO_LONG_MESSAGE(NOTE_MAX))
      return
    }
    setBusy(true)
    try {
      const { data } = await confirmProposalPlanning(bidRequestId, note.trim() || null)
      setOverview(data)
      setConfirmOpen(false)
      setNote('')
    } catch (err) {
      if (handleBlocked(err, '목차를 확정하지 못했습니다.')) setConfirmOpen(false)
      else if (errorOf(err)?.status === 400) setNoteError(TOO_LONG_MESSAGE(NOTE_MAX))
    } finally {
      setBusy(false)
    }
  }

  // 문서 작성 중이 아닌 건은 회차가 있을 때만 영역을 보인다
  if (!generating && (loading || (!failed && planning === null))) return null

  const canRerun = overview?.canRerun ?? false
  const noticeBlocked = (overview?.rerunBlockers ?? []).includes('NOTICE_NOT_READY')
  const confirmable = overview?.confirmable ?? false
  const blockers = overview?.confirmBlockers ?? []
  const showBlockers = generating && planning !== null && !running && !confirmed && blockers.length > 0
  const sectionCount = documents.reduce((sum, d) => sum + sectionsOf(d).length, 0)
  const pages = documents.filter((d) => d.evaluated).reduce((sum, d) => sum + pageTotal(d), 0)

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-wrap items-center gap-2">
          <CardTitle className="mr-2">목차와 절 기획</CardTitle>
          {planning && <ToneBadge tone={STATUS_TONE[planning.status]}>{PLANNING_STATUS_LABEL[planning.status]}</ToneBadge>}
        </div>
        {!loading && !failed && generating && !confirmed && (
          <CardToolbar>
            <Button variant="outline" size="sm" disabled={!canRerun || busy}
              onClick={() => { setInstructionError(''); setRerunOpen(true) }}>
              다시 기획
            </Button>
            {planning && (
              <Button size="sm" disabled={!confirmable || busy}
                onClick={() => { setNoteError(''); setConfirmOpen(true) }}>
                목차 확정
              </Button>
            )}
          </CardToolbar>
        )}
      </CardHeader>

      <CardContent className="space-y-4">
        {loading ? (
          <Loading className="h-16" />
        ) : failed ? (
          <Alert variant="destructive" appearance="light">
            <AlertDescription className="flex items-center justify-between gap-3">
              불러오지 못했습니다.
              <Button variant="outline" size="sm" onClick={() => load()}>다시 시도</Button>
            </AlertDescription>
          </Alert>
        ) : planning === null ? (
          <p className="text-sm text-muted-foreground">{generating && noticeBlocked ? NOTICE_NOT_READY_TEXT : NO_RUN_MESSAGE}</p>
        ) : (
          <>
            <Summary planning={planning} />

            {showBlockers && (
              <Alert variant="warning" appearance="light">
                <AlertDescription>
                  <ul className="list-disc space-y-1.5 pl-5">
                    {blockers.map((b, i) => (
                      <li key={`${b.reason}-${b.documentType ?? ''}-${i}`}>
                        {confirmBlockerText(b)}
                        <BlockerTargets blocker={b} reqTexts={reqTexts} hotButtonTitles={hotButtonTitles} />
                      </li>
                    ))}
                  </ul>
                </AlertDescription>
              </Alert>
            )}

            {documents.length === 0 ? (
              <p className="text-sm text-muted-foreground">{running ? '기획 중입니다.' : '아직 저장되지 않았습니다.'}</p>
            ) : (
              <Tabs value={shownTab} onValueChange={setTab}>
                <TabsList variant="line">
                  {documents.map((d) => (
                    <TabsTrigger key={d.documentType} value={d.documentType}>{docTypeLabel(d.documentType)}</TabsTrigger>
                  ))}
                </TabsList>
                {documents.map((d) => (
                  <TabsContent key={d.documentType} value={d.documentType} className="overflow-x-auto">
                    <PlanningDocumentView document={d} reqTexts={reqTexts} hotButtonTitles={hotButtonTitles} />
                  </TabsContent>
                ))}
              </Tabs>
            )}
          </>
        )}
      </CardContent>

      <ConfirmDialog
        open={rerunOpen}
        onOpenChange={setRerunOpen}
        title="다시 기획"
        description="지시를 비우면 지시 없이 신규 회차를 기획합니다. 앞 회차의 목차 전략표와 섹션 기획서는 새 회차의 것으로 바뀝니다"
        confirmLabel="다시 기획"
        onConfirm={rerun}
        isLoading={busy}
        error={instructionError || undefined}
      >
        <div className="space-y-1">
          <Label htmlFor="planning-rerun-instruction">지시</Label>
          <Textarea id="planning-rerun-instruction" rows={4} value={instruction} maxLength={INSTRUCTION_MAX}
            onChange={(e) => { setInstruction(e.target.value); setInstructionError('') }} />
          <p className="text-xs text-muted-foreground text-right">{instruction.length}/{INSTRUCTION_MAX}</p>
        </div>
      </ConfirmDialog>

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title="목차 확정"
        description="확정하면 절 작성이 시작됩니다"
        confirmLabel="목차 확정"
        onConfirm={confirm}
        isLoading={busy}
        disabled={!confirmable}
        error={noteError || undefined}
      >
        <div className="space-y-4">
          <p className="rounded-md bg-muted px-3 py-2 text-sm text-foreground">
            문서 {documents.length}개, 절 {sectionCount}개이고 배분 페이지는 모두 {pages}쪽입니다.
          </p>
          <div className="space-y-1">
            <Label htmlFor="planning-confirm-note">메모</Label>
            <Textarea id="planning-confirm-note" rows={3} value={note} maxLength={NOTE_MAX}
              onChange={(e) => { setNote(e.target.value); setNoteError('') }} />
            <p className="text-xs text-muted-foreground text-right">{note.length}/{NOTE_MAX}</p>
          </div>
        </div>
      </ConfirmDialog>
    </Card>
  )
}
