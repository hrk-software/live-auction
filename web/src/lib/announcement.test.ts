import { describe, expect, it } from 'vitest'
import { makeLot } from '../test/fixtures'
import { announcement, type Announced } from './announcement'

const before: Announced = { lot: makeLot(), standing: 'leading', connection: 'live', lastMinute: false }

describe('announcement', () => {
  it('stays silent for ordinary price changes', () => {
    expect(announcement(before, { ...before, lot: { ...before.lot, priceCents: 600_000, lastSeq: 4 } })).toBeNull()
  })

  it('reads out being outbid, and a win only once sold', () => {
    expect(announcement(before, { ...before, standing: 'outbid' })).toMatch('You have been outbid')
    expect(announcement(before, { ...before, lot: { ...before.lot, status: 'SOLD' }, standing: 'won' })).toMatch('You won')
    expect(announcement(before, { ...before, lot: { ...before.lot, status: 'UNSOLD' }, standing: 'lost' })).toMatch('Not sold')
  })
})
