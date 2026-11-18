/** CR-207 내 권한을 화면 어디서나 읽는 자리. 읽어 오는 쪽은 AdminAccess.tsx 의 AdminAccessProvider 다 */
import { createContext, useContext } from 'react'
import type { AdminMe } from '../api/client'

export type AdminAccessState =
  | { status: 'loading' }
  | { status: 'ready'; me: AdminMe }
  | { status: 'failed' }

export interface AdminAccessValue {
  state: AdminAccessState
  reload: () => void
}

export const AdminAccessContext = createContext<AdminAccessValue | null>(null)

export function useAdminAccess(): AdminAccessValue {
  const value = useContext(AdminAccessContext)
  if (!value) throw new Error('AdminAccessProvider 밖에서 내 권한을 읽었습니다')
  return value
}
