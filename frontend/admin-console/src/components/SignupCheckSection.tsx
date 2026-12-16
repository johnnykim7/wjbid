/** 회원 상세 창의 가입 확인 (CR-228, BID-ADMIN-007). 고객 입력, 등록증에서 읽은 값, 국세청 결과를 나란히 보고 승인하거나 반려한다 */
import { useCallback, useEffect, useState } from 'react'
import { isAxiosError } from 'axios'
import {
  Button, ConfirmDialog, FieldError, Label, Table, TableBody, TableCell, TableHead, TableHeader, TableRow, Textarea, toast,
} from '@therecommerce-develop/ds-ui'
import { decideSignup, getSignupCheck, recheckSignup, type SignupCheck, type SignupValues } from '../api/client'
import { Loading } from './LoadState'
import { ToneBadge } from './StateBadge'
import type { StateTone } from '../utils/bidState'

const REASON_MAX = 500

const T = {
  title: '가입 확인',
  pending: '승인 대기',
  cols: ['항목', '고객 입력', '등록증에서 읽은 값'],
  different: '다름',
  nts: '국세청 조회',
  status: '사업자 상태',
  checkedAt: '조회 시각',
  why: '자동 승인되지 않은 이유',
  result: '처리 결과',
  recheck: '국세청 재조회',
  rechecking: '조회하는 중',
  approve: '승인',
  reject: '반려',
  approveTitle: '가입 승인',
  approveText: '이 회원의 가입을 승인합니다.\n승인하면 되돌릴 수 없습니다.',
  rejectTitle: '가입 반려',
  rejectText: '반려하면 가입 신청이 지워지고 사유가 고객에게 메일로 전달됩니다.',
  reason: '사유',
  needReason: '사유를 입력하세요',
  approved: '승인했습니다',
  rejected: '반려했습니다',
  already: '이미 처리된 신청입니다',
  failed: '처리하지 못했습니다. 다시 시도하세요',
  loadError: '불러오지 못했습니다',
  retry: '다시 시도',
}

const ROWS: { key: keyof SignupValues; label: string }[] = [
  { key: 'businessRegistrationNumber', label: '사업자등록번호' },
  { key: 'companyName', label: '상호' },
  { key: 'representativeName', label: '대표자 성명' },
  { key: 'openedOn', label: '개업일자' },
]

const NTS: Record<string, { text: string; tone: StateTone }> = {
  MATCHED: { text: '맞음', tone: 'success' },
  MISMATCHED: { text: '맞지 않음', tone: 'destructive' },
  UNAVAILABLE: { text: '조회하지 못함', tone: 'gray' },
}
const STATUS: Record<string, string> = { '01': '계속사업자', '02': '휴업', '03': '폐업' }
const REASON: Record<string, string> = {
  READING: '등록증을 읽는 중에 신청',
  NOT_CERTIFICATE: '사업자등록증이 아닌 파일',
  UNREADABLE: '등록증에서 번호를 읽지 못함',
  NUMBER_DIFFERENT: '입력한 번호가 등록증과 다름',
  NTS_UNAVAILABLE: '국세청 조회를 하지 못함',
  NTS_MISMATCH: '국세청에 등록된 정보와 다름',
  BUSINESS_SUSPENDED: '휴업 상태',
  BUSINESS_CLOSED: '폐업 상태',
}
const DECISION: Record<string, string> = { AUTO_APPROVED: '자동 승인', APPROVED: '승인' }

const same = (key: keyof SignupValues, a?: string, b?: string) =>
  key === 'businessRegistrationNumber' ? a?.replace(/\D/g, '') === b?.replace(/\D/g, '') : a?.trim() === b?.trim()

type State = { status: 'loading' } | { status: 'none' } | { status: 'error' } | { status: 'ok'; check: SignupCheck }

export default function SignupCheckSection({ memberId, onBusy, onDecided, onGone }: {
  memberId: string
  onBusy: (busy: boolean) => void
  /** 승인했거나 다른 관리자가 먼저 처리함 */
  onDecided: () => void
  /** 반려해서 회원이 없어짐 */
  onGone: () => void
}) {
  const [state, setState] = useState<State>({ status: 'loading' })
  const [rechecking, setRechecking] = useState(false)
  const [asking, setAsking] = useState<'approve' | 'reject' | null>(null)
  const [reason, setReason] = useState('')
  const [reasonError, setReasonError] = useState<string | null>(null)

  const load = useCallback(() => {
    getSignupCheck(memberId)
      .then((res) => setState({ status: 'ok', check: res.data }))
      .catch((e) => setState({ status: isAxiosError(e) && e.response?.status === 404 ? 'none' : 'error' }))
  }, [memberId])

  useEffect(() => { load() }, [load])
  useEffect(() => { onBusy(rechecking) }, [onBusy, rechecking])

  if (state.status === 'none') return null
  if (state.status === 'loading') return <Loading className="h-16" />
  if (state.status === 'error') {
    return (
      <div className="flex items-center gap-2 text-sm text-muted-foreground">
        {T.loadError}
        <Button variant="outline" size="sm" onClick={() => { setState({ status: 'loading' }); load() }}>{T.retry}</Button>
      </div>
    )
  }

  const { check } = state
  const waiting = check.approvalStatus === 'PENDING'
  const nts = NTS[check.nts.result ?? 'UNAVAILABLE']

  const alreadyDone = (e: unknown) => {
    const status = isAxiosError(e) ? e.response?.status : undefined
    if (status !== 409 && status !== 404) return false
    toast.error(T.already)
    setAsking(null)
    if (status === 404) onGone()
    else { load(); onDecided() }
    return true
  }

  const recheck = async () => {
    setRechecking(true)
    try {
      const { data } = await recheckSignup(memberId)
      setState({ status: 'ok', check: data })
    } catch (e) {
      if (!alreadyDone(e)) toast.error(T.failed)
    } finally {
      setRechecking(false)
    }
  }

  const approve = async () => {
    try {
      await decideSignup(memberId, 'APPROVED')
    } catch (e) {
      if (alreadyDone(e)) return
      throw e
    }
    toast.success(T.approved)
    setAsking(null)
    load()
    onDecided()
  }

  const reject = async () => {
    if (!reason.trim()) {
      setReasonError(T.needReason)
      return
    }
    try {
      await decideSignup(memberId, 'REJECTED', reason.trim())
    } catch (e) {
      if (alreadyDone(e)) return
      throw e
    }
    toast.success(T.rejected)
    setAsking(null)
    onGone()
  }

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <h3 className="text-sm font-semibold text-foreground">{T.title}</h3>
        {waiting && <ToneBadge tone="warning">{T.pending}</ToneBadge>}
      </div>
      <Table>
        <TableHeader className="bg-muted">
          <TableRow>{T.cols.map((h) => <TableHead key={h}>{h}</TableHead>)}</TableRow>
        </TableHeader>
        <TableBody>
          {ROWS.map(({ key, label }) => {
            const read = check.read[key]
            const differs = !!read && !same(key, check.input[key], read)
            return (
              <TableRow key={key} className={differs ? 'bg-destructive/5' : ''}>
                <TableCell className="whitespace-nowrap text-muted-foreground">{label}</TableCell>
                <TableCell className="break-words text-foreground">{check.input[key] || '-'}</TableCell>
                <TableCell className="break-words text-foreground">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className={differs ? 'font-semibold text-destructive' : ''}>{read || '-'}</span>
                    {differs && <ToneBadge tone="destructive" size="sm">{T.different}</ToneBadge>}
                  </div>
                </TableCell>
              </TableRow>
            )
          })}
        </TableBody>
      </Table>
      <dl className="grid grid-cols-[10rem_minmax(0,1fr)] items-center gap-x-4 gap-y-2 text-sm">
        <dt className="text-muted-foreground">{T.nts}</dt>
        <dd className="flex items-center gap-2"><ToneBadge tone={nts.tone}>{nts.text}</ToneBadge></dd>
        <dt className="text-muted-foreground">{T.status}</dt>
        <dd>{STATUS[check.nts.businessStatus ?? ''] ?? '-'}</dd>
        <dt className="text-muted-foreground">{T.checkedAt}</dt>
        <dd>{check.nts.checkedAt?.replaceAll('-', '.') ?? '-'}</dd>
        {check.reasons.length > 0 && (
          <>
            <dt className="text-muted-foreground">{T.why}</dt>
            <dd>{check.reasons.map((r) => REASON[r] ?? r).join(', ')}</dd>
          </>
        )}
        {!waiting && check.decision && (
          <>
            <dt className="text-muted-foreground">{T.result}</dt>
            <dd>{[DECISION[check.decision], check.decidedByEmail, check.decidedAt?.replaceAll('-', '.')].filter(Boolean).join(', ')}</dd>
          </>
        )}
      </dl>
      {waiting && (
        <div className="flex flex-wrap justify-end gap-2">
          <Button variant="outline" onClick={recheck} disabled={rechecking}>{rechecking ? T.rechecking : T.recheck}</Button>
          <Button variant="outline" className="text-destructive" disabled={rechecking} onClick={() => { setReason(''); setReasonError(null); setAsking('reject') }}>{T.reject}</Button>
          <Button variant="primary" disabled={rechecking} onClick={() => setAsking('approve')}>{T.approve}</Button>
        </div>
      )}
      <ConfirmDialog
        open={asking === 'approve'}
        onOpenChange={(o) => { if (!o) setAsking(null) }}
        title={T.approveTitle}
        description={T.approveText}
        confirmLabel={T.approve}
        onConfirm={approve}
        errorText={() => T.failed}
      />
      <ConfirmDialog
        open={asking === 'reject'}
        onOpenChange={(o) => { if (!o) setAsking(null) }}
        title={T.rejectTitle}
        description={T.rejectText}
        confirmLabel={T.reject}
        confirmVariant="destructive"
        onConfirm={reject}
        errorText={() => T.failed}
      >
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="signup-reject-reason">{T.reason}</Label>
          <Textarea
            id="signup-reject-reason" rows={4} maxLength={REASON_MAX} value={reason}
            aria-invalid={reasonError !== null}
            onChange={(e) => { setReason(e.target.value); setReasonError(null) }}
          />
          <FieldError>{reasonError}</FieldError>
        </div>
      </ConfirmDialog>
    </div>
  )
}
