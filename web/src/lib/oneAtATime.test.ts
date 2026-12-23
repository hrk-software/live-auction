import { expect, it, vi } from 'vitest'
import { oneAtATime } from './oneAtATime'

it('lets a run finish, then answers all calls made meanwhile with one more', async () => {
  const finish: (() => void)[] = []
  const run = vi.fn(() => new Promise<void>((resolve) => finish.push(resolve)))
  const call = oneAtATime(run)

  const all = call()
  void call()
  void call()
  expect(run).toHaveBeenCalledTimes(1)
  finish[0]!()
  await vi.waitFor(() => expect(run).toHaveBeenCalledTimes(2))
  finish[1]!()
  await all
  expect(run).toHaveBeenCalledTimes(2)
})
