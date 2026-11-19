/**
 * CR-207 관리자 등급별 메뉴 권한. 메뉴 띠와 화면 주소의 짝, 서버 권한 오류를 화면이 할 일로 가르는 규칙.
 * 메뉴 이름은 서버 AdminMenu 와 같고, 순서는 메뉴 띠 순서다 (T3-1 AdminMenu, T3-3 「메뉴 띠와 권한 없음」).
 */
import {
  ChartLine,
  FilePenLine,
  FileText,
  FolderLock,
  Headset,
  Images,
  Inbox,
  MapPin,
  Megaphone,
  SatelliteDish,
  ShieldCheck,
  Trophy,
  Users,
  type LucideIcon,
} from 'lucide-react'

export type AdminMenu =
  | 'DASHBOARD'
  | 'MEMBERS'
  | 'BID_REQUESTS'
  | 'OPPORTUNITIES'
  | 'NOTICES'
  | 'COLLECTION'
  | 'BASES'
  | 'SITE_PHOTOS'
  | 'TEMPLATES'
  | 'RFP_SAMPLES'
  | 'SHARED_FILES'
  | 'INQUIRIES'
  | 'ADMIN_PERMISSIONS'

export interface NavItem {
  menu: AdminMenu
  to: string
  icon: LucideIcon
  label: string
  exact?: boolean
}

export const NAV: NavItem[] = [
  { menu: 'DASHBOARD', to: '/', icon: ChartLine, label: '대시보드', exact: true },
  { menu: 'MEMBERS', to: '/members', icon: Users, label: '회원 관리' },
  { menu: 'BID_REQUESTS', to: '/bid-requests', icon: FilePenLine, label: '입찰 요청 관리' },
  { menu: 'OPPORTUNITIES', to: '/opportunities', icon: Inbox, label: '원본 공고' },
  { menu: 'NOTICES', to: '/notices', icon: Megaphone, label: '공고문 관리' },
  { menu: 'COLLECTION', to: '/collection', icon: SatelliteDish, label: 'SAM.gov 수집' },
  { menu: 'BASES', to: '/bases', icon: MapPin, label: '기지 관리' },
  { menu: 'SITE_PHOTOS', to: '/site-photos', icon: Images, label: '고객 화면 사진' },
  { menu: 'TEMPLATES', to: '/templates', icon: FileText, label: '문서 템플릿' },
  { menu: 'RFP_SAMPLES', to: '/rfp-samples', icon: Trophy, label: '성공 제안서 패턴' },
  { menu: 'SHARED_FILES', to: '/shared-files', icon: FolderLock, label: '자료실' },
  { menu: 'INQUIRIES', to: '/inquiries', icon: Headset, label: '1:1 문의' },
  { menu: 'ADMIN_PERMISSIONS', to: '/admin-permissions', icon: ShieldCheck, label: '관리자 권한' },
]

/** 등급에 줄 수 있는 메뉴. 관리자 권한은 수퍼관리자 등급만 연다 */
export const GRANTABLE_NAV = NAV.filter((n) => n.menu !== 'ADMIN_PERMISSIONS')

export const menuLabel = (menu: string) => NAV.find((n) => n.menu === menu)?.label ?? menu

/** 등급이 여는 메뉴만, 메뉴 띠 순서 그대로 */
export function visibleNav(menus: readonly string[]): NavItem[] {
  const open = new Set(menus)
  return NAV.filter((n) => open.has(n.menu))
}

/** 화면 주소가 속한 메뉴. 문서 편집과 제안서 Section 화면은 입찰 상세에서 들어가므로 입찰 요청 관리에 속한다 */
export function menuForPath(pathname: string): AdminMenu | null {
  if (pathname.startsWith('/documents/')) return 'BID_REQUESTS'
  const item = NAV.find(({ to, exact }) =>
    exact ? pathname === to : pathname === to || pathname.startsWith(`${to}/`))
  return item?.menu ?? null
}

/** `/` 로 들어왔는데 대시보드가 없을 때 갈 주소. 메뉴가 하나도 없으면 null */
export const firstPath = (menus: readonly string[]) => visibleNav(menus)[0]?.to ?? null

export const MENU_FORBIDDEN_TOAST = '이 메뉴를 쓸 권한이 없습니다'
export const NOT_ADMIN_NOTICE = '관리자 계정이 아닙니다'

export interface FailureEffects {
  toastError: (message: string) => void
  reloadAccess: () => void
  clearToken: () => void
  goLogin: (notice?: string) => void
}

/**
 * 서버 응답 실패 가운데 권한에 걸린 것을 가른다 (T3-4 CR-207 데이터 로딩 1, 시나리오 4).
 * 메뉴 권한에 막히면 토스트와 함께 권한을 다시 읽어 메뉴 띠를 고치고, 내 권한 읽기가 403 이면 관리자가 아니므로
 * 토큰을 지우고 로그인 화면으로 보낸다. 401 은 지금처럼 로그인 화면이다. 로그인 요청 자체의 실패는 로그인 화면이 다룬다.
 */
export function handleAuthFailure(
  status: number | undefined,
  error: string | undefined,
  url: string,
  fx: FailureEffects,
): void {
  if (url.includes('/auth/')) return
  if (status === 401) {
    fx.clearToken()
    fx.goLogin()
  } else if (status === 403 && error === 'ADMIN_MENU_FORBIDDEN') {
    fx.toastError(MENU_FORBIDDEN_TOAST)
    fx.reloadAccess()
  } else if (status === 403 && /\/admin\/me$/.test(url)) {
    fx.clearToken()
    fx.goLogin(NOT_ADMIN_NOTICE)
  } else if (status === 403) {
    // 관리자에서 해제된 사람은 다른 화면 요청도 코드 없는 403 을 받는다. 내 권한을 다시 읽어 그 403 이 로그인 화면으로 보낸다
    fx.reloadAccess()
  }
}

/** 권한을 다시 읽으라는 창 이벤트. 서버 응답을 받는 곳과 메뉴 띠가 떨어져 있어 이벤트로 잇는다 */
export const ADMIN_ACCESS_CHANGED = 'admin-access-changed'

export const notifyAdminAccessChanged = () => window.dispatchEvent(new Event(ADMIN_ACCESS_CHANGED))

const LOGIN_NOTICE_KEY = 'adminLoginNotice'

/** 로그인 화면으로 보내며 남길 안내. 화면을 새로 열어도 한 번 보이게 세션 저장소에 둔다 */
export function setLoginNotice(notice: string) {
  try {
    sessionStorage.setItem(LOGIN_NOTICE_KEY, notice)
  } catch {
    // 저장소를 막은 브라우저는 안내 없이 로그인 화면만 연다
  }
}

export function peekLoginNotice(): string {
  try {
    return sessionStorage.getItem(LOGIN_NOTICE_KEY) ?? ''
  } catch {
    return ''
  }
}

export function clearLoginNotice() {
  try {
    sessionStorage.removeItem(LOGIN_NOTICE_KEY)
  } catch {
    // 지우지 못하면 다음에 로그인 화면을 열 때 한 번 더 보인다
  }
}
