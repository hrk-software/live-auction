import type { HistoryEntry } from '../api/types'
import { formatMoney } from '../lib/money'
import { formatClockTime } from '../lib/time'

/** `myAlias` is null until the bidder has led this lot at least once. */
export function BidHistory({ entries, myAlias }: { entries: HistoryEntry[]; myAlias: string | null }) {
  if (entries.length === 0) return <p>No bids yet. The first bid starts at the starting price.</p>
  return (
    <div className="table-scroll">
      <table className="history">
        <thead>
          <tr>
            <th scope="col">Time</th>
            <th scope="col">In front after this bid</th>
            <th scope="col" className="number">Price</th>
          </tr>
        </thead>
        <tbody>
          {entries.map((entry) => (
            <tr key={entry.seq}>
              <td>
                <time dateTime={entry.at}>{formatClockTime(entry.at)}</time>
              </td>
              <td>{entry.type === 'CLOSED' ? 'Bidding ended' : who(entry.bidder, myAlias)}</td>
              <td className="number">{entry.priceCents === null ? '' : formatMoney(entry.priceCents)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

const who = (bidder: string | null, myAlias: string | null) =>
  bidder !== null && bidder === myAlias ? `${bidder} (you)` : bidder
