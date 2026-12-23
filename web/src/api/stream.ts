import type { LotEvent } from './types'

export type Connection = 'connecting' | 'live' | 'reconnecting'

const RETRY_MS = 3000

/**
 * Follows one lot. EventSource reconnects by itself after a dropped connection,
 * but gives up for good when the server answers with an error, so that case is retried here.
 */
export function followLot(
  lotId: number,
  onEvent: (event: LotEvent) => void,
  onConnection: (connection: Connection) => void,
): () => void {
  let source: EventSource
  let retryTimer: ReturnType<typeof setTimeout> | undefined

  function connect() {
    source = new EventSource(`/api/lots/${lotId}/stream`)
    source.onopen = () => onConnection('live')
    source.addEventListener('lot', (message) => onEvent(JSON.parse(message.data) as LotEvent))
    source.onerror = () => {
      onConnection('reconnecting')
      if (source.readyState === EventSource.CLOSED) retryTimer = setTimeout(connect, RETRY_MS)
    }
  }

  connect()
  return () => {
    clearTimeout(retryTimer)
    source.close()
  }
}
