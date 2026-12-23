import { useEffect, useState } from 'react'
import { serverClock } from '../lib/clock'

function secondsUntil(iso: string): number {
  return Math.max(0, Math.ceil((Date.parse(iso) - serverClock.now()) / 1000))
}

/** Whole seconds until a server time. Checks four times a second, renders only when the number changes. */
export function useRemaining(iso: string): number {
  const [seconds, setSeconds] = useState(() => secondsUntil(iso))
  useEffect(() => {
    const update = () => setSeconds(secondsUntil(iso))
    update()
    const timer = setInterval(update, 250)
    return () => clearInterval(timer)
  }, [iso])
  return seconds
}
