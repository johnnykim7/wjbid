import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  Alert,
  AlertDescription,
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  Checkbox,
  Dialog,
  DialogBody,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  FieldError,
  Label,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  Textarea,
  toast,
} from '@therecommerce-develop/ds-ui'
import {
  applyReviewIssues,
  declineReviewIssue,
  getProposalReview,
  resumeProposalReview,
  startProposalReview,
} from '../api/client'
import { docTypeLabel } from '../utils/documentType'
import { ToneBadge } from './StateBadge'
import { Loading } from './LoadState'
import { formatDateTime } from './bidAnalysis'
import { METHOD_LABEL, type EvaluationMethod } from './winStrategy'
import { reviewResult, useAreaReport, type AreaReport } from './bidSteps'
import {
  ARBITER_CRITERIA,
  FINDING_STATUS,
  FINDING_TYPE,
  FOUND_BY,
  JUDGES,
  JUDGE_VERDICT,
  PROPOSAL_REVIEW_ANCHOR,
  REVIEWER_LABEL,
  REVIEW_STATUS,
  ROUND_LABELS,
  RUN_STATUS,
  STAGE_NAMES,
  STAGE_TONE,
  VERDICT,
  applyRejectionLabel,
  currentRun,
  doneRunCount,
  foldIssues,
  foldNotValid,
  formatServerTime,
  judgeView,
  judgmentOf,
  resumeBlockerLabel,
  reviewFailureText,
  rewriteTargets,
  runDuration,
  runFailureText,
  runLabel,
  selectable,
  stageOfRun,
  stageStatuses,
  startBlockerLabel,
  type ApplyRejection,
  type FindingLocation,
  type Judgment,
  type ReviewFinding,
  type ReviewIssue,
  type ReviewOverview,
  type ReviewRound,
} from './proposalReview'

const POLL_INTERVAL_MS = 10_000
const REVIEW_STATE = 'REVIEW'
const DEBATE_ROUND = 2
const REJUDGE_ROUND = 3

function errorMessage(error: unknown, fallback: string): string {
  const response = (error as { response?: { data?: { message?: string } } }).response
  return response?.data?.message ?? fallback
}

function sectionName(loc: { documentType: string | null; sectionLabel: string | null; sectionTitle: string | null }) {
  const doc = loc.documentType ? docTypeLabel(loc.documentType) : ''
  const section = [loc.sectionLabel, loc.sectionTitle].filter(Boolean).join(' ')
  return [doc, section].filter(Boolean).join(' / ')
}

function LocationLink({ loc }: { loc: FindingLocation }) {
  const name = sectionName(loc)
  if (!loc.documentId) return <span>{name}</span>
  return (
    <Link to={`/documents/${loc.documentId}/sections?section=${loc.sectionId}`} className="hover:underline">
      {name}
    </Link>
  )
}

function ApplyDialog({
  bidRequestId,
  issues,
  onClose,
  onApplied,
}: {
  bidRequestId: string
  issues: ReviewIssue[]
  onClose: () => void
  onApplied: () => void
}) {
  const [rejected, setRejected] = useState<ApplyRejection[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const targets = useMemo(() => rewriteTargets(issues), [issues])
  const rankOf = (issueId: string) => issues.find((i) => i.issueId === issueId)?.rank

  const apply = async () => {
    setSaving(true)
    setError(null)
    setRejected(null)
    try {
      await applyReviewIssues(
        bidRequestId,
        issues.map((i) => i.issueId),
      )
      onApplied()
    } catch (e) {
      const data = (e as { response?: { data?: { rejected?: ApplyRejection[] } } }).response?.data
      if (data?.rejected?.length) {
        setRejected(data.rejected)
      } else {
        setError(errorMessage(e, '지적을 반영하지 못했습니다'))
      }
      setSaving(false)
    }
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-w-2xl">
        <DialogHeader>
          <DialogTitle>선택한 지적 반영</DialogTitle>
        </DialogHeader>
        <DialogBody className="space-y-4">
          {rejected && (
            <Alert variant="destructive">
              <AlertDescription>
                <p>반영하지 않았습니다. 아래 지적을 빼고 다시 선택하세요</p>
                <ul className="mt-1 list-disc pl-5">
                  {rejected.map((r) => (
                    <li key={r.issueId}>
                      {rankOf(r.issueId) ?? '-'}번 지적: {applyRejectionLabel(r.reason)}
                    </li>
                  ))}
                </ul>
              </AlertDescription>
            </Alert>
          )}
          {error && (
            <Alert variant="destructive">
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          )}
          <p className="text-sm">
            지적 {issues.length}개를 반영해 아래 절 {targets.length}개를 순서대로 다시 씁니다. 다시 쓴 절은 사실 검증을
            다시 거칩니다.
          </p>
          <ul className="divide-y divide-border rounded border border-border text-sm">
            {targets.map((t) => (
              <li key={t.sectionId} className="px-3 py-2">
                {sectionName(t)}
              </li>
            ))}
          </ul>
        </DialogBody>
        <DialogFooter>
          <Button variant="outline" disabled={saving} onClick={onClose}>
            취소
          </Button>
          <Button disabled={saving || rejected !== null} onClick={apply}>
            반영
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

function DeclineDialog({
  bidRequestId,
  issue,
  onClose,
  onSaved,
}: {
  bidRequestId: string
  issue: ReviewIssue
  onClose: () => void
  onSaved: (overview: ReviewOverview) => void
}) {
  const [reason, setReason] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  const save = async () => {
    setSaving(true)
    setError(null)
    try {
      const res = await declineReviewIssue(bidRequestId, issue.issueId, reason.trim())
      onSaved(res.data)
    } catch (e) {
      setError(errorMessage(e, '받지 않음을 저장하지 못했습니다'))
      setSaving(false)
    }
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-w-xl">
        <DialogHeader>
          <DialogTitle>{issue.rank}번 지적 받지 않음</DialogTitle>
        </DialogHeader>
        <DialogBody className="space-y-4">
          {error && (
            <Alert variant="destructive">
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          )}
          <p className="whitespace-pre-wrap text-sm">{issue.findings[0]?.problem}</p>
          <div className="space-y-1">
            <Label htmlFor="decline-reason">이유</Label>
            <Textarea id="decline-reason" value={reason} rows={3} onChange={(e) => setReason(e.target.value)} />
            {!reason.trim() && <FieldError>이유를 적어야 저장할 수 있습니다</FieldError>}
          </div>
        </DialogBody>
        <DialogFooter>
          <Button variant="outline" disabled={saving} onClick={onClose}>
            취소
          </Button>
          <Button disabled={saving || !reason.trim()} onClick={save}>
            저장
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

function Progress({ review, showRuns, onToggleRuns }: { review: ReviewRound; showRuns: boolean; onToggleRuns: () => void }) {
  const stages = stageStatuses(review)
  const running = currentRun(review)
  const [now, setNow] = useState(() => Date.now())
  // 실행 중인 실행의 경과 시간은 목록을 다시 부르는 주기에 맞춰 갱신한다
  useEffect(() => {
    if (!running) return
    const timer = window.setInterval(() => setNow(Date.now()), POLL_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [running])
  return (
    <section className="space-y-2">
      <ol className="flex flex-wrap items-center gap-1.5">
        {STAGE_NAMES.map((name, i) => (
          <li key={name} className="flex items-center gap-1.5">
            {i > 0 && <span aria-hidden className="h-px w-3.5 bg-border" />}
            <span className="inline-flex items-center gap-1.5 rounded-full border border-border py-0.5 pl-1 pr-1.5 text-sm">
              <span className="inline-flex h-5 w-5 items-center justify-center rounded-full bg-muted text-[11px] font-bold">
                {i + 1}
              </span>
              {name}
              <ToneBadge tone={STAGE_TONE[stages[i]]} size="xs">
                {stages[i]}
              </ToneBadge>
            </span>
          </li>
        ))}
      </ol>
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2 text-sm">
        {running && (
          <span>
            {runLabel(running)} 실행 중, {formatServerTime(running.startedAt)} 시작
          </span>
        )}
        {review.runs.length > 0 && (
          <Button size="sm" variant="outline" onClick={onToggleRuns}>
            {showRuns ? '실행 기록 접기' : `실행 기록 ${review.runs.length}개 보기`}
          </Button>
        )}
      </div>
      {showRuns && (
        <div className="overflow-x-auto">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>순서</TableHead>
                <TableHead>단계</TableHead>
                <TableHead>실행</TableHead>
                <TableHead>상태</TableHead>
                <TableHead>시작</TableHead>
                <TableHead>걸린 시간</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {review.runs.map((r) => (
                <TableRow key={r.seqNo}>
                  <TableCell>{r.seqNo}</TableCell>
                  <TableCell>{STAGE_NAMES[stageOfRun(r)]}</TableCell>
                  <TableCell>{runLabel(r)}</TableCell>
                  <TableCell>
                    <span className="flex flex-wrap items-center gap-1">
                      <ToneBadge tone={RUN_STATUS[r.status].tone}>{RUN_STATUS[r.status].label}</ToneBadge>
                      {r.status === 'FAILED' && <span className="text-xs text-destructive">{runFailureText(r)}</span>}
                    </span>
                  </TableCell>
                  <TableCell>{formatServerTime(r.startedAt)}</TableCell>
                  <TableCell>{runDuration(r, now)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      )}
    </section>
  )
}

function Summary({ overview }: { overview: ReviewOverview }) {
  const { summary, issues, review } = overview
  const tail = (
    <>
      <li>
        처리 전 <span className="font-medium">{summary.open}</span>
      </li>
      <li>
        반영 <span className="font-medium">{summary.applied}</span>
      </li>
      <li>
        받지 않음 <span className="font-medium">{summary.declined}</span>
      </li>
      <li>
        지남 <span className="font-medium">{summary.stale}</span>
      </li>
    </>
  )
  if (review?.legacy) {
    return (
      <ul className="flex flex-wrap gap-x-4 gap-y-1 text-sm">
        <li>
          치명 <span className="font-medium">{summary.critical}</span>
        </li>
        {tail}
      </ul>
    )
  }
  const criticalOf = (verdict: 'VALID' | 'NEEDS_DECISION') =>
    issues.filter((i) => i.verdict === verdict && i.critical).length
  return (
    <ul className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
      <li>
        문제 맞음 <span className="font-medium">{summary.valid}</span>{' '}
        <span className="text-muted-foreground">(치명 {criticalOf('VALID')})</span>
      </li>
      <li>
        판단 필요 <span className="font-medium">{summary.needsDecision}</span>{' '}
        <span className="text-muted-foreground">(치명 {criticalOf('NEEDS_DECISION')})</span>
      </li>
      <li>
        문제 아님 <span className="font-medium">{summary.notValid}</span>
      </li>
      <li aria-hidden className="h-3.5 w-px bg-border" />
      {tail}
    </ul>
  )
}

function FindingBody({ finding, titled }: { finding: ReviewFinding; titled: boolean }) {
  return (
    <div className={titled ? 'space-y-1 border-l-2 border-border pl-3' : 'space-y-1'}>
      {titled && (
        <div className="flex flex-wrap items-center gap-2 font-medium text-muted-foreground">
          <span>{REVIEWER_LABEL[finding.reviewer]} 지적</span>
          <span className="font-normal">{FINDING_TYPE[finding.type] ?? finding.type}</span>
          {finding.critical && <ToneBadge tone="destructive">치명</ToneBadge>}
          {finding.selected && <ToneBadge tone="info">고칠 것으로 선택됨</ToneBadge>}
        </div>
      )}
      <ul className="space-y-1">
        {/* 한 블록에서 인용을 둘 이상 뽑은 지적이 있어 자리만으로는 줄이 갈리지 않는다 */}
        {finding.locations.map((loc, k) => (
          <li key={`${loc.sectionId}-${loc.blockId}-${k}`} className="space-y-0.5">
            <LocationLink loc={loc} />
            <p className="whitespace-pre-wrap rounded bg-muted px-2 py-1 text-xs">{loc.quote}</p>
          </li>
        ))}
      </ul>
      <dl className="grid grid-cols-[6rem_1fr] gap-x-3 gap-y-1">
        <dt className="text-muted-foreground">문제</dt>
        <dd className="whitespace-pre-wrap">{finding.problem}</dd>
        <dt className="text-muted-foreground">고칠 방향</dt>
        <dd className="whitespace-pre-wrap">{finding.fixDirection}</dd>
        {finding.basis && (
          <>
            <dt className="text-muted-foreground">근거</dt>
            <dd className="whitespace-pre-wrap">{finding.basis}</dd>
          </>
        )}
      </dl>
    </div>
  )
}

function JudgmentCell({ judgment, roundNo }: { judgment: Judgment | undefined; roundNo: number }) {
  if (!judgment) return <span className="text-muted-foreground">판정 없음</span>
  if (roundNo === DEBATE_ROUND) {
    return (
      <div className="space-y-1">
        <ToneBadge tone={judgment.willChange ? 'info' : 'gray'}>{judgment.willChange ? '판정 바꿈' : '판정 유지'}</ToneBadge>
        {judgment.reason && <p className="whitespace-pre-wrap">{judgment.reason}</p>}
      </div>
    )
  }
  const verdict = judgment.verdict ? JUDGE_VERDICT[judgment.verdict] : null
  return (
    <div className="space-y-1">
      <span className="flex flex-wrap items-center gap-1">
        {verdict ? <ToneBadge tone={verdict.tone}>{verdict.label}</ToneBadge> : <span className="text-muted-foreground">판정 없음</span>}
        {roundNo === REJUDGE_ROUND && judgment.changed && <ToneBadge tone="info">변경</ToneBadge>}
      </span>
      {judgment.reason && <p className="whitespace-pre-wrap">{judgment.reason}</p>}
      {judgment.quotes
        .filter((q) => q.quote)
        .map((q, k) => (
          <p key={k} className="text-xs text-muted-foreground">
            근거 인용 "{q.quote}"
          </p>
        ))}
    </div>
  )
}

function JudgeDetail({ issue }: { issue: ReviewIssue }) {
  const view = judgeView(issue)
  const arbiter = issue.verdictSource === 'ARBITER' && issue.verdict ? VERDICT[issue.verdict] : null
  return (
    <div className="space-y-2 rounded border border-border bg-muted/30 p-3">
      {view.rounds.length > 0 && (
        <div className="overflow-x-auto">
          <Table className="table-fixed">
            <colgroup>
              <col className="w-32" />
              {view.rounds.map((r) => (
                <col key={r} />
              ))}
            </colgroup>
            <TableHeader>
              <TableRow>
                <TableHead>심사위원</TableHead>
                {view.rounds.map((r) => (
                  <TableHead key={r}>{ROUND_LABELS[r - 1]}</TableHead>
                ))}
              </TableRow>
            </TableHeader>
            <TableBody>
              {JUDGES.map(({ judge, name, model }) => (
                <TableRow key={judge}>
                  <TableCell className="align-top">
                    {name}
                    <div className="text-xs text-muted-foreground">{model}</div>
                  </TableCell>
                  {view.rounds.map((r) => (
                    <TableCell key={r} className="align-top">
                      <JudgmentCell judgment={judgmentOf(issue, judge, r)} roundNo={r} />
                    </TableCell>
                  ))}
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </div>
      )}
      {view.notes.map((n) => (
        <p key={n} className="rounded bg-muted px-3 py-2">
          {n}
        </p>
      ))}
      {arbiter && (
        <div className="space-y-1">
          <p className="flex items-center gap-2 font-medium">
            판정관 판정 <ToneBadge tone={arbiter.tone}>{arbiter.label}</ToneBadge>
          </p>
          {issue.arbiterReason && <p className="whitespace-pre-wrap">{issue.arbiterReason}</p>}
          <ol className="list-decimal space-y-0.5 pl-5">
            {issue.criteria.map((c) => (
              <li key={c.no}>
                {ARBITER_CRITERIA[c.no - 1] ?? c.no}{' '}
                {c.passed === null ? (
                  <span className="text-muted-foreground">판정 없음</span>
                ) : (
                  <span className={c.passed ? 'font-medium text-success' : 'font-medium text-destructive'}>
                    {c.passed ? '충족' : '미충족'}
                  </span>
                )}
                {c.note && <span className="text-muted-foreground"> ({c.note})</span>}
              </li>
            ))}
          </ol>
        </div>
      )}
    </div>
  )
}

function IssueRow({
  issue,
  legacy,
  checked,
  opened,
  onCheck,
  onToggleDetail,
  onDecline,
}: {
  issue: ReviewIssue
  legacy: boolean
  checked: boolean
  opened: boolean
  onCheck: (checked: boolean) => void
  onToggleDetail: () => void
  onDecline: () => void
}) {
  const status = FINDING_STATUS[issue.status]
  const open = issue.status === 'OPEN'
  const verdict = !legacy && issue.verdict ? VERDICT[issue.verdict] : null
  const titled = issue.findings.length > 1
  return (
    <li className="space-y-2 px-3 py-3 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        {open && (
          <Checkbox
            id={`issue-${issue.issueId}`}
            checked={checked}
            disabled={!selectable(issue)}
            onCheckedChange={(v) => onCheck(v === true)}
            aria-label={`${issue.rank}번 지적 선택`}
          />
        )}
        <span className="font-medium">{issue.rank}</span>
        {verdict && <ToneBadge tone={verdict.tone}>{verdict.label}</ToneBadge>}
        <span>{FINDING_TYPE[issue.type] ?? issue.type}</span>
        {issue.critical && <ToneBadge tone="destructive">치명</ToneBadge>}
        {!legacy && issue.foundBy && (
          <span className="text-muted-foreground">
            찾은 쪽 <span className="font-medium text-foreground">{FOUND_BY[issue.foundBy]}</span>
          </span>
        )}
        <span className="ml-auto flex items-center gap-1">
          {legacy ? (
            open && issue.stale ? (
              <ToneBadge tone="gray">지남</ToneBadge>
            ) : (
              <ToneBadge tone={status.tone}>{status.label}</ToneBadge>
            )
          ) : (
            <>
              {issue.stale && <ToneBadge tone="gray">지남</ToneBadge>}
              <ToneBadge tone={status.tone}>{status.label}</ToneBadge>
            </>
          )}
        </span>
      </div>
      {verdict && issue.verdict === 'NEEDS_DECISION' && (
        <p className="text-warning">문제인지 관리자 확인이 필요합니다</p>
      )}
      {issue.findings.map((f) => (
        <FindingBody key={f.findingId} finding={f} titled={titled} />
      ))}
      {issue.status === 'DECLINED' && (
        <dl className="grid grid-cols-[6rem_1fr] gap-x-3 gap-y-1">
          <dt className="text-muted-foreground">이유</dt>
          <dd className="whitespace-pre-wrap">{issue.declineReason}</dd>
        </dl>
      )}
      {open && issue.stale && (
        <p className="text-xs text-muted-foreground">리뷰 뒤 이 절 본문이 바뀌었습니다. 다시 리뷰하세요</p>
      )}
      {(!legacy || open) && (
        <div className="flex flex-wrap gap-2">
          {!legacy && (
            <Button variant="outline" size="sm" onClick={onToggleDetail}>
              {opened ? '심사 내용 접기' : '심사 내용 보기'}
            </Button>
          )}
          {open && (
            <Button variant="outline" size="sm" onClick={onDecline}>
              받지 않음
            </Button>
          )}
        </div>
      )}
      {!legacy && opened && <JudgeDetail issue={issue} />}
    </li>
  )
}

function FindingFoldNotice({
  shown,
  total,
  applied,
  declined,
  showHandled,
  onToggle,
}: {
  shown: number
  total: number
  applied: number
  declined: number
  showHandled: boolean
  onToggle: () => void
}) {
  const handled = applied + declined
  const text = showHandled
    ? `지적 ${total}건을 모두 보이고 있습니다`
    : `${shown === 0 ? '처리 전 지적이 없습니다' : `처리 전 지적 ${shown}건을 보이고 있습니다`}. 처리한 지적 ${handled}건(반영 ${applied}, 받지 않음 ${declined})은 접어 두었습니다`
  return (
    <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
      <span>{text}</span>
      <Button size="sm" variant="outline" onClick={onToggle}>
        {showHandled ? '처리 전 지적만 보기' : `처리한 지적 ${handled}건도 보기`}
      </Button>
    </div>
  )
}

export default function ProposalReviewPanel({
  bidRequestId,
  bidState,
  onChanged,
  onReport,
}: {
  bidRequestId: string
  bidState: string
  onChanged: () => void
  /** 리뷰 결과와 영역이 보이는지를 상세 화면의 단계 표시에 알린다 (CR-211) */
  onReport?: (report: AreaReport) => void
}) {
  const [overview, setOverview] = useState<ReviewOverview | null>(null)
  const [loadError, setLoadError] = useState(false)
  // CR-211 탭 안 줄이기: 처리한 지적은 처음에 접는다
  const [showHandled, setShowHandled] = useState(false)
  // CR-212: 문제 아님은 목록 끝에 접는다
  const [showNotValid, setShowNotValid] = useState(false)
  const [showRuns, setShowRuns] = useState(false)
  const [openedDetails, setOpenedDetails] = useState<Set<string>>(new Set())
  const [starting, setStarting] = useState(false)
  const [resuming, setResuming] = useState(false)
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const [applying, setApplying] = useState(false)
  const [declining, setDeclining] = useState<ReviewIssue | null>(null)

  const load = useCallback(
    (quiet = false) => {
      if (!quiet) setLoadError(false)
      getProposalReview(bidRequestId)
        .then((res) => {
          setOverview(res.data)
          setLoadError(false)
        })
        .catch(() => {
          if (!quiet) setLoadError(true)
        })
    },
    [bidRequestId],
  )

  useEffect(() => load(), [load])

  const running = overview?.review?.status === 'RUNNING'
  useEffect(() => {
    if (!running) return
    const timer = window.setInterval(() => load(true), POLL_INTERVAL_MS)
    return () => window.clearInterval(timer)
  }, [running, load])

  // 다시 부른 목록에서 더 선택할 수 없는 지적은 선택에서 뺀다
  useEffect(() => {
    if (!overview) return
    setSelected((prev) => {
      const allowed = new Set(overview.issues.filter(selectable).map((i) => i.issueId))
      const next = new Set([...prev].filter((id) => allowed.has(id)))
      return next.size === prev.size ? prev : next
    })
  }, [overview])

  const selectedIssues = useMemo(
    () => (overview?.issues ?? []).filter((i) => selected.has(i.issueId)),
    [overview, selected],
  )

  // 영역이 보이는지는 아래 return null 조건과 같은 판단이다
  useAreaReport(
    onReport,
    loadError
      ? { shown: bidState === REVIEW_STATE, result: null }
      : overview
        ? { shown: bidState === REVIEW_STATE || overview.review !== null, result: reviewResult(overview) }
        : undefined,
  )

  if (bidState !== REVIEW_STATE && !overview?.review) return null

  const start = async () => {
    setStarting(true)
    try {
      const res = await startProposalReview(bidRequestId)
      setOverview(res.data)
      setSelected(new Set())
      setOpenedDetails(new Set())
    } catch (e) {
      const data = (e as { response?: { data?: { reason?: string; message?: string } } }).response?.data
      toast.error(startBlockerLabel(data?.reason) ?? errorMessage(e, '전체 리뷰를 시작하지 못했습니다'))
      load(true)
    } finally {
      setStarting(false)
    }
  }

  // 완료된 실행은 그대로 두고 실패한 실행부터 다시 부른다(CR-220). 응답이 리뷰 중이라 다시 부르기가 이어진다
  const resume = async () => {
    setResuming(true)
    try {
      const res = await resumeProposalReview(bidRequestId)
      setOverview(res.data)
    } catch (e) {
      const response = (e as { response?: { status?: number; data?: { reason?: string } } }).response
      const reason = response?.status === 409 ? resumeBlockerLabel(response.data?.reason) : null
      toast.error(reason ?? '이어 하기를 요청하지 못했습니다')
      load(true)
    } finally {
      setResuming(false)
    }
  }

  const toggleIn = (setter: typeof setSelected) => (id: string, on: boolean) => {
    setter((prev) => {
      const next = new Set(prev)
      if (on) next.add(id)
      else next.delete(id)
      return next
    })
  }
  const toggleSelected = toggleIn(setSelected)
  const toggleDetail = toggleIn(setOpenedDetails)

  const applied = () => {
    setApplying(false)
    setSelected(new Set())
    toast.success('반영했습니다. 절을 순서대로 다시 씁니다')
    load(true)
    onChanged()
  }

  const declined = (next: ReviewOverview) => {
    setOverview(next)
    setDeclining(null)
    toast.success('저장했습니다')
    onChanged()
  }

  const rowsOf = (issues: ReviewIssue[], legacy: boolean) => (
    <ul className="divide-y divide-border rounded border border-border">
      {issues.map((i) => (
        <IssueRow
          key={i.issueId}
          issue={i}
          legacy={legacy}
          checked={selected.has(i.issueId)}
          opened={openedDetails.has(i.issueId)}
          onCheck={(on) => toggleSelected(i.issueId, on)}
          onToggleDetail={() => toggleDetail(i.issueId, !openedDetails.has(i.issueId))}
          onDecline={() => setDeclining(i)}
        />
      ))}
    </ul>
  )

  const list = (o: ReviewOverview) => {
    const legacy = o.review?.legacy ?? false
    const { main, notValid, notValidCount } = foldNotValid(o.issues, showNotValid)
    const folded = foldIssues(main, showHandled)
    const handled = folded.applied + folded.declined
    if (o.issues.length === 0) return <p className="text-sm text-muted-foreground">리뷰 지적이 없습니다</p>
    return (
      <>
        {handled > 0 && (
          <FindingFoldNotice
            shown={folded.rows.length}
            total={main.length}
            applied={folded.applied}
            declined={folded.declined}
            showHandled={showHandled}
            onToggle={() => setShowHandled((v) => !v)}
          />
        )}
        {folded.rows.length > 0 && rowsOf(folded.rows, legacy)}
        {notValidCount > 0 && (
          <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
            <Button size="sm" variant="outline" onClick={() => setShowNotValid((v) => !v)}>
              {showNotValid ? '문제 아님 접기' : `문제 아님 ${notValidCount}건 펼치기`}
            </Button>
            <span>심사에서 문제가 아니라고 판정한 지적입니다</span>
          </div>
        )}
        {notValid.length > 0 && rowsOf(notValid, legacy)}
        <div className="flex items-center justify-end gap-3 text-sm">
          <span>선택한 지적 {selected.size}</span>
          <Button size="sm" disabled={selected.size === 0} onClick={() => setApplying(true)}>
            선택한 지적 반영
          </Button>
        </div>
      </>
    )
  }

  const body = () => {
    if (loadError) {
      return (
        <Alert variant="destructive">
          <AlertDescription>전체 리뷰를 불러오지 못했습니다</AlertDescription>
        </Alert>
      )
    }
    if (!overview) return <Loading className="h-24" />
    const { review } = overview
    const blocker = overview.startable ? null : startBlockerLabel(overview.notStartableReason)
    const method = review?.evaluationMethod
    const failure = review ? reviewFailureText(review) : null
    const failed = review?.status === 'FAILED'
    const resumeNote = !failed
      ? null
      : overview.resumable
        ? `완료된 실행 ${doneRunCount(review)}개는 그대로 두고 실패한 실행부터 다시 부릅니다`
        : resumeBlockerLabel(overview.notResumableReason)
    return (
      <div className="space-y-4">
        <section className="flex flex-wrap items-center gap-x-4 gap-y-2 text-sm">
          {review ? (
            <>
              <ToneBadge tone={REVIEW_STATUS[review.status].tone}>{REVIEW_STATUS[review.status].label}</ToneBadge>
              <span>
                시작 {review.startedBy?.name ?? '-'} {formatDateTime(review.startedAt)}
              </span>
              {review.resumedAt && (
                <span>
                  이어 하기 {review.resumedBy?.name ?? '-'} {formatDateTime(review.resumedAt)}
                </span>
              )}
              {review.finishedAt && <span>종료 {formatDateTime(review.finishedAt)}</span>}
              {method && <span>평가 방식 {METHOD_LABEL[method as EvaluationMethod] ?? method}</span>}
            </>
          ) : (
            <span className="text-muted-foreground">전체 리뷰를 하지 않았습니다</span>
          )}
          <span className="ml-auto flex items-center gap-2">
            {blocker && <span className="text-xs text-muted-foreground">{blocker}</span>}
            <Button size="sm" disabled={starting || resuming || !overview.startable} onClick={start}>
              전체 리뷰 시작
            </Button>
            {failed && (
              <Button size="sm" variant="outline" disabled={starting || resuming || !overview.resumable} onClick={resume}>
                실패한 단계부터 이어 하기
              </Button>
            )}
          </span>
        </section>
        {(failure || resumeNote) && (
          <Alert variant="destructive">
            <AlertDescription>
              {failure && <p>{failure}</p>}
              {resumeNote && <p>{resumeNote}</p>}
            </AlertDescription>
          </Alert>
        )}
        {review && !review.legacy && (
          <Progress review={review} showRuns={showRuns} onToggleRuns={() => setShowRuns((v) => !v)} />
        )}
        {review?.status === 'RUNNING' && !review.legacy && (
          <p className="text-sm text-muted-foreground">리뷰가 완료되면 판정한 지적이 보입니다</p>
        )}
        {review?.status === 'DONE' && (
          <>
            <Summary overview={overview} />
            {list(overview)}
          </>
        )}
      </div>
    )
  }

  return (
    <Card id={PROPOSAL_REVIEW_ANCHOR}>
      <CardHeader>
        <CardTitle>전체 리뷰</CardTitle>
      </CardHeader>
      <CardContent>
        {body()}
        {applying && selectedIssues.length > 0 && (
          <ApplyDialog
            bidRequestId={bidRequestId}
            issues={selectedIssues}
            onClose={() => setApplying(false)}
            onApplied={applied}
          />
        )}
        {declining && (
          <DeclineDialog
            bidRequestId={bidRequestId}
            issue={declining}
            onClose={() => setDeclining(null)}
            onSaved={declined}
          />
        )}
      </CardContent>
    </Card>
  )
}
