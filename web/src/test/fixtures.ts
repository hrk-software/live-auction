import type { Lot, LotEvent } from '../api/types'

const inMinutes = (minutes: number) => new Date(Date.now() + minutes * 60_000).toISOString()

export function makeLot(changes: Partial<Lot> = {}): Lot {
  return {
    id: 7,
    title: '2021 Test Sedan',
    description: 'Runs and drives.',
    modelYear: 2021,
    odometerMiles: 48210,
    damage: 'Front end',
    startingPriceCents: 100_000,
    priceCents: 500_000,
    minimumBidCents: 510_000,
    bidCount: 3,
    leader: 'Bidder 1',
    reserveMet: true,
    startsAt: inMinutes(-60),
    endsAt: inMinutes(10),
    serverTime: inMinutes(0),
    status: 'OPEN',
    lastSeq: 3,
    ...changes,
  }
}

export function makeEvent(seq: number, changes: Partial<LotEvent> = {}): LotEvent {
  return {
    seq,
    type: 'BID',
    at: inMinutes(0),
    priceCents: 500_000 + seq * 10_000,
    bidder: 'Bidder 1',
    bidCount: seq,
    endsAt: inMinutes(10),
    status: 'OPEN',
    minimumBidCents: 510_000 + seq * 10_000,
    ...changes,
  }
}
