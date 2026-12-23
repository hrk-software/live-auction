/**
 * Estimates the server's time. It measures elapsed time with performance.now(),
 * so a wrong or changed device clock has no effect on countdowns.
 */
export class ServerClock {
  private offset: number | null = null
  private roundTrip = Infinity

  constructor(private readonly elapsed: () => number = () => performance.now()) {}

  addSample(serverTime: number, sentAt: number, receivedAt: number): void {
    const roundTrip = receivedAt - sentAt
    // The server read its clock somewhere between sending and receiving; assume the middle.
    const offset = serverTime - (sentAt + receivedAt) / 2
    // Two good samples differ by at most half of each round trip. A bigger gap means our
    // timer stopped (a sleeping laptop), so the new sample wins even if it is less exact.
    const outOfDate =
      this.offset === null || Math.abs(offset - this.offset) > (roundTrip + this.roundTrip) / 2
    if (outOfDate || roundTrip <= this.roundTrip) {
      this.offset = offset
      this.roundTrip = roundTrip
    }
  }

  /** Milliseconds since 1970 on the server. Falls back to the device clock before the first answer. */
  now(): number {
    return this.offset === null ? Date.now() : this.elapsed() + this.offset
  }
}

export const serverClock = new ServerClock()
