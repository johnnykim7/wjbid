import { useEffect, useMemo, useRef, useState } from 'react'
import { useParams, useNavigate, useSearchParams, Link } from 'react-router-dom'
import { FileText, Paperclip, PencilLine, RotateCw } from 'lucide-react'
import {
  Alert,
  AlertDescription,
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  ConfirmDialog,
  Dialog,
  DialogBody,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  FieldError,
  InfoGrid,
  Label,
  PageHeader,
  RadioGroup,
  RadioGroupItem,
  Spinner,
  StatusFlow,
  Tabs,
  TabsList,
  TabsTrigger,
  Textarea,
  toast,
} from '@therecommerce-develop/ds-ui'
import {
  getAdminBidRequestDetail,
  getBidDocumentsByBidRequest,
  getClientDocuments,
  transitionBidRequest,
  regenerateBidDocument,
} from '../api/client'
import StateBadge from '../components/StateBadge'
import { Loading } from '../components/LoadState'
import { docTypeLabel } from '../utils/documentType'
import { isNoticeNotReady, NOTICE_NOT_READY_MESSAGE } from '../utils/noticeReady'
import DocumentReadingPanel from '../components/DocumentReadingPanel'
import BidAnalysisPanel from '../components/BidAnalysisPanel'
import WinStrategyPanel from '../components/WinStrategyPanel'
import ProposalPlanningPanel from '../components/ProposalPlanningPanel'
import SubmissionCheckPanel from '../components/SubmissionCheckPanel'
import ProposalReviewPanel from '../components/ProposalReviewPanel'
import { PROPOSAL_REVIEW_ANCHOR } from '../components/proposalReview'
import {
  NOT_STARTED_TEXT,
  STEP_KEYS,
  STEP_TITLE,
  TAB_KEYS,
  initialTab,
  stepViews,
  tabTitle,
  type AreaReport,
  type AreaReports,
  type StepKey,
  type TabKey,
} from '../components/bidSteps'

// 분석 단계에 들어가기 전에는 상세 화면이 그리지 않는 영역 (CR-170)
const AFTER_ANALYSIS_START: readonly StepKey[] = ['analysis', 'strategy', 'planning']

// 한 장 보기에서 전체 리뷰로 내려갈 때 고정한 머리 아래로 띄우는 간격. 본문 영역 사이 간격(gap-4)과 같다
const SECTION_GAP_PX = 16

const NEXT_STATES: Record<string, string[]> = {
  CREATED: ['DOCS_PENDING', 'CLOSED'],
  DOCS_PENDING: ['DOCS_RECEIVED', 'CLOSED'],
  DOCS_RECEIVED: ['ANALYZING', 'DOCS_PENDING', 'CLOSED'],
  ANALYZING: ['GENERATING', 'CLOSED'],
  GENERATING: ['REVIEW'],
  REVIEW: ['CONFIRMED', 'GENERATING'],
  CONFIRMED: ['SUBMITTED', 'REVIEW'],
  SUBMITTED: ['AWARDED', 'NOT_AWARDED'],
}

const DECISION_REQUIRED_MESSAGE = 'Bid/No-Bid 결정을 Go 나 조건부 Go 로 정해야 문서 작성으로 넘어갑니다'
const STRATEGY_REQUIRED_MESSAGE = '수주 전략을 승인해야 문서 작성으로 넘어갑니다'

const DOC_STATUS_LABELS: Record<string, string> = {
  DRAFT: '초안',
  LOCKED: '잠김',
  ARCHIVED: '보관',
}

// ServiceLevel 이름(T3-1)
const SERVICE_LEVEL_LABELS: Record<string, string> = {
  MONITORING: '모니터링',
  ANALYSIS: '분석',
  AI_PROPOSAL: 'AI 제안서',
  FULL_PACKAGE: '풀패키지',
}

// GET /admin/bid-requests/{id} 는 공고와 회원을 펼친 칸으로 준다(T3-2, BL-003)
interface BidRequest {
  id: string
  state: string
  opportunityTitle?: string
  solicitationNumber?: string
  agencyName?: string
  memberEmail?: string
  memberCompanyName?: string
  noticeId?: string
  serviceLevel?: string
  createdAt?: string
}

interface BidDocument {
  id: string
  documentType: string
  status: string
  currentVersionNo: number
  createdAt?: string
}

interface ClientDocument {
  id: string
  fileName: string
  fileSize: number
  contentType: string
  createdAt?: string
}

export default function BidRequestDetailPage() {
  const { id } = useParams<{ id: string }>()
  const navigate = useNavigate()
  const [bidRequest, setBidRequest] = useState<BidRequest | null>(null)
  const [documents, setDocuments] = useState<BidDocument[]>([])
  const [clientDocs, setClientDocs] = useState<ClientDocument[]>([])
  const [clientDocsFailed, setClientDocsFailed] = useState(false)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  // Transition state
  const [showTransition, setShowTransition] = useState(false)
  const [selectedState, setSelectedState] = useState('')
  const [notes, setNotes] = useState('')
  const [transitionError, setTransitionError] = useState('')
  const [notesError, setNotesError] = useState('')
  const [transitioning, setTransitioning] = useState(false)
  const [regenerateType, setRegenerateType] = useState<string | null>(null)

  // CR-169: 고객 서류를 읽는 중이면 문서 작성 중 전환을 막는다(BIZ-087, 서버도 409 로 막는다)
  const [readingInProgress, setReadingInProgress] = useState(false)
  const [readingReloadKey, setReadingReloadKey] = useState(0)
  const [analysisStarted, setAnalysisStarted] = useState(false)

  // CR-170: 관리자 결정이 Go 나 조건부 Go 가 아니면 문서 작성 중 전환을 막는다(BIZ-092, 서버도 409 로 막는다).
  // 입찰 분석을 불러오지 못하면 null 이고 화면에서는 막지 않는다
  const [decisionAllowsGeneration, setDecisionAllowsGeneration] = useState<boolean | null>(null)
  const [analysisReloadKey, setAnalysisReloadKey] = useState(0)

  // CR-171: Go 결정이 있어도 지금 수주 전략이 승인되지 않았으면 문서 작성 중 전환을 막는다(BIZ-120, 서버도 409 로 막는다).
  // 수주 전략을 불러오지 못하면 null 이고 화면에서는 막지 않는다
  const [strategyApproved, setStrategyApproved] = useState<boolean | null>(null)
  const [strategyReloadKey, setStrategyReloadKey] = useState(0)
  const [submissionReloadKey, setSubmissionReloadKey] = useState(0)

  // CR-211 단계 표시와 탭. 단계 판정은 영역들이 알린 결과로 하고 서버를 더 부르지 않는다
  const [searchParams, setSearchParams] = useSearchParams()
  const tabParam = searchParams.get('tab')
  const [reports, setReports] = useState<AreaReports>({})
  const onReport = useMemo(
    () =>
      Object.fromEntries(
        STEP_KEYS.map((key) => [key, (report: AreaReport) => setReports((prev) => ({ ...prev, [key]: report }))]),
      ) as Record<StepKey, (report: AreaReport) => void>,
    [],
  )
  const tab = initialTab(tabParam, reports)
  const fixedTop = useRef<HTMLDivElement>(null)

  useEffect(() => { setReports({}) }, [id])

  // 주소에 tab 이 없거나 모르는 값이면 정한 탭을 남기되 방문 기록은 늘리지 않는다 (T3-4 시나리오 3-1)
  useEffect(() => {
    if (tab === undefined || tab === tabParam) return
    setSearchParams((prev) => {
      const next = new URLSearchParams(prev)
      next.set('tab', tab)
      return next
    }, { replace: true })
  }, [tab, tabParam, setSearchParams])

  const selectTab = (next: TabKey) => {
    setSearchParams((prev) => {
      const params = new URLSearchParams(prev)
      params.set('tab', next)
      return params
    }, { replace: true })
    fixedTop.current?.closest('main')?.scrollTo({ top: 0 })
  }

  const goReview = () => {
    if (tab !== 'all') {
      selectTab('review')
      return
    }
    const target = document.getElementById(PROPOSAL_REVIEW_ANCHOR)
    const top = fixedTop.current
    const main = top?.closest('main')
    if (!target || !top || !main) return
    const offset = target.getBoundingClientRect().top - top.getBoundingClientRect().bottom - SECTION_GAP_PX
    main.scrollBy({ top: offset, behavior: 'smooth' })
  }

  const loadData = async () => {
    if (!id) return
    setLoading(true)
    try {
      const { data } = await getAdminBidRequestDetail(id)
      setBidRequest(data.data ?? data)

      try {
        const docRes = await getBidDocumentsByBidRequest(id)
        setDocuments(docRes.data.data ?? docRes.data.content ?? docRes.data ?? [])
      } catch { /* no documents yet */ }

      // 실패를 빈 목록으로 보이면 서류가 없는 것처럼 보여 따로 띠로 알린다(BL-003)
      try {
        const clientRes = await getClientDocuments(id)
        setClientDocs(clientRes.data ?? [])
        setClientDocsFailed(false)
      } catch {
        setClientDocsFailed(true)
      }
    } catch {
      setError('입찰 요청을 불러올 수 없습니다.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => { loadData() }, [id])

  // DOCS_RECEIVED 에서 DOCS_PENDING 으로 가는 것은 "첨부 반려"(고객 재업로드 요청)라 사유가 필요하다
  const isRejection = bidRequest?.state === 'DOCS_RECEIVED' && selectedState === 'DOCS_PENDING'
  const blockedByReading = bidRequest?.state === 'ANALYZING' && selectedState === 'GENERATING' && readingInProgress
  const blockedByDecision = bidRequest?.state === 'ANALYZING' && selectedState === 'GENERATING'
    && !readingInProgress && decisionAllowsGeneration === false
  const blockedByStrategy = bidRequest?.state === 'ANALYZING' && selectedState === 'GENERATING'
    && !readingInProgress && decisionAllowsGeneration === true && strategyApproved === false

  const openTransition = (first: string) => {
    setSelectedState(first)
    setNotes('')
    setNotesError('')
    setTransitionError('')
    setShowTransition(true)
  }

  const handleTransition = async () => {
    if (!id || !selectedState) return
    if (isRejection && !notes.trim()) {
      setNotesError('반려 사유를 입력하세요. 고객에게 전달됩니다.')
      return
    }
    setTransitioning(true)
    setTransitionError('')
    try {
      await transitionBidRequest(id, selectedState, notes)
      setShowTransition(false)
      setNotes('')
      loadData()
    } catch (err: unknown) {
      const res = (err as { response?: { status?: number; data?: { error?: string } } })?.response
      if (res?.status === 409 && res.data?.error === 'DOCUMENT_READING_IN_PROGRESS') {
        toast.error('고객 서류를 읽는 중입니다. 다 읽은 뒤 전환하세요')
        setReadingReloadKey((k) => k + 1)
      } else if (res?.status === 409 && res.data?.error === 'BID_DECISION_REQUIRED') {
        toast.error(DECISION_REQUIRED_MESSAGE)
        setAnalysisReloadKey((k) => k + 1)
      } else if (res?.status === 409 && res.data?.error === 'WIN_STRATEGY_REQUIRED') {
        toast.error(STRATEGY_REQUIRED_MESSAGE)
        setStrategyReloadKey((k) => k + 1)
      } else if (isNoticeNotReady(err)) {
        toast.error(NOTICE_NOT_READY_MESSAGE)
      } else {
        setTransitionError('상태 전환에 실패했습니다.')
      }
    } finally {
      setTransitioning(false)
    }
  }

  const handleRegenerate = async () => {
    if (!id || !regenerateType) return
    try {
      await regenerateBidDocument(id, regenerateType)
      toast.success(`${docTypeLabel(regenerateType)} 문서 재생성을 시작했습니다. 완료까지 잠시 걸립니다.`)
    } catch (err: unknown) {
      toast.error(isNoticeNotReady(err) ? NOTICE_NOT_READY_MESSAGE : '문서 재생성을 시작하지 못했습니다.')
    } finally {
      setRegenerateType(null)
    }
  }

  if (loading) return <Loading className="h-64" />

  if (error && !bidRequest) {
    return (
      <div className="space-y-4">
        <PageHeader variant="detail" back={{ onClick: () => navigate('/bid-requests') }} />
        <Alert variant="destructive" appearance="light">
          <AlertDescription>{error}</AlertDescription>
        </Alert>
      </div>
    )
  }

  if (!bidRequest) return null

  const nextStates = NEXT_STATES[bidRequest.state] ?? []

  const steps = stepViews(reports)
  // 다른 탭의 영역도 내리지 않고 숨기기만 해 10초 다시 부르기와 전환 막기가 그대로 돈다 (T3-4 시나리오 3-4)
  const shownIn = (key: TabKey) => tab === key || tab === 'all'
  const areaHidden = (key: StepKey) => !shownIn(key) || reports[key]?.shown === false
  const notStarted = (key: StepKey) =>
    (AFTER_ANALYSIS_START.includes(key) && !analysisStarted) || reports[key]?.shown === false
  const stepTab = STEP_KEYS.find((key) => key === tab)

  return (
    <div className="flex flex-col gap-4">
      <div ref={fixedTop} className="sticky top-0 z-20 -mx-6 -mt-3 space-y-3 bg-muted px-6 pt-3">
        <PageHeader
          variant="detail"
          back={{ onClick: () => navigate('/bid-requests') }}
          title={bidRequest.opportunityTitle ?? '-'}
          badge={<StateBadge state={bidRequest.state} />}
          actions={nextStates.length > 0 && (
            <Button variant="primary" onClick={() => openTransition(nextStates[0])}>
              상태 전환
            </Button>
          )}
        />
        <div className="overflow-x-auto rounded-md border border-border bg-background px-4 py-3">
          <StatusFlow
            items={steps.map((step, i) => ({
              label: `${i + 1} ${STEP_TITLE[step.key]}`,
              status: step.status,
              timestamp: step.text || undefined,
            }))}
          />
        </div>
        <Tabs value={tab ?? ''} onValueChange={(value) => selectTab(value as TabKey)}>
          <div className="overflow-x-auto">
            <TabsList variant="line">
              {TAB_KEYS.map((key) => (
                <TabsTrigger key={key} value={key}>{tabTitle(key)}</TabsTrigger>
              ))}
            </TabsList>
          </div>
        </Tabs>
      </div>

      {tab === undefined && <Loading className="h-48" />}
      {stepTab && notStarted(stepTab) && (
        <p className="py-8 text-center text-sm text-muted-foreground">{NOT_STARTED_TEXT}</p>
      )}

      <div hidden={!shownIn('info')} className="flex flex-col gap-4">
      <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle>공고 정보</CardTitle>
          </CardHeader>
          <CardContent>
            <InfoGrid
              cols={1}
              items={[
                { label: '제목', value: bidRequest.opportunityTitle ?? '-' },
                { label: '기관', value: bidRequest.agencyName ?? '-' },
                { label: '공고번호', value: bidRequest.solicitationNumber ?? '-' },
              ]}
            />
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>고객 정보</CardTitle>
          </CardHeader>
          <CardContent>
            <InfoGrid
              cols={1}
              items={[
                { label: '회사명', value: bidRequest.memberCompanyName ?? '-' },
                { label: '이메일', value: bidRequest.memberEmail ?? '-' },
              ]}
            />
          </CardContent>
        </Card>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>생성 문서</CardTitle>
        </CardHeader>
        <CardContent>
          {documents.length === 0 ? (
            <p className="py-4 text-center text-sm text-muted-foreground">아직 생성된 문서가 없습니다.</p>
          ) : (
            <div className="divide-y divide-border">
              {documents.map(doc => (
                <div key={doc.id} className="flex items-center justify-between py-3">
                  <div className="flex items-center gap-3">
                    <FileText className="size-4 text-muted-foreground" />
                    <div>
                      <p className="text-sm font-medium text-foreground">{docTypeLabel(doc.documentType)}</p>
                      <p className="text-xs text-muted-foreground">v{doc.currentVersionNo} | {DOC_STATUS_LABELS[doc.status] ?? doc.status}</p>
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    {bidRequest.state === 'REVIEW' && doc.status !== 'LOCKED' && (
                      <Button size="sm" variant="outline" onClick={() => setRegenerateType(doc.documentType)}>
                        <RotateCw />
                        재생성
                      </Button>
                    )}
                    <Button size="sm" variant="outline" asChild>
                      <Link to={`/documents/${doc.id}/edit`}>
                        <PencilLine />
                        편집
                      </Link>
                    </Button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>고객 제출 문서</CardTitle>
        </CardHeader>
        <CardContent>
          {clientDocsFailed ? (
            <Alert variant="destructive" appearance="light">
              <AlertDescription>고객 제출 문서를 불러오지 못했습니다</AlertDescription>
            </Alert>
          ) : clientDocs.length === 0 ? (
            <p className="py-4 text-center text-sm text-muted-foreground">고객이 업로드한 문서가 없습니다.</p>
          ) : (
            <div className="divide-y divide-border">
              {clientDocs.map(doc => (
                <div key={doc.id} className="flex items-center justify-between py-3">
                  <div className="flex items-center gap-3">
                    <Paperclip className="size-4 text-muted-foreground" />
                    <div>
                      <p className="text-sm font-medium text-foreground">{doc.fileName}</p>
                      <p className="text-xs text-muted-foreground">
                        {(doc.fileSize / 1024).toFixed(1)} KB | {doc.contentType}
                      </p>
                    </div>
                  </div>
                  {doc.createdAt && (
                    <span className="text-xs text-muted-foreground">
                      {new Date(doc.createdAt).toLocaleDateString('ko-KR')}
                    </span>
                  )}
                </div>
              ))}
            </div>
          )}
        </CardContent>
      </Card>
      </div>

      <div hidden={areaHidden('reading')}>
        <DocumentReadingPanel
          bidRequestId={bidRequest.id}
          bidState={bidRequest.state}
          reloadKey={readingReloadKey}
          onInProgressChange={setReadingInProgress}
          onStartedChange={setAnalysisStarted}
          onReport={onReport.reading}
        />
      </div>

      {analysisStarted && (
        <div hidden={areaHidden('analysis')}>
          <BidAnalysisPanel
            bidRequestId={bidRequest.id}
            bidState={bidRequest.state}
            noticeId={bidRequest.noticeId}
            reloadKey={analysisReloadKey}
            onDecisionChange={setDecisionAllowsGeneration}
            onAnalysisChanged={() => setStrategyReloadKey((k) => k + 1)}
            onReport={onReport.analysis}
          />
        </div>
      )}

      {analysisStarted && (
        <div hidden={areaHidden('strategy')}>
          <WinStrategyPanel
            bidRequestId={bidRequest.id}
            bidState={bidRequest.state}
            noticeId={bidRequest.noticeId}
            reloadKey={strategyReloadKey}
            onApprovalChange={setStrategyApproved}
            onReport={onReport.strategy}
          />
        </div>
      )}

      {analysisStarted && (
        <div hidden={areaHidden('planning')}>
          <ProposalPlanningPanel
            bidRequestId={bidRequest.id}
            bidState={bidRequest.state}
            noticeId={bidRequest.noticeId}
            onReport={onReport.planning}
          />
        </div>
      )}

      <div hidden={areaHidden('review')}>
        <ProposalReviewPanel
          bidRequestId={bidRequest.id}
          bidState={bidRequest.state}
          onChanged={() => setSubmissionReloadKey((k) => k + 1)}
          onReport={onReport.review}
        />
      </div>

      <div hidden={areaHidden('submission')}>
        <SubmissionCheckPanel
          bidRequestId={bidRequest.id}
          reloadKey={submissionReloadKey}
          onReport={onReport.submission}
          onGoReview={goReview}
        />
      </div>

      <Card hidden={!shownIn('info')}>
        <CardHeader>
          <CardTitle>기타 정보</CardTitle>
        </CardHeader>
        <CardContent>
          <InfoGrid
            items={[
              {
                label: '서비스 레벨',
                value: bidRequest.serviceLevel ? (SERVICE_LEVEL_LABELS[bidRequest.serviceLevel] ?? bidRequest.serviceLevel) : '-',
              },
              { label: '생성일', value: bidRequest.createdAt ? new Date(bidRequest.createdAt).toLocaleDateString('ko-KR') : '-' },
            ]}
          />
        </CardContent>
      </Card>

      <ConfirmDialog
        open={regenerateType !== null}
        onOpenChange={(open) => { if (!open) setRegenerateType(null) }}
        title={`${regenerateType ? docTypeLabel(regenerateType) : ''} 문서 재생성`}
        description="새 버전으로 추가되고 완료되면 알림이 발송됩니다."
        confirmLabel="재생성"
        onConfirm={handleRegenerate}
        errorText={() => '문서 재생성에 실패했습니다. REVIEW 상태에서만 가능하며, 잠긴 문서는 재생성할 수 없습니다.'}
      />

      <Dialog open={showTransition} onOpenChange={setShowTransition}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>상태 전환</DialogTitle>
          </DialogHeader>
          <DialogBody className="space-y-4">
            {transitionError && (
              <Alert variant="destructive" appearance="light">
                <AlertDescription>{transitionError}</AlertDescription>
              </Alert>
            )}
            <div className="flex items-center gap-2 text-sm">
              <StateBadge state={bidRequest.state} />
              <span className="text-xs text-muted-foreground">다음 상태 선택</span>
            </div>
            <RadioGroup value={selectedState} onValueChange={setSelectedState} className="space-y-2">
              {nextStates.map(s => (
                <div key={s} className="flex items-center gap-3">
                  <RadioGroupItem value={s} id={`detail-next-${s}`} />
                  <Label htmlFor={`detail-next-${s}`} className="cursor-pointer">
                    <StateBadge
                      state={s}
                      label={bidRequest.state === 'DOCS_RECEIVED' && s === 'DOCS_PENDING' ? '문서 대기, 첨부 반려' : undefined}
                    />
                  </Label>
                </div>
              ))}
            </RadioGroup>
            {blockedByReading && (
              <Alert variant="warning" appearance="light">
                <AlertDescription>고객 서류를 읽는 중입니다</AlertDescription>
              </Alert>
            )}
            {blockedByDecision && (
              <Alert variant="warning" appearance="light">
                <AlertDescription>{DECISION_REQUIRED_MESSAGE}</AlertDescription>
              </Alert>
            )}
            {blockedByStrategy && (
              <Alert variant="warning" appearance="light">
                <AlertDescription>{STRATEGY_REQUIRED_MESSAGE}</AlertDescription>
              </Alert>
            )}
            <div>
              <Textarea
                value={notes}
                onChange={e => { setNotes(e.target.value); setNotesError('') }}
                rows={3}
                placeholder={isRejection ? '반려 사유. 필수이며 고객에게 전달됩니다' : '전환 사유 (선택)'}
                aria-invalid={!!notesError}
                aria-describedby="transition-notes-error"
                className="resize-none"
              />
              <FieldError id="transition-notes-error">{notesError}</FieldError>
            </div>
          </DialogBody>
          <DialogFooter>
            <Button variant="outline" onClick={() => setShowTransition(false)}>취소</Button>
            <Button
              variant="primary"
              onClick={handleTransition}
              disabled={!selectedState || transitioning || blockedByReading || blockedByDecision || blockedByStrategy}
            >
              {transitioning && <Spinner />}
              전환
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
