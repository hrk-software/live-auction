export type LotStatus = 'OPEN' | 'SOLD' | 'UNSOLD'

export interface Lot {
  id: number
  title: string
  description: string
  modelYear: number
  odometerMiles: number
  damage: string
  startingPriceCents: number
  priceCents: number | null
  minimumBidCents: number
  bidCount: number
  /** Public alias on this lot, such as "Bidder 2". */
  leader: string | null
  reserveMet: boolean
  startsAt: string
  endsAt: string
  serverTime: string
  status: LotStatus
  lastSeq: number
}

/** `bidder` is whoever leads after the event, not always the person who bid. */
export interface HistoryEntry {
  seq: number
  type: 'BID' | 'CLOSED'
  at: string
  priceCents: number | null
  bidder: string | null
  endsAt: string
}

export interface LotEvent extends HistoryEntry {
  bidCount: number
  status: LotStatus
  minimumBidCents: number
}

export interface BidAccepted {
  seq: number
  priceCents: number
  leading: boolean
  endsAt: string
  replayed: boolean
}

export interface MyBid {
  lot: Lot
  yourMaxCents: number
  leading: boolean
  won: boolean
}
