import { useEffect, useId, useRef, useState, type FormEvent } from 'react'
import { api, type ApiError } from '../api/client'
import type { Lot } from '../api/types'
import { useRemaining } from '../hooks/useRemaining'
import { useSession } from '../hooks/useSession'
import { attemptFor, sendUntilKnown, type BidAttempt } from '../lib/bidAttempt'
import type { Mine } from '../lib/lotState'
import { formatMoney, MAX_BID_CENTS, parseMoney } from '../lib/money'
import { minimumFor, standingOf } from '../lib/standing'
import { SignIn } from './SignIn'

const CONFIRM_ABOVE = 5

type Phase =
  | { name: 'editing' | 'sending' | 'checking' }
  | { name: 'confirming' | 'uncertain'; maxCents: number }

interface Props {
  lot: Lot
  mine: Mine | null
  /** Called after every bid, so the page can fetch the new standing. */
  onSettled: () => void
}

export function BidBox({ lot, mine, onSettled }: Props) {
  const { bidder, signOut } = useSession()
  const [text, setText] = useState('')
  const [phase, setPhase] = useState<Phase>({ name: 'editing' })
  const [error, setError] = useState<string | null>(null)
  const [success, setSuccess] = useState<string | null>(null)
  const attempt = useRef<BidAttempt | null>(null)
  const input = useRef<HTMLInputElement>(null)
  const ids = useId()
  const untilStart = useRemaining(lot.startsAt)
  const untilEnd = useRemaining(lot.endsAt)

  const leading = standingOf(lot, mine) === 'leading'
  const minimum = minimumFor(lot, mine)
  const busy = phase.name === 'sending' || phase.name === 'checking'
  const timeUp = lot.status !== 'OPEN' || untilEnd === 0

  function submit(event: FormEvent) {
    event.preventDefault()
    if (busy || timeUp) return
    setSuccess(null)
    const maxCents = parseMoney(text)
    const problem = checkAmount(maxCents, minimum, leading)
    if (maxCents === null || problem) {
      setError(problem)
      input.current?.focus()
      return
    }
    setError(null)
    if (maxCents > minimum * CONFIRM_ABOVE) setPhase({ name: 'confirming', maxCents })
    else void send(maxCents)
  }

  async function send(maxCents: number) {
    if (!bidder) return
    const current = attemptFor(attempt.current, maxCents)
    attempt.current = current
    setError(null)
    setPhase({ name: current.uncertain ? 'checking' : 'sending' })
    const outcome = await sendUntilKnown(
      current,
      () => api.bid(lot.id, current, bidder.token),
      () => setPhase({ name: 'checking' }),
    )
    if (outcome.kind === 'accepted') {
      finish(maxCents)
    } else if (outcome.kind === 'refused') {
      attempt.current = null
      setPhase({ name: 'editing' })
      setError(refusal(outcome.error))
      if (outcome.error.status === 401) signOut()
    } else {
      setPhase({ name: 'uncertain', maxCents })
    }
    onSettled()
  }

  function finish(maxCents: number) {
    attempt.current = null
    setPhase({ name: 'editing' })
    setText('')
    setSuccess(`Bid placed. Your maximum is ${formatMoney(maxCents)}.`)
  }

  // An amount we send is always above our old maximum, so seeing it as our maximum proves the bid arrived.
  const arrived = phase.name === 'uncertain' && mine?.maxCents === phase.maxCents ? phase.maxCents : null
  useEffect(() => {
    if (arrived !== null) finish(arrived)
  }, [arrived])

  function changeAmount() {
    setPhase({ name: 'editing' })
    // The field is rendered again first.
    requestAnimationFrame(() => input.current?.focus())
  }

  const messages = (
    <>
      <p className="form-error" role="alert">{error}</p>
      <div className="form-status" role="status">
        {phase.name === 'checking' && (
          <p>
            <strong>Checking your bid.</strong> The connection dropped before we got an answer. We are asking again;
            your bid can only count once.
          </p>
        )}
        {success && <p>{success}</p>}
      </div>
    </>
  )

  if (!bidder && (!timeUp || phase.name === 'uncertain')) {
    return (
      <div className="bid-box">
        {messages}
        <SignIn />
      </div>
    )
  }
  if (phase.name === 'uncertain') {
    return (
      <Question
        title="We could not confirm your bid"
        text={`Your bid of ${formatMoney(phase.maxCents)} may or may not have been placed. Checking again is safe: it can only count once.`}
        yes="Check again"
        no="Change amount"
        onYes={() => send(phase.maxCents)}
        onNo={changeAmount}
      />
    )
  }
  if (phase.name === 'confirming' && !timeUp) {
    return (
      <Question
        title={`Bid up to ${formatMoney(phase.maxCents)}?`}
        text={`That is more than ${CONFIRM_ABOVE} times the minimum of ${formatMoney(minimum)}. Bids cannot be withdrawn.`}
        yes={`Yes, bid up to ${formatMoney(phase.maxCents)}`}
        no="Change amount"
        onYes={() => send(phase.maxCents)}
        onNo={changeAmount}
      />
    )
  }
  if (timeUp && !busy) {
    return (
      <div className="bid-box">
        {lot.status === 'OPEN' && <p>Time is up. Waiting for the final result.</p>}
        {messages}
      </div>
    )
  }
  if (untilStart > 0) return <p className="bid-box">You can bid when this lot starts.</p>
  return (
    <form className="bid-box" onSubmit={submit} noValidate>
      <label htmlFor={`${ids}amount`}>{leading ? 'Raise your maximum' : 'Your maximum bid'}</label>
      <div className="money-field">
        <span aria-hidden="true">$</span>
        <input
          ref={input}
          id={`${ids}amount`}
          inputMode="decimal"
          autoComplete="off"
          value={text}
          readOnly={busy}
          aria-invalid={error !== null}
          aria-describedby={`${ids}minimum ${ids}explain`}
          onChange={(event) => {
            setText(event.target.value)
            setError(null)
          }}
        />
      </div>
      <p id={`${ids}minimum`} className="field-hint">
        {leading ? `More than ${formatMoney(minimum - 1)}` : `${formatMoney(minimum)} or more`}
      </p>
      <button className="primary" type="submit" aria-disabled={busy}>
        {busy ? 'Placing bid' : leading ? 'Raise maximum' : 'Place bid'}
      </button>
      {messages}
      <p id={`${ids}explain`} className="quiet">
        Enter the most you would pay, and we bid for you only as high as needed to keep you in front.
      </p>
    </form>
  )
}

function checkAmount(maxCents: number | null, minimum: number, leading: boolean): string | null {
  if (maxCents === null) return `Enter an amount up to ${formatMoney(MAX_BID_CENTS)}, such as 5,250 or 5250.00.`
  return maxCents < minimum ? tooLow(minimum, leading) : null
}

function tooLow(minimum: number, leading: boolean): string {
  return leading
    ? `You already lead with ${formatMoney(minimum - 1)}. Enter more than that to raise it.`
    : `The minimum bid is now ${formatMoney(minimum)}.`
}

function refusal(error: ApiError): string {
  switch (error.code) {
    case 'TOO_LOW':
      return error.minimumCents === null
        ? 'That bid is too low. Enter a higher amount.'
        : `Your bid was not placed. The minimum is now ${formatMoney(error.minimumCents)}.`
    case 'CLOSED':
      return 'Your bid was not placed. Bidding ended before it arrived.'
    case 'NOT_STARTED':
      return 'Your bid was not placed. This lot has not started yet.'
    case 'INVALID_AMOUNT':
      return `Your bid was not placed. Enter an amount up to ${formatMoney(MAX_BID_CENTS)}.`
    case 'LOT_NOT_FOUND':
      return 'Your bid was not placed. This lot no longer exists.'
  }
  if (error.status === 401) return 'Your bid was not placed. Your sign-in is no longer valid.'
  if (error.status === 429) {
    return `Your bid was not placed. Too many bids in a short time; try again in ${error.retryAfterSeconds || 1} s.`
  }
  return 'Your bid was not placed. Check the amount and try again.'
}

interface QuestionProps {
  title: string
  text: string
  yes: string
  no: string
  onYes: () => void
  onNo: () => void
}

/** Replaces the form until the bidder decides. Takes focus, so it is read out and Enter cannot confirm by accident. */
function Question({ title, text, yes, no, onYes, onNo }: QuestionProps) {
  const heading = useRef<HTMLHeadingElement>(null)
  useEffect(() => heading.current?.focus(), [])
  return (
    <div className="bid-box question" role="group" aria-label={title}>
      <h3 ref={heading} tabIndex={-1}>{title}</h3>
      <p>{text}</p>
      <button className="primary" type="button" onClick={onYes}>{yes}</button>
      <button className="secondary" type="button" onClick={onNo}>{no}</button>
    </div>
  )
}
