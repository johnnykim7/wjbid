/**
 * 고객센터 화면 정의 (CR-133). 공지사항과 자주 묻는 질문을 이 한 곳에 두고 홈 도움 구역도 같은 목록을 읽는다.
 * 공지를 내려 주는 기능이 아직 없어 공지는 여기에 쓴다. 견본 공지 6건은 지웠다(사용자 10/11 06:06).
 * 자주 묻는 질문의 답은 지금 서비스가 하는 일과 공식 안내로 확인한 것만 쓴다.
 */
import { academyHref, serviceHref } from '../components/layout/menu'

export interface NoticeItem {
  id: number
  title: string
  /** YYYY-MM-DD */
  date: string
}

export const NOTICES: NoticeItem[] = []

export const NOTICE_TEXT = {
  title: '공지사항',
  desc: 'WJbid 서비스 소식과 점검 안내를 알려 드립니다',
  head: { no: '번호', title: '제목', date: '날짜' },
  emptyTitle: '아직 공지가 없습니다',
  emptyDesc: '새 소식이 생기면 이곳에 올립니다',
}

export type FaqCategory = 'join' | 'bids' | 'registration'

export const FAQ_CATEGORIES: { key: FaqCategory | 'all'; label: string }[] = [
  { key: 'all', label: '전체' },
  { key: 'join', label: '가입·요금' },
  { key: 'bids', label: '공고 보기' },
  { key: 'registration', label: '등록·서류' },
]

/** 답의 한 조각. 글자이거나 화면 링크다 */
export type AnswerPart = string | { label: string; to: string }

export interface FaqItem {
  id: string
  category: FaqCategory
  q: string
  a: AnswerPart[]
}

export const FAQ_TEXT = {
  title: '자주 묻는 질문',
  desc: '찾는 답이 없으면 1:1 문의로 남겨 주세요',
}

export const FAQS: FaqItem[] = [
  {
    id: 'sam-required',
    category: 'registration',
    q: 'SAM.gov 등록이 꼭 있어야 입찰할 수 있나요?',
    a: [
      '대부분의 미군 공고는 견적을 내거나 계약하기 전에 SAM.gov 등록을 요구합니다. 공고문의 제출 안내에서 확인하세요. 등록이 없으면 ',
      { label: 'SAM 등록 대행', to: serviceHref('sam-registration') },
      '을 신청할 수 있습니다.',
    ],
  },
  {
    id: 'uei-cage',
    category: 'registration',
    q: 'UEI 와 CAGE 코드는 무엇인가요?',
    a: [
      'UEI 는 SAM.gov 가 등록한 회사에 주는 열두 자리 번호입니다. CAGE 는 업체마다 주는 다섯 자리 코드로, 미국 밖 회사는 NCAGE 를 SAM.gov 등록 전에 받습니다. 다른 말은 ',
      { label: '용어 사전', to: academyHref('glossary') },
      '에서 찾아보세요.',
    ],
  },
  {
    id: 'sam-fee',
    category: 'registration',
    q: 'SAM.gov 등록에 비용이 드나요?',
    a: [
      '등록이나 갱신을 맡기시면 상담 뒤 건별 견적으로 안내합니다. 등록은 해마다 갱신해야 합니다. ',
      { label: 'SAM 갱신', to: serviceHref('sam-renewal') },
    ],
  },
  {
    id: 'free-vs-member',
    category: 'join',
    q: '무료와 회원은 무엇이 다른가요?',
    a: [
      '무료로는 마감 전 공고를 한글로 보고, 관심 공고를 저장하고, 입찰을 신청할 수 있습니다. 회원은 공고문 상세 번역, 입찰 자격 진단, 새 공고 알림을 더 이용합니다. 일부는 준비하고 있습니다. 자세한 비교는 ',
      { label: '요금 안내', to: '/pricing' },
      '에서 보세요.',
    ],
  },
  {
    id: 'source',
    category: 'bids',
    q: '공고는 어디서 모아 오나요?',
    a: [
      'SAM.gov 에 올라온 주한미군 육군 계약 부서(411th CSB)의 공고를 모아 한글로 정리합니다. 공고 유형과 찾는 법은 ',
      { label: '교육 자료', to: academyHref('materials') },
      '에 있습니다.',
    ],
  },
  {
    id: 'refund',
    category: 'join',
    q: '환불은 어떻게 되나요?',
    a: ['환불 기준은 ', { label: '환불 정책', to: '/refund' }, '에 적어 두었습니다. 궁금한 점은 1:1 문의로 남겨 주세요.'],
  },
]

/** 홈 도움 구역에 보이는 질문 수 */
export const HOME_FAQ_COUNT = 6

/** 1:1 문의 (CR-132 접수, CR-133 속페이지 틀). 접수 결과 문구는 CR-132 가 정한 그대로다 */
export const INQUIRY_TEXT = {
  title: '1:1 문의',
  desc: '남겨 주시면 확인 뒤 이메일로 답변 드립니다',
  prefilled: '문의 유형과 제목을 채워 두었습니다',
  label: { name: '이름', email: '이메일', type: '문의 유형', title: '제목', content: '내용' },
  placeholder: {
    name: '예: 김민수',
    email: 'name@company.com',
    type: '문의 유형 선택',
    title: '문의 제목을 입력해 주세요',
    content: '회사 상황(업종, 지금 등록 상태, 입찰하려는 공고)을 적어 주시면 더 빨리 답변 드립니다',
  },
  submit: '문의 남기기',
  sending: '보내는 중',
  typesFailed: '문의 유형을 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요.',
  sendFailed: '문의를 보내지 못했습니다. 잠시 뒤 다시 보내 주세요.',
  doneTitle: '문의가 접수되었습니다.',
  doneDesc: (email: string) => `답변은 ${email} 로 보내 드립니다.`,
  again: '새 문의 쓰기',
  files: {
    label: '파일',
    pick: '파일 붙이기',
    rule: (maxFiles: number, maxMb: number) => `파일 ${maxFiles}개까지, 하나에 ${maxMb}MB 까지`,
    remove: '지우기',
    guest: '로그인하면 파일을 붙일 수 있습니다',
    login: '로그인',
    rulesFailed: '파일 붙이기를 불러오지 못했습니다. 파일 없이 보낼 수 있습니다.',
    tooMany: (maxFiles: number) => `파일은 ${maxFiles}개까지 붙일 수 있습니다.`,
    tooLarge: (maxMb: number, name?: string) => `파일 하나는 ${maxMb}MB 까지 붙일 수 있습니다.${name ? ` (${name})` : ''}`,
    blocked: (name?: string) => `실행 파일과 웹페이지 파일은 붙일 수 없습니다.${name ? ` (${name})` : ''}`,
    empty: (name?: string) => `빈 파일은 붙일 수 없습니다.${name ? ` (${name})` : ''}`,
    nameInvalid: '붙일 수 없는 파일 이름입니다.',
    loginLost: '로그인이 풀려 파일을 보낼 수 없습니다. 다시 로그인해 주세요.',
    tooBig: '파일이 너무 커서 보내지 못했습니다. 파일을 줄여 다시 보내 주세요.',
  },
  mailTitle: '메일 문의',
  mailDesc: '파일이 크거나 많을 때는 메일이 편합니다',
  shortcutTitle: '먼저 찾아보세요',
  shortcuts: [
    { label: '자주 묻는 질문', to: '/faq' },
    { label: '요금 안내', to: '/pricing' },
    { label: '용어 사전', to: academyHref('glossary') },
  ],
}

/** 입력 길이 한도. 서버 접수 규칙(CR-132)과 같다 */
export const INQUIRY_MAX = { name: 100, email: 255, title: 200, content: 5000 }
