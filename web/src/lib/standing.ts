import type { Lot, MyBid } from '../api/types'
import type { Mine } from './lotState'

export type Standing = 'none' | 'leading' | 'outbid' | 'won' | 'lost'

/**
 * Where the bidder stands. When someone else takes the lead we can say so at once,
 * because the leader's alias is no longer ours. "won" needs the server to have sold the lot.
 */
export function standingOf(lot: Lot, mine: Mine | null): Standing {
  if (!mine) return 'none'
  const inFront = mine.leading && mine.alias === lot.leader
  return standingFor(lot, inFront)
}

export function standingOfMyBid({ lot, leading, won }: MyBid): Standing {
  return standingFor(lot, lot.status === 'OPEN' ? leading : won)
}

function standingFor(lot: Lot, inFront: boolean): Standing {
  if (lot.status === 'OPEN') return inFront ? 'leading' : 'outbid'
  return lot.status === 'SOLD' && inFront ? 'won' : 'lost'
}

/** A leader may raise their own maximum by any amount; everyone else must beat the price. */
export function minimumFor(lot: Lot, mine: Mine | null): number {
  return mine && standingOf(lot, mine) === 'leading' ? mine.maxCents + 1 : lot.minimumBidCents
}
