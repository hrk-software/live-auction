import { describe, expect, it } from 'vitest'
import type { Lot, MyBid } from '../api/types'
import { makeEvent, makeLot } from '../test/fixtures'
import { emptyLotState, lotReducer, type LotState } from './lotState'
import { standingOf } from './standing'

const load = (state: LotState, lot: Lot, myBid: MyBid | null = null) =>
  lotReducer(state, { type: 'loaded', lot, history: [], myBid })
const receive = (state: LotState, ...events: ReturnType<typeof makeEvent>[]) =>
  events.reduce((current, event) => lotReducer(current, { type: 'event', event }), state)

describe('event ordering', () => {
  const start = load(emptyLotState, makeLot({ lastSeq: 3 }))

  it('applies the next event', () => {
    const { lot, history } = receive(start, makeEvent(4))
    expect(lot).toMatchObject({ lastSeq: 4, priceCents: 540_000, minimumBidCents: 550_000, bidCount: 4 })
    expect(history.map((entry) => entry.seq)).toEqual([4])
  })

  it('ignores duplicates and older events', () => {
    const after = receive(start, makeEvent(5))
    expect(receive(after, makeEvent(5), makeEvent(4), makeEvent(2))).toBe(after)
  })

  it('asks for a refresh when it notices a gap, but not for the plain next event', () => {
    expect(receive(start, makeEvent(4)).refreshFor).toBe(0)
    expect(receive(start, makeEvent(6)).refreshFor).toBe(6)
  })

  it('keeps newer events when a slower answer arrives after them', () => {
    const after = load(receive(start, makeEvent(5)), makeLot({ lastSeq: 4, priceCents: 1 }))
    expect(after.lot).toMatchObject({ lastSeq: 5, priceCents: 550_000 })
  })

  it('merges fetched and streamed history, newest first, without repeats', () => {
    const state = lotReducer(receive(start, makeEvent(5)), {
      type: 'loaded',
      lot: makeLot({ lastSeq: 5 }),
      history: [makeEvent(5), makeEvent(4), makeEvent(3)],
      myBid: null,
    })
    expect(state.history.map((entry) => entry.seq)).toEqual([5, 4, 3])
  })
})

describe('standing', () => {
  const lot = makeLot({ leader: 'Bidder 2' })
  const leading = load(emptyLotState, lot, { lot, yourMaxCents: 900_000, leading: true, won: false })

  it('stays leading while the leader is still us', () => {
    const { lot, mine } = receive(leading, makeEvent(4, { bidder: 'Bidder 2' }))
    expect(standingOf(lot!, mine)).toBe('leading')
  })

  it('is outbid as soon as someone else leads', () => {
    const { lot, mine } = receive(leading, makeEvent(4, { bidder: 'Bidder 3' }))
    expect(standingOf(lot!, mine)).toBe('outbid')
  })

  it('is won only when the server says SOLD', () => {
    const ended = load(leading, makeLot({ leader: 'Bidder 2', endsAt: '2020-01-01T00:00:00Z' }), {
      lot,
      yourMaxCents: 900_000,
      leading: true,
      won: false,
    })
    expect(standingOf(ended.lot!, ended.mine)).toBe('leading')
    const close = (status: 'SOLD' | 'UNSOLD') => {
      const { lot, mine } = receive(ended, makeEvent(4, { type: 'CLOSED', bidder: 'Bidder 2', status }))
      return standingOf(lot!, mine)
    }
    expect(close('SOLD')).toBe('won')
    expect(close('UNSOLD')).toBe('lost')
  })
})
