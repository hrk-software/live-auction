import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { api } from '../api/client'

export type SessionStatus = 'loading' | 'ready' | 'signed-out' | 'failed'

interface Bidder {
  token: string
  name: string
}

interface Session {
  status: SessionStatus
  demo: boolean
  bidder: Bidder | null
  /** Demo mode: asks for a new demo bidder. Also retries when the first load failed. */
  start: () => void
  /** Real mode: checks an access token with the server and keeps it. Throws if it is refused. */
  signIn: (token: string) => Promise<void>
  /** Forgets the token, because the user asked or the server no longer accepts it. */
  signOut: () => void
}

const STORAGE_KEY = 'live-auction.bidder'

// Storage can be blocked by browser settings. The session then lasts until the page is reloaded.
function loadBidder(): Bidder | null {
  try {
    return JSON.parse(sessionStorage.getItem(STORAGE_KEY) ?? 'null')
  } catch {
    return null
  }
}

function saveBidder(bidder: Bidder | null) {
  try {
    if (bidder) sessionStorage.setItem(STORAGE_KEY, JSON.stringify(bidder))
    else sessionStorage.removeItem(STORAGE_KEY)
  } catch {
    // See loadBidder.
  }
}

interface Loaded {
  demo: boolean
  bidder: Bidder | null
}

async function loadSession(): Promise<Loaded> {
  const { demo } = await api.config()
  const bidder = loadBidder() ?? (demo ? await api.startDemo() : null)
  saveBidder(bidder)
  return { demo, bidder }
}

// Shared, so that React running an effect twice in development creates one demo bidder, not two.
let loading: Promise<Loaded> | null = null

const SessionContext = createContext<Session | null>(null)

export function SessionProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<SessionStatus>('loading')
  const [demo, setDemo] = useState(false)
  const [bidder, setBidder] = useState<Bidder | null>(null)

  const start = useCallback(() => {
    setStatus('loading')
    loading ??= loadSession().finally(() => (loading = null))
    loading.then(
      (loaded) => {
        setDemo(loaded.demo)
        setBidder(loaded.bidder)
        setStatus(loaded.bidder ? 'ready' : 'signed-out')
      },
      () => setStatus('failed'),
    )
  }, [])

  useEffect(start, [start])

  const signIn = useCallback(async (token: string) => {
    const { name } = await api.me(token)
    saveBidder({ token, name })
    setBidder({ token, name })
    setStatus('ready')
  }, [])

  const signOut = useCallback(() => {
    saveBidder(null)
    setBidder(null)
    setStatus('signed-out')
  }, [])

  const session = useMemo(
    () => ({ status, demo, bidder, start, signIn, signOut }),
    [status, demo, bidder, start, signIn, signOut],
  )
  return <SessionContext value={session}>{children}</SessionContext>
}

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (!session) throw new Error('useSession needs a SessionProvider above it')
  return session
}
