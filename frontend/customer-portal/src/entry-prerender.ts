// 빌드가 공개 화면을 글로 미리 그릴 때만 쓰는 입구다(scripts/prerender.mjs, CR-226). 브라우저는 main.tsx 로 연다
import { createElement } from 'react'
import { renderToString } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import App from './App.tsx'

export { PUBLIC_PAGES } from './seo/siteSeo'
export { appShellHtml, notFoundHtml, pageFileName, publicPageHtml } from './seo/pageHtml'

export const renderPath = (path: string): string =>
  renderToString(createElement(StaticRouter, { location: path }, createElement(App)))
