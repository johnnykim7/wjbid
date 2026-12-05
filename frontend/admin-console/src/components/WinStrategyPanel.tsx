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
  FieldError,
  Label,
  RadioGroup,
  RadioGroupItem,
  Textarea,
  toast,
} from '@therecommerce-develop/ds-ui'
import {
  approveWinStrategy,
  chooseWinStrategyMethod,
  confirmWinStrategyCondition,
  getNoticeComplianceMatrix,
  getWinStrategy,
  rerunWinStrategy,
  supplementWinStrategy,
} from '../api/client'
import { Section, Tag } from './BidAnalysisSections'
import { formatDateTime, requirementTexts } from './bidAnalysis'
import type { Json } from './bidAnalysis'
import { ApprovalSummary, EvaluationView, StrategyQuestions, StrategyView } from './WinStrategySections'
import {
  APPROVAL_NOTE_MAX,
  APPROVE_BLOCKER_LABEL,
  CONFIRMATION_NOTE_MAX,
  CONFIRMATION_RESULTS,
  CONFIRMATION_RESULT_LABEL,
  INSTRUCTION_MAX,
  METHOD_CHOICE_LABEL,
  METHOD_LABEL,
  METHOD_REASON_MAX,
  STRATEGY_STATUS_LABEL,
  confirmationDialogDescription,
  unappliedConfirmationsMessage,
} from './winStrategy'
import type {
  ConfirmationResult, MethodChoice, WinStrategy, WinStrategyOverview, WinStrategyStatus,
} from './winStrategy'
import { Loading } from './LoadState'
import { strategyResult, useAreaReport, type AreaReport } from './bidSteps'
import { ToneBadge } from './StateBadge'
import type { StateTone } from '../utils/bidState'

const POLL_INTERVAL_MS = 10_000
const NOT_ALLOWED_MESSAGE = '지금은 할 수 없습니다'
const TOO_LONG_MESSAGE = (max: number) => `${max}자까지 입력할 수 있습니다`
const NO_RUN_MESSAGE = 'Bid/No-Bid 결정을 Go 나 조건부 Go 로 저장하면 수주 전략을 작성합니다'
const NOTICE_NOT_READY_MESSAGE = '공고 분석이 끝나야 수주 전략을 작성할 수 있습니다'
const CONFIRMATION_NOTE_REQUIRED_MESSAGE = '고객에게 확인한 내용을 적으세요'
const CONFIRMATION_RESULT_REQUIRED_MESSAGE = '확인 결과를 선택하세요'
const CONDITION_UNKNOWN_MESSAGE = '이 회차의 결정 조건이 아닙니다'

const STATUS_TONE: Record<WinStrategyStatus, StateTone> = {
  RUNNING: 'info',
  DONE: 'success',
  FAILED: 'destructive',
}

type ApiError = { response?: { status?: number; data?: { error?: string; reason?: string; message?: string } } }

function errorOf(err: unknown) {
  return (err as ApiError)?.response
}

function NotSaved({ running }: { running: boolean }) {
  return <p className="text-sm text-muted-foreground">{running ? '작성 중입니다.' : '아직 저장되지 않았습니다.'}</p>
}

function Summary({ strategy }: { strategy: WinStrategy }) {
  return (
    <div className="space-y-1.5 text-sm">
      {strategy.status === 'FAILED' && strategy.failureReason && (
        <p className="text-destructive">{strategy.failureReason}</p>
      )}
      <p className="text-muted-foreground">
        {formatDateTime(strategy.startedAt)}
        {strategy.finishedAt && ` ~ ${formatDateTime(strategy.finishedAt)}`}
        {strategy.startedBy?.name && ` · ${strategy.startedBy.name}`}
        {strategy.supplement && <span className="ml-2"><Tag tone="info">평가 방식 보완</Tag></span>}
      </p>
      {strategy.evaluationMethod && (
        <p className="text-foreground">
          평가 방식 <b>{METHOD_LABEL[strategy.evaluationMethod]}</b>
          {strategy.methodChoice && (
            <>
              {' · '}관리자 선택 <b>{METHOD_CHOICE_LABEL[strategy.methodChoice]}</b>
              <span className="text-muted-foreground"> · {strategy.methodChosenBy?.name ?? '-'} · {formatDateTime(strategy.methodChosenAt)}</span>
            </>
          )}
        </p>
      )}
      {strategy.methodChoice && strategy.methodChoiceReason && (
        <p className="text-muted-foreground whitespace-pre-line">사유 {strategy.methodChoiceReason}</p>
      )}
      {strategy.instruction && (
        <p className="text-muted-foreground whitespace-pre-line">지시 {strategy.instruction}</p>
      )}
      {strategy.approvedAt && (
        <p className="text-foreground">
          <b>승인</b>
          <span className="text-muted-foreground"> · {strategy.approvedBy?.name ?? '-'} · {formatDateTime(strategy.approvedAt)}</span>
        </p>
      )}
      {strategy.approvedAt && strategy.approvalNote && (
        <p className="text-muted-foreground whitespace-pre-line">메모 {strategy.approvalNote}</p>
      )}
    </div>
  )
}

/**
 * CR-171 입찰 상세 관리의 수주 전략 영역. 입찰 분석 영역 아래에 둔다.
 * 작성 중이면 10초마다 다시 부르고, 지금 회차가 승인됐는지 상태 패널에 알린다.
 * 불러오지 못하면 알 수 없음(null)으로 알려 전환을 막지 않는다. 서버가 409 로 막는다.
 */
export default function WinStrategyPanel({ bidRequestId, bidState, noticeId, reloadKey, onApprovalChange, onReport }: {
  bidRequestId: string
  bidState: string
  /** REQ ID 옆에 요구 문장을 붙일 공고. 없으면 REQ ID 만 보인다 */
  noticeId?: string
  reloadKey?: number
  onApprovalChange?: (approved: boolean | null) => void
  /** 전략과 승인을 상세 화면의 단계 표시에 알린다 (CR-211) */
  onReport?: (report: AreaReport) => void
}) {
  const [overview, setOverview] = useState<WinStrategyOverview | null>(null)
  const [loading, setLoading] = useState(true)
  const [failed, setFailed] = useState(false)
  const [busy, setBusy] = useState(false)

  const [rerunOpen, setRerunOpen] = useState(false)
  const [instruction, setInstruction] = useState('')
  const [instructionError, setInstructionError] = useState('')
  const [supplementOpen, setSupplementOpen] = useState(false)
  const [approveOpen, setApproveOpen] = useState(false)
  const [approvalNote, setApprovalNote] = useState('')
  const [approvalError, setApprovalError] = useState('')

  const [confirmCondition, setConfirmCondition] = useState<string | null>(null)
  const [confirmResult, setConfirmResult] = useState<ConfirmationResult | null>(null)
  const [confirmNote, setConfirmNote] = useState('')
  const [confirmError, setConfirmError] = useState('')

  const [choice, setChoice] = useState<MethodChoice | ''>('')
  const [reason, setReason] = useState('')
  const [methodError, setMethodError] = useState('')

  const notify = useRef(onApprovalChange)
  notify.current = onApprovalChange
  const formKey = useRef<string | null>(null)

  const apply = (data: WinStrategyOverview) => {
    setOverview(data)
    const s = data.strategy
    notify.current?.(s ? s.approvedAt !== null : false)
    // 다시 부를 때마다 폼을 덮으면 고치던 글이 사라지므로 회차가 바뀐 때만 비운다
    const key = s?.strategyId ?? ''
    if (formKey.current !== key) {
      formKey.current = key
      setChoice('')
      setReason('')
      setMethodError('')
    }
  }

  const load = useCallback(async (quiet = false) => {
    if (!quiet) setLoading(true)
    setFailed(false)
    try {
      const { data } = await getWinStrategy(bidRequestId)
      apply(data)
    } catch {
      setFailed(true)
      notify.current?.(null)
    } finally {
      if (!quiet) setLoading(false)
    }
  }, [bidRequestId])

  useEffect(() => { load() }, [load, reloadKey, bidState])

  const strategy = overview?.strategy ?? null
  const running = strategy?.status === 'RUNNING'
  const analyzing = bidState === 'ANALYZING'
  const approved = strategy?.approvedAt != null

  useAreaReport(
    onReport,
    loading ? undefined : failed ? { shown: true, result: null } : overview ? { shown: true, result: strategyResult(overview) } : undefined,
  )

  useEffect(() => {
    if (!running) return
    const timer = window.setInterval(() => load(true), POLL_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [running, load])

  // 요구 문장은 공고마다 정해져 있어 10초마다 다시 부를 때 함께 부르지 않는다
  const [reqTexts, setReqTexts] = useState<Record<string, string>>({})
  const matrixOf = useRef<string | null>(null)
  const hasStrategy = strategy !== null
  useEffect(() => {
    if (!noticeId || !hasStrategy || matrixOf.current === noticeId) return
    matrixOf.current = noticeId
    getNoticeComplianceMatrix(noticeId)
      .then(({ data }) => setReqTexts(requirementTexts(data)))
      .catch(() => setReqTexts({}))
  }, [noticeId, hasStrategy])

  /** 409 로 막히면 토스트와 다시 부르기. 처리했으면 true */
  const handleBlocked = (err: unknown, fallback: string) => {
    const res = errorOf(err)
    if (res?.status === 409 && (res.data?.error === 'WIN_STRATEGY_NOT_ALLOWED' || res.data?.error === 'WIN_STRATEGY_NOT_APPROVABLE')) {
      toast.error(res.data.reason === 'NOTICE_NOT_READY' ? NOTICE_NOT_READY_MESSAGE : NOT_ALLOWED_MESSAGE)
      load(true)
      return true
    }
    if (res?.status !== 400) toast.error(fallback)
    return false
  }

  const start = async () => {
    setBusy(true)
    try {
      const { data } = await rerunWinStrategy(bidRequestId, null)
      apply(data)
    } catch (err) {
      handleBlocked(err, '수주 전략 작성을 시작하지 못했습니다.')
    } finally {
      setBusy(false)
    }
  }

  const rerun = async () => {
    if (instruction.length > INSTRUCTION_MAX) {
      setInstructionError(TOO_LONG_MESSAGE(INSTRUCTION_MAX))
      return
    }
    setBusy(true)
    try {
      const { data } = await rerunWinStrategy(bidRequestId, instruction.trim() || null)
      apply(data)
      setRerunOpen(false)
      setInstruction('')
    } catch (err) {
      if (handleBlocked(err, '다시 쓰기를 시작하지 못했습니다.')) setRerunOpen(false)
      else if (errorOf(err)?.status === 400) setInstructionError(TOO_LONG_MESSAGE(INSTRUCTION_MAX))
    } finally {
      setBusy(false)
    }
  }

  const supplement = async () => {
    setBusy(true)
    try {
      const { data } = await supplementWinStrategy(bidRequestId)
      apply(data)
    } catch (err) {
      handleBlocked(err, '평가 방식 보완을 시작하지 못했습니다.')
    } finally {
      setBusy(false)
      setSupplementOpen(false)
    }
  }

  const chooseMethod = async () => {
    if (!choice) {
      setMethodError('평가 방식을 선택하세요')
      return
    }
    if (!reason.trim()) {
      setMethodError('사유를 기재하세요')
      return
    }
    if (reason.length > METHOD_REASON_MAX) {
      setMethodError(TOO_LONG_MESSAGE(METHOD_REASON_MAX))
      return
    }
    setMethodError('')
    setBusy(true)
    try {
      const { data } = await chooseWinStrategyMethod(bidRequestId, choice, reason.trim())
      formKey.current = null
      apply(data)
    } catch (err) {
      if (!handleBlocked(err, '평가 방식을 저장하지 못했습니다.') && errorOf(err)?.status === 400) {
        setMethodError(errorOf(err)?.data?.error === 'METHOD_REASON_REQUIRED' ? '사유를 기재하세요' : TOO_LONG_MESSAGE(METHOD_REASON_MAX))
      }
    } finally {
      setBusy(false)
    }
  }

  const approve = async () => {
    if (approvalNote.length > APPROVAL_NOTE_MAX) {
      setApprovalError(TOO_LONG_MESSAGE(APPROVAL_NOTE_MAX))
      return
    }
    setBusy(true)
    try {
      const { data } = await approveWinStrategy(bidRequestId, approvalNote.trim() || null)
      apply(data)
      setApproveOpen(false)
      setApprovalNote('')
    } catch (err) {
      if (handleBlocked(err, '승인하지 못했습니다.')) setApproveOpen(false)
      else if (errorOf(err)?.status === 400) setApprovalError(TOO_LONG_MESSAGE(APPROVAL_NOTE_MAX))
    } finally {
      setBusy(false)
    }
  }

  const openConfirm = (condition: string) => {
    const found = (strategy?.confirmations ?? []).find((c) => c.condition === condition)
    setConfirmResult(found?.result ?? null)
    setConfirmNote(found?.note ?? '')
    setConfirmError('')
    setConfirmCondition(condition)
  }

  const confirm = async () => {
    if (confirmCondition === null) return
    if (confirmResult === null) {
      setConfirmError(CONFIRMATION_RESULT_REQUIRED_MESSAGE)
      return
    }
    if (!confirmNote.trim()) {
      setConfirmError(CONFIRMATION_NOTE_REQUIRED_MESSAGE)
      return
    }
    if (confirmNote.length > CONFIRMATION_NOTE_MAX) {
      setConfirmError(TOO_LONG_MESSAGE(CONFIRMATION_NOTE_MAX))
      return
    }
    setBusy(true)
    try {
      const { data } = await confirmWinStrategyCondition(bidRequestId, confirmCondition, confirmResult, confirmNote.trim())
      apply(data)
      setConfirmCondition(null)
    } catch (err) {
      if (handleBlocked(err, '고객 확인을 저장하지 못했습니다.')) {
        setConfirmCondition(null)
      } else if (errorOf(err)?.status === 400) {
        const code = errorOf(err)?.data?.error
        if (code === 'CONDITION_UNKNOWN') {
          toast.error(CONDITION_UNKNOWN_MESSAGE)
          setConfirmCondition(null)
          load(true)
        } else if (code === 'CONFIRMATION_RESULT_REQUIRED') {
          setConfirmError(CONFIRMATION_RESULT_REQUIRED_MESSAGE)
        } else {
          setConfirmError(code === 'CONFIRMATION_NOTE_REQUIRED'
            ? CONFIRMATION_NOTE_REQUIRED_MESSAGE : TOO_LONG_MESSAGE(CONFIRMATION_NOTE_MAX))
        }
      }
    } finally {
      setBusy(false)
    }
  }

  const canStart = overview?.canStart ?? false
  // 분석이 끝난 공고문이 없으면 작성, 다시 쓰기, 평가 방식 보완이 막힌다 (CR-210, BIZ-162)
  const noticeBlocked = (overview?.startBlockers ?? []).includes('NOTICE_NOT_READY')
  const approvable = overview?.approvable ?? false
  const blockers = (overview?.approveBlockers ?? [])
    .map((b) => APPROVE_BLOCKER_LABEL[b])
    .filter((t): t is string => Boolean(t))
  const showMethodForm = analyzing && strategy?.status === 'DONE' && strategy.evaluationMethod === 'UNKNOWN'
    && strategy.methodChoice === null && !approved
  const canConfirm = analyzing && strategy?.status === 'DONE' && !approved
  const unapplied = strategy?.unappliedConfirmations ?? 0
  const body = (strategy?.strategy ?? null) as Json | null
  const evaluation = (strategy?.evaluation ?? null) as Json | null

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-wrap items-center gap-2">
          <CardTitle className="mr-2">수주 전략</CardTitle>
          {strategy && <ToneBadge tone={STATUS_TONE[strategy.status]}>{STRATEGY_STATUS_LABEL[strategy.status]}</ToneBadge>}
          {approved && <ToneBadge tone="success">승인</ToneBadge>}
        </div>
        {!loading && !failed && analyzing && (
          <CardToolbar>
            {strategy === null ? (
              canStart && <Button size="sm" disabled={busy} onClick={start}>작성</Button>
            ) : (
              <>
                {noticeBlocked && <span className="text-xs text-muted-foreground">{NOTICE_NOT_READY_MESSAGE}</span>}
                <Button variant="outline" size="sm" disabled={!canStart || busy}
                  onClick={() => { setInstructionError(''); setRerunOpen(true) }}>
                  다시 쓰기
                </Button>
                <Button variant="outline" size="sm" disabled={!canStart || busy} onClick={() => setSupplementOpen(true)}>
                  평가 방식 보완
                </Button>
                {!approved && (
                  <Button size="sm" disabled={!approvable || busy}
                    onClick={() => { setApprovalError(''); setApproveOpen(true) }}>
                    승인
                  </Button>
                )}
              </>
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
        ) : strategy === null ? (
          <p className="text-sm text-muted-foreground">{analyzing && noticeBlocked ? NOTICE_NOT_READY_MESSAGE : NO_RUN_MESSAGE}</p>
        ) : (
          <>
            <Summary strategy={strategy} />

            {analyzing && !approved && (blockers.length > 0 || unapplied > 0) && (
              <Alert variant="warning" appearance="light">
                <AlertDescription className="space-y-1.5">
                  {blockers.length > 0 && (
                    <ul className="list-disc pl-5 space-y-0.5">
                      {blockers.map((b) => <li key={b}>{b}</li>)}
                    </ul>
                  )}
                  {unapplied > 0 && <p>{unappliedConfirmationsMessage(unapplied)}</p>}
                </AlertDescription>
              </Alert>
            )}

            <Section title="평가 방식">
              {evaluation ? <EvaluationView evaluation={evaluation} /> : <NotSaved running={running} />}
            </Section>

            {showMethodForm && (
              <div className="space-y-3 rounded-lg border border-border px-4 py-3.5">
                <p className="text-sm font-semibold text-foreground">
                  평가 방식이 미상입니다. 평가 방식을 선택하거나 미상인 채 진행을 표시하세요.
                </p>
                <RadioGroup value={choice} onValueChange={(v) => { setChoice(v as MethodChoice); setMethodError('') }}
                  className="flex flex-wrap gap-5" disabled={busy}>
                  {(Object.keys(METHOD_CHOICE_LABEL) as MethodChoice[]).map((c) => (
                    <div key={c} className="flex items-center gap-2">
                      <RadioGroupItem value={c} id={`win-method-${c}`} />
                      <Label htmlFor={`win-method-${c}`}>{METHOD_CHOICE_LABEL[c]}</Label>
                    </div>
                  ))}
                </RadioGroup>
                <div className="space-y-1">
                  <Label htmlFor="win-method-reason">사유</Label>
                  <Textarea id="win-method-reason" rows={3} value={reason} maxLength={METHOD_REASON_MAX} disabled={busy}
                    onChange={(e) => { setReason(e.target.value); setMethodError('') }}
                    aria-describedby="win-method-error" />
                  <p className="text-xs text-muted-foreground text-right">{reason.length}/{METHOD_REASON_MAX}</p>
                </div>
                <div>
                  <Button size="sm" disabled={busy} onClick={chooseMethod}>저장</Button>
                  <FieldError id="win-method-error">{methodError}</FieldError>
                </div>
              </div>
            )}

            <Section title="수주 전략서">
              {body
                ? <StrategyView body={body} method={strategy.effectiveMethod} reqTexts={reqTexts}
                    confirmation={{ confirmations: strategy.confirmations ?? [], onConfirm: canConfirm && !busy ? openConfirm : undefined }} />
                : <NotSaved running={running} />}
            </Section>

            <StrategyQuestions questions={strategy.questions ?? []} />
          </>
        )}
      </CardContent>

      <ConfirmDialog
        open={rerunOpen}
        onOpenChange={setRerunOpen}
        title="다시 쓰기"
        description="지시를 비우면 지시 없이 신규 회차를 작성합니다. 앞 회차의 승인은 쓰이지 않습니다"
        confirmLabel="다시 쓰기"
        onConfirm={rerun}
        isLoading={busy}
        error={instructionError || undefined}
      >
        <div className="space-y-1">
          <Label htmlFor="win-rerun-instruction">지시</Label>
          <Textarea id="win-rerun-instruction" rows={4} value={instruction} maxLength={INSTRUCTION_MAX}
            onChange={(e) => { setInstruction(e.target.value); setInstructionError('') }} />
          <p className="text-xs text-muted-foreground text-right">{instruction.length}/{INSTRUCTION_MAX}</p>
        </div>
      </ConfirmDialog>

      <ConfirmDialog
        open={supplementOpen}
        onOpenChange={setSupplementOpen}
        title="평가 방식 보완"
        description="공고 사실 전부와 공고 원문까지 다시 읽어 평가 방식을 판정합니다"
        confirmLabel="평가 방식 보완"
        onConfirm={supplement}
        isLoading={busy}
      />

      <ConfirmDialog
        open={confirmCondition !== null}
        onOpenChange={(open) => { if (!open) setConfirmCondition(null) }}
        title="고객 확인"
        description={confirmationDialogDescription(confirmResult)}
        confirmLabel="저장"
        onConfirm={confirm}
        isLoading={busy}
        disabled={confirmResult === null || !confirmNote.trim()}
        error={confirmError || undefined}
      >
        <div className="space-y-3">
          <p className="text-sm text-foreground whitespace-pre-line rounded-md bg-muted px-3 py-2">{confirmCondition}</p>
          <RadioGroup value={confirmResult ?? ''} disabled={busy} className="flex flex-wrap gap-5" aria-label="고객 확인"
            onValueChange={(v) => { setConfirmResult(v as ConfirmationResult); setConfirmError('') }}>
            {CONFIRMATION_RESULTS.map((r) => (
              <div key={r} className="flex items-center gap-2">
                <RadioGroupItem value={r} id={`win-confirm-result-${r}`} />
                <Label htmlFor={`win-confirm-result-${r}`}>{CONFIRMATION_RESULT_LABEL[r]}</Label>
              </div>
            ))}
          </RadioGroup>
          <div className="space-y-1">
            <Label htmlFor="win-confirm-note">고객에게 확인한 내용</Label>
            <Textarea id="win-confirm-note" rows={4} value={confirmNote} maxLength={CONFIRMATION_NOTE_MAX}
              onChange={(e) => { setConfirmNote(e.target.value); setConfirmError('') }} />
            <p className="text-xs text-muted-foreground text-right">{confirmNote.length}/{CONFIRMATION_NOTE_MAX}</p>
          </div>
        </div>
      </ConfirmDialog>

      <ConfirmDialog
        open={approveOpen}
        onOpenChange={setApproveOpen}
        title="승인"
        description="승인하면 문서 작성 중으로 전환할 수 있고, 목차 설계가 이 수주 전략서를 받습니다"
        confirmLabel="승인"
        onConfirm={approve}
        isLoading={busy}
        disabled={!approvable}
        error={approvalError || undefined}
      >
        <div className="space-y-4">
          {body && <ApprovalSummary body={body} />}
          <div className="space-y-1">
            <Label htmlFor="win-approval-note">메모</Label>
            <Textarea id="win-approval-note" rows={3} value={approvalNote} maxLength={APPROVAL_NOTE_MAX}
              onChange={(e) => { setApprovalNote(e.target.value); setApprovalError('') }} />
            <p className="text-xs text-muted-foreground text-right">{approvalNote.length}/{APPROVAL_NOTE_MAX}</p>
          </div>
        </div>
      </ConfirmDialog>
    </Card>
  )
}
