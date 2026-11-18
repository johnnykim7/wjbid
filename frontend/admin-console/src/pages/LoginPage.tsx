import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Alert, AlertDescription, Button, Card, CardContent, Checkbox, Input, Label, Spinner } from '@therecommerce-develop/ds-ui'
import { login } from '../api/client'
import { clearLoginNotice, NOT_ADMIN_NOTICE, peekLoginNotice } from '../components/adminMenus'

// CR-200: 아이디 저장. 이메일만 이 브라우저에 두고 비밀번호는 두지 않는다
const SAVED_EMAIL_KEY = 'adminSavedEmail'

// 사생활 보호 창처럼 저장소를 막은 브라우저에서도 로그인은 되어야 한다
const readSavedEmail = () => {
  try {
    return localStorage.getItem(SAVED_EMAIL_KEY) ?? ''
  } catch {
    return ''
  }
}

const writeSavedEmail = (email: string | null) => {
  try {
    if (email) localStorage.setItem(SAVED_EMAIL_KEY, email)
    else localStorage.removeItem(SAVED_EMAIL_KEY)
  } catch {
    // 저장하지 못해도 로그인은 이어 간다
  }
}

export default function LoginPage() {
  const navigate = useNavigate()
  const [email, setEmail] = useState(readSavedEmail)
  const [rememberEmail, setRememberEmail] = useState(() => readSavedEmail() !== '')
  const [password, setPassword] = useState('')
  // CR-207: 관리자가 아니어서 로그인 화면으로 온 경우의 안내
  const [error, setError] = useState(peekLoginNotice)
  const [loading, setLoading] = useState(false)

  useEffect(() => clearLoginNotice(), [])

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError('')
    setLoading(true)
    try {
      const { data } = await login(email, password)
      const roles: string[] = data.roles ?? []
      if (!roles.includes('ROLE_ADMIN')) {
        // 관리자 권한은 메뉴 이름이라 관리자가 아닌 계정은 이 문구로 알린다 (CR-207)
        setError(NOT_ADMIN_NOTICE)
        return
      }
      writeSavedEmail(rememberEmail ? email.trim() : null)
      localStorage.setItem('adminToken', data.accessToken)
      navigate('/')
    } catch (err) {
      const response = (err as { response?: { status?: number; data?: { retryAfterMinutes?: number } } }).response
      setError(response?.status === 429
        ? `비밀번호를 많이 틀려 잠겼습니다. ${response.data?.retryAfterMinutes}분 뒤 다시 시도해 주세요.`
        : '이메일 또는 비밀번호가 올바르지 않습니다.')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="min-h-screen bg-primary flex items-center justify-center">
      <Card className="w-full max-w-sm shadow-2xl">
        <CardContent className="p-10">
          <div className="text-center mb-8">
            <div className="text-2xl font-bold text-primary mb-1">Bidding Agency</div>
            <div className="text-sm text-muted-foreground">Admin Console</div>
          </div>

          <form onSubmit={handleSubmit} className="space-y-4">
            <div className="space-y-1">
              <Label htmlFor="login-email">이메일</Label>
              <Input
                id="login-email"
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
                placeholder="admin@example.com"
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="login-password">비밀번호</Label>
              <Input
                id="login-password"
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                autoFocus={email !== ''}
                placeholder="••••••••"
              />
            </div>
            <div className="flex items-center gap-2">
              <Checkbox
                id="login-remember-email"
                checked={rememberEmail}
                onCheckedChange={(v) => setRememberEmail(v === true)}
              />
              <Label htmlFor="login-remember-email" className="cursor-pointer">아이디 저장</Label>
            </div>

            {error && (
              <Alert variant="destructive" appearance="light">
                <AlertDescription>{error}</AlertDescription>
              </Alert>
            )}

            <Button type="submit" variant="primary" disabled={loading} className="w-full">
              {loading && <Spinner />}
              로그인
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}
