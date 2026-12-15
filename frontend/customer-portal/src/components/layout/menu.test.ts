import { describe, expect, it } from 'vitest'
import { MENU, findPendingItem, isReady } from './menu'

const PENDING_KEYS = ['proposal-review', 'kakao']

describe('CR-226 메뉴의 준비 중 항목', () => {
  const items = MENU.flatMap((g) => g.items)

  it('TC-AD-026 메뉴_준비중항목없음', () => {
    expect(items.filter((i) => !isReady(i))).toEqual([])
    expect(items.filter((i) => PENDING_KEYS.includes(i.key))).toEqual([])
  })

  it('TC-AD-026 준비안내_항목찾음', () => {
    const found = PENDING_KEYS.map(findPendingItem)
    expect(found.map((f) => f?.item.label)).toEqual(['제안서 자문', '카카오톡 알림'])
    // 준비 안내 화면 왼쪽의 묶음 메뉴에도 준비 중 항목이 나오지 않는다
    expect(found.flatMap((f) => f?.group.items ?? []).filter((i) => !isReady(i))).toEqual([])
  })

  it('TC-AD-026 준비안내_화면있는항목은_찾지않음', () => {
    expect([findPendingItem('faq'), findPendingItem('none')]).toEqual([undefined, undefined])
  })
})
