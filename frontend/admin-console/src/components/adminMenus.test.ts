import { describe, expect, it, vi } from 'vitest'
import {
  MENU_FORBIDDEN_TOAST,
  NAV,
  NOT_ADMIN_NOTICE,
  firstPath,
  handleAuthFailure,
  menuForPath,
  visibleNav,
  type FailureEffects,
} from './adminMenus'

const ALL_MENUS = NAV.map((n) => n.menu)

describe('TC-PERM-031 메뉴 띠는 등급이 여는 메뉴만 순서대로', () => {
  it('문의와 회원 관리 등급은 회원 관리, 1:1 문의 순서이고 첫 화면은 회원 관리', () => {
    const menus = ['INQUIRIES', 'MEMBERS']
    expect(visibleNav(menus).map((n) => n.label)).toEqual(['회원 관리', '1:1 문의'])
    expect(firstPath(menus)).toBe('/members')
  })

  it('메뉴가 없는 등급은 갈 첫 화면이 없다', () => {
    expect(visibleNav([])).toEqual([])
    expect(firstPath([])).toBeNull()
  })

  it('수퍼관리자는 13개이고 관리자 권한이 맨 아래', () => {
    const nav = visibleNav(ALL_MENUS)
    expect(nav).toHaveLength(13)
    expect(nav.at(-1)?.label).toBe('관리자 권한')
    expect(firstPath(ALL_MENUS)).toBe('/')
  })

  it('상세 주소와 문서 편집 주소도 메뉴에 속한다', () => {
    expect(menuForPath('/')).toBe('DASHBOARD')
    expect(menuForPath('/members')).toBe('MEMBERS')
    expect(menuForPath('/notices/abc')).toBe('NOTICES')
    expect(menuForPath('/bid-requests/1')).toBe('BID_REQUESTS')
    expect(menuForPath('/documents/1/edit')).toBe('BID_REQUESTS')
    expect(menuForPath('/documents/1/sections')).toBe('BID_REQUESTS')
    expect(menuForPath('/admin-permissions')).toBe('ADMIN_PERMISSIONS')
    expect(menuForPath('/memberships')).toBeNull()
  })
})

function effects(): FailureEffects & { [K in keyof FailureEffects]: ReturnType<typeof vi.fn> } {
  return { toastError: vi.fn(), reloadAccess: vi.fn(), clearToken: vi.fn(), goLogin: vi.fn() }
}

describe('TC-PERM-028 권한 오류 가르기', () => {
  it('메뉴 권한에 막히면 토스트와 함께 권한을 다시 읽고 로그인은 그대로', () => {
    const fx = effects()
    handleAuthFailure(403, 'ADMIN_MENU_FORBIDDEN', '/admin/notices', fx)
    expect(fx.toastError).toHaveBeenCalledWith(MENU_FORBIDDEN_TOAST)
    expect(fx.reloadAccess).toHaveBeenCalledOnce()
    expect(fx.clearToken).not.toHaveBeenCalled()
    expect(fx.goLogin).not.toHaveBeenCalled()
  })

  it('내 권한 읽기가 코드 없이 403 이면 관리자가 아니므로 토큰을 지우고 안내와 함께 로그인 화면', () => {
    const fx = effects()
    handleAuthFailure(403, undefined, '/admin/me', fx)
    expect(fx.clearToken).toHaveBeenCalledOnce()
    expect(fx.goLogin).toHaveBeenCalledWith(NOT_ADMIN_NOTICE)
    expect(fx.toastError).not.toHaveBeenCalled()
  })

  it('401 은 지금처럼 로그인 화면', () => {
    const fx = effects()
    handleAuthFailure(401, undefined, '/admin/members', fx)
    expect(fx.clearToken).toHaveBeenCalledOnce()
    expect(fx.goLogin).toHaveBeenCalledWith()
  })

  it('다른 화면의 코드 없는 403 은 관리자에서 해제됐는지 내 권한을 다시 읽어 본다', () => {
    const fx = effects()
    handleAuthFailure(403, undefined, '/admin/inquiries', fx)
    expect(fx.reloadAccess).toHaveBeenCalledOnce()
    expect(fx.toastError).not.toHaveBeenCalled()
    expect(fx.clearToken).not.toHaveBeenCalled()
    expect(fx.goLogin).not.toHaveBeenCalled()
  })

  it('로그인 요청 실패는 로그인 화면이 다룬다', () => {
    const fx = effects()
    handleAuthFailure(401, undefined, '/auth/login', fx)
    handleAuthFailure(403, undefined, '/auth/login', fx)
    for (const f of Object.values(fx)) expect(f).not.toHaveBeenCalled()
  })
})
