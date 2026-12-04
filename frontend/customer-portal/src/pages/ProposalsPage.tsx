import { useState, useEffect } from 'react'
import { useNavigate } from 'react-router-dom'
import { Badge } from '../components/ui/badge'
import { LoadingSpinner } from '../components/ui/loading-spinner'
import { EmptyState } from '../components/ui/empty-state'
import { Button } from '../components/ui/button'
import { Button as DsButton } from '@therecommerce-develop/ds-ui'
import { getMyBidRequests, getBidRequestDocuments } from '../api/client'
import { STATE_BADGE, STATE_LABEL } from '../types'
import type { BidRequest } from '../types'
import { cn } from '../lib/utils'

const DOC_TYPE_LABELS: Record<string, string> = {
  COVER_LETTER: 'Cover Letter',
  TECHNICAL_PROPOSAL: 'Technical Proposal',
  PAST_PERFORMANCE: 'Past Performance',
  COMPANY_PROFILE: 'Company Profile',
  COMPLIANCE_MATRIX: 'Compliance Matrix',
  PRICING_SUMMARY: 'Pricing Summary',
  GOVERNMENT_FORMS: 'Government Forms',
  OTHER: 'Other',
}

// DOCS_PENDING 은 고객이 직접 필요서류를 올려야 하는 단계 → 별도 안내(아래 StateGuide에서 분기)
const ANALYZING_STATES = ['DOCS_RECEIVED', 'ANALYZING']
const DRAFTING_STATES = ['GENERATING', 'REVIEW']
const READY_STATES = ['CONFIRMED', 'SUBMITTED']

interface BidDocSummary {
  id: string
  documentType: string
  status: string
  currentVersionNo: number
  createdAt: string
  contentJson?: Record<string, unknown>
  changeSummary?: string
  editedAt?: string
}

function extractTextFromTipTap(contentJson: Record<string, unknown>): string {
  if (!contentJson) return ''
  const traverse = (node: unknown): string => {
    if (!node || typeof node !== 'object') return ''
    const n = node as Record<string, unknown>
    if (n.type === 'text') return (n.text as string) ?? ''
    if (Array.isArray(n.content)) {
      return (n.content as unknown[]).map(traverse).join(
        n.type === 'paragraph' || n.type === 'heading' ? '\n' : ''
      )
    }
    return ''
  }
  return traverse(contentJson).trim()
}

function StateGuide({ state, onUpload }: { state: string; onUpload: () => void }) {
  // 고객이 직접 필요서류를 올려야 하는 단계 — "분석 중"이 아니라 업로드 안내
  if (state === 'CREATED' || state === 'DOCS_PENDING') {
    return (
      <div className="flex flex-col items-center justify-center h-full text-center p-8">
        <div className="w-16 h-16 bg-brand-soft rounded-full flex items-center justify-center mb-4">
          <i className="fa-solid fa-cloud-arrow-up text-2xl text-brand" />
        </div>
        <h3 className="text-lg font-bold text-ink mb-2">필요 서류를 제출해 주세요</h3>
        <p className="text-sm text-ink-mute max-w-xs mb-5">
          공고가 요구하는 서류를 업로드한 뒤 ‘문서 제출 완료’를 누르면<br />
          요구사항 분석과 문서 작성이 시작됩니다.
        </p>
        <Button variant="accent" onClick={onUpload}>
          <i className="fa-solid fa-arrow-up-from-bracket mr-2" /> 제출 서류 등록
        </Button>
      </div>
    )
  }
  if (ANALYZING_STATES.includes(state)) {
    return (
      <div className="flex flex-col items-center justify-center h-full text-center p-8">
        <div className="w-16 h-16 bg-brand-soft rounded-full flex items-center justify-center mb-4">
          <i className="fa-solid fa-magnifying-glass text-2xl text-brand" />
        </div>
        <h3 className="text-lg font-bold text-ink mb-2">요구사항 분석 중</h3>
        <p className="text-sm text-ink-mute max-w-xs">
          공고 요구사항을 검토하고 있습니다.<br />
          검토가 끝나면 문서 작성을 시작합니다.
        </p>
        <div className="mt-4 flex gap-1.5">
          {[0, 1, 2].map((i) => (
            <div key={i} className="w-2 h-2 bg-brand rounded-full animate-bounce" style={{ animationDelay: `${i * 0.2}s` }} />
          ))}
        </div>
      </div>
    )
  }
  if (DRAFTING_STATES.includes(state)) {
    return (
      <div className="flex flex-col items-center justify-center h-full text-center p-8">
        <div className="w-16 h-16 bg-brand-soft rounded-full flex items-center justify-center mb-4">
          <i className="fa-solid fa-pen-to-square text-2xl text-brand" />
        </div>
        <h3 className="text-lg font-bold text-ink mb-2">문서 작성 / 검토 중</h3>
        <p className="text-sm text-ink-mute max-w-xs">
          제안서 문서를 작성하거나 검토하고 있습니다.<br />
          문서가 준비되면 왼쪽 목록에서 확인할 수 있습니다.
        </p>
      </div>
    )
  }
  if (READY_STATES.includes(state)) {
    return (
      <div className="flex flex-col items-center justify-center h-full text-center p-8">
        <div className="w-16 h-16 bg-brand-soft rounded-full flex items-center justify-center mb-4">
          <i className="fa-solid fa-paper-plane text-2xl text-brand" />
        </div>
        <h3 className="text-lg font-bold text-ink mb-2">제출 준비 완료</h3>
        <p className="text-sm text-ink-mute max-w-xs">
          문서가 준비되었습니다. 담당자가 검토 후 제출합니다.
        </p>
      </div>
    )
  }
  return (
    <div className="flex items-center justify-center h-full text-ink-mute">
      <p>좌측 목록에서 제안서를 선택하세요.</p>
    </div>
  )
}

export default function ProposalsPage() {
  const navigate = useNavigate()
  const [proposals, setProposals] = useState<BidRequest[]>([])
  const [loading, setLoading] = useState(true)
  const [selected, setSelected] = useState<BidRequest | null>(null)
  const [documents, setDocuments] = useState<BidDocSummary[]>([])
  const [docLoading, setDocLoading] = useState(false)
  const [activeDocIdx, setActiveDocIdx] = useState(0)

  useEffect(() => {
    const load = async () => {
      setLoading(true)
      try {
        const { data } = await getMyBidRequests()
        const content = data.content ?? []
        setProposals(content)
        if (content.length) loadDocuments(content[0])
      } catch {
        setProposals([])
      } finally {
        setLoading(false)
      }
    }
    load()
  }, [])

  const loadDocuments = async (proposal: BidRequest) => {
    setSelected(proposal)
    setDocuments([])
    setActiveDocIdx(0)
    setDocLoading(true)
    try {
      const { data } = await getBidRequestDocuments(proposal.id)
      setDocuments(data ?? [])
    } catch {
      setDocuments([])
    } finally {
      setDocLoading(false)
    }
  }

  const stateLabel = (p: BidRequest) => STATE_LABEL[p.state] ?? p.state

  const activeDoc = documents[activeDocIdx]

  return (
    <div className="p-6 max-md:px-0 max-md:pb-0 max-md:pt-2">
      <div className="flex justify-between items-center mb-6">
        <div>
          <h2 className="text-xl font-bold text-ink">내 제안서 관리</h2>
          <p className="text-sm text-ink-mute mt-1">작성된 제안서 초안을 확인하고 수정하세요.</p>
        </div>
      </div>

      {loading ? (
        <LoadingSpinner fullPage />
      ) : proposals.length === 0 ? (
        <EmptyState
          icon="fa-solid fa-folder-open"
          title="작성된 제안서가 없습니다"
          description="입찰 검색 화면에서 제안서 작성 버튼을 눌러 시작하세요."
        />
      ) : (
        <div className="flex gap-6 h-[calc(100vh-220px)] max-md:flex-col max-md:h-auto max-md:gap-3.5">
          {/* Left: List */}
          <div className="w-80 flex-shrink-0 bg-white border border-line rounded-xl shadow-sm overflow-hidden flex flex-col max-md:w-full max-md:max-h-80">
            <div className="px-4 py-3 border-b border-line bg-surface">
              <p className="text-xs font-bold text-ink-mute uppercase tracking-wider">
                제안서 목록 ({proposals.length})
              </p>
            </div>
            <div className="flex-1 overflow-y-auto divide-y divide-line-soft">
              {proposals.map((p) => (
                <div
                  key={p.id}
                  role="button"
                  tabIndex={0}
                  onClick={() => loadDocuments(p)}
                  onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') loadDocuments(p) }}
                  className={cn(
                    'w-full text-left px-4 py-4 hover:bg-brand-softer transition cursor-pointer',
                    selected?.id === p.id && 'bg-brand-soft border-l-2 border-brand'
                  )}
                >
                  <div className="flex items-start justify-between gap-2 mb-1">
                    <span className="text-xs font-bold text-ink font-mono truncate">
                      {p.solicitationNumber ?? p.opportunityId}
                    </span>
                    <Badge variant={STATE_BADGE[p.state] ?? 'active'} size="sm">
                      {stateLabel(p)}
                    </Badge>
                  </div>
                  <p className="text-sm font-medium text-ink line-clamp-2 leading-snug">
                    {p.displayTitle || p.opportunityTitle}
                  </p>
                  <div className="flex items-center justify-between mt-1">
                    <p className="text-xs text-ink-mute">{p.createdAt?.slice(0, 10)}</p>
                    <DsButton
                      variant="ghost"
                      size="sm"
                      onClick={(e) => { e.stopPropagation(); navigate(`/proposals/${p.id}`) }}
                      className="h-auto px-0 py-0 text-xs text-brand hover:underline hover:bg-transparent"
                    >
                      상세 보기
                    </DsButton>
                  </div>
                </div>
              ))}
            </div>
          </div>

          {/* Right: Document Viewer */}
          <div className="flex-1 bg-surface rounded-xl border border-line overflow-hidden flex flex-col max-md:min-h-[70vh]">
            {!selected ? (
              <div className="flex-1 flex items-center justify-center text-ink-mute">
                <p>좌측 목록에서 제안서를 선택하세요.</p>
              </div>
            ) : docLoading ? (
              <LoadingSpinner fullPage />
            ) : documents.length === 0 ? (
              <StateGuide state={selected.state} onUpload={() => navigate(`/proposals/${selected.id}?tab=uploads`)} />
            ) : (
              <>
                {/* Doc header */}
                <div className="bg-white border-b border-line px-6 py-3 flex items-center justify-between flex-shrink-0">
                  <div className="flex items-center gap-3">
                    <div>
                      <p className="text-sm font-bold text-ink">
                        {selected.solicitationNumber ?? selected.opportunityId}
                      </p>
                      <p className="text-xs text-ink-mute">
                        {DOC_TYPE_LABELS[activeDoc?.documentType] ?? activeDoc?.documentType}
                        {activeDoc && ` · v${activeDoc.currentVersionNo}`}
                        {activeDoc?.status && (
                          <span className="ml-2 px-1.5 py-0.5 rounded text-xs bg-surface text-ink-mute">
                            {activeDoc.status}
                          </span>
                        )}
                      </p>
                    </div>
                  </div>
                  <div className="flex gap-2">
                    <Button variant="outline" size="sm" onClick={() => window.print()}>
                      <i className="fa-solid fa-print mr-1" /> 인쇄
                    </Button>
                  </div>
                </div>

                {/* Doc tabs (if multiple) */}
                {documents.length > 1 && (
                  <div className="bg-white border-b border-line px-6 flex gap-1 flex-shrink-0 overflow-x-auto max-md:px-1.5 max-md:gap-0">
                    {documents.map((doc, idx) => (
                      <DsButton
                        key={doc.id}
                        variant="ghost"
                        size="sm"
                        onClick={() => setActiveDocIdx(idx)}
                        className={cn(
                          'h-auto rounded-none px-3 py-2 text-xs font-medium whitespace-nowrap border-b-2 transition hover:bg-transparent max-md:flex-none max-md:px-2.5 max-md:py-3',
                          idx === activeDocIdx
                            ? 'border-brand text-brand'
                            : 'border-transparent text-ink-mute hover:text-ink-sub'
                        )}
                      >
                        {DOC_TYPE_LABELS[doc.documentType] ?? doc.documentType}
                      </DsButton>
                    ))}
                  </div>
                )}

                {/* Doc content */}
                <div className="flex-1 overflow-y-auto p-8">
                  {activeDoc?.contentJson ? (
                    <div className="proposal-doc max-w-3xl mx-auto bg-white rounded-xl shadow-sm p-8">
                      <div className="text-right text-sm text-ink-mute mb-6">
                        Date: {activeDoc.editedAt?.slice(0, 10) ?? selected.createdAt?.slice(0, 10)}<br />
                        Reference: <span>{selected.solicitationNumber ?? selected.opportunityId}</span>
                      </div>
                      <h1 className="text-2xl font-bold text-center uppercase tracking-wider border-b-2 border-ink pb-4 mb-8">
                        {DOC_TYPE_LABELS[activeDoc.documentType] ?? activeDoc.documentType}
                      </h1>
                      <pre className="whitespace-pre-wrap font-serif text-sm text-ink leading-relaxed">
                        {extractTextFromTipTap(activeDoc.contentJson)}
                      </pre>
                      {activeDoc.changeSummary && (
                        <p className="mt-8 pt-4 border-t border-line-soft text-xs text-ink-mute">
                          <i className="fa-solid fa-clock-rotate-left mr-1" />
                          {activeDoc.changeSummary}
                        </p>
                      )}
                    </div>
                  ) : (
                    <div className="flex items-center justify-center h-full text-ink-mute text-sm">
                      문서 내용이 없습니다.
                    </div>
                  )}
                </div>
              </>
            )}
          </div>
        </div>
      )}
    </div>
  )
}
