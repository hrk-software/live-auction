import { useCallback } from 'react'
import { api, ApiError } from '../api/client'
import { LotRow } from '../components/LotRow'
import { PageTitle } from '../components/PageTitle'
import { SignIn } from '../components/SignIn'
import { usePolled } from '../hooks/usePolled'
import { useSession } from '../hooks/useSession'
import { formatMoney } from '../lib/money'
import { standingOfMyBid, type Standing } from '../lib/standing'

const LABELS: Record<Standing, string> = {
  none: '',
  leading: 'Leading',
  outbid: 'Outbid',
  won: 'Won',
  lost: 'Not won',
}

export function MyBidsPage() {
  const { bidder, demo, signOut } = useSession()
  return (
    <>
      <PageTitle>My bids</PageTitle>
      {bidder ? (
        <>
          <p className="signed-in">
            Bidding as {bidder.name}.
            {!demo && <button className="link" type="button" onClick={signOut}>Sign out</button>}
          </p>
          <MyBidList token={bidder.token} />
        </>
      ) : (
        <div className="narrow"><SignIn /></div>
      )}
    </>
  )
}

function MyBidList({ token }: { token: string }) {
  const { signOut } = useSession()
  const load = useCallback(async () => {
    try {
      return await api.myBids(token)
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) signOut()
      throw error
    }
  }, [token, signOut])
  const { data, failed, reload } = usePolled(load)

  return (
    <>
      {failed && (
        <div className="notice" role="alert">
          <p>{data ? 'Connection lost. This list may be out of date.' : 'Your bids could not be loaded.'}</p>
          <button className="secondary" type="button" onClick={reload}>Try again</button>
        </div>
      )}
      {!data && !failed && <p>Loading your bids.</p>}
      {data?.length === 0 && (
        <p>You have not bid on anything yet. <a href="#/">See open auctions</a></p>
      )}
      <ul className="lot-list">
        {data?.map((myBid) => {
          const standing = standingOfMyBid(myBid)
          return (
            <LotRow key={myBid.lot.id} lot={myBid.lot}>
              <p className="my-bid">
                <span className={`tag tag-${standing}`}>{LABELS[standing]}</span>
                Your maximum: {formatMoney(myBid.yourMaxCents)}
              </p>
            </LotRow>
          )
        })}
      </ul>
    </>
  )
}
