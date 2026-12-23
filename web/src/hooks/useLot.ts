import { useCallback, useEffect, useMemo, useReducer, useRef, useState } from 'react'
import { api, ApiError } from '../api/client'
import { followLot, type Connection } from '../api/stream'
import { emptyLotState, lotReducer } from '../lib/lotState'
import { oneAtATime } from '../lib/oneAtATime'
import { useSession } from './useSession'
import { useVisible } from './useVisible'

const REFRESH_DELAY_MS = 300
const RETRY_DELAY_MS = 3000
const CHECK_EVERY_MS = 15_000

export type LoadError = 'not-found' | 'unavailable'

/** Loads a lot, then keeps it current from the event stream. */
export function useLot(id: number) {
  const { bidder, signOut } = useSession()
  const token = bidder?.token ?? null
  const [state, dispatch] = useReducer(lotReducer, emptyLotState)
  const [connection, setConnection] = useState<Connection>('connecting')
  const [error, setError] = useState<LoadError | null>(null)
  const [streamNumber, setStreamNumber] = useState(0)
  const unreachable = useRef(false)
  /** Goes up when the bidder changes or the page closes, so that answers still on their way are ignored. */
  const visit = useRef(0)
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined)

  /** For timers and the stream, which should not restart when the bidder signs in. */
  const latestRefresh = useRef<() => Promise<void>>(async () => {})

  const load = useCallback(async () => {
    const thisVisit = visit.current
    clearTimeout(timer.current)
    timer.current = undefined
    try {
      const [lot, history, myBid] = await Promise.all([
        api.lot(id),
        api.history(id),
        token ? api.myBid(id, token).catch(ignoreExpired) : null,
      ])
      if (thisVisit !== visit.current) return
      setError(null)
      if (unreachable.current) {
        unreachable.current = false
        setStreamNumber((number) => number + 1)
      }
      dispatch({ type: 'loaded', lot, history, myBid })
    } catch (problem) {
      if (thisVisit !== visit.current) return
      const notFound = problem instanceof ApiError && problem.status === 404
      setError(notFound ? 'not-found' : 'unavailable')
      if (notFound) return
      unreachable.current = true
      setConnection('reconnecting')
      timer.current = setTimeout(() => latestRefresh.current(), RETRY_DELAY_MS)
    }

    function ignoreExpired(problem: unknown) {
      if (!(problem instanceof ApiError && problem.status === 401)) throw problem
      signOut()
      return null
    }
  }, [id, token, signOut])
  const refresh = useMemo(() => oneAtATime(load), [load])
  useEffect(() => {
    latestRefresh.current = refresh
  }, [refresh])

  useEffect(() => {
    void refresh()
    // A phone may have slept through events without noticing that the connection died.
    const onVisible = () => document.visibilityState === 'visible' && void refresh()
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      document.removeEventListener('visibilitychange', onVisible)
      clearTimeout(timer.current)
      timer.current = undefined
      visit.current++
    }
  }, [refresh])

  // A browser allows only six HTTP/1.1 connections to a server, for all its tabs together.
  // A stream holds one of them, so a tab in the background gives its stream up.
  const visible = useVisible()
  const isLive = state.lot?.status === 'OPEN' && visible
  useEffect(() => {
    if (!visible) setConnection('connecting')
  }, [visible])

  useEffect(() => {
    if (!isLive) return
    return followLot(
      id,
      (event) => dispatch({ type: 'event', event }),
      (next) => {
        setConnection(next)
        // Anything that happened before the stream opened is only in a fresh answer.
        if (next === 'live') void latestRefresh.current()
      },
    )
  }, [id, isLive, streamNumber])

  // A dead connection can look open for minutes, and EventSource hides the server's heartbeats.
  // So ask now and then; if there is no answer, refresh() shows it and later starts a new stream.
  useEffect(() => {
    if (!isLive) return
    const check = setInterval(() => void latestRefresh.current(), CHECK_EVERY_MS)
    return () => clearInterval(check)
  }, [isLive])

  // Several events in a row share one refresh.
  useEffect(() => {
    if (state.refreshFor > 0) timer.current ??= setTimeout(() => latestRefresh.current(), REFRESH_DELAY_MS)
  }, [state.refreshFor])

  return { ...state, connection, error, refresh }
}
