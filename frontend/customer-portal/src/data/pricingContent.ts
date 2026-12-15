/** 요금 안내의 비교 줄과 대행·컨설팅 항목 (CR-129). 홈 요금 구역의 혜택 문구가 이 비교와 어긋나지 않는지 단위시험이 맞춰 본다(CR-226) */
import { serviceHref } from '../components/layout/menu'

export interface FeatureRow {
  title: string
  free: boolean
  member: boolean
}

export const FEATURES: FeatureRow[] = [
  { title: 'SAM.gov 공고 검색', free: true, member: true },
  { title: '공고 한글로 보기 (SAM.gov 공고 본문만)', free: true, member: true },
  { title: '관심 공고 저장', free: true, member: true },
  { title: '서류함, 제출 전 검사', free: true, member: true },
  { title: '입찰 교육 자료', free: true, member: true },
  { title: '새 공고 알림', free: false, member: true },
  { title: '공고문 상세 번역 (첨부 포함)', free: false, member: true },
  { title: '입찰 자격 진단', free: false, member: true },
  { title: '입찰 신청', free: false, member: true },
]

export const SERVICE_ITEMS: { title: string; desc: string; to: string }[] = [
  { title: 'SAM.gov·PIEE 등록 대행', desc: '처음 등록하는 회사도 순서대로', to: serviceHref('sam-registration') },
  { title: '현장 설명회 동행, 기지 출입 지원', desc: '출입 절차부터 통역까지', to: serviceHref('site-visit') },
  { title: '대금 청구 대행', desc: '계약 서류 정리와 PIEE 대금 청구', to: serviceHref('invoicing') },
  { title: '서류 영문 번역', desc: '등기부등본, 재무제표, 실적 증명을 영문으로', to: serviceHref('translation') },
]
