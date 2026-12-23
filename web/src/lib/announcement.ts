import type { Lot } from '../api/types'
import type { Connection } from '../api/stream'
import { formatMoney } from './money'
import type { Standing } from './standing'

export interface Announced {
  lot: Lot
  standing: Standing
  connection: Connection
  lastMinute: boolean
}

/**
 * The one sentence worth reading aloud after a change, or null.
 * Ordinary price changes stay silent: on a busy lot they would drown out everything else.
 */
export function announcement(before: Announced, now: Announced): string | null {
  const price = now.lot.priceCents === null ? '' : formatMoney(now.lot.priceCents)
  if (now.lot.status !== before.lot.status) {
    if (now.standing === 'won') return `You won this lot at ${price}.`
    return now.lot.status === 'SOLD' ? `Bidding has ended. Sold for ${price}.` : 'Bidding has ended. Not sold.'
  }
  if (now.standing !== before.standing) {
    if (now.standing === 'leading') return `You are leading at ${price}.`
    if (now.standing === 'outbid') return `You have been outbid. The price is ${price}.`
  }
  if (now.connection !== before.connection) {
    if (now.connection === 'reconnecting') return 'Connection lost. Reconnecting.'
    if (before.connection === 'reconnecting') return 'Connected again.'
  }
  if (Date.parse(now.lot.endsAt) > Date.parse(before.lot.endsAt)) return 'More time was added.'
  if (now.lastMinute && !before.lastMinute) return 'Less than one minute left.'
  return null
}
