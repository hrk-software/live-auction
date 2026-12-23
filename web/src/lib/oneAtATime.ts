/**
 * Calls made while `run` is busy are answered by exactly one more run after it.
 * So a run is never thrown away, and the last one always starts after the last call.
 */
export function oneAtATime(run: () => Promise<void>): () => Promise<void> {
  let running = false
  let again = false
  return async () => {
    again = true
    if (running) return
    running = true
    try {
      while (again) {
        again = false
        await run()
      }
    } finally {
      running = false
    }
  }
}
