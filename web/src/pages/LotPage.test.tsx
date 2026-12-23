import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Lot, LotEvent, MyBid } from '../api/types'
import { SessionProvider } from '../hooks/useSession'
import { makeEvent, makeLot } from '../test/fixtures'
import { LotPage } from './LotPage'

class FakeEventSource extends EventTarget {
  static readonly CLOSED = 2
  static current: FakeEventSource
  readyState = 1
  onopen?: () => void
  onerror?: () => void
  constructor(readonly url: string) {
    super()
    FakeEventSource.current = this
  }
  close() {
    this.readyState = FakeEventSource.CLOSED
  }
  push(event: LotEvent) {
    act(() => void this.dispatchEvent(new MessageEvent('lot', { data: JSON.stringify(event) })))
  }
}

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })

let lot: Lot
let myBid: MyBid | null
let demoSessions: number
let bids: { key: string | null; maxCents: number }[]
/** Answers for POST /bids, in order. */
let answers: (() => Response)[]

const lose = () => {
  throw new TypeError('Failed to fetch')
}
const accept = () => json({ seq: 4, priceCents: 510_000, leading: true, endsAt: lot.endsAt, replayed: false }, 201)

async function fakeFetch(url: string, init: RequestInit = {}) {
  if (url === '/api/config') return json({ demo: true, serverTime: new Date().toISOString() })
  if (url === '/api/demo/session') return json({ token: `token-${++demoSessions}`, name: 'Demo bidder' }, 201)
  if (url === '/api/lots/7/my-bid') return myBid ? json(myBid) : json({ code: 'NO_BID' }, 404)
  if (url.endsWith('/history')) return json([])
  if (url.endsWith('/bids')) {
    const { maxCents } = JSON.parse(String(init.body))
    bids.push({ key: new Headers(init.headers).get('Idempotency-Key'), maxCents })
    return answers.shift()!()
  }
  return json(lot)
}

const lead = (yourMaxCents: number) => {
  lot = makeLot({ leader: 'Bidder 2' })
  myBid = { lot, yourMaxCents, leading: true, won: false }
}

async function open() {
  render(
    <SessionProvider>
      <LotPage id={7} />
    </SessionProvider>,
  )
  return screen.findByRole('textbox')
}

async function bid(amount: string) {
  const user = userEvent.setup({ delay: null })
  await user.clear(screen.getByRole('textbox'))
  await user.type(screen.getByRole('textbox'), `${amount}{Enter}`)
  return user
}

beforeEach(() => {
  lot = makeLot()
  myBid = null
  demoSessions = 0
  bids = []
  answers = []
  vi.stubGlobal('fetch', vi.fn(fakeFetch))
  vi.stubGlobal('EventSource', FakeEventSource)
})

describe('bidding', () => {
  it('places a bid, then shows the lead and the own maximum', async () => {
    await open()
    answers = [
      () => {
        lead(800_000)
        return accept()
      },
    ]
    await bid('8,000')
    expect(await screen.findByText('You are leading')).toBeTruthy()
    expect(screen.getByText('Bid placed. Your maximum is $8,000.')).toBeTruthy()
    expect(bids).toHaveLength(1)
    expect(bids[0]!.maxCents).toBe(800_000)
    expect(demoSessions).toBe(1)
  })

  it('does not send an amount below the minimum', async () => {
    await open()
    await bid('5000')
    expect(screen.getByText('The minimum bid is now $5,100.')).toBeTruthy()
    expect(bids).toHaveLength(0)
  })

  it('shows the new minimum when the server says the bid came too late', async () => {
    await open()
    answers = [() => json({ code: 'TOO_LOW', minimumCents: 620_000 }, 422)]
    await bid('6000')
    expect(await screen.findByText('Your bid was not placed. The minimum is now $6,200.')).toBeTruthy()
  })

  it('asks before sending more than five times the minimum', async () => {
    await open()
    answers = [accept]
    const user = await bid('25,500.01')
    expect(screen.getByRole('heading', { name: 'Bid up to $25,500.01?' })).toBe(document.activeElement)
    expect(bids).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Yes, bid up to $25,500.01' }))
    expect(bids).toHaveLength(1)
  })

  it('sends exactly five times the minimum without asking', async () => {
    await open()
    answers = [accept]
    await bid('25,500')
    expect(bids).toHaveLength(1)
  })
})

describe('a bid whose answer got lost', () => {
  /** Fails the first send and all automatic retries. */
  async function loseBid(amount: string, afterwards?: () => void) {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'], shouldAdvanceTime: true })
    answers = [lose, lose, lose, lose]
    const user = await bid(amount)
    expect(screen.getByText('Checking your bid.')).toBeTruthy()
    afterwards?.()
    await act(() => vi.advanceTimersByTimeAsync(7000))
    if (!afterwards) expect(screen.getByText('We could not confirm your bid')).toBeTruthy()
    vi.useRealTimers()
    return user
  }

  it('is retried with the same key, automatically and by hand', async () => {
    await open()
    const user = await loseBid('6000')
    answers = [accept]
    await user.click(screen.getByRole('button', { name: 'Check again' }))
    expect(await screen.findByText('Bid placed. Your maximum is $6,000.')).toBeTruthy()
    expect(bids).toHaveLength(5)
    expect(new Set(bids.map((one) => one.key)).size).toBe(1)
  })

  it('counts as placed when our maximum shows that it arrived', async () => {
    await open()
    await loseBid('6000', () => lead(600_000))
    expect(await screen.findByText('Bid placed. Your maximum is $6,000.')).toBeTruthy()
    expect(bids).toHaveLength(4)
  })

  it('gets a new key when the amount changes', async () => {
    await open()
    const user = await loseBid('6000')
    answers = [accept]
    await user.click(screen.getByRole('button', { name: 'Change amount' }))
    await bid('6500')
    expect(bids).toHaveLength(5)
    expect(bids[4]!.maxCents).toBe(650_000)
    expect(bids[4]!.key).not.toBe(bids[0]!.key)
  })
})

describe('live changes', () => {
  it('turns to outbid, and reads it out once', async () => {
    lead(800_000)
    await open()
    expect(await screen.findByText('You are leading')).toBeTruthy()
    FakeEventSource.current.push(makeEvent(4, { bidder: 'Bidder 3', priceCents: 810_000, minimumBidCents: 820_000 }))
    expect(screen.getByText('You have been outbid')).toBeTruthy()
    expect(screen.getByText('You have been outbid. The price is $8,100.')).toBeTruthy()
  })

  it('claims a win only after the lot is sold', async () => {
    lead(800_000)
    lot.endsAt = new Date(Date.now() - 1000).toISOString()
    render(
      <SessionProvider>
        <LotPage id={7} />
      </SessionProvider>,
    )
    expect(await screen.findByText('Time is up. Waiting for the final result.')).toBeTruthy()
    expect(screen.queryByText('You won this lot')).toBeNull()
    FakeEventSource.current.push(makeEvent(4, { type: 'CLOSED', bidder: 'Bidder 2', status: 'SOLD' }))
    expect(screen.getByText('You won this lot')).toBeTruthy()
  })

  it('says when the connection is lost and restored', async () => {
    await open()
    act(() => FakeEventSource.current.onopen?.())
    expect(screen.getByText('Live prices')).toBeTruthy()
    act(() => FakeEventSource.current.onerror?.())
    expect(screen.getByText('Reconnecting. The price shown may be out of date.')).toBeTruthy()
    act(() => FakeEventSource.current.onopen?.())
    expect(screen.getByText('Connected again.')).toBeTruthy()
  })
})

it('gives up its stream in the background, and catches up when it is visible again', async () => {
  const visibility = vi.spyOn(document, 'visibilityState', 'get')
  const show = (state: DocumentVisibilityState) => {
    visibility.mockReturnValue(state)
    act(() => void document.dispatchEvent(new Event('visibilitychange')))
  }
  lead(800_000)
  await open()
  const firstStream = FakeEventSource.current
  act(() => firstStream.onopen?.())
  show('hidden')
  expect(firstStream.readyState).toBe(FakeEventSource.CLOSED)
  expect(FakeEventSource.current).toBe(firstStream)
  expect(screen.queryByText('Live prices')).toBeNull()

  lot = makeLot({ leader: 'Bidder 3', priceCents: 810_000, lastSeq: 9 })
  myBid = { lot, yourMaxCents: 800_000, leading: false, won: false }
  show('visible')
  expect(FakeEventSource.current).not.toBe(firstStream)
  expect(await screen.findByText('You have been outbid')).toBeTruthy()
  visibility.mockRestore()
})

it('still learns its standing when refreshes are slower than the bids', async () => {
  await open()
  let started = 0
  const finish: (() => void)[] = []
  vi.mocked(fetch).mockImplementation(async (url, init) => {
    if (String(url).endsWith('/my-bid')) {
      started++
      await new Promise<void>((resolve) => finish.push(resolve))
    }
    return fakeFetch(String(url), init)
  })
  FakeEventSource.current.push(makeEvent(4, { bidder: 'Bidder 3' }))
  await waitFor(() => expect(started).toBe(1))
  // Another bid needs a refresh while the first is still running.
  FakeEventSource.current.push(makeEvent(5, { bidder: 'Bidder 2' }))
  await act(() => new Promise((resolve) => setTimeout(resolve, 400)))
  expect(started).toBe(1)

  lot = makeLot({ leader: 'Bidder 2', lastSeq: 5 })
  myBid = { lot, yourMaxCents: 800_000, leading: true, won: false }
  finish[0]!()
  // The first answer counts although a second refresh was already asked for.
  expect(await screen.findByText('You are leading')).toBeTruthy()
  await waitFor(() => expect(started).toBe(2))
  finish[1]!()
})

it('notices a dead connection that still looks open, and opens a new stream', async () => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'], shouldAdvanceTime: true })
  await open()
  const firstStream = FakeEventSource.current
  act(() => firstStream.onopen?.())
  vi.mocked(fetch).mockImplementation(async () => lose())
  await act(() => vi.advanceTimersByTimeAsync(15_000))
  expect(screen.getByText('Reconnecting. The price shown may be out of date.')).toBeTruthy()
  vi.mocked(fetch).mockImplementation((url, init) => fakeFetch(String(url), init))
  await act(() => vi.advanceTimersByTimeAsync(3000))
  expect(FakeEventSource.current).not.toBe(firstStream)
})

it('keeps working when session storage is blocked', async () => {
  const blocked = () => {
    throw new DOMException('denied', 'SecurityError')
  }
  vi.stubGlobal('sessionStorage', { getItem: blocked, setItem: blocked, removeItem: blocked, clear: () => {} })
  expect(await open()).toBeTruthy()
  expect(demoSessions).toBe(1)
})
