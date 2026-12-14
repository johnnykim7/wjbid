// 검색 로봇은 화면 프로그램을 실행하지 않고 첫 파일과 robots.txt, sitemap.xml 을 읽는다.
// 그래서 이 글들은 빌드 때 만든다(vite.config.ts, CR-224). 값은 빌드 설정 파일의 VITE_ 값이다(POL-048)

// 로그인 없이 보는 화면만 둔다. 준비 중 안내 화면과 주소에 공고 번호가 들어가는 화면은 넣지 않는다
export const PUBLIC_PAGES: readonly string[] = [
  '/',
  '/pricing',
  '/guide',
  '/notices',
  '/faq',
  '/support',
  '/register',
  '/terms',
  '/privacy',
  '/refund',
  '/disclaimer',
  '/fit/eligibility',
  '/fit/verdicts',
  '/awards/range',
  '/awards/recent',
  '/awards/awardees',
  '/analysis/monthly',
  '/analysis/naics',
  '/analysis/base-map',
  '/bids/pre-solicitation',
  '/bids/amendments',
  '/bids/sample',
  '/academy/materials',
  '/academy/glossary',
  '/academy/forms',
  '/services/sam-registration',
  '/services/piee-registration',
  '/services/sam-renewal',
  '/services/site-visit',
  '/services/invoicing',
  '/services/translation',
  '/services/teaming',
]

// 관리자 화면, 서버 주소, 로그인과 가입 처리, 로그인해야 보는 화면은 수집하지 않게 한다
export const DISALLOW_PATHS: readonly string[] = [
  '/admin/',
  '/api/',
  '/login',
  '/password-reset',
  '/register/sns',
  '/auth/',
  '/search',
  '/proposals',
  '/bookmarks',
  '/calendar',
  '/saved-searches',
  '/documents',
  '/notifications',
  '/billing',
  '/profile',
]

const escapeXml = (v: string) =>
  v.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&apos;')

export const siteOrigin = (raw?: string) => (raw ?? '').trim().replace(/\/+$/, '')

export function verificationTags(naver?: string, google?: string): string[] {
  const tag = (name: string, value?: string) => {
    const v = (value ?? '').trim()
    return v ? `<meta name="${name}" content="${escapeXml(v)}" />` : ''
  }
  return [tag('naver-site-verification', naver), tag('google-site-verification', google)].filter(Boolean)
}

// 사이트 주소가 없는 빌드는 어느 주소의 사이트인지 모르므로 수집을 모두 막는다
export function robotsText(rawOrigin?: string): string {
  const origin = siteOrigin(rawOrigin)
  if (!origin) return 'User-agent: *\nDisallow: /\n'
  return ['User-agent: *', ...DISALLOW_PATHS.map((p) => `Disallow: ${p}`), '', `Sitemap: ${origin}/sitemap.xml`, ''].join('\n')
}

export function sitemapXml(rawOrigin?: string): string | null {
  const origin = siteOrigin(rawOrigin)
  if (!origin) return null
  return [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
    ...PUBLIC_PAGES.map((p) => `  <url><loc>${escapeXml(origin + p)}</loc></url>`),
    '</urlset>',
    '',
  ].join('\n')
}
