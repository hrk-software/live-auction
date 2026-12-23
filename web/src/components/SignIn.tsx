import { useId, useState, type FormEvent } from 'react'
import { ApiError } from '../api/client'
import { useSession } from '../hooks/useSession'

/** Whatever the visitor needs to do before they can bid. */
export function SignIn() {
  const { status, demo, start } = useSession()
  if (status === 'loading') return <p>Getting your bidder account ready.</p>
  if (status === 'failed') {
    return (
      <>
        <p>We could not reach the server, so bidding is not available yet.</p>
        <button className="secondary" type="button" onClick={start}>Try again</button>
      </>
    )
  }
  if (demo) {
    return (
      <>
        <p>Your demo session has ended. A new one starts with no bids.</p>
        <button className="primary" type="button" onClick={start}>Start a new demo session</button>
      </>
    )
  }
  return <TokenForm />
}

function TokenForm() {
  const { signIn } = useSession()
  const [token, setToken] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const id = useId()

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (busy || !token.trim()) return
    setBusy(true)
    setError(null)
    try {
      await signIn(token.trim())
    } catch (problem) {
      const refused = problem instanceof ApiError && problem.status === 401
      setError(refused ? 'That token is not valid. Check it and try again.' : 'We could not reach the server. Try again.')
      setBusy(false)
    }
  }

  return (
    <form className="token-form" onSubmit={submit}>
      <label htmlFor={id}>Access token</label>
      <input
        id={id}
        type="password"
        autoComplete="off"
        value={token}
        onChange={(event) => setToken(event.target.value)}
      />
      <p className="field-hint">The auction house gives you this. It is kept until you close this tab.</p>
      <button className="primary" type="submit" aria-disabled={busy}>Sign in to bid</button>
      <p className="form-error" role="alert">{error}</p>
    </form>
  )
}
