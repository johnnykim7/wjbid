import { describe, expect, it } from 'vitest'
import nginxConf from '../../../../docs/기록/운영설정_nginx_woojinusbid.conf?raw'
import appSource from '../App.tsx?raw'
import {
  APP_CHILD_PATHS,
  APP_PATHS,
  DISALLOW_PATHS,
  PUBLIC_PAGES,
  SITE_TITLE,
  findPublicPage,
  isAppPath,
  pageTitle,
  robotsText,
  sitemapXml,
  verificationTags,
} from './siteSeo'
import { SERVICES } from '../data/subpageContent'
import { serviceHref } from '../components/layout/menu'

const ORIGIN = 'https://woojinusbid.com'

describe('CR-224 첫 파일 머리, robots.txt, 사이트맵', () => {
  it('TC-AD-001 소유확인값_둘다있음_표시둘', () => {
    expect(verificationTags('n1', 'g1')).toEqual([
      '<meta name="naver-site-verification" content="n1" />',
      '<meta name="google-site-verification" content="g1" />',
    ])
  })

  it('TC-AD-002 소유확인값_빔_표시없음', () => {
    expect([...verificationTags('', ''), ...verificationTags('  ', undefined)]).toEqual([])
  })

  it('TC-AD-003 로봇파일_사이트주소있음', () => {
    const lines = robotsText(ORIGIN).split('\n')
    expect(lines[0]).toBe('User-agent: *')
    expect(lines.filter((l) => l.startsWith('Disallow: '))).toEqual(DISALLOW_PATHS.map((p) => `Disallow: ${p}`))
    expect(lines).toContain(`Sitemap: ${ORIGIN}/sitemap.xml`)
  })

  it('TC-AD-004 로봇파일_사이트주소빔_전부막음', () => {
    expect(robotsText('')).toBe('User-agent: *\nDisallow: /\n')
    expect(sitemapXml('  ')).toBeNull()
  })

  it('TC-AD-005 사이트맵_공개화면만', () => {
    const locs = [...(sitemapXml(`${ORIGIN}/`) ?? '').matchAll(/<loc>([^<]+)<\/loc>/g)].map((m) => m[1])
    expect(locs).toEqual(PUBLIC_PAGES.map((p) => ORIGIN + p.path))
    expect(locs[0]).toBe(`${ORIGIN}/`)
    expect(locs.some((l) => l.slice('https://'.length).includes('//'))).toBe(false)
    for (const hidden of ['/search', '/login', '/coming-soon']) expect(locs).not.toContain(ORIGIN + hidden)
  })

  it('TC-AD-005 사이트맵_서비스안내화면이_서비스목록과같음', () => {
    const inMap = PUBLIC_PAGES.map((p) => p.path).filter((p) => p.startsWith('/services/'))
    expect(inMap).toEqual(SERVICES.map((s) => serviceHref(s.key)))
  })
})

describe('CR-226 화면 이름과 설명, 탭 제목, 주소 분류', () => {
  const NOT_FOUND_TITLE = '페이지를 찾을 수 없습니다 | WJbid'

  it('TC-AD-015 화면별이름설명_비거나겹치지않음', () => {
    for (const key of ['path', 'name', 'description'] as const) {
      const values = PUBLIC_PAGES.map((p) => p[key].trim())
      expect(values.every(Boolean)).toBe(true)
      expect(new Set(values).size).toBe(values.length)
    }
    expect(PUBLIC_PAGES.filter((p) => `${p.name} ${p.description}`.includes('준비 중'))).toEqual([])
  })

  it('TC-AD-023 탭제목_주소별', () => {
    expect(['/faq', '/faq/', '/search', '/', '/fit/eligibility/12'].map(pageTitle)).toEqual([
      '자주 묻는 질문 | WJbid',
      '자주 묻는 질문 | WJbid',
      SITE_TITLE,
      SITE_TITLE,
      SITE_TITLE,
    ])
    expect(['/services/none', '/no-such', '/searching'].map(pageTitle)).toEqual([NOT_FOUND_TITLE, NOT_FOUND_TITLE, NOT_FOUND_TITLE])
  })

  it('TC-AD-024 화면주소_모두분류됨', () => {
    const routes = [...appSource.matchAll(/<Route path="(\/[^"]+)"/g)].map((m) => m[1])
    expect(routes.length).toBeGreaterThan(40)
    // 서비스 안내는 키마다 공개 화면이 따로 있다(TC-AD-005)
    const unknown = routes
      .filter((r) => r !== serviceHref(':key'))
      .filter((r) => !findPublicPage(r) && !isAppPath(r))
    expect(unknown).toEqual([])
  })

  it('TC-AD-025 웹서버설정_앱화면목록일치', () => {
    const rule = nginxConf.match(/location ~ (\^\/\(\?:login\S+) \{/)?.[1]
    expect(rule).toBeTruthy()
    const served = new RegExp(rule as string)
    const appPaths = [...APP_PATHS, ...APP_PATHS.map((p) => `${p}/1`), ...APP_CHILD_PATHS.map((p) => `${p}/1`)]
    expect(appPaths.filter((p) => !served.test(p))).toEqual([])
    const others = [...PUBLIC_PAGES.map((p) => p.path), '/admin/', '/api/auth/login', '/no-such', '/searching', '/robots.txt']
    expect(others.filter((p) => served.test(p))).toEqual([])
  })
})
