import { describe, expect, it } from 'vitest'
import { FREE_BENEFITS, PLAN_CONSULT, PLAN_FREE, PLAN_MEMBER } from './homeContent'
import { FEATURES, SERVICE_ITEMS } from './pricingContent'

// 없는 기능. 열면 메뉴 정의와 함께 여기서도 뺀다
const NOT_OFFERED = ['카카오톡', '제안서 자문']

describe('CR-226 혜택 문구', () => {
  it('TC-AD-027 무료혜택_회원전용기능없음', () => {
    const memberOnly = FEATURES.filter((f) => !f.free).map((f) => f.title.replace(/ \(.*\)$/, ''))
    expect(memberOnly).toContain('입찰 신청')
    const freeTexts = [...FREE_BENEFITS, ...PLAN_FREE.items]
    expect(freeTexts.filter((t) => memberOnly.some((m) => t.includes(m)))).toEqual([])
  })

  it('TC-AD-028 혜택문구_없는기능없음', () => {
    const texts = [...PLAN_FREE.items, ...PLAN_MEMBER.items, ...PLAN_CONSULT.items, ...SERVICE_ITEMS.flatMap((s) => [s.title, s.desc])]
    expect(texts.filter((t) => NOT_OFFERED.some((n) => t.includes(n)))).toEqual([])
  })
})
