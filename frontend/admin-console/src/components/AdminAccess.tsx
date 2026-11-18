/**
 * CR-207 내 권한. 로그인 뒤 메뉴 띠를 그리기 전에 GET /admin/me 를 읽고, 서버가 메뉴 권한으로 막거나
 * 관리자 권한 화면이 내 등급을 바꾸면 다시 읽는다 (T3-4 CR-207 데이터 로딩 1).
 */
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { getAdminMe } from '../api/client'
import { ADMIN_ACCESS_CHANGED } from './adminMenus'
import { AdminAccessContext, type AdminAccessState } from './adminAccessContext'

export function AdminAccessProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AdminAccessState>({ status: 'loading' })

  // 다시 읽는 동안에는 지금 메뉴 띠를 그대로 둔다. 처음 읽기만 불러오는 중으로 보인다
  const load = useCallback(() => {
    getAdminMe()
      .then((res) => setState({ status: 'ready', me: res.data }))
      .catch((err) => {
        const status = err?.response?.status
        // 401 과 403 은 응답 처리기가 로그인 화면으로 보낸다
        if (status === 401 || status === 403) return
        setState((prev) => (prev.status === 'ready' ? prev : { status: 'failed' }))
      })
  }, [])

  const reload = useCallback(() => {
    setState((prev) => (prev.status === 'failed' ? { status: 'loading' } : prev))
    load()
  }, [load])

  useEffect(() => {
    load()
    window.addEventListener(ADMIN_ACCESS_CHANGED, load)
    return () => window.removeEventListener(ADMIN_ACCESS_CHANGED, load)
  }, [load])

  const value = useMemo(() => ({ state, reload }), [state, reload])
  return <AdminAccessContext.Provider value={value}>{children}</AdminAccessContext.Provider>
}
