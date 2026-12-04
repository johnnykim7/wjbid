import { useEffect, useLayoutEffect, useRef } from 'react'
import { useLocation, useNavigationType } from 'react-router-dom'

/** 방문 기록 한 칸마다 떠날 때의 세로 위치. 새로고침 뒤 뒤로 가기에도 돌아오도록 탭 저장소에 둔다 */
const STORE_KEY = 'wjbid.scroll'
/** 돌아온 화면의 목록이 서버에서 늦게 와 쪽이 아직 짧을 때, 쪽이 자라기를 기다리는 최대 시간 */
const RESTORE_WAIT_MS = 5000

function readAll(): Record<string, number> {
  try {
    return JSON.parse(sessionStorage.getItem(STORE_KEY) || '{}') as Record<string, number>
  } catch {
    return {}
  }
}

function remember(key: string, y: number) {
  try {
    const all = readAll()
    all[key] = y
    sessionStorage.setItem(STORE_KEY, JSON.stringify(all))
  } catch { /* 저장소를 못 쓰면 돌아올 때 맨 위에서 보인다 */ }
}

/**
 * 주소를 새로 연 방문 기록 칸에는 라우터가 이름을 붙이지 않아 모두 같은 이름(default)이 된다.
 * 그대로 두면 다른 주소를 새로 열 때 앞서 새로 연 칸의 위치가 돌아오므로, 라우터가 뜨기 전에 고유 이름을 붙인다
 */
export function ensureHistoryKey() {
  const state = window.history.state as { key?: string } | null
  if (state?.key) return
  window.history.replaceState({ ...state, key: Math.random().toString(36).slice(2, 10) }, '')
}

/** 쪽이 그 위치까지 자랄 때까지 따라가며 옮긴다. 사람이 먼저 굴리거나 누르면 그만둔다 */
function restoreTo(y: number): () => void {
  const reach = () => {
    const max = document.documentElement.scrollHeight - window.innerHeight
    // 부드럽게 굴리면 맨 위에서 내려오는 것이 보여 바로 옮긴다
    window.scrollTo({ top: Math.min(y, Math.max(0, max)), behavior: 'instant' })
    return max >= y
  }
  if (reach()) return () => {}
  const observer = new ResizeObserver(() => {
    if (reach()) stop()
  })
  const timer = window.setTimeout(stop, RESTORE_WAIT_MS)
  function stop() {
    observer.disconnect()
    window.clearTimeout(timer)
    window.removeEventListener('wheel', stop)
    window.removeEventListener('pointerdown', stop)
    window.removeEventListener('keydown', stop)
  }
  observer.observe(document.body)
  window.addEventListener('wheel', stop, { passive: true })
  window.addEventListener('pointerdown', stop, { passive: true })
  window.addEventListener('keydown', stop)
  return stop
}

/**
 * 뒤로 가기, 앞으로 가기로 돌아온 화면은 떠날 때 보던 위치로, 다른 화면으로 옮기면 맨 위로 보낸다.
 * 같은 화면에서 조건만 바뀐 이동(주소의 ? 뒤만 바뀜)과 # 위치 이동은 위치를 건드리지 않는다.
 * 떠날 때 위치는 다음 화면이 그려지며 쪽 높이가 줄어 잘리기 전에 재야 해서, 굴릴 때마다 적어 둔 값을 쓴다.
 */
export function useScrollRestoration() {
  const { key, pathname, hash } = useLocation()
  const navigationType = useNavigationType()
  const yRef = useRef(0)
  const prevRef = useRef<{ pathname: string; hash: string } | null>(null)

  useEffect(() => {
    window.history.scrollRestoration = 'manual'
    yRef.current = window.scrollY
    let frame = 0
    const onScroll = () => {
      if (frame) return
      frame = window.requestAnimationFrame(() => {
        frame = 0
        yRef.current = window.scrollY
      })
    }
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => {
      window.removeEventListener('scroll', onScroll)
      window.cancelAnimationFrame(frame)
    }
  }, [])

  useLayoutEffect(() => {
    const prev = prevRef.current
    prevRef.current = { pathname, hash }
    let stopRestore = () => {}
    const saved = navigationType === 'POP' ? readAll()[key] : undefined
    if (saved != null) {
      stopRestore = restoreTo(saved)
    } else if (!hash && (!prev || prev.pathname !== pathname || prev.hash !== hash)) {
      window.scrollTo(0, 0)
    }
    return () => {
      stopRestore()
      remember(key, yRef.current)
    }
  }, [key]) // eslint-disable-line react-hooks/exhaustive-deps -- 방문 기록 한 칸이 바뀔 때만 돈다. 주소 값은 그 칸의 것이다
}
