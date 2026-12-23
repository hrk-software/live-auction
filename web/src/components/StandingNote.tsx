import type { Lot } from '../api/types'
import { formatMoney } from '../lib/money'
import type { Standing } from '../lib/standing'

/** Says where the bidder stands. Not a live region: the lot page reads out changes once, in one place. */
export function StandingNote({ lot, standing, maxCents }: { lot: Lot; standing: Standing; maxCents: number | null }) {
  if (standing === 'none' || maxCents === null) return null
  const { title, detail } = wording(lot, standing)
  return (
    <div className={`standing standing-${standing}`}>
      <Mark standing={standing} />
      <div>
        <strong>{title}</strong>
        <p>{detail}</p>
      </div>
    </div>
  )
}

function wording(lot: Lot, standing: Exclude<Standing, 'none'>): { title: string; detail: string } {
  const price = formatMoney(lot.priceCents ?? lot.startingPriceCents)
  switch (standing) {
    case 'leading':
      return lot.reserveMet
        ? { title: 'You are leading', detail: 'We keep bidding for you, up to your maximum.' }
        : { title: 'You are leading', detail: 'The seller’s reserve is not met yet, so this would not sell at this price.' }
    case 'outbid':
      return { title: 'You have been outbid', detail: `Bid ${formatMoney(lot.minimumBidCents)} or more to get back in front.` }
    case 'won':
      return { title: 'You won this lot', detail: `Your final price is ${price}.` }
    case 'lost':
      return lot.status === 'SOLD'
        ? { title: 'You did not win this lot', detail: `It sold to another bidder for ${price}.` }
        : { title: 'This lot was not sold', detail: 'Bidding ended below the seller’s reserve.' }
  }
}

/** A tick or an upward arrow, so the state never depends on colour alone. */
function Mark({ standing }: { standing: Standing }) {
  const good = standing === 'leading' || standing === 'won'
  const shape = good ? 'M5 10.500l3.500 3.500L15 7' : standing === 'outbid' ? 'M10 15V5M5.500 9.500L10 5l4.500 4.500' : 'M5 10h10'
  return (
    <svg className="standing-mark" viewBox="0 0 20 20" aria-hidden="true" focusable="false">
      <path d={shape} />
    </svg>
  )
}
