/** 받은 내용을 원래 파일 이름으로 저장한다 */
export function saveAs(blob: Blob, fileName: string) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
  // 저장이 시작되기 전에 주소를 지우면 일부 브라우저가 받지 못한다
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

/**
 * 받은 파일을 새 탭으로 연다. 기다리는 동안 창이 막히지 않게 누른 순간 빈 탭을 먼저 열고, 실패하면 닫고 오류를 넘긴다.
 * 연 탭은 고객 화면과 같은 출처라 type 에 스크립트를 담는 형식(html, svg)을 넣지 않는다 (BIZ-173)
 */
export async function openInNewTab(load: () => Promise<{ data: Blob }>, type: string): Promise<void> {
  const tab = window.open('', '_blank')
  try {
    const { data } = await load()
    const url = URL.createObjectURL(new Blob([data], { type }))
    if (tab) tab.location.href = url
    else window.open(url, '_blank')
    setTimeout(() => URL.revokeObjectURL(url), 60_000)
  } catch (e) {
    tab?.close()
    throw e
  }
}

/** 파일로 받으려다 막힌 응답(JSON)의 오류 코드 */
export async function blobErrorCode(e: unknown): Promise<string | undefined> {
  const data = (e as { response?: { data?: unknown } } | null)?.response?.data
  if (!(data instanceof Blob)) return undefined
  try {
    return (JSON.parse(await data.text()) as { error?: string }).error
  } catch {
    return undefined
  }
}
