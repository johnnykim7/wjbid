/**
 * 1:1 문의. 문의는 서버에 접수한다(CR-132).
 * 다른 화면이 /support?type=<유형코드>&title=<제목> 으로 유형과 제목을 채워 열 수 있다.
 * 고객센터 속페이지 틀 안에 두고 오른쪽에 메일 안내와 바로가기를 둔다(CR-133, T3-3, 화면 정본 support).
 * 로그인한 고객은 파일을 붙여 보낸다(CR-202). 서버도 같은 제한으로 다시 거르므로 여기서는 보내기 전에 미리 알려 주기만 한다.
 */
import { useEffect, useRef, useState } from 'react'
import { Link, Navigate, useSearchParams } from 'react-router-dom'
import { isAxiosError } from 'axios'
import {
  Button,
  Input,
  Textarea,
  Label,
  Select,
  SelectTrigger,
  SelectValue,
  SelectContent,
  SelectItem,
} from '@therecommerce-develop/ds-ui'
import { Icon } from '../components/layout/Icon'
import { findMenuItem } from '../components/layout/menu'
import { COMPANY } from '../components/layout/siteContent'
import { PageHead, SubPageFrame } from '../components/subpage/SubPageFrame'
import { SubIcon } from '../components/subpage/SubIcon'
import { useAuth } from '../context/AuthContext'
import {
  getInquiryAttachmentRules,
  getInquiryTypes,
  getMyProfile,
  submitInquiry,
  type InquiryAttachmentRules,
  type InquiryTypeItem,
} from '../api/client'
import { INQUIRY_MAX, INQUIRY_TEXT } from '../data/supportContent'
import { formatSize } from '../utils/fileSize'
import { trackConversion } from '../utils/adTracking'

const PLACE = findMenuItem('support', 'inquiry')

const EMPTY_FORM = { name: '', email: '', typeCode: '', title: '', content: '' }

const BYTES_PER_MB = 1024 * 1024

// 서버와 같이 끝의 점과 공백을 버리고 본다. Windows 가 "a.exe." 도 exe 로 실행하기 때문이다
function extensionOf(name: string) {
  const trimmed = name.replace(/[. ]+$/, '')
  const dot = trimmed.lastIndexOf('.')
  return dot < 0 ? '' : trimmed.slice(dot + 1).toLowerCase()
}

/** 주소로 채운 값. 고객이 고치면 그 칸은 채운 표시를 거둔다 */
interface Prefilled {
  typeCode?: string
  title?: string
  content?: string
}

function FieldLabel({ htmlFor, children }: { htmlFor: string; children: string }) {
  return <Label htmlFor={htmlFor} className="wj-reset fl">{children}<span className="rq">*</span></Label>
}

export default function SupportPage() {
  const { isAuthenticated } = useAuth()
  const [params] = useSearchParams()
  const formRef = useRef<HTMLElement>(null)
  const [types, setTypes] = useState<InquiryTypeItem[]>([])
  const [typesFailed, setTypesFailed] = useState(false)
  const [form, setForm] = useState(EMPTY_FORM)
  const [prefilled, setPrefilled] = useState<Prefilled | null>(null)
  const [sending, setSending] = useState(false)
  const [sendError, setSendError] = useState<string | null>(null)
  const [sentTo, setSentTo] = useState<string | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)
  const [rules, setRules] = useState<InquiryAttachmentRules | null>(null)
  const [rulesFailed, setRulesFailed] = useState(false)
  const [files, setFiles] = useState<File[]>([])
  const [fileErrors, setFileErrors] = useState<string[]>([])

  // 주소로 넘어온 유형이 쓰는 유형이면 고르고, 아니면 목록 첫 번째를 고른다
  const defaultTypeCode = (list: InquiryTypeItem[]) => {
    const wanted = params.get('type')
    return list.find((t) => t.code === wanted)?.code ?? list[0]?.code ?? ''
  }

  useEffect(() => {
    const wantedType = params.get('type')
    const wantedTitle = params.get('title')
    const wantedContent = params.get('content')
    getInquiryTypes()
      .then((res) => {
        const title = wantedTitle ? wantedTitle.slice(0, INQUIRY_MAX.title) : undefined
        const content = wantedContent ? wantedContent.slice(0, INQUIRY_MAX.content) : undefined
        const typeCode = res.data.some((t) => t.code === wantedType) ? wantedType ?? undefined : undefined
        setTypes(res.data)
        setForm((prev) => ({ ...prev, typeCode: defaultTypeCode(res.data), title: title ?? prev.title, content: content ?? prev.content }))
        if (typeCode || title || content) {
          setPrefilled({ typeCode, title, content })
          formRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
        }
      })
      .catch(() => setTypesFailed(true))
    // 주소 값은 처음 열 때 한 번만 채운다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    if (!isAuthenticated) return
    getMyProfile()
      .then((res) => {
        const me = res.data as { email?: string; contactPerson?: string; companyName?: string }
        setForm((prev) => ({
          ...prev,
          name: prev.name || me.contactPerson || me.companyName || '',
          email: prev.email || me.email || '',
        }))
      })
      .catch(() => undefined)
    getInquiryAttachmentRules()
      .then((res) => setRules(res.data))
      .catch(() => setRulesFailed(true))
  }, [isAuthenticated])

  if (!PLACE) return <Navigate to="/" replace />
  const { group, item } = PLACE
  const t = INQUIRY_TEXT
  const ft = t.files

  // 넣으려는 파일 가운데 어긋난 것만 빼고 넣는다. 이름과 크기가 같은 파일은 이미 넣은 것으로 본다
  const addFiles = (picked: File[]) => {
    if (!rules) return
    const next = [...files]
    // 한 번에 여러 파일을 넣으면 거른 파일마다 이유를 남겨, 무엇이 빠졌는지 고객이 알게 한다
    const errors: string[] = []
    for (const f of picked) {
      if (next.some((x) => x.name === f.name && x.size === f.size)) continue
      if (f.size === 0) errors.push(ft.empty(f.name))
      else if (rules.blockedExtensions.includes(extensionOf(f.name))) errors.push(ft.blocked(f.name))
      else if (f.size > rules.maxMb * BYTES_PER_MB) errors.push(ft.tooLarge(rules.maxMb, f.name))
      else if (next.length >= rules.maxFiles) errors.push(ft.tooMany(rules.maxFiles))
      else next.push(f)
    }
    setFiles(next)
    setFileErrors([...new Set(errors)])
  }

  const onPick = (e: React.ChangeEvent<HTMLInputElement>) => {
    addFiles(Array.from(e.target.files ?? []))
    // 지운 파일을 다시 넣을 수 있게 비운다
    e.target.value = ''
  }

  const removeFile = (index: number) => {
    setFiles((prev) => prev.filter((_, i) => i !== index))
    setFileErrors([])
  }

  const sendErrorText = (err: unknown) => {
    if (!isAxiosError(err)) return t.sendFailed
    if (err.response?.status === 413) return ft.tooBig
    switch ((err.response?.data as { error?: string } | undefined)?.error) {
      case 'INQUIRY_ATTACHMENT_LOGIN_REQUIRED': return ft.loginLost
      case 'INQUIRY_ATTACHMENT_TOO_MANY': return ft.tooMany(rules?.maxFiles ?? files.length)
      case 'INQUIRY_ATTACHMENT_TOO_LARGE': return ft.tooLarge(rules?.maxMb ?? 0)
      case 'INQUIRY_ATTACHMENT_BLOCKED': return ft.blocked()
      case 'INQUIRY_ATTACHMENT_EMPTY': return ft.empty()
      case 'INQUIRY_ATTACHMENT_NAME_INVALID': return ft.nameInvalid
      default: return t.sendFailed
    }
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    setSending(true)
    setSendError(null)
    submitInquiry(form, isAuthenticated ? files : [])
      .then(() => {
        trackConversion('inquiry')
        setSentTo(form.email)
      })
      .catch((err) => setSendError(sendErrorText(err)))
      .finally(() => setSending(false))
  }

  const startNew = () => {
    setSentTo(null)
    setPrefilled(null)
    setFiles([])
    setFileErrors([])
    setForm((prev) => ({ ...EMPTY_FORM, name: prev.name, email: prev.email, typeCode: types[0]?.code ?? '' }))
  }

  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
    setForm((prev) => ({ ...prev, [k]: e.target.value }))

  const filled = (k: keyof Prefilled) =>
    prefilled?.[k] !== undefined && prefilled[k] === form[k] ? ' fill' : ''

  return (
    <SubPageFrame group={group} item={item}>
      <PageHead title={t.title} desc={t.desc} />
      <div className="sup">
        <section ref={formRef} className="cbx pad">
          {sentTo ? (
            <div className="done" role="status">
              <div className="icn"><Icon name="okc" /></div>
              <b>{t.doneTitle}</b>
              <span>{t.doneDesc(sentTo)}</span>
              <Button type="button" className="wj-reset bigb o" onClick={startNew}>{t.again}</Button>
            </div>
          ) : (
            <form onSubmit={handleSubmit}>
              {prefilled && (
                <div className="msg good" role="status"><Icon name="okc" />{t.prefilled}</div>
              )}
              <div className="cols2">
                <div className="fld">
                  <FieldLabel htmlFor="inq-name">{t.label.name}</FieldLabel>
                  <Input id="inq-name" className="wj-reset in" value={form.name} onChange={set('name')} placeholder={t.placeholder.name} maxLength={INQUIRY_MAX.name} required />
                </div>
                <div className="fld">
                  <FieldLabel htmlFor="inq-email">{t.label.email}</FieldLabel>
                  <Input id="inq-email" className="wj-reset in" type="email" value={form.email} onChange={set('email')} placeholder={t.placeholder.email} maxLength={INQUIRY_MAX.email} required />
                </div>
              </div>
              <div className="fld">
                <FieldLabel htmlFor="inq-type">{t.label.type}</FieldLabel>
                {/* 폼 안의 고르기 칸은 숨은 select 에 값을 먼저 넣는데, 그때 유형 목록이 아직 없으면 빈 값으로 되돌린다.
                    목록이 온 뒤 새로 그려 값과 목록을 한 번에 받게 한다 */}
                <Select
                  key={types.length > 0 ? 'loaded' : 'loading'}
                  value={form.typeCode}
                  onValueChange={(v) => setForm((prev) => ({ ...prev, typeCode: v }))}
                  disabled={types.length === 0}
                >
                  <SelectTrigger id="inq-type" className={`wj-reset in sel2${filled('typeCode')}`}>
                    <SelectValue placeholder={t.placeholder.type} />
                  </SelectTrigger>
                  <SelectContent>
                    {types.map((ty) => <SelectItem key={ty.code} value={ty.code}>{ty.label}</SelectItem>)}
                  </SelectContent>
                </Select>
              </div>
              <div className="fld">
                <FieldLabel htmlFor="inq-title">{t.label.title}</FieldLabel>
                <Input id="inq-title" className={`wj-reset in${filled('title')}`} value={form.title} onChange={set('title')} placeholder={t.placeholder.title} maxLength={INQUIRY_MAX.title} required />
              </div>
              <div className="fld">
                <FieldLabel htmlFor="inq-content">{t.label.content}</FieldLabel>
                <Textarea id="inq-content" className={`wj-reset in ta${filled('content')}`} value={form.content} onChange={set('content')} placeholder={t.placeholder.content} maxLength={INQUIRY_MAX.content} required />
              </div>
              <div className="fld att">
                <Label className="wj-reset fl">{ft.label}</Label>
                {!isAuthenticated ? (
                  <div className="guest">
                    <Icon name="file" />
                    <span>{ft.guest}</span>
                    <Link to="/login" state={{ from: '/support' }}>{ft.login}</Link>
                  </div>
                ) : rulesFailed ? (
                  <div className="msg err" role="alert"><Icon name="alert" /><span>{ft.rulesFailed}</span></div>
                ) : rules && (
                  <>
                    <div className="pickrow">
                      <Button type="button" className="wj-reset bigb o pick" disabled={sending} onClick={() => fileInput.current?.click()}>
                        {ft.pick}
                      </Button>
                      <span className="hint">{ft.rule(rules.maxFiles, rules.maxMb)}</span>
                    </div>
                    <input ref={fileInput} type="file" multiple hidden onChange={onPick} />
                    {files.length > 0 && (
                      <ul>
                        {files.map((f, i) => (
                          <li key={`${f.name}-${f.size}`}>
                            <Icon name="file" />
                            <span className="nm">{f.name}</span>
                            <span className="sz">{formatSize(f.size)}</span>
                            <Button type="button" className="wj-reset rm" disabled={sending} onClick={() => removeFile(i)}>{ft.remove}</Button>
                          </li>
                        ))}
                      </ul>
                    )}
                    {fileErrors.map((message) => (
                      <div key={message} className="msg err" role="alert"><Icon name="alert" /><span>{message}</span></div>
                    ))}
                  </>
                )}
              </div>
              {typesFailed && <div className="msg err" role="alert"><Icon name="alert" /><span>{t.typesFailed}</span></div>}
              {sendError && <div className="msg err" role="alert"><Icon name="alert" /><span>{sendError}</span></div>}
              <Button type="submit" className="wj-reset bigb w" disabled={sending || !form.typeCode}>
                {sending ? t.sending : t.submit}
              </Button>
            </form>
          )}
        </section>
        <aside className="sd">
          <div className="cbx">
            <b className="xtx">{t.mailTitle}</b>
            <p>{t.mailDesc}</p>
            <a className="ml" href={`mailto:${COMPANY.email}`}><SubIcon name="mail" />{COMPANY.email}</a>
          </div>
          <div className="cbx">
            <b className="xtx">{t.shortcutTitle}</b>
            <ul>
              {t.shortcuts.map((s) => (
                <li key={s.to}><Link to={s.to}>{s.label}<Icon name="cr" /></Link></li>
              ))}
            </ul>
          </div>
        </aside>
      </div>
    </SubPageFrame>
  )
}
