/** 서류함 문구 (CR-147, T3-3 「서류함」, BID-MKT-035) */
export const VAULT_TEXT = {
  desc: '사업자등록증, 지명원 같은 공통 서류를 한 번 등록해 두면 공고마다 다시 올리지 않아도 됩니다.',
  excluded: 'CAGE 코드와 SAM 등록증은 등록 대행으로 받는 서류라 여기에 올리지 않습니다.',
  /** 고정 칸 안내. 서버가 주는 분류 코드로 찾고, 없으면 안내를 두지 않는다 */
  slotHint: {
    BUSINESS_REGISTRATION_CERTIFICATE: '발급 3개월 이내',
    COMPANY_PROFILE: '원본 파일',
    FINANCIAL_STATEMENT: '최근 3개년',
    LICENSE: '사업 관련 인허가증',
  } as Record<string, string>,
  language: { KO: '국문', EN: '영문' } as Record<string, string>,
  partial: '일부 등록',
  /** 올린 서류 원본 (CR-230) */
  view: '열기',
  viewing: '여는 중',
  download: '내려받기',
  downloading: '받는 중',
  fileNotFound: '서류를 찾을 수 없습니다',
  fileError: '파일을 불러오지 못했습니다. 다시 시도해 주세요',
}
