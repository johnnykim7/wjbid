/** 이메일 가입과 SNS 가입이 같이 쓰는 검사 규칙과 문구 (CR-131, CR-146) */

export const REQUIRED = '필수 입력 항목입니다'
export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
// 서버 가입 검증(RegisterRequest)과 재설정 검증(ResetPassword)과 같은 값이다
export const PASSWORD_MIN = 8
export const COUNT_WORD = ['', '한', '두', '세', '네', '다섯', '여섯', '일곱', '여덟', '아홉', '열', '열한']

export type CompanyKey = 'companyName' | 'businessRegistrationNumber' | 'representativeName' | 'openedOn' | 'contactPerson' | 'phone'
export const COMPANY_KEYS: CompanyKey[] = ['companyName', 'businessRegistrationNumber', 'representativeName', 'openedOn', 'contactPerson', 'phone']

/** 비어 있어도 가입되는 회사 정보 칸 */
export type CompanyFieldKey = CompanyKey | 'address'

/** 2019-13-45 처럼 없는 날짜를 걸러 낸다 */
const isDate = (v: string) => {
  const d = new Date(`${v}T00:00:00Z`)
  return /^\d{4}-\d{2}-\d{2}$/.test(v) && !Number.isNaN(d.getTime()) && d.toISOString().startsWith(v)
}

/** 회사 정보 칸 검사 (CR-228). 틀린 칸의 이유를 준다 */
export const companyErrorOf = (key: CompanyKey, value: string): string | undefined => {
  const v = value.trim()
  if (key === 'businessRegistrationNumber') return v.replace(/\D/g, '').length === 10 ? undefined : '사업자등록번호 10자리를 입력해 주세요'
  if (key === 'representativeName') return v ? undefined : '대표자 성명을 입력해 주세요'
  if (key === 'openedOn') return isDate(v) ? undefined : '개업일자를 입력해 주세요'
  return v ? undefined : REQUIRED
}

/** 숫자만 넣어도 2019-03-04 모양으로 맞춘다 */
export const openedOnText = (value: string) => {
  const d = value.replace(/\D/g, '').slice(0, 8)
  return [d.slice(0, 4), d.slice(4, 6), d.slice(6, 8)].filter(Boolean).join('-')
}

/** 사업자등록증에서 읽은 값 (CR-228). 안 보이는 값은 빈 글자다 */
export const BUSINESS_READ_KEYS = ['companyName', 'businessRegistrationNumber', 'representativeName', 'openedOn', 'address'] as const
export type BusinessRead = Record<(typeof BUSINESS_READ_KEYS)[number], string>

/**
 * 고객이 넣은 칸은 그대로 두고 빈 칸만 채운다.
 * 파일을 바꾸면 앞 파일(before)에서 채운 뒤 고객이 고치지 않은 칸도 새 파일의 값으로 바꾼다.
 */
export const filledWith = <T extends BusinessRead>(values: T, read: BusinessRead, before: BusinessRead | null): T => {
  const next = { ...values }
  BUSINESS_READ_KEYS.forEach((k) => {
    if (!next[k].trim() || next[k] === before?.[k]) next[k] = read[k]
  })
  return next
}

/** 바로 가입되지 않은 이유 (BIZ-174). 서버가 준 순서의 첫 번째만 보인다 */
export const BUSINESS_REASON: Record<string, string> = {
  READING: '사업자등록증을 아직 확인하고 있습니다. 잠시 뒤 다시 시도해 주세요.',
  NOT_CERTIFICATE: '올린 파일이 사업자등록증으로 확인되지 않습니다. 파일을 확인해 주세요.',
  UNREADABLE: '사업자등록증에서 사업자등록번호를 읽지 못했습니다. 글자가 잘 보이는 파일로 바꿔 주세요.',
  NUMBER_DIFFERENT: '입력한 사업자등록번호가 사업자등록증의 번호와 다릅니다.',
  NTS_UNAVAILABLE: '지금 국세청 조회를 할 수 없습니다. 잠시 뒤 다시 시도해 주세요.',
  NTS_MISMATCH: '국세청에 등록된 정보와 다릅니다. 사업자등록번호, 대표자 성명, 개업일자를 확인해 주세요. 개업한 지 얼마 되지 않았으면 조회되지 않을 수 있습니다.',
  BUSINESS_SUSPENDED: '국세청에 휴업 상태로 등록된 사업자입니다.',
  BUSINESS_CLOSED: '국세청에 폐업한 것으로 등록된 사업자입니다.',
}

export type Agree = { terms: boolean; privacy: boolean; marketing: boolean }
export const AGREE_REQUIRED = '필수 약관 두 가지에 동의해 주세요'

/** 서버 SNS 구분값(SnsProvider)마다 화면에 쓰는 이름. 목록에 없는 구분값은 단추를 만들지 않는다 */
export const SNS_NAME: Record<string, string> = {
  NAVER: '네이버',
  KAKAO: '카카오',
}

/** SNS 에 다녀온 뒤 로그인 전에 보던 화면으로 돌려보내려고 잠시 적어 두는 곳 (CR-146 시나리오 7) */
export const SNS_RETURN_KEY = 'snsReturnTo'
