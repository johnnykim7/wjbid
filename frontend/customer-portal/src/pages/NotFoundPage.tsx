import { Link } from 'react-router-dom'
import { Button } from '@therecommerce-develop/ds-ui'
import { NOT_FOUND_TEXT } from '../data/subpageContent'
import { NOT_FOUND_NAME } from '../seo/siteSeo'

/** 없는 주소 안내 (CR-226, T3-3 「없는 주소 안내」). 상용에서는 웹 서버가 404 로 답하면서 같은 글을 준다 */
export default function NotFoundPage() {
  const t = NOT_FOUND_TEXT
  return (
    <div className="bg-white border border-line rounded-[14px] px-5 sm:px-10 py-16 text-center">
      <h1 className="text-[28px] text-ink break-keep">{NOT_FOUND_NAME}</h1>
      <p className="mt-2 text-[16px] text-ink-sub break-keep">{t.desc}</p>
      <div className="mt-8 flex flex-wrap justify-center gap-2.5">
        <Button asChild variant="outline" size="lg"><Link to="/">{t.actions.home}</Link></Button>
        <Button asChild variant="outline" size="lg"><Link to="/search">{t.actions.open}</Link></Button>
        <Button asChild variant="primary" size="lg" className="bg-brand hover:bg-brand-strong"><Link to="/support">{t.actions.inquiry}</Link></Button>
      </div>
    </div>
  )
}
