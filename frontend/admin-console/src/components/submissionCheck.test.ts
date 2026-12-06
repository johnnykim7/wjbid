import { describe, expect, it } from 'vitest'
import { blockerLabel, headerMismatchText, periodMismatchText, sourceMismatchText } from './submissionCheck'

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

describe('제출 검사 가격 표 머리 줄과 원문 옮김 (CR-222)', () => {
  const none = { sourceQuantity: null, sourceUnit: null, sourceRef: null }

  it('TC-COMP-121 막는이유글과줄글', () => {
    expect(blockerLabel('PRICE_HEADER_QUANTITY')).toBe('수량이 붙은 머리 줄')
    expect(blockerLabel('PRICE_SOURCE_MISMATCH')).toBe('공고 가격 표와 다른 가격 표 줄')
    expect(
      headerMismatchText({ clin: '0001', period: 'Base Period', quantity: 6, unit: 'Month', subClins: ['0001AA', '0001AB'] }),
    ).toBe('0001 (Base Period): 수량 6 Month, 하위 줄 0001AA, 0001AB 가 있는 머리 줄')
    expect(
      sourceMismatchText({
        kind: 'MISSING', clin: '0001AA', period: 'Base Period', quantity: 6, unit: 'Months',
        sourceQuantity: 6, sourceUnit: 'Months', sourceRef: 'RFP.pdf p.3',
      }),
    ).toBe('0001AA: 공고 가격 표에 있으나 가격 표에 없음 (6 Months, RFP.pdf p.3)')
    expect(
      sourceMismatchText({ kind: 'EXTRA', clin: '0007', period: 'Base Period', quantity: 1, unit: 'Each', ...none }),
    ).toBe('0007 (Base Period): 공고 가격 표에 없는 줄')
    expect(
      sourceMismatchText({
        kind: 'QUANTITY', clin: '1003AD', period: 'Option Period 1', quantity: 2, unit: 'Lot',
        sourceQuantity: 4, sourceUnit: 'Lot', sourceRef: 'RFP.pdf p.6',
      }),
    ).toBe('1003AD (Option Period 1): 수량 2 Lot, 공고 가격 표 4 Lot (RFP.pdf p.6)')
  })
})
