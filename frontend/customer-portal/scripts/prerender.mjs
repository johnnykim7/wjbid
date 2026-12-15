// 공개 화면마다 HTML 파일을 만든다(CR-226). vite build 두 번이 끝난 뒤에 돌고, 하나라도 그리지 못하면 빌드를 멈춘다
import { mkdir, readFile, rm, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadEnv } from 'vite'

const ROOT = fileURLToPath(new URL('..', import.meta.url))
const DIST = join(ROOT, 'dist')
const SSR = join(ROOT, 'dist-ssr')
// 어느 화면 주소와도 겹치지 않아 없는 주소 안내가 그려진다
const NOT_FOUND_PATH = '/404'

// 화면이 첫 그리기에서 로그인 표와 저장값을 읽는다. 빌드에서는 로그인하지 않은 첫 방문자로 그린다
const emptyStorage = { length: 0, key: () => null, getItem: () => null, setItem() {}, removeItem() {}, clear() {} }
for (const name of ['localStorage', 'sessionStorage']) {
  Object.defineProperty(globalThis, name, { value: emptyStorage, configurable: true })
}

const origin = loadEnv('production', ROOT, 'VITE_').VITE_SITE_ORIGIN
const { PUBLIC_PAGES, appShellHtml, notFoundHtml, pageFileName, publicPageHtml, renderPath } = await import(
  new URL('../dist-ssr/entry-prerender.js', import.meta.url).href
)
const template = await readFile(join(DIST, 'index.html'), 'utf8')

const files = new Map()
for (const page of PUBLIC_PAGES) {
  try {
    files.set(pageFileName(page.path), publicPageHtml(template, page, renderPath(page.path), origin))
  } catch (e) {
    throw new Error(`${page.path} 화면을 미리 그리지 못했습니다`, { cause: e })
  }
}
files.set('app.html', appShellHtml(template, origin))
files.set('404.html', notFoundHtml(template, renderPath(NOT_FOUND_PATH), origin))

for (const [name, html] of files) {
  const file = join(DIST, name)
  await mkdir(dirname(file), { recursive: true })
  await writeFile(file, html)
}
await rm(SSR, { recursive: true, force: true })
console.log(`공개 화면 ${PUBLIC_PAGES.length}개와 app.html, 404.html 을 만들었습니다`)
