import { useEffect, useRef, useState } from 'react'
import { Button, Label } from '@therecommerce-develop/ds-ui'
import { uploadBusinessRegistration, getBusinessRegistration, authErrorOf, AUTH_ERROR } from '../../api/client'
import { Icon } from '../layout/Icon'
import type { BusinessRead } from './authRules'

const ACCEPT = '.pdf,.jpg,.jpeg,.png'
const ALLOWED = /\.(pdf|jpe?g|png)$/i
const MAX_MB = 10
const WRONG_TYPE = 'PDF, JPG, PNG 파일만 올릴 수 있습니다'
const TOO_LARGE = `${MAX_MB}MB 이하 파일만 올릴 수 있습니다`
const POLL_MS = 2000

type Phase = 'idle' | 'uploading' | 'reading' | 'done' | 'failed'

const sizeOf = (bytes: number) =>
  bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)}MB` : `${Math.max(1, Math.round(bytes / 1024))}KB`

/** 사업자등록증 올리기와 읽기 (CR-228 T3-4 시나리오 10). 이메일 확인을 마친 뒤에만 올린다 */
export function BusinessFileField({ id, email, ticket, enabled, onToken, onRead, onAuthLost, error, setRef }: {
  id: string
  email: string
  /** SNS 가입 표 */
  ticket?: string
  enabled: boolean
  onToken: (token: string | null) => void
  onRead: (read: BusinessRead) => void
  /** 이메일 확인이나 SNS 확인 시간이 지나 올리지 못함 */
  onAuthLost: (code: string) => void
  error?: string
  setRef: (el: HTMLElement | null) => void
}) {
  const input = useRef<HTMLInputElement>(null)
  const run = useRef(0)
  const used = useRef<{ token: string; waitSeconds: number } | null>(null)
  const [phase, setPhase] = useState<Phase>('idle')
  const [file, setFile] = useState<{ name: string; size: number } | null>(null)
  const [fileError, setFileError] = useState('')

  useEffect(() => () => { run.current += 1 }, [])

  const read = async (mine: number, token: string, waitSeconds: number) => {
    const until = Date.now() + waitSeconds * 1000
    while (run.current === mine && Date.now() < until) {
      await new Promise((r) => setTimeout(r, POLL_MS))
      if (run.current !== mine) return
      try {
        const { data } = await getBusinessRegistration(token)
        if (run.current !== mine) return
        if (data.readStatus === 'READ') {
          onRead({
            companyName: data.companyName ?? '',
            businessRegistrationNumber: (data.businessRegistrationNumber ?? '').replace(/^(\d{3})(\d{2})(\d{5})$/, '$1-$2-$3'),
            representativeName: data.representativeName ?? '',
            openedOn: data.openedOn ?? '',
            address: data.address ?? '',
          })
          setPhase('done')
          return
        }
        if (data.readStatus === 'FAILED') break
      } catch {
        break
      }
    }
    if (run.current === mine) setPhase('failed')
  }

  const pick = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const picked = e.target.files?.[0]
    e.target.value = ''
    if (!picked) return
    if (!ALLOWED.test(picked.name)) return setFileError(WRONG_TYPE)
    if (picked.size > MAX_MB * 1024 * 1024) return setFileError(TOO_LARGE)
    setFileError('')
    const mine = ++run.current
    const before = { phase, file }
    setPhase('uploading')
    setFile({ name: picked.name, size: picked.size })
    try {
      const { data } = await uploadBusinessRegistration(picked, email.trim(), ticket)
      if (run.current !== mine) return
      used.current = { token: data.checkToken, waitSeconds: data.readWaitSeconds }
      onToken(data.checkToken)
      setPhase('reading')
      void read(mine, data.checkToken, data.readWaitSeconds)
    } catch (err) {
      if (run.current !== mine) return
      // 앞 파일은 그대로 쓴다. 새 파일을 고르면서 멈춘 앞 파일 읽기는 다시 기다린다
      setPhase(before.phase)
      setFile(before.file)
      if (before.phase === 'reading' && used.current) void read(mine, used.current.token, used.current.waitSeconds)
      const code = authErrorOf(err).body.error
      if (code === AUTH_ERROR.EMAIL_NOT_VERIFIED || code === AUTH_ERROR.SNS_TICKET_EXPIRED) {
        onAuthLost(code)
        return
      }
      setFileError(code === AUTH_ERROR.BUSINESS_CHECK_DAILY_LIMIT ? '오늘 올릴 수 있는 횟수를 초과했습니다. 내일 다시 시도해 주세요.'
        : code === AUTH_ERROR.BUSINESS_FILE_INVALID ? WRONG_TYPE
          : code === AUTH_ERROR.BUSINESS_FILE_TOO_LARGE ? TOO_LARGE
            : '파일을 올리지 못했습니다. 잠시 뒤 다시 시도해 주세요.')
    }
  }

  const message = fileError || error
  return (
    <div className="fld">
      <Label htmlFor={`${id}-pick`} className="wj-reset fl">사업자등록증 <span className="rq">*</span></Label>
      <div className="inrow brow">
        <div className={`bfile${message ? ' bad' : ''}${file ? '' : ' none'}`}>
          {file
            ? <><Icon name="file" /><span className="nm">{file.name}</span><span className="sz">{sizeOf(file.size)}</span></>
            : 'PDF, JPG, PNG 파일, 10MB 이하'}
        </div>
        <Button
          ref={setRef} id={`${id}-pick`} type="button" variant="outline" className="wj-reset subb"
          disabled={!enabled || phase === 'uploading'} onClick={() => input.current?.click()}
        >
          {phase === 'uploading' ? '올리는 중' : file ? '파일 바꾸기' : '파일 올리기'}
        </Button>
        <input ref={input} id={id} type="file" accept={ACCEPT} hidden onChange={pick} />
      </div>
      {message ? (
        <div className="hint bad"><Icon name="alert" />{message}</div>
      ) : !enabled ? (
        <div className="hint">이메일 인증을 마치면 올릴 수 있습니다</div>
      ) : phase === 'reading' || phase === 'uploading' ? (
        <div className="hint wait" role="status"><span className="spin" aria-hidden="true" />사업자등록증을 확인하는 중입니다</div>
      ) : phase === 'done' ? (
        <div className="hint good" role="status"><Icon name="okc" />사업자등록증 내용을 채웠습니다. 맞는지 확인해 주세요</div>
      ) : phase === 'failed' ? (
        <div className="hint" role="status">내용을 읽지 못했습니다. 아래 칸에 직접 입력해 주세요</div>
      ) : null}
    </div>
  )
}
