// 빌드가 끝난 첫 파일(dist/index.html)을 틀로 삼아 공개 화면마다 HTML 파일을 만든다(CR-226).
// 검색 로봇과 링크 미리보기는 화면 프로그램을 실행하지 않으므로 제목, 설명, 본문이 파일에 들어 있어야 한다
import {
  HOME_PATH,
  NOT_FOUND_NAME,
  OG_IMAGE,
  SITE_DESCRIPTION,
  SITE_TITLE,
  escapeXml,
  pageTitle,
  siteOrigin,
  titleOf,
  type PublicPage,
} from './siteSeo'

const ROOT_OPEN = '<div id="root">'
const ROOT_EMPTY = `${ROOT_OPEN}</div>`
const HEAD_END = '</head>'
const NOINDEX = '<meta name="robots" content="noindex" />'

interface Head {
  title: string
  description: string
  /** 정식 주소로 알릴 화면 주소. 검색에 나오지 않을 파일은 두지 않는다 */
  path?: string
  origin?: string
}

function swap(html: string, from: string, to: string): string {
  if (!html.includes(from)) throw new Error(`첫 파일에 ${from} 가 없어 화면별 값으로 바꿀 자리를 찾지 못했습니다`)
  // 바꿀 글에 $ 가 있어도 그대로 들어가게 함수로 넘긴다
  return html.replace(from, () => to)
}

function withHead(template: string, { title, description, path, origin }: Head): string {
  let html = template
  html = swap(html, `<title>${SITE_TITLE}</title>`, `<title>${escapeXml(title)}</title>`)
  html = swap(html, `<meta name="description" content="${SITE_DESCRIPTION}" />`, `<meta name="description" content="${escapeXml(description)}" />`)
  html = swap(html, `<meta property="og:title" content="${SITE_TITLE}" />`, `<meta property="og:title" content="${escapeXml(title)}" />`)
  html = swap(html, `<meta property="og:description" content="${SITE_DESCRIPTION}" />`, `<meta property="og:description" content="${escapeXml(description)}" />`)

  const site = siteOrigin(origin)
  const tags: string[] = []
  if (path === undefined) tags.push(NOINDEX)
  if (site) {
    if (path !== undefined) {
      const url = escapeXml(site + path)
      tags.push(`<link rel="canonical" href="${url}" />`, `<meta property="og:url" content="${url}" />`)
    }
    tags.push(
      `<meta property="og:image" content="${escapeXml(site + OG_IMAGE.path)}" />`,
      `<meta property="og:image:width" content="${OG_IMAGE.width}" />`,
      `<meta property="og:image:height" content="${OG_IMAGE.height}" />`,
    )
  }
  return tags.length ? swap(html, HEAD_END, `  ${tags.join('\n    ')}\n  ${HEAD_END}`) : html
}

/**
 * 미리 그린 글은 로그인하지 않은 사람의 화면이다. 로그인했거나 다른 주소에서 이 파일이 열리면
 * 화면 프로그램이 그리기 전에 남의 화면이 잠깐 보이므로 먼저 지운다
 */
export function clearScript(path?: string): string {
  const other = path === undefined ? '' : `||(location.pathname.replace(/\\/+$/,'')||'/')!==${JSON.stringify(path)}`
  return `<script>try{if(localStorage.getItem('accessToken')${other})document.getElementById('root').textContent=''}catch(e){}</script>`
}

function withBody(html: string, body: string, name: string, path?: string): string {
  if (!body.includes(name)) throw new Error(`미리 그린 화면 글에 화면 이름 「${name}」 이 없습니다`)
  // 화면 프로그램이 붙기 전에 양식을 보내면 입력값이 주소에 붙어 나가므로 그때까지 잠근다
  const locked = body.replace(/<form(?=[\s>])/g, '<form inert')
  return swap(html, ROOT_EMPTY, `${ROOT_OPEN}${locked}</div>${clearScript(path)}`)
}

/** 공개 화면 파일 */
export function publicPageHtml(template: string, page: PublicPage, body: string, origin?: string): string {
  const head = withHead(template, { title: pageTitle(page.path), description: page.description, path: page.path, origin })
  return withBody(head, body, page.name, page.path)
}

/** 로그인해야 보는 화면처럼 검색에 나오지 않을 주소가 쓰는 빈 틀 */
export const appShellHtml = (template: string, origin?: string): string =>
  withHead(template, { title: SITE_TITLE, description: SITE_DESCRIPTION, origin })

/** 없는 주소가 404 응답과 함께 쓰는 파일 */
export const notFoundHtml = (template: string, body: string, origin?: string): string =>
  withBody(withHead(template, { title: titleOf(NOT_FOUND_NAME), description: SITE_DESCRIPTION, origin }), body, NOT_FOUND_NAME)

/** 화면 주소가 쓸 파일 이름 */
export const pageFileName = (path: string) => (path === HOME_PATH ? 'index.html' : `${path.slice(1)}.html`)
