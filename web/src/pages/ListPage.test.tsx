import { act, render, screen } from '@testing-library/react'
import { fireEvent } from '@testing-library/dom'
import { expect, it, vi } from 'vitest'
import { makeLot } from '../test/fixtures'
import { ListPage } from './ListPage'

const lots = (count: number) => Array.from({ length: count }, (_, index) => makeLot({ id: index + 1, title: `Lot ${index + 1} car` }))

function serve(open: () => ReturnType<typeof lots>) {
  const fetch = vi.fn(async (url: string, _init?: RequestInit) => {
    const page = Number(new URL(url, 'http://localhost').searchParams.get('page'))
    const items = open()
    return new Response(JSON.stringify({ items: items.slice(page * 24, (page + 1) * 24), total: items.length }))
  })
  vi.stubGlobal('fetch', fetch)
  return fetch
}

it('goes back a page when the last lot on the current one closes', async () => {
  vi.useFakeTimers()
  let open = lots(25)
  serve(() => open)
  render(<ListPage status="open" />)
  await act(() => vi.advanceTimersByTimeAsync(0))
  fireEvent.click(screen.getByRole('button', { name: 'Next' }))
  await act(() => vi.advanceTimersByTimeAsync(0))
  expect(screen.getByText('Lot 25 car')).toBeTruthy()

  open = lots(24)
  await act(() => vi.advanceTimersByTimeAsync(4000))
  expect(screen.getByText('Lot 1 car')).toBeTruthy()
  expect(screen.queryByText('No auctions are open right now.')).toBeNull()
})

it('waits for a slow poll instead of replacing it, and then says that prices may be old', async () => {
  vi.useFakeTimers()
  const fetch = serve(() => lots(1))
  render(<ListPage status="open" />)
  await act(() => vi.advanceTimersByTimeAsync(0))

  let timeOut = () => {}
  fetch.mockImplementation(() => new Promise((_, reject) => (timeOut = () => reject(new DOMException('', 'TimeoutError')))))
  await act(() => vi.advanceTimersByTimeAsync(4000))
  expect(fetch).toHaveBeenCalledTimes(2)
  await act(() => vi.advanceTimersByTimeAsync(4000))
  expect(fetch).toHaveBeenCalledTimes(2)
  timeOut()
  await act(() => vi.advanceTimersByTimeAsync(0))
  expect(screen.getByText('Connection lost. Prices may be out of date.')).toBeTruthy()
  expect(screen.getByText('Lot 1 car')).toBeTruthy()
})
