// 검색 로봇은 화면 프로그램을 실행하지 않고 첫 파일과 robots.txt, sitemap.xml 을 읽는다.
// 그래서 이 글들은 빌드 때 만든다(vite.config.ts, CR-224). 값은 빌드 설정 파일의 VITE_ 값이다(POL-048)

export const SITE_NAME = 'WJbid'
export const SITE_TITLE = 'WJbid - 미군·연방 조달 입찰 정보 서비스'
export const SITE_DESCRIPTION =
  '주한미군과 미국 연방정부의 조달 공고를 한글로 찾아보고, 참여 자격 진단, 입찰 서류 준비와 입찰 대행까지 지원하는 서비스입니다.'
export const NOT_FOUND_NAME = '페이지를 찾을 수 없습니다'

// 링크 미리보기 대표 이미지(CR-226). 크기를 적어 두면 처음 공유할 때부터 큰 그림으로 나온다
export const OG_IMAGE = { path: '/img/og-wjbid.jpg', width: 1200, height: 630 }

export interface PublicPage {
  path: string
  /** 그 화면의 제목(h1)과 같은 이름. 홈은 이름 대신 사이트 제목을 쓴다 */
  name: string
  description: string
}

export const HOME_PATH = '/'

// 로그인 없이 보는 화면만 둔다. 준비 중 안내 화면과 주소에 공고 번호가 들어가는 화면은 넣지 않는다.
// 사이트맵, 빌드가 만드는 화면별 HTML, 브라우저 탭 제목이 이 목록을 읽는다(CR-226)
export const PUBLIC_PAGES: readonly PublicPage[] = [
  { path: HOME_PATH, name: SITE_NAME, description: SITE_DESCRIPTION },
  { path: '/pricing', name: '요금 안내', description: '무료와 회원으로 이용할 수 있는 기능을 비교해 볼 수 있습니다. 등록 대행, 현장 설명회 동행, 대금 청구 대행, 서류 영문 번역은 상담 후 건별 견적으로 안내합니다.' },
  { path: '/guide', name: '입찰 대행 서비스 가이드', description: '주한미군(USFK) 조달 공고 검색부터 제안서 작성과 최종 검토까지 입찰 대행 서비스의 이용 절차 6단계를 안내합니다.' },
  { path: '/notices', name: '공지사항', description: 'WJbid 서비스 소식과 점검 일정을 안내합니다.' },
  { path: '/faq', name: '자주 묻는 질문', description: 'SAM.gov 등록, 미군 공고 보기, 요금과 가입에 대해 자주 묻는 질문과 답변입니다.' },
  { path: '/support', name: '1:1 문의', description: 'SAM.gov 등록과 미군 입찰, 입찰 대행에 대해 궁금한 점을 남겨 주시면 확인 후 이메일로 답변 드립니다.' },
  { path: '/register', name: '회원가입', description: '무료로 가입하면 마감 전 미군 입찰 공고를 한글로 보고 관심 공고를 저장할 수 있습니다.' },
  { path: '/terms', name: '이용약관', description: 'WJbid 미군·연방 조달 입찰 대행 서비스의 이용약관입니다.' },
  { path: '/privacy', name: '개인정보처리방침', description: 'WJbid 가 수집하는 개인정보 항목과 이용 목적, 보유 기간, 이용자의 권리를 안내합니다.' },
  { path: '/refund', name: '환불 정책', description: '회원 월 요금과 대행·컨설팅 건별 요금의 환불 기준을 안내합니다.' },
  { path: '/disclaimer', name: '면책 고지', description: 'WJbid 이용 전에 확인해야 할 책임 범위와 면책 사항을 안내합니다.' },
  { path: '/fit/eligibility', name: '참가 자격 확인', description: '미군 입찰 공고가 요구하는 참가 자격을 항목별로 확인하고 우리 회사의 보유 여부를 기록할 수 있습니다.' },
  { path: '/fit/verdicts', name: '공고별 판정', description: '참가 자격 확인의 답변과 서류함의 서류를 바탕으로 공고마다 우리 회사의 참여 가능 여부를 보여 드립니다.' },
  { path: '/awards/range', name: '낙찰가 범위', description: '같은 업종의 지난 한국 내 미군 계약 금액 범위를 확인해 입찰 가격을 정할 때 참고할 수 있습니다.' },
  { path: '/awards/recent', name: '최근 낙찰', description: '미군이 공지한 최근 낙찰 계약을 공지일과 낙찰 금액 순으로 볼 수 있습니다.' },
  { path: '/awards/awardees', name: '낙찰 업체', description: '미군 낙찰 공지에 이름이 오른 업체와 업체별 낙찰 계약을 볼 수 있습니다.' },
  { path: '/analysis/monthly', name: '월별 동향', description: '주한미군 조달 공고가 달마다 몇 건 게시되었는지 입찰 공고, 사전 공고, 낙찰 공지 유형별로 볼 수 있습니다.' },
  { path: '/analysis/naics', name: '업종별 발주', description: '업종(NAICS) 대분류별로 주한미군 조달 공고가 몇 건 나왔는지 볼 수 있습니다.' },
  { path: '/analysis/base-map', name: '기지별 지도', description: '주한미군 기지별 공고와 낙찰 건수를 지도에서 볼 수 있습니다.' },
  { path: '/bids/pre-solicitation', name: '사전 공고', description: '본 공고보다 먼저 게시된 미군 사전 공고와 사전 수요 조사를 답변 기한과 함께 볼 수 있습니다.' },
  { path: '/bids/amendments', name: '변경 공고', description: '같은 공고번호로 다시 게시된 미군 공고의 마감일과 조건이 어떻게 바뀌었는지 확인할 수 있습니다.' },
  { path: '/bids/sample', name: '공고문 예시', description: '마감된 실제 미군 공고 한 건을 한글로 정리한 예시입니다. 계약 방식, 참가 자격, 제출 서류가 정리된 모습을 볼 수 있습니다.' },
  { path: '/academy/materials', name: '교육 자료', description: '미군 입찰을 공고 찾기, 참여 판단, 서류 준비, 제출, 낙찰 후의 다섯 단계로 나누어 설명합니다.' },
  { path: '/academy/glossary', name: '용어 사전', description: 'CAGE 코드, NAICS, UEI, LPTA 등 미군 공고와 SAM.gov 에 자주 나오는 용어를 한글로 설명합니다.' },
  { path: '/academy/forms', name: '서식 모음', description: 'SF 1449 등 미군 입찰에 자주 쓰는 미 연방 표준 서식과 받는 곳을 안내합니다.' },
  { path: '/services/sam-registration', name: 'SAM 등록 대행', description: '미군 공고 입찰에 필요한 SAM.gov 회사 등록을 NCAGE 코드 발급부터 순서대로 대행합니다.' },
  { path: '/services/piee-registration', name: 'PIEE 등록 대행', description: '미 국방부 계약의 견적 제출과 대금 청구에 필요한 PIEE 업체 관리자 계정 생성과 역할 신청을 대행합니다.' },
  { path: '/services/sam-renewal', name: 'SAM 갱신', description: '해마다 해야 하는 SAM.gov 등록 갱신을 대행합니다. 기한이 지나면 입찰과 계약에 지장이 생길 수 있습니다.' },
  { path: '/services/site-visit', name: '현장 설명회', description: '미군 기지 현장 설명회의 출입 절차 준비부터 동행과 통역까지 지원합니다.' },
  { path: '/services/invoicing', name: '대금 청구', description: 'PIEE 전자 청구(WAWF)로 하는 미 국방부 계약 대금 청구를 계약 서류 정리부터 지원합니다.' },
  { path: '/services/translation', name: '서류 영문 번역', description: '등기부등본, 재무제표, 실적 증명 등 SAM.gov 등록과 입찰에 필요한 회사 서류를 영문으로 번역합니다.' },
  { path: '/services/teaming', name: '팀 구성 협력사 찾기', description: '혼자 참여하기 어려운 미군 공고에 함께 입찰할 협력사를 상담을 통해 연결해 드립니다.' },
]

// 빈 틀(app.html)로 여는 화면. 그 아래 주소도 같은 틀이다.
// 여기를 고치면 상용 웹 서버의 앱 화면 규칙(docs/기록/운영설정_nginx_woojinusbid.conf)도 같이 고친다
export const APP_PATHS: readonly string[] = [
  '/login',
  '/password-reset',
  '/register/sns',
  '/auth/sns/done',
  '/coming-soon',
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
// 공개 화면 /fit/eligibility 아래의 공고별 화면만 빈 틀을 쓴다
export const APP_CHILD_PATHS: readonly string[] = ['/fit/eligibility']

const trimSlash = (path: string) => path.replace(/\/+$/, '') || HOME_PATH

export const findPublicPage = (path: string) => PUBLIC_PAGES.find((p) => p.path === trimSlash(path))

export const isAppPath = (path: string) =>
  APP_PATHS.some((p) => path === p || path.startsWith(`${p}/`)) ||
  APP_CHILD_PATHS.some((p) => path.startsWith(`${p}/`) && /^[^/]+$/.test(trimSlash(path).slice(p.length + 1)))

export const titleOf = (name: string) => `${name} | ${SITE_NAME}`

export function pageTitle(path: string): string {
  const page = findPublicPage(path)
  if (page) return page.path === HOME_PATH ? SITE_TITLE : titleOf(page.name)
  return isAppPath(path) ? SITE_TITLE : titleOf(NOT_FOUND_NAME)
}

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

export const escapeXml = (v: string) =>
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
    ...PUBLIC_PAGES.map((p) => `  <url><loc>${escapeXml(origin + p.path)}</loc></url>`),
    '</urlset>',
    '',
  ].join('\n')
}
