import { describe, expect, it } from 'vitest'
import { formatMoney, MAX_BID_CENTS, parseMoney } from './money'

describe('parseMoney', () => {
  it.each([
    ['5250', 525_000],
    ['5,250', 525_000],
    ['$5,250.00', 525_000],
    ['  1200.5 ', 120_050],
    ['0.01', 1],
    ['007', 700],
    ['100,000,000', MAX_BID_CENTS],
  ])('reads %s', (text, cents) => expect(parseMoney(text)).toBe(cents))

  // Multiplying these by 100 as decimals gives 114.99999999999999, 434.99999999999994 and 828.9999999999999.
  it.each([
    ['1.15', 115],
    ['4.35', 435],
    ['8.29', 829],
  ])('does not round %s', (text, cents) => expect(parseMoney(text)).toBe(cents))

  it.each(['', '0', '0.00', '-5', '1.234', '5,25', '1,2345', '1e5', '5 000', 'abc', '100000000.01', '9'.repeat(40)])(
    'refuses "%s"',
    (text) => expect(parseMoney(text)).toBeNull(),
  )
})

describe('formatMoney', () => {
  it.each([
    [525_000, '$5,250'],
    [525_001, '$5,250.01'],
    [50, '$0.50'],
    [MAX_BID_CENTS, '$100,000,000'],
  ])('writes %i cents', (cents, text) => expect(formatMoney(cents)).toBe(text))
})
