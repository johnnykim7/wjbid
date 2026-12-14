// 네이버 검색광고와 구글 검색광고가 광고로 들어온 방문자의 회원가입과 1:1 문의를 셀 수 있게 전환을 보낸다(CR-224).
// 상용 주소에서만 켜서 테스트 서버와 로컬의 가입이 광고 성과에 섞이지 않게 한다.
// 이름, 이메일, 회사명 같은 개인정보는 어느 쪽에도 보내지 않는다

export type Conversion = 'signup' | 'inquiry'

export interface AdTrackingConfig {
  siteOrigin?: string
  naverWcsId?: string
  googleAdsId?: string
  signupLabel?: string
  inquiryLabel?: string
}

interface NaverWcs {
  inflow: (domain?: string) => void
  trans: (conversion: { type: string }) => void
}

type Gtag = (...args: unknown[]) => void

export interface AdWindow {
  location: { hostname: string }
  document: Document
  wcs?: NaverWcs
  wcs_add?: Record<string, string>
  wcs_do?: () => void
  dataLayer?: unknown[]
  gtag?: Gtag
}

export interface AdTracker {
  pageView: (path: string) => void
  conversion: (kind: Conversion) => void
}

const NAVER_SCRIPT = 'https://wcs.naver.net/wcslog.js'
const GOOGLE_SCRIPT = 'https://www.googletagmanager.com/gtag/js'

// 네이버 전환추적 trans 방식의 전환 유형 이름이다(네이버 웹 전환 추적 설치 가이드)
const NAVER_TYPE: Record<Conversion, string> = { signup: 'sign_up', inquiry: 'lead' }

const OFF: AdTracker = { pageView: () => {}, conversion: () => {} }

const clean = (v?: string) => (v ?? '').trim()

function hostOf(origin: string): string {
  try {
    return new URL(origin).hostname
  } catch {
    return ''
  }
}

function addScript(doc: Document, src: string): Promise<void> {
  return new Promise((resolve, reject) => {
    const el = doc.createElement('script')
    el.async = true
    el.src = src
    el.onload = () => resolve()
    el.onerror = () => reject(new Error(src))
    doc.head.appendChild(el)
  })
}

export function createAdTracker(cfg: AdTrackingConfig, win: AdWindow): AdTracker {
  const host = hostOf(clean(cfg.siteOrigin))
  const naverId = clean(cfg.naverWcsId)
  const adsId = clean(cfg.googleAdsId)
  if (!host || win.location.hostname !== host || (!naverId && !adsId)) return OFF

  // 스크립트를 다 불러오기 전에 생긴 페이지 보기와 전환은 불러온 뒤 보내고, 못 불러오면 버린다
  let naver: Promise<NaverWcs | null> = Promise.resolve(null)
  if (naverId) {
    win.wcs_add = { ...(win.wcs_add ?? {}), wa: naverId }
    naver = addScript(win.document, NAVER_SCRIPT)
      .then(() => {
        if (!win.wcs) return null
        win.wcs.inflow(host.replace(/^www\./, ''))
        return win.wcs
      })
      .catch(() => null)
  }

  if (adsId) {
    const dataLayer = (win.dataLayer = win.dataLayer ?? [])
    // 구글 태그는 dataLayer 에 배열이 아니라 arguments 객체가 들어와야 명령으로 읽는다
    win.gtag = function gtag() {
      // eslint-disable-next-line prefer-rest-params
      dataLayer.push(arguments)
    }
    win.gtag('js', new Date())
    win.gtag('config', adsId)
    addScript(win.document, `${GOOGLE_SCRIPT}?id=${encodeURIComponent(adsId)}`).catch(() => {})
  }

  const labels: Record<Conversion, string> = { signup: clean(cfg.signupLabel), inquiry: clean(cfg.inquiryLabel) }
  let lastPath: string | null = null

  return {
    pageView(path) {
      if (path === lastPath) return
      lastPath = path
      void naver.then((wcs) => {
        if (wcs) win.wcs_do?.()
      })
    },
    conversion(kind) {
      void naver.then((wcs) => wcs?.trans({ type: NAVER_TYPE[kind] }))
      if (adsId && labels[kind]) win.gtag?.('event', 'conversion', { send_to: `${adsId}/${labels[kind]}` })
    },
  }
}

let active: AdTracker = OFF
let started = false

export function initAdTracking(
  cfg: AdTrackingConfig = {
    siteOrigin: import.meta.env.VITE_SITE_ORIGIN,
    naverWcsId: import.meta.env.VITE_NAVER_WCS_ID,
    googleAdsId: import.meta.env.VITE_GOOGLE_ADS_ID,
    signupLabel: import.meta.env.VITE_GOOGLE_ADS_SIGNUP_LABEL,
    inquiryLabel: import.meta.env.VITE_GOOGLE_ADS_INQUIRY_LABEL,
  },
  win: AdWindow = window as unknown as AdWindow,
): void {
  if (started) return
  started = true
  active = createAdTracker(cfg, win)
}

export const trackPageView = (path: string) => active.pageView(path)

export const trackConversion = (kind: Conversion) => active.conversion(kind)
