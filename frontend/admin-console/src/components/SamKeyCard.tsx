import { useCallback, useEffect, useState } from 'react'
import { CircleCheck, ExternalLink, KeyRound, TriangleAlert } from 'lucide-react'
import {
  Alert,
  AlertDescription,
  AlertIcon,
  Button,
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
  Dialog,
  DialogBody,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  FieldError,
  Input,
  Label,
  Spinner,
} from '@therecommerce-develop/ds-ui'
import { getSamKey, replaceSamKey, type SamKeyStatus } from '../api/client'
import { ToneBadge } from './StateBadge'

// CR-203 SAM 키 교체(T3-4). 서버 오류 코드마다 문구를 고른다
const TEXT = {
  title: 'SAM 키',
  desc: 'SAM.gov 공고를 모을 때 쓰는 공개 API 키입니다. 만료 전에 새 키로 바꿉니다.',
  loadFail: 'SAM 키 정보를 불러오지 못했습니다.',
  missing: 'SAM 키가 없어 공고를 모으지 못합니다',
  key: '지금 키',
  registeredAt: '등록일',
  registeredBy: '등록한 관리자',
  movedFromServer: '서버 설정에서 옮김',
  expiresOn: '만료 예정일',
  daysLeft: (d: number) => `${d}일 남음`,
  expired: '만료됨',
  replace: '키 교체',
  dialogTitle: 'SAM 키 교체',
  dialogDesc: 'SAM.gov 에서 새 키를 받아 아래 칸에 붙여 넣고 저장하세요. 로그인과 인증번호는 SAM.gov 화면에서 직접 넣습니다.',
  openIssue: 'SAM.gov 키 발급 화면 열기',
  guideTitle: '어디를 누르는지',
  guideOpen: '그림을 누르면 크게 봅니다.',
  inputLabel: '새 SAM 키',
  inputPlaceholder: 'SAM- 로 시작하는 키를 붙여 넣기',
  checking: 'SAM.gov 에 확인하는 중',
  save: '저장',
  cancel: '닫기',
  saved: (expiresOn: string) => `새 키로 바꿨습니다. 만료 예정일 ${expiresOn}`,
  errors: {
    SAM_KEY_EMPTY: 'SAM 키를 붙여 넣어 주세요.',
    SAM_KEY_REJECTED: 'SAM.gov 가 이 키를 받지 않았습니다. 복사한 키가 맞는지 확인해 주세요. 지금 키는 그대로입니다',
    SAM_KEY_UNVERIFIED: 'SAM.gov 에 닿지 않아 키를 확인하지 못했습니다. 잠시 뒤 다시 저장해 주세요. 지금 키는 그대로입니다',
  } as Record<string, string>,
  saveFail: '저장하지 못했습니다. 지금 키는 그대로입니다',
}

// 안내 그림은 SAM.gov 화면을 찍은 것이다. SAM.gov 키 화면으로 바로 가지 못할 때 어디를 누르는지 보인다
const GUIDE_STEPS = [
  { src: 'sam-key-guide/step-1.png', caption: '1. SAM.gov 에 로그인하고 오른쪽 위 내 이름 메뉴에서 Account Details 를 엽니다.' },
  { src: 'sam-key-guide/step-2.png', caption: '2. Public API Key 칸에서 새 키를 받습니다. 비밀번호와 메일로 온 인증번호를 넣습니다.' },
  { src: 'sam-key-guide/step-3.png', caption: '3. 나온 키를 복사해 이 창의 새 SAM 키 칸에 붙여 넣습니다.' },
]

function GuideStep({ src, caption }: { src: string; caption: string }) {
  const [missing, setMissing] = useState(false)
  const url = `${import.meta.env.BASE_URL}${src}`
  return (
    <li className="space-y-1.5">
      <p className="text-sm text-foreground">{caption}</p>
      {!missing && (
        <a href={url} target="_blank" rel="noreferrer" className="block overflow-hidden rounded-md border border-border">
          <img src={url} alt={caption} className="w-full" onError={() => setMissing(true)} />
        </a>
      )}
    </li>
  )
}

function errorText(e: unknown): string {
  const code = (e as { response?: { data?: { error?: string } } })?.response?.data?.error
  return (code && TEXT.errors[code]) || TEXT.saveFail
}

export default function SamKeyCard() {
  const [status, setStatus] = useState<SamKeyStatus | null>(null)
  const [loadError, setLoadError] = useState('')
  const [open, setOpen] = useState(false)
  const [value, setValue] = useState('')
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState('')
  const [savedMessage, setSavedMessage] = useState('')

  const load = useCallback(async () => {
    try {
      const { data } = await getSamKey()
      setStatus(data)
      setLoadError('')
    } catch {
      setLoadError(TEXT.loadFail)
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  const close = () => {
    setOpen(false)
    setValue('')
    setSaveError('')
  }

  const save = async () => {
    setSaving(true)
    setSaveError('')
    try {
      const { data } = await replaceSamKey(value)
      close()
      setSavedMessage(TEXT.saved(data.expiresOn ?? ''))
      await load()
    } catch (e) {
      setSaveError(errorText(e))
    } finally {
      setSaving(false)
    }
  }

  const days = status?.daysRemaining ?? null
  const tone = days === null ? 'gray' : days < 0 ? 'destructive'
    : status?.alertFromDays != null && days <= status.alertFromDays ? 'warning' : 'success'

  return (
    <div className="max-w-lg space-y-3">
      {savedMessage && (
        <Alert variant="success" appearance="light">
          <AlertIcon>
            <CircleCheck />
          </AlertIcon>
          <AlertDescription>{savedMessage}</AlertDescription>
        </Alert>
      )}

      <Card>
        <CardHeader className="py-3">
          <div className="flex items-center gap-3">
            <div className="flex size-10 shrink-0 items-center justify-center rounded-lg bg-blue-50">
              <KeyRound className="size-4 text-blue-600" />
            </div>
            <div className="space-y-1">
              <CardTitle>{TEXT.title}</CardTitle>
              <CardDescription>{TEXT.desc}</CardDescription>
            </div>
          </div>
        </CardHeader>
        <CardContent className="space-y-4 py-4">
          {loadError && (
            <Alert variant="destructive" appearance="light">
              <AlertIcon>
                <TriangleAlert />
              </AlertIcon>
              <AlertDescription>{loadError}</AlertDescription>
            </Alert>
          )}
          {status && !status.registered && (
            <Alert variant="destructive" appearance="light">
              <AlertIcon>
                <TriangleAlert />
              </AlertIcon>
              <AlertDescription>{TEXT.missing}</AlertDescription>
            </Alert>
          )}
          {status?.registered && (
            <dl className="grid grid-cols-[max-content_1fr] gap-x-4 gap-y-2 text-sm">
              <dt className="text-muted-foreground">{TEXT.key}</dt>
              <dd className="font-mono text-foreground">{status.maskedKey}</dd>
              <dt className="text-muted-foreground">{TEXT.registeredAt}</dt>
              <dd className="text-foreground">{status.registeredAt?.slice(0, 10)}</dd>
              <dt className="text-muted-foreground">{TEXT.registeredBy}</dt>
              <dd className="text-foreground">{status.registeredByName ?? TEXT.movedFromServer}</dd>
              <dt className="text-muted-foreground">{TEXT.expiresOn}</dt>
              <dd className="flex items-center gap-2 text-foreground">
                {status.expiresOn}
                {days !== null && (
                  <ToneBadge tone={tone}>{days < 0 ? TEXT.expired : TEXT.daysLeft(days)}</ToneBadge>
                )}
              </dd>
            </dl>
          )}
          <Button variant="primary" onClick={() => setOpen(true)} disabled={!status && !loadError}>
            <KeyRound />
            {TEXT.replace}
          </Button>
        </CardContent>
      </Card>

      <Dialog open={open} onOpenChange={(o) => { if (!o && !saving) close() }}>
        <DialogContent className="max-w-2xl">
          <DialogHeader>
            <DialogTitle>{TEXT.dialogTitle}</DialogTitle>
          </DialogHeader>
          <DialogBody className="space-y-4">
            <p className="text-sm text-muted-foreground">{TEXT.dialogDesc}</p>
            {status?.issueUrl && (
              <Button
                variant="outline"
                onClick={() => window.open(status.issueUrl ?? '', '_blank', 'noopener,noreferrer')}
              >
                <ExternalLink />
                {TEXT.openIssue}
              </Button>
            )}
            <div className="space-y-2">
              <p className="text-sm font-medium text-foreground">{TEXT.guideTitle}</p>
              <p className="text-xs text-muted-foreground">{TEXT.guideOpen}</p>
              <ol className="space-y-3">
                {GUIDE_STEPS.map((s) => <GuideStep key={s.src} src={s.src} caption={s.caption} />)}
              </ol>
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="sam-key-input">{TEXT.inputLabel}</Label>
              {/* 비밀번호로 보지 않게 글자 칸으로 두고 자동 채움을 끈다(T3-4) */}
              <Input
                id="sam-key-input"
                name="sam-api-key"
                type="text"
                autoComplete="off"
                spellCheck={false}
                data-1p-ignore
                data-lpignore="true"
                placeholder={TEXT.inputPlaceholder}
                value={value}
                onChange={(e) => { setValue(e.target.value); setSaveError('') }}
                disabled={saving}
              />
              <FieldError>{saveError}</FieldError>
            </div>
          </DialogBody>
          <DialogFooter>
            <Button variant="outline" onClick={close} disabled={saving}>
              {TEXT.cancel}
            </Button>
            <Button variant="primary" onClick={save} disabled={saving || value.trim() === ''}>
              {saving && <Spinner />}
              {saving ? TEXT.checking : TEXT.save}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
