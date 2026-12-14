import { describe, expect, it } from 'vitest'
import { DISALLOW_PATHS, PUBLIC_PAGES, robotsText, sitemapXml, verificationTags } from './siteSeo'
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
    expect(locs).toEqual(PUBLIC_PAGES.map((p) => ORIGIN + p))
    expect(locs[0]).toBe(`${ORIGIN}/`)
    expect(locs.some((l) => l.slice('https://'.length).includes('//'))).toBe(false)
    for (const hidden of ['/search', '/login', '/coming-soon']) expect(locs).not.toContain(ORIGIN + hidden)
  })

  it('TC-AD-005 사이트맵_서비스안내화면이_서비스목록과같음', () => {
    const inMap = PUBLIC_PAGES.filter((p) => p.startsWith('/services/'))
    expect(inMap).toEqual(SERVICES.map((s) => serviceHref(s.key)))
  })
})
