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
  Textarea,
  toast,
} from '@therecommerce-develop/ds-ui'
import {
  applyReviewFindings,
  declineReviewFinding,
  getProposalReview,
  startProposalReview,
} from '../api/client'
import { docTypeLabel } from '../utils/documentType'
import { ToneBadge } from './StateBadge'
import { Loading } from './LoadState'
import { formatDateTime } from './bidAnalysis'
import { METHOD_LABEL, type EvaluationMethod } from './winStrategy'
import { reviewResult, useAreaReport, type AreaReport } from './bidSteps'
import {
  FINDING_STATUS,
  FINDING_TYPE,
  PROPOSAL_REVIEW_ANCHOR,
  REVIEW_STATUS,
  applyRejectionLabel,
  foldFindings,
  rewriteTargets,
  selectable,
  startBlockerLabel,
  type ApplyRejection,
  type FindingLocation,
  type ReviewFinding,
  type ReviewOverview,
} from './proposalReview'

const POLL_INTERVAL_MS = 10_000
const REVIEW_STATE = 'REVIEW'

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
  findings,
  onClose,
  onApplied,
}: {
  bidRequestId: string
  findings: ReviewFinding[]
  onClose: () => void
  onApplied: () => void
}) {
  const [rejected, setRejected] = useState<ApplyRejection[] | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const targets = useMemo(() => rewriteTargets(findings), [findings])
  const rankOf = (findingId: string) => findings.find((f) => f.findingId === findingId)?.rank

  const apply = async () => {
    setSaving(true)
    setError(null)
    setRejected(null)
    try {
      await applyReviewFindings(
        bidRequestId,
        findings.map((f) => f.findingId),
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
                    <li key={r.findingId}>
                      {rankOf(r.findingId) ?? '-'}번 지적: {applyRejectionLabel(r.reason)}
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
            지적 {findings.length}개를 반영해 아래 절 {targets.length}개를 차례로 다시 씁니다. 다시 쓴 절은 사실 검증을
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
  finding,
  onClose,
  onSaved,
}: {
  bidRequestId: string
  finding: ReviewFinding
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
      const res = await declineReviewFinding(bidRequestId, finding.findingId, reason.trim())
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
          <DialogTitle>{finding.rank}번 지적 받지 않음</DialogTitle>
        </DialogHeader>
        <DialogBody className="space-y-4">
          {error && (
            <Alert variant="destructive">
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          )}
          <p className="whitespace-pre-wrap text-sm">{finding.problem}</p>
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

function FindingRow({
  finding,
  checked,
  onCheck,
  onDecline,
}: {
  finding: ReviewFinding
  checked: boolean
  onCheck: (checked: boolean) => void
  onDecline: () => void
}) {
  const status = FINDING_STATUS[finding.status]
  const open = finding.status === 'OPEN'
  const id = `finding-${finding.findingId}`
  return (
    <li className="space-y-2 px-3 py-3 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        {open && (
          <Checkbox
            id={id}
            checked={checked}
            disabled={!selectable(finding)}
            onCheckedChange={(v) => onCheck(v === true)}
            aria-label={`${finding.rank}번 지적 선택`}
          />
        )}
        <span className="font-medium">{finding.rank}</span>
        <span>{FINDING_TYPE[finding.type] ?? finding.type}</span>
        {finding.critical && <ToneBadge tone="destructive">치명</ToneBadge>}
        <span className="ml-auto flex items-center gap-1">
          {open && finding.stale ? (
            <ToneBadge tone="gray">지남</ToneBadge>
          ) : (
            <ToneBadge tone={status.tone}>{status.label}</ToneBadge>
          )}
        </span>
      </div>
      <ul className="space-y-1">
        {finding.locations.map((loc) => (
          <li key={`${loc.sectionId}-${loc.blockId}`} className="space-y-0.5">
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
        {finding.status === 'DECLINED' && (
          <>
            <dt className="text-muted-foreground">이유</dt>
            <dd className="whitespace-pre-wrap">{finding.declineReason}</dd>
          </>
        )}
      </dl>
      {open && finding.stale && (
        <p className="text-xs text-muted-foreground">리뷰 뒤 이 절 본문이 바뀌었습니다. 다시 리뷰하세요</p>
      )}
      {open && (
        <div>
          <Button variant="outline" size="sm" onClick={onDecline}>
            받지 않음
          </Button>
        </div>
      )}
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
  const [starting, setStarting] = useState(false)
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const [applying, setApplying] = useState(false)
  const [declining, setDeclining] = useState<ReviewFinding | null>(null)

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

  // 다시 부른 목록에서 더 고를 수 없는 지적은 선택에서 뺀다
  useEffect(() => {
    if (!overview) return
    setSelected((prev) => {
      const allowed = new Set(overview.findings.filter(selectable).map((f) => f.findingId))
      const next = new Set([...prev].filter((id) => allowed.has(id)))
      return next.size === prev.size ? prev : next
    })
  }, [overview])

  const selectedFindings = useMemo(
    () => (overview?.findings ?? []).filter((f) => selected.has(f.findingId)),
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
    } catch (e) {
      const data = (e as { response?: { data?: { reason?: string; message?: string } } }).response?.data
      toast.error(startBlockerLabel(data?.reason) ?? errorMessage(e, '전체 리뷰를 시작하지 못했습니다'))
      load(true)
    } finally {
      setStarting(false)
    }
  }

  const toggle = (findingId: string, checked: boolean) => {
    setSelected((prev) => {
      const next = new Set(prev)
      if (checked) next.add(findingId)
      else next.delete(findingId)
      return next
    })
  }

  const applied = () => {
    setApplying(false)
    setSelected(new Set())
    toast.success('반영했습니다. 절을 차례로 다시 씁니다')
    load(true)
    onChanged()
  }

  const declined = (next: ReviewOverview) => {
    setOverview(next)
    setDeclining(null)
    toast.success('저장했습니다')
    onChanged()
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
    const { review, summary, findings } = overview
    const folded = foldFindings(findings, showHandled)
    const handled = folded.applied + folded.declined
    const blocker = overview.startable ? null : startBlockerLabel(overview.notStartableReason)
    const method = review?.evaluationMethod
    return (
      <div className="space-y-4">
        <section className="flex flex-wrap items-center gap-x-4 gap-y-2 text-sm">
          {review ? (
            <>
              <ToneBadge tone={REVIEW_STATUS[review.status].tone}>{REVIEW_STATUS[review.status].label}</ToneBadge>
              <span>
                시작 {review.startedBy?.name ?? '-'} {formatDateTime(review.startedAt)}
              </span>
              {review.finishedAt && <span>끝 {formatDateTime(review.finishedAt)}</span>}
              {method && <span>평가 방식 {METHOD_LABEL[method as EvaluationMethod] ?? method}</span>}
            </>
          ) : (
            <span className="text-muted-foreground">전체 리뷰를 하지 않았습니다</span>
          )}
          <span className="ml-auto flex items-center gap-2">
            {blocker && <span className="text-xs text-muted-foreground">{blocker}</span>}
            <Button size="sm" disabled={starting || !overview.startable} onClick={start}>
              전체 리뷰 시작
            </Button>
          </span>
        </section>
        {review?.status === 'FAILED' && review.failureReason && (
          <Alert variant="destructive">
            <AlertDescription>{review.failureReason}</AlertDescription>
          </Alert>
        )}

        {review?.status === 'DONE' && (
          <>
            <ul className="flex flex-wrap gap-x-4 gap-y-1 text-sm">
              <li>
                치명 <span className="font-medium">{summary.critical}</span>
              </li>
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
            </ul>
            {findings.length === 0 ? (
              <p className="text-sm text-muted-foreground">리뷰 지적이 없습니다</p>
            ) : (
              <>
                {handled > 0 && (
                  <FindingFoldNotice
                    shown={folded.rows.length}
                    total={findings.length}
                    applied={folded.applied}
                    declined={folded.declined}
                    showHandled={showHandled}
                    onToggle={() => setShowHandled((v) => !v)}
                  />
                )}
                <ul hidden={folded.rows.length === 0} className="divide-y divide-border rounded border border-border">
                  {folded.rows.map((f) => (
                    <FindingRow
                      key={f.findingId}
                      finding={f}
                      checked={selected.has(f.findingId)}
                      onCheck={(checked) => toggle(f.findingId, checked)}
                      onDecline={() => setDeclining(f)}
                    />
                  ))}
                </ul>
                <div className="flex items-center justify-end gap-3 text-sm">
                  <span>선택한 지적 {selected.size}</span>
                  <Button size="sm" disabled={selected.size === 0} onClick={() => setApplying(true)}>
                    선택한 지적 반영
                  </Button>
                </div>
              </>
            )}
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
        {applying && selectedFindings.length > 0 && (
          <ApplyDialog
            bidRequestId={bidRequestId}
            findings={selectedFindings}
            onClose={() => setApplying(false)}
            onApplied={applied}
          />
        )}
        {declining && (
          <DeclineDialog
            bidRequestId={bidRequestId}
            finding={declining}
            onClose={() => setDeclining(null)}
            onSaved={declined}
          />
        )}
      </CardContent>
    </Card>
  )
}
