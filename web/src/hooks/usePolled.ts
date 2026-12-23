import { useCallback, useEffect, useRef, useState } from 'react'

const POLL_MS = 4000

/**
 * Loads something now and again every few seconds while the page is visible.
 * Lists use this: one event stream per row would use up the browser's connections.
 * `load` must be memoized; a new function starts over.
 */
export function usePolled<T>(load: () => Promise<T>) {
  const [data, setData] = useState<T | null>(null)
  const [failed, setFailed] = useState(false)
  /** Goes up when `load` changes, so that answers still on their way are ignored. */
  const visit = useRef(0)
  const running = useRef(false)

  const reload = useCallback(async () => {
    // Starting over every few seconds would hide that a server has stopped answering.
    if (running.current) return
    running.current = true
    const thisVisit = visit.current
    try {
      const next = await load()
      if (thisVisit !== visit.current) return
      setData(next)
      setFailed(false)
    } catch {
      if (thisVisit === visit.current) setFailed(true)
    } finally {
      if (thisVisit === visit.current) running.current = false
    }
  }, [load])

  useEffect(() => {
    setData(null)
    setFailed(false)
    void reload()
    const whenVisible = () => document.visibilityState === 'visible' && void reload()
    const timer = setInterval(whenVisible, POLL_MS)
    document.addEventListener('visibilitychange', whenVisible)
    return () => {
      visit.current++
      running.current = false
      clearInterval(timer)
      document.removeEventListener('visibilitychange', whenVisible)
    }
  }, [reload])

  return { data, failed, reload }
}
