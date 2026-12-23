import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '../api/client'
import { attemptFor, sendUntilKnown } from './bidAttempt'

const accepted = { seq: 4, priceCents: 510_000, leading: true, endsAt: '', replayed: false }
const lost = () => Promise.reject(new TypeError('Failed to fetch'))
const refused = (...args: ConstructorParameters<typeof ApiError>) => () => Promise.reject(new ApiError(...args))
const NO_WAIT = [0, 0]

function run(...answers: (() => Promise<typeof accepted>)[]) {
  const send = vi.fn(() => answers.shift()!())
  const onUncertain = vi.fn()
  const outcome = sendUntilKnown(attemptFor(null, 600_000), send, onUncertain, NO_WAIT)
  return { send, onUncertain, outcome }
}

describe('attemptFor', () => {
  it('reuses the key for the same amount and makes a new one for another', () => {
    const first = attemptFor(null, 600_000)
    expect(first.key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
    expect(attemptFor(first, 600_000)).toBe(first)
    expect(attemptFor(first, 610_000).key).not.toBe(first.key)
  })
})

describe('sendUntilKnown', () => {
  it('retries after a lost answer and reports the final one', async () => {
    const { send, onUncertain, outcome } = run(lost, refused(502), async () => accepted)
    expect(await outcome).toEqual({ kind: 'accepted', result: accepted })
    expect(send).toHaveBeenCalledTimes(3)
    expect(onUncertain).toHaveBeenCalledTimes(2)
  })

  it('stops at once when the server refuses', async () => {
    const { send, onUncertain, outcome } = run(refused(422, 'TOO_LOW', 510_000))
    expect(await outcome).toMatchObject({ kind: 'refused', error: { minimumCents: 510_000 } })
    expect(send).toHaveBeenCalledTimes(1)
    expect(onUncertain).not.toHaveBeenCalled()
  })

  it('does not take a rate limit as proof that an earlier lost try failed', async () => {
    expect(await run(refused(429)).outcome).toMatchObject({ kind: 'refused' })
    expect(await run(lost, refused(429), async () => accepted).outcome).toMatchObject({ kind: 'accepted' })
  })

  it('gives up as uncertain, never as failed', async () => {
    expect(await run(lost, lost, lost).outcome).toEqual({ kind: 'uncertain' })
  })
})
