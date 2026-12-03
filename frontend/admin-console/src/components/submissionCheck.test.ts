import { describe, expect, it } from 'vitest'
import { blockerLabel, periodMismatchText } from './submissionCheck'

describe('제출 검사 가격 표 기간 (CR-213)', () => {
  it('TC-COMP-100 막는이유글과불일치줄글', () => {
    expect(blockerLabel('PRICE_PERIOD_MISMATCH')).toBe('계약 기간과 수량이 다른 가격 표 줄')
    expect(
      periodMismatchText({
        clin: '0001AA',
        period: 'Base Period',
        quantity: 11,
        unit: 'Months',
        periodStart: '2025-06-15',
        periodEnd: '2025-12-14',
        months: 6,
      }),
    ).toBe('0001AA (Base Period): 수량 11 Months, 계약 기간 2025-06-15 ~ 2025-12-14 (6개월)')
  })
})
