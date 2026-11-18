import { useEffect, useState, type ReactNode } from 'react'
import { Navigate, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { LogOut } from 'lucide-react'
import { Button } from '@therecommerce-develop/ds-ui'
import { getAdminInquiryCounts } from '../api/client'
import { INQUIRY_COUNTS_CHANGED } from './inquiryCounts'
import { useAdminAccess } from './adminAccessContext'
import { firstPath, menuForPath, menuLabel, visibleNav } from './adminMenus'
import { Loading } from './LoadState'
import { ToneBadge } from './StateBadge'

const T = {
  forbidden: '이 메뉴를 열 권한이 없습니다. 수퍼관리자에게 요청하세요.',
  noMenu: '열 수 있는 메뉴가 없습니다. 수퍼관리자에게 요청하세요.',
  loadFail: '권한을 불러오지 못했습니다',
  retry: '다시 시도',
  logout: '로그아웃',
}

function Notice({ children }: { children: ReactNode }) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-24 text-center text-sm text-muted-foreground">
      {children}
    </div>
  )
}

export default function Layout() {
  const navigate = useNavigate()
  const location = useLocation()
  const { state, reload } = useAdminAccess()
  const menus = state.status === 'ready' ? state.me.menus : []
  const nav = visibleNav(menus)
  const canInquiries = menus.includes('INQUIRIES')
  // CR-132: 1:1 문의 미답변 건수. 읽지 못하면 숫자를 감춘다. CR-207: 1:1 문의 메뉴가 있을 때만 읽는다
  const [unanswered, setUnanswered] = useState<number | null>(null)

  useEffect(() => {
    // 메뉴가 없으면 숫자를 보일 1:1 문의 메뉴도 없어 지난 값을 지우지 않는다
    if (!canInquiries) return
    const refresh = () =>
      getAdminInquiryCounts()
        .then((res) => setUnanswered(res.data.received))
        .catch(() => setUnanswered(null))
    refresh()
    window.addEventListener(INQUIRY_COUNTS_CHANGED, refresh)
    return () => window.removeEventListener(INQUIRY_COUNTS_CHANGED, refresh)
  }, [location.pathname, canInquiries])

  const handleLogout = () => {
    localStorage.removeItem('adminToken')
    navigate('/login')
  }

  const menu = menuForPath(location.pathname)

  // 열 수 없는 메뉴의 화면은 그리지 않아 그 화면의 서버 기능도 부르지 않는다 (T3-4 CR-207 시나리오 2, 3)
  let body: ReactNode
  if (state.status === 'loading') {
    body = <Loading />
  } else if (state.status === 'failed') {
    body = (
      <Notice>
        {T.loadFail}
        <Button variant="outline" size="sm" onClick={reload}>{T.retry}</Button>
      </Notice>
    )
  } else if (location.pathname === '/' && !menus.includes('DASHBOARD')) {
    const first = firstPath(menus)
    body = first ? (
      <Navigate to={first} replace />
    ) : (
      <Notice>
        {T.noMenu}
        <Button variant="outline" size="sm" onClick={handleLogout}>{T.logout}</Button>
      </Notice>
    )
  } else if (menu && !menus.includes(menu)) {
    body = <Notice>{T.forbidden}</Notice>
  } else {
    body = <Outlet />
  }

  return (
    <div className="flex h-screen bg-muted overflow-hidden">
      <aside className="w-60 bg-sidebar flex-shrink-0 flex flex-col">
        <div className="px-6 py-5 border-b border-white/10">
          <div className="text-white font-bold text-lg">Bidding Agency</div>
          <div className="text-white/50 text-xs mt-0.5">Admin Console</div>
        </div>

        <nav className="flex-1 px-3 py-4 space-y-0.5 overflow-y-auto">
          {nav.map(({ to, icon: Icon, label, exact }) => (
            <NavLink
              key={to}
              to={to}
              end={exact}
              className={({ isActive }) =>
                `flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm transition-colors ${
                  isActive
                    ? 'bg-secondary text-white font-medium'
                    : 'text-white/70 hover:bg-white/10 hover:text-white'
                }`
              }
            >
              <Icon className="size-4 shrink-0" />
              {label}
              {to === '/inquiries' && !!unanswered && (
                <span className="ml-auto bg-danger text-white text-[11px] font-bold rounded-full px-[7px] py-px">
                  {unanswered}
                </span>
              )}
            </NavLink>
          ))}
        </nav>

        <div className="px-3 py-4 border-t border-white/10">
          <Button
            variant="ghost"
            onClick={handleLogout}
            className="w-full justify-start gap-3 px-3 py-2.5 h-auto rounded-lg text-sm font-normal text-white/70 hover:bg-white/10 hover:text-white"
          >
            <LogOut className="size-4 shrink-0" />
            {T.logout}
          </Button>
        </div>
      </aside>

      <div className="flex-1 flex flex-col overflow-hidden">
        <header className="h-14 bg-white border-b border-border flex items-center px-6 flex-shrink-0">
          <h1 className="text-base font-semibold text-foreground">{menu ? menuLabel(menu) : ''}</h1>
          {state.status === 'ready' && (
            <div className="ms-auto flex items-center gap-2 text-sm text-muted-foreground">
              <span>{state.me.email}</span>
              <ToneBadge tone="gray">{state.me.gradeName}</ToneBadge>
            </div>
          )}
        </header>
        <main className="flex-1 overflow-y-auto">
          <div className="space-y-4 px-6 pt-3 pb-6">
            {body}
          </div>
        </main>
      </div>
    </div>
  )
}
