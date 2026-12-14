// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createAdTracker, type AdTrackingConfig, type AdWindow } from './adTracking'

const CFG: AdTrackingConfig = {
  siteOrigin: 'https://woojinusbid.com',
  naverWcsId: 's_test',
  googleAdsId: 'AW-1',
  signupLabel: '가입라벨',
  inquiryLabel: '문의라벨',
}

function fakeWindow(hostname = 'woojinusbid.com'): AdWindow {
  return { location: { hostname }, document }
}

const scripts = (part: string) =>
  [...document.head.querySelectorAll('script')].filter((s) => s.src.includes(part)) as HTMLScriptElement[]

function loadNaver(win: AdWindow) {
  win.wcs = { inflow: vi.fn(), trans: vi.fn() }
  win.wcs_do = vi.fn()
  scripts('wcs.naver.net')[0].onload?.(new Event('load'))
}

const settle = () => new Promise((r) => setTimeout(r, 0))

const googleEvents = (win: AdWindow) =>
  (win.dataLayer ?? []).map((a) => Array.from(a as ArrayLike<unknown>)).filter((a) => a[0] === 'event')

beforeEach(() => {
  document.head.innerHTML = ''
  vi.resetModules()
})

describe('CR-224 광고 전환추적', () => {
  it('TC-AD-006 상용주소_값있음_스크립트하나씩', async () => {
    const { initAdTracking } = await import('./adTracking')
    const win = fakeWindow()
    initAdTracking(CFG, win)
    initAdTracking(CFG, win)
    expect(scripts('wcs.naver.net/wcslog.js')).toHaveLength(1)
    expect(scripts('googletagmanager.com/gtag/js?id=AW-1')).toHaveLength(1)
  })

  it('TC-AD-007 다른주소_아무것도안함', async () => {
    for (const host of ['localhost', '59.8.160.12']) {
      const win = fakeWindow(host)
      const tracker = createAdTracker(CFG, win)
      tracker.pageView('/')
      tracker.conversion('signup')
      await settle()
      expect(document.head.querySelectorAll('script')).toHaveLength(0)
      expect(win.dataLayer).toBeUndefined()
    }
  })

  it('TC-AD-008 공통키빔_구글만', () => {
    createAdTracker({ ...CFG, naverWcsId: '' }, fakeWindow())
    expect(scripts('wcs.naver.net')).toHaveLength(0)
    expect(scripts('googletagmanager.com')).toHaveLength(1)
  })

  it('TC-AD-009 회원가입전환_양쪽', async () => {
    const win = fakeWindow()
    const tracker = createAdTracker(CFG, win)
    loadNaver(win)
    tracker.conversion('signup')
    await settle()
    expect(win.wcs!.trans).toHaveBeenCalledTimes(1)
    expect(win.wcs!.trans).toHaveBeenCalledWith({ type: 'sign_up' })
    expect(win.wcs!.inflow).toHaveBeenCalledWith('woojinusbid.com')
    expect(googleEvents(win)).toEqual([['event', 'conversion', { send_to: 'AW-1/가입라벨' }]])
  })

  it('TC-AD-010 문의전환_양쪽', async () => {
    const win = fakeWindow()
    const tracker = createAdTracker(CFG, win)
    loadNaver(win)
    tracker.conversion('inquiry')
    await settle()
    expect(win.wcs!.trans).toHaveBeenCalledWith({ type: 'lead' })
    expect(googleEvents(win)).toEqual([['event', 'conversion', { send_to: 'AW-1/문의라벨' }]])
  })

  it('TC-AD-011 구글라벨빔_네이버만', async () => {
    const win = fakeWindow()
    const tracker = createAdTracker({ ...CFG, signupLabel: ' ' }, win)
    loadNaver(win)
    tracker.conversion('signup')
    await settle()
    expect(win.wcs!.trans).toHaveBeenCalledTimes(1)
    expect(googleEvents(win)).toEqual([])
  })

  it('TC-AD-012 불러오기전_전환_불러온뒤보냄', async () => {
    const win = fakeWindow()
    const tracker = createAdTracker(CFG, win)
    tracker.conversion('signup')
    await settle()
    loadNaver(win)
    await settle()
    expect(win.wcs!.trans).toHaveBeenCalledTimes(1)
    expect(win.wcs!.trans).toHaveBeenCalledWith({ type: 'sign_up' })
  })

  it('TC-AD-013 불러오기실패_버림', async () => {
    const win = fakeWindow()
    const tracker = createAdTracker(CFG, win)
    scripts('wcs.naver.net')[0].onerror?.(new Event('error'))
    win.wcs = { inflow: vi.fn(), trans: vi.fn() }
    tracker.conversion('signup')
    await settle()
    expect(win.wcs.trans).not.toHaveBeenCalled()
  })

  it('TC-AD-014 주소바뀜_페이지보기', async () => {
    const win = fakeWindow()
    const tracker = createAdTracker(CFG, win)
    loadNaver(win)
    tracker.pageView('/pricing')
    tracker.pageView('/pricing')
    tracker.pageView('/faq')
    await settle()
    expect(win.wcs_do).toHaveBeenCalledTimes(2)
  })
})
