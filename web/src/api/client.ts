import { serverClock } from '../lib/clock'
import type { BidAttempt } from '../lib/bidAttempt'
import type { BidAccepted, HistoryEntry, Lot, MyBid } from './types'

const TIMEOUT_MS = 8000

/** The server answered, and the answer was an error. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string | null = null,
    readonly minimumCents: number | null = null,
    readonly retryAfterSeconds = 0,
  ) {
    super(code ?? `HTTP ${status}`)
  }
}

async function request<T>(path: string, token: string | null, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers)
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const response = await fetch(path, {
    ...init,
    headers,
    cache: 'no-store',
    signal: AbortSignal.timeout(TIMEOUT_MS),
  })
  if (!response.ok) throw await toApiError(response)
  return response.json() as Promise<T>
}

async function toApiError(response: Response): Promise<ApiError> {
  const retryAfter = Number(response.headers.get('Retry-After')) || 0
  // A proxy in front of the server may answer with HTML instead of a problem document.
  const problem = await response.json().catch(() => ({}))
  return new ApiError(response.status, problem.code, problem.minimumCents, retryAfter)
}

function nullIfNoBid(error: unknown): null {
  if (error instanceof ApiError && error.code === 'NO_BID') return null
  throw error
}

/** Runs a request and uses the server time in its answer to correct our clock. */
async function timed<T>(run: () => Promise<T>, serverTime: (answer: T) => string | undefined): Promise<T> {
  const sentAt = performance.now()
  const answer = await run()
  const time = serverTime(answer)
  if (time) serverClock.addSample(Date.parse(time), sentAt, performance.now())
  return answer
}

export const api = {
  config: () =>
    timed(() => request<{ demo: boolean; serverTime: string }>('/api/config', null), (c) => c.serverTime),

  startDemo: () =>
    request<{ token: string; name: string }>('/api/demo/session', null, { method: 'POST' }),

  me: (token: string) => request<{ id: number; name: string; admin: boolean }>('/api/me', token),

  lots: (status: 'open' | 'closed', page: number, size: number) =>
    timed(
      () => request<{ items: Lot[]; total: number }>(`/api/lots?status=${status}&page=${page}&size=${size}`, null),
      (answer) => answer.items[0]?.serverTime,
    ),

  lot: (id: number) => timed(() => request<Lot>(`/api/lots/${id}`, null), (lot) => lot.serverTime),

  history: (id: number) => request<HistoryEntry[]>(`/api/lots/${id}/history`, null),

  myBids: (token: string) =>
    timed(() => request<MyBid[]>('/api/me/bids', token), (bids) => bids[0]?.lot.serverTime),

  /** Null when this bidder has not bid on the lot. */
  myBid: (lotId: number, token: string) =>
    timed(() => request<MyBid>(`/api/lots/${lotId}/my-bid`, token).catch(nullIfNoBid), (bid) => bid?.lot.serverTime),

  bid: (lotId: number, attempt: BidAttempt, token: string) =>
    request<BidAccepted>(`/api/lots/${lotId}/bids`, token, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'Idempotency-Key': attempt.key },
      body: JSON.stringify({ maxCents: attempt.maxCents }),
    }),
}
