// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import template from '../../index.html?raw'
import { appShellHtml, clearScript, notFoundHtml, pageFileName, publicPageHtml } from './pageHtml'
import { NOT_FOUND_NAME, OG_IMAGE, SITE_DESCRIPTION, SITE_TITLE, findPublicPage, type PublicPage } from './siteSeo'

const ORIGIN = 'https://woojinusbid.com'
const page = (path: string) => findPublicPage(path) as PublicPage
const parse = (html: string) => new DOMParser().parseFromString(html, 'text/html')
const meta = (doc: Document, key: string) =>
  doc.querySelector(`meta[name="${key}"], meta[property="${key}"]`)?.getAttribute('content') ?? null
const canonical = (doc: Document) => doc.querySelector('link[rel="canonical"]')?.getAttribute('href') ?? null

describe('CR-226 화면별 HTML 파일', () => {
  it('TC-AD-016 공개화면머리_제목설명정식주소', () => {
    const pricing = page('/pricing')
    const html = publicPageHtml(template, pricing, '<h1>요금 안내</h1>', `${ORIGIN}/`)
    const doc = parse(html)
    expect(doc.title).toBe('요금 안내 | WJbid')
    expect(meta(doc, 'og:title')).toBe('요금 안내 | WJbid')
    expect(meta(doc, 'description')).toBe(pricing.description)
    expect(meta(doc, 'og:description')).toBe(pricing.description)
    expect(canonical(doc)).toBe(`${ORIGIN}/pricing`)
    expect(meta(doc, 'og:url')).toBe(`${ORIGIN}/pricing`)
    expect(meta(doc, 'og:image')).toBe(ORIGIN + OG_IMAGE.path)
    expect(meta(doc, 'robots')).toBeNull()
    expect(html).not.toContain(SITE_TITLE)
    expect(html).not.toContain(SITE_DESCRIPTION)
  })

  it('TC-AD-017 사이트주소빔_정식주소와이미지없음', () => {
    const doc = parse(publicPageHtml(template, page('/pricing'), '<h1>요금 안내</h1>', ''))
    expect([canonical(doc), meta(doc, 'og:url'), meta(doc, 'og:image')]).toEqual([null, null, null])
    expect(doc.title).toBe('요금 안내 | WJbid')
  })

  it('TC-AD-018 홈머리_지금제목그대로', () => {
    const doc = parse(publicPageHtml(template, page('/'), '<h1>WJbid</h1>', ORIGIN))
    expect(doc.title).toBe(SITE_TITLE)
    expect(meta(doc, 'description')).toBe(SITE_DESCRIPTION)
    expect(canonical(doc)).toBe(`${ORIGIN}/`)
  })

  it('TC-AD-019 원문본문_양식잠금', () => {
    const body = '<h1>회원가입</h1><form class="a"><input/></form><form><input/></form><p>$& 1원</p>'
    const doc = parse(publicPageHtml(template, page('/register'), body, ORIGIN))
    const root = doc.getElementById('root')
    expect(root?.querySelector('h1')?.textContent).toBe('회원가입')
    expect(root?.querySelector('p')?.textContent).toBe('$& 1원')
    expect([...doc.querySelectorAll('form')].map((f) => f.hasAttribute('inert'))).toEqual([true, true])
  })

  it('TC-AD-020 원문본문_화면이름빠짐_멈춤', () => {
    expect(() => publicPageHtml(template, page('/pricing'), '<h1>다른 화면</h1>', ORIGIN)).toThrow('요금 안내')
  })

  it('TC-AD-022 빈틀과없는주소파일_검색제외', () => {
    const app = parse(appShellHtml(template, ORIGIN))
    const none = parse(notFoundHtml(template, `<h1>${NOT_FOUND_NAME}</h1>`, ORIGIN))
    for (const doc of [app, none]) {
      expect(meta(doc, 'robots')).toBe('noindex')
      expect(canonical(doc)).toBeNull()
      expect(meta(doc, 'og:url')).toBeNull()
    }
    expect(app.getElementById('root')?.childNodes.length).toBe(0)
    expect(none.title).toBe(`${NOT_FOUND_NAME} | WJbid`)
    expect(none.querySelector('#root h1')?.textContent).toBe(NOT_FOUND_NAME)
  })

  it('TC-AD-016 파일이름_주소와같음', () => {
    expect([pageFileName('/'), pageFileName('/pricing'), pageFileName('/services/teaming')]).toEqual([
      'index.html',
      'pricing.html',
      'services/teaming.html',
    ])
  })
})

describe('CR-226 원문 지우기', () => {
  const run = (path: string | undefined, at: string) => {
    window.history.replaceState(null, '', at)
    document.body.innerHTML = '<div id="root">미리 그린 글</div>'
    const code = clearScript(path).replace(/^<script>/, '').replace(/<\/script>$/, '')
    new Function(code)()
    return document.getElementById('root')?.textContent
  }
  beforeEach(() => localStorage.clear())
  afterEach(() => {
    localStorage.clear()
    window.history.replaceState(null, '', '/')
    document.body.innerHTML = ''
  })

  it('TC-AD-021 원문지우기_로그인', () => {
    localStorage.setItem('accessToken', 't')
    expect([run('/pricing', '/pricing'), run(undefined, '/no-such')]).toEqual(['', ''])
  })

  it('TC-AD-021 원문지우기_다른주소', () => {
    expect([run('/', '/search'), run('/pricing', '/pricing.html')]).toEqual(['', ''])
  })

  it('TC-AD-021 원문유지_같은주소', () => {
    const kept = [run('/pricing', '/pricing'), run('/pricing', '/pricing/?a=1'), run('/', '/?utm_source=naver'), run(undefined, '/no-such')]
    expect(new Set(kept)).toEqual(new Set(['미리 그린 글']))
  })
})
