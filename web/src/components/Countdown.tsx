import { useRemaining } from '../hooks/useRemaining'
import type { Lot } from '../api/types'
import { formatDateTime, formatRemaining } from '../lib/time'

/** Time left on an open lot, or how it ended. */
export function Countdown({ lot }: { lot: Lot }) {
  const untilStart = useRemaining(lot.startsAt)
  const untilEnd = useRemaining(lot.endsAt)

  if (lot.status !== 'OPEN') {
    return (
      <Clock label="Ended">
        <time dateTime={lot.endsAt} className="clock-date">{formatDateTime(lot.endsAt)}</time>
      </Clock>
    )
  }
  if (untilStart > 0) return <Clock label="Starts in">{formatRemaining(untilStart)}</Clock>
  // Only the server ends a lot, and a last-second bid may still extend it.
  if (untilEnd === 0) return <Clock label="Time left">Closing</Clock>
  return (
    <Clock label="Time left" urgent={untilEnd <= 60}>
      <span role="timer">{formatRemaining(untilEnd)}</span>
    </Clock>
  )
}

function Clock({ label, urgent = false, children }: { label: string; urgent?: boolean; children: React.ReactNode }) {
  return (
    <div className="figure">
      <span className="figure-label">{label}</span>
      <span className={urgent ? 'figure-value urgent' : 'figure-value'}>{children}</span>
    </div>
  )
}
