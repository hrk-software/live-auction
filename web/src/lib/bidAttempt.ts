import { ApiError } from '../api/client'
import type { BidAccepted } from '../api/types'

/**
 * One decision to bid. The server counts a key once per bidder, so sending
 * the same attempt again can never place a second bid.
 */
export interface BidAttempt {
  key: string
  maxCents: number
  /** True once a request got no clear answer: the bid may or may not have been placed. */
  uncertain: boolean
}

export type BidOutcome =
  | { kind: 'accepted'; result: BidAccepted }
  | { kind: 'refused'; error: ApiError }
  | { kind: 'uncertain' }

/** Keeps the attempt when the amount is the same, and starts a new one when it changed. */
export function attemptFor(previous: BidAttempt | null, maxCents: number): BidAttempt {
  if (previous?.maxCents === maxCents) return previous
  return { key: randomUuid(), maxCents, uncertain: false }
}

/** Sends the attempt, repeating it while the outcome is unknown. */
export async function sendUntilKnown(
  attempt: BidAttempt,
  send: () => Promise<BidAccepted>,
  onUncertain: () => void,
  retryDelaysMs = [1000, 2000, 4000],
): Promise<BidOutcome> {
  for (let tries = 0; ; tries++) {
    try {
      return { kind: 'accepted', result: await send() }
    } catch (error) {
      if (error instanceof ApiError && settles(error, attempt)) return { kind: 'refused', error }
      attempt.uncertain = true
      onUncertain()
      const delay = retryDelaysMs[tries]
      if (delay === undefined) return { kind: 'uncertain' }
      const retryAfterMs = error instanceof ApiError ? error.retryAfterSeconds * 1000 : 0
      await new Promise((resolve) => setTimeout(resolve, Math.max(delay, retryAfterMs)))
    }
  }
}

/** Whether this error tells us for certain that the attempt was not placed. */
function settles(error: ApiError, attempt: BidAttempt): boolean {
  if (error.status >= 500) return false
  // 401 and 429 are decided before the server looks at the key,
  // so they say nothing about an earlier try that got lost.
  if (error.status === 401 || error.status === 429) return !attempt.uncertain
  return true
}

/** crypto.randomUUID() only exists on https and localhost; this works on any address. */
function randomUuid(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 0x0f) | 0x40
  bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return hex.replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5')
}
