import type { HistoryEntry, Lot, LotEvent, MyBid } from '../api/types'

const HISTORY_LIMIT = 50

/** What the server last said about the signed-in bidder on this lot. */
export interface Mine {
  seq: number
  maxCents: number
  leading: boolean
  /** Our public alias. Known once we have led, because then we were the lot's leader. */
  alias: string | null
}

export interface LotState {
  lot: Lot | null
  history: HistoryEntry[]
  mine: Mine | null
  /** Sequence number of the last event that did not tell us everything; 0 if none. */
  refreshFor: number
}

export type LotAction =
  | { type: 'loaded'; lot: Lot; history: HistoryEntry[]; myBid: MyBid | null }
  | { type: 'event'; event: LotEvent }

export const emptyLotState: LotState = { lot: null, history: [], mine: null, refreshFor: 0 }

export function lotReducer(state: LotState, action: LotAction): LotState {
  return action.type === 'loaded' ? applyLoaded(state, action) : applyEvent(state, action.event)
}

/** The answers were fetched one by one while bids may have landed, so keep the newest of each. */
function applyLoaded(state: LotState, loaded: Extract<LotAction, { type: 'loaded' }>): LotState {
  const { myBid } = loaded
  let lot = newestLot(state.lot, loaded.lot)
  if (myBid) lot = newestLot(lot, myBid.lot)
  return {
    lot,
    history: mergeHistory(state.history, loaded.history),
    mine: newestMine(state.mine, myBid),
    refreshFor: state.refreshFor,
  }
}

function applyEvent(state: LotState, event: LotEvent): LotState {
  const { lot } = state
  // After a reconnect the server sends some events again, and a refresh may already include them.
  if (!lot || event.seq <= lot.lastSeq) return state

  const missedSome = event.seq > lot.lastSeq + 1
  const leaderChanged = event.bidder !== lot.leader
  // Events carry neither our own standing nor the reserve, so ask again when those may have changed.
  const needsRefresh = missedSome || leaderChanged || !lot.reserveMet || event.status !== 'OPEN'
  return {
    ...state,
    lot: {
      ...lot,
      priceCents: event.priceCents,
      minimumBidCents: event.minimumBidCents,
      bidCount: event.bidCount,
      leader: event.bidder,
      endsAt: event.endsAt,
      status: event.status,
      lastSeq: event.seq,
    },
    history: mergeHistory(state.history, [event]),
    refreshFor: needsRefresh ? event.seq : state.refreshFor,
  }
}

function newestLot(current: Lot | null, incoming: Lot): Lot {
  return current && current.lastSeq > incoming.lastSeq ? current : incoming
}

function newestMine(current: Mine | null, myBid: MyBid | null): Mine | null {
  if (!myBid) return null
  if (current && current.seq > myBid.lot.lastSeq) return current
  return {
    seq: myBid.lot.lastSeq,
    maxCents: myBid.yourMaxCents,
    leading: myBid.leading,
    alias: myBid.leading ? myBid.lot.leader : (current?.alias ?? null),
  }
}

function mergeHistory(current: HistoryEntry[], incoming: HistoryEntry[]): HistoryEntry[] {
  const bySeq = new Map([...current, ...incoming].map((entry) => [entry.seq, entry]))
  return [...bySeq.values()].sort((a, b) => b.seq - a.seq).slice(0, HISTORY_LIMIT)
}
