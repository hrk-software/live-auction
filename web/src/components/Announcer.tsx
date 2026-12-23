import { useEffect, useRef, useState } from 'react'
import { useRemaining } from '../hooks/useRemaining'
import { announcement, type Announced } from '../lib/announcement'

/** The lot page's only live region for changes the bidder did not cause directly. */
export function Announcer({ lot, standing, connection }: Omit<Announced, 'lastMinute'>) {
  const lastMinute = useRemaining(lot.endsAt) <= 60
  const before = useRef<Announced | null>(null)
  const [text, setText] = useState('')

  useEffect(() => {
    const now = { lot, standing, connection, lastMinute }
    const next = before.current && announcement(before.current, now)
    before.current = now
    if (next) setText(next)
  }, [lot, standing, connection, lastMinute])

  return <p className="visually-hidden" role="status">{text}</p>
}
