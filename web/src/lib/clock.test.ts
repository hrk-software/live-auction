import { describe, expect, it } from 'vitest'
import { ServerClock } from './clock'

const SERVER = Date.UTC(2030, 0, 1)

function clockAt() {
  let elapsed = 0
  const clock = new ServerClock(() => elapsed)
  return { clock, advanceTo: (ms: number) => (elapsed = ms) }
}

describe('ServerClock', () => {
  it('uses server time, however wrong the device clock is', () => {
    const { clock, advanceTo } = clockAt()
    clock.addSample(SERVER, 1000, 1200)
    advanceTo(1200)
    expect(clock.now()).toBe(SERVER + 100) // half the round trip has passed since the server answered
    advanceTo(6200)
    expect(clock.now()).toBe(SERVER + 5100)
  })

  it('keeps the sample with the shortest round trip', () => {
    const { clock, advanceTo } = clockAt()
    clock.addSample(SERVER, 0, 20)
    clock.addSample(SERVER + 1900, 1000, 3000) // slow answer, about 90 ms off
    advanceTo(3000)
    expect(clock.now()).toBe(SERVER + 2990)
  })

  it('takes a new sample when the timer has clearly stopped in between', () => {
    const { clock, advanceTo } = clockAt()
    clock.addSample(SERVER, 0, 20)
    clock.addSample(SERVER + 3_600_000, 1000, 1100) // the laptop slept for an hour
    advanceTo(1100)
    expect(clock.now()).toBe(SERVER + 3_600_050)
  })
})
