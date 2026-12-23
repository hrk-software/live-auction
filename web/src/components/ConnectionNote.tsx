import type { Connection } from '../api/stream'

const TEXT: Record<Connection, string> = {
  connecting: 'Connecting to live prices',
  live: 'Live prices',
  reconnecting: 'Reconnecting. The price shown may be out of date.',
}

export function ConnectionNote({ connection }: { connection: Connection }) {
  return (
    <p className={`connection connection-${connection}`}>
      <span className="connection-dot" aria-hidden="true" />
      {TEXT[connection]}
    </p>
  )
}
