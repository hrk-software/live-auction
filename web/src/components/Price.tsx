import type { Lot } from '../api/types'
import { formatMoney } from '../lib/money'

export function Price({ lot }: { lot: Lot }) {
  return (
    <div className="figure">
      <span className="figure-label">{priceLabel(lot)}</span>
      <span className="figure-value">{formatMoney(lot.priceCents ?? lot.startingPriceCents)}</span>
    </div>
  )
}

function priceLabel(lot: Lot): string {
  if (lot.status === 'SOLD') return 'Sold for'
  if (lot.priceCents === null) return 'Starting price'
  return lot.status === 'UNSOLD' ? 'Highest bid' : 'Current price'
}

export const bidCountText = (count: number) => (count === 1 ? '1 bid' : `${count} bids`)
