import { fileURLToPath } from 'node:url'
import { defineConfig, loadEnv, type Plugin } from 'vite'
import react from '@vitejs/plugin-react'
import { robotsText, sitemapXml, verificationTags } from './src/seo/siteSeo'

const ROOT = fileURLToPath(new URL('.', import.meta.url))
const CHARSET = '<meta charset="UTF-8" />'

// CR-224: 검색 로봇이 화면 프로그램 없이 읽는 소유확인 표시, robots.txt, sitemap.xml 을 빌드 때 만든다(POL-048)
function siteSeo(env: Record<string, string>): Plugin {
  return {
    name: 'wjbid-site-seo',
    // 화면을 미리 그리는 빌드(CR-226)는 첫 파일을 만들지 않는다
    apply: (_, { isSsrBuild }) => !isSsrBuild,
    transformIndexHtml(html) {
      const tags = verificationTags(env.VITE_NAVER_SITE_VERIFICATION, env.VITE_GOOGLE_SITE_VERIFICATION)
      if (tags.length === 0) return html
      if (!html.includes(CHARSET)) throw new Error(`index.html 에 ${CHARSET} 가 없어 소유확인 표시를 넣을 자리를 찾지 못했습니다`)
      return html.replace(CHARSET, [CHARSET, ...tags].join('\n    '))
    },
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: 'robots.txt', source: robotsText(env.VITE_SITE_ORIGIN) })
      const sitemap = sitemapXml(env.VITE_SITE_ORIGIN)
      if (sitemap) this.emitFile({ type: 'asset', fileName: 'sitemap.xml', source: sitemap })
    },
  }
}

// https://vite.dev/config/
export default defineConfig(({ mode, isSsrBuild }) => ({
  plugins: [react(), siteSeo(loadEnv(mode, ROOT, 'VITE_'))],
  server: {
    port: 3183,
    // CR-153: 올린 고객 화면 사진 주소는 서버가 /api/... 로 준다. 운영은 같은 주소에서 열려 그대로 보이고,
    // 개발 서버에서는 /api 를 로컬 서버로 넘겨 같은 주소로 보이게 한다
    proxy: {
      '/api': process.env.VITE_API_BASE_URL ? new URL(process.env.VITE_API_BASE_URL).origin : 'http://localhost:8183',
    },
  },
  // CR-124 — DS를 file:로 로컬 연결하면 DS가 자기 node_modules의 react/radix를
  // 따로 번들해 "React 인스턴스 2개 → Invalid hook call(회색화면)"이 난다.
  // dedupe로 react/radix를 소비앱 것 하나로 강제한다.
  resolve: {
    dedupe: ['react', 'react-dom', 'radix-ui', 'react/jsx-runtime'],
  },
  // 화면을 미리 그릴 때도 DS 가 자기 react 를 따로 부르지 않게 함께 묶는다(CR-226)
  ssr: { noExternal: ['@therecommerce-develop/ds-ui'] },
  build: { copyPublicDir: !isSsrBuild },
  optimizeDeps: {
    include: ['@therecommerce-develop/ds-ui', 'radix-ui'],
  },
}))
