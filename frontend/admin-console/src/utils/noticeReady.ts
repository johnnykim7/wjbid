/** 분석이 끝난 공고문이 없어 문서 작성이 거부된 응답 (CR-210, BIZ-162) */
export const NOTICE_NOT_READY_MESSAGE = '공고 분석이 끝나야 문서를 작성할 수 있습니다'

export function isNoticeNotReady(err: unknown): boolean {
  const res = (err as { response?: { status?: number; data?: { error?: string } } })?.response
  return res?.status === 409 && res.data?.error === 'NOTICE_NOT_READY'
}
