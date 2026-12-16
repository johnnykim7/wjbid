/** 파일 크기를 KB, MB 로 보인다 */
export const sizeText = (bytes: number) =>
  bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)}MB` : `${Math.max(1, Math.round(bytes / 1024))}KB`

/** 받은 내용을 원래 파일 이름으로 저장한다 */
export const saveAs = (blob: Blob, fileName: string) => {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.click()
  URL.revokeObjectURL(url)
}

/** 서버 주소를 브라우저 내려받기로 연다. 화면 메모리에 담지 않아 큰 파일도 받고, 실패해도 화면을 떠나지 않는다 (CR-206) */
export const downloadFromUrl = (url: string, fileName: string) => {
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.click()
}

/** 파일로 받으려다 막힌 응답(JSON)의 안내. 붙이지 못한 붙임이 있으면 그 목록을 줄마다 덧붙인다 (CR-173 2회차) */
export async function blobErrorMessage(e: unknown, fallback: string): Promise<string> {
  const data = (e as { response?: { data?: unknown } } | null)?.response?.data
  if (!(data instanceof Blob)) return fallback
  try {
    const body = JSON.parse(await data.text()) as { message?: string; attachments?: unknown }
    const list = Array.isArray(body.attachments) ? body.attachments.map(String) : []
    return [body.message || fallback, ...list].join('\n')
  } catch {
    return fallback
  }
}

/** 파일로 받으려다 막힌 응답(JSON)의 오류 코드 (CR-227) */
export async function blobErrorCode(e: unknown): Promise<string | undefined> {
  const data = (e as { response?: { data?: unknown } } | null)?.response?.data
  if (!(data instanceof Blob)) return undefined
  try {
    return (JSON.parse(await data.text()) as { error?: string }).error
  } catch {
    return undefined
  }
}

/**
 * 받은 파일을 새 창으로 연다. 기다리는 동안 창이 막히지 않게 누른 순간 빈 창을 먼저 열고, 실패하면 닫고 오류를 넘긴다.
 * 연 창은 관리자 화면과 같은 출처라 type 에 스크립트를 담는 형식(html, svg)을 넣지 않는다 (BIZ-173)
 */
export async function openInNewWindow(load: () => Promise<{ data: Blob }>, type: string): Promise<void> {
  const win = window.open('', '_blank')
  try {
    const res = await load()
    const url = URL.createObjectURL(new Blob([res.data], { type }))
    if (win) win.location.href = url
    else window.open(url, '_blank')
    setTimeout(() => URL.revokeObjectURL(url), 60_000)
  } catch (e) {
    win?.close()
    throw e
  }
}

/** 받은 PDF 를 새 창으로 연다. 막히면 안내 문구를 돌려준다 */
export async function openPdf(load: () => Promise<{ data: Blob }>, fallback: string): Promise<string | null> {
  try {
    await openInNewWindow(load, 'application/pdf')
    return null
  } catch (e) {
    return blobErrorMessage(e, fallback)
  }
}
