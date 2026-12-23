import type { Lot } from '../api/types'
import { formatMoney } from '../lib/money'

/** Shows how far the price is from the bidder's own maximum. */
export function MaxMeter({ lot, maxCents }: { lot: Lot; maxCents: number }) {
  const price = lot.priceCents ?? lot.startingPriceCents
  const passed = price > maxCents
  const lower = Math.min(price, maxCents)
  const upper = Math.max(price, maxCents)
  // Starting a little below the starting price keeps the first part of the bar visible.
  const from = lot.startingPriceCents * 0.8
  const split = `${(((lower - from) / (upper - from)) * 100).toFixed(1)}%`

  const priceLabel = <Label name="Price" cents={price} />
  const maxLabel = <Label name="Your maximum" cents={maxCents} />
  return (
    <div className={passed ? 'meter meter-passed' : 'meter'}>
      <svg className="meter-bar" aria-hidden="true" focusable="false">
        <rect className="meter-rest" width="100%" height="100%" />
        <rect className="meter-filled" width={split} height="100%" />
      </svg>
      <dl className="meter-labels">
        {passed ? maxLabel : priceLabel}
        {passed ? priceLabel : maxLabel}
      </dl>
      <p className="quiet">Only you can see your maximum.</p>
    </div>
  )
}

function Label({ name, cents }: { name: string; cents: number }) {
  return (
    <div>
      <dt>{name}</dt>
      <dd>{formatMoney(cents)}</dd>
    </div>
  )
}
