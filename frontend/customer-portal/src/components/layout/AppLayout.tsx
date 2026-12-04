import { Outlet } from 'react-router-dom'
import { useScrollRestoration } from '../../hooks/useScrollRestoration'
import { AppHeader } from './AppHeader'
import { AppFooter } from './AppFooter'
import { useMemberSummary } from './useMemberSummary'
import '../../wjbid-aida.css'

/**
 * 공통 틀 (CR-127). 모든 고객 화면에 머리말과 꼬리말을 씌운다(로그인·회원가입은 CR-131 부터).
 * 보통 화면은 1200px 가운데 정렬 상자 안에 그리고, 홈은 띠가 화면 끝까지 차야 해서 상자 없이(contained=false) 그린다.
 * 회원 숫자는 머리말과 홈이 같이 쓰므로 여기서 한 번 읽어 Outlet context 로 넘긴다.
 */
export function AppLayout({ contained = true }: { contained?: boolean }) {
  const member = useMemberSummary()
  useScrollRestoration()

  return (
    <div className={`min-h-screen flex flex-col ${contained ? 'bg-surface' : 'bg-white'}`}>
      <AppHeader member={member} />
      <main className="flex-1">
        {contained ? (
          <div className="max-w-[1200px] mx-auto px-4 pt-3.5 pb-2 md:px-5 md:py-7 pc:px-0">
            <Outlet context={member} />
          </div>
        ) : (
          <Outlet context={member} />
        )}
      </main>
      <AppFooter />
    </div>
  )
}
