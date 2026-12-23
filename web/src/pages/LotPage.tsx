import { Announcer } from '../components/Announcer'
import { BidBox } from '../components/BidBox'
import { BidHistory } from '../components/BidHistory'
import { ConnectionNote } from '../components/ConnectionNote'
import { Countdown } from '../components/Countdown'
import { MaxMeter } from '../components/MaxMeter'
import { PageTitle } from '../components/PageTitle'
import { bidCountText, Price } from '../components/Price'
import { StandingNote } from '../components/StandingNote'
import { Vehicle } from '../components/Vehicle'
import { useLot } from '../hooks/useLot'
import type { Lot } from '../api/types'
import { standingOf } from '../lib/standing'
import { bodyStyleOf, damageZoneOf } from '../lib/vehicle'

const number = new Intl.NumberFormat('en-US')

export function LotPage({ id }: { id: number }) {
  const { lot, history, mine, connection, error, refresh } = useLot(id)

  if (error === 'not-found') {
    return (
      <>
        <PageTitle>Lot not found</PageTitle>
        <p>There is no lot {id}. <a href="#/">See open auctions</a></p>
      </>
    )
  }
  if (!lot) {
    if (error === null) return <p>Loading lot {id}.</p>
    return (
      <>
        <PageTitle>Lot could not be loaded</PageTitle>
        <div className="notice" role="alert">
          <p>The server did not answer. We keep trying every few seconds.</p>
          <button className="secondary" type="button" onClick={refresh}>Try now</button>
        </div>
      </>
    )
  }

  const standing = standingOf(lot, mine)
  const damageZone = damageZoneOf(lot.damage)
  return (
    <article className="lot">
      <header className="lot-heading">
        <a className="back" href={lot.status === 'OPEN' ? '#/' : '#/closed'}>
          {lot.status === 'OPEN' ? 'All open auctions' : 'All closed auctions'}
        </a>
        <PageTitle>{lot.title}</PageTitle>
        <p className="quiet">Lot {lot.id}</p>
      </header>

      <figure className="lot-picture">
        <Vehicle style={bodyStyleOf(`${lot.title} ${lot.description}`)} damage={damageZone} />
        <figcaption>
          {damageZone ? 'Drawing, not a photo. The shaded area shows the reported damage.' : 'Drawing, not a photo.'}
        </figcaption>
      </figure>

      <section className="lot-bidding" aria-label="Bidding">
        <div className="figures">
          <Price lot={lot} />
          <Countdown lot={lot} />
        </div>
        <p className="quiet">{bidCountText(lot.bidCount)}, {reserveText(lot)}</p>
        <StandingNote lot={lot} standing={standing} maxCents={mine?.maxCents ?? null} />
        {mine && <MaxMeter lot={lot} maxCents={mine.maxCents} />}
        <BidBox lot={lot} mine={mine} onSettled={refresh} />
        {lot.status === 'OPEN' && <ConnectionNote connection={connection} />}
        <Announcer lot={lot} standing={standing} connection={connection} />
      </section>

      <section className="lot-facts" aria-labelledby="facts">
        <h2 id="facts">Vehicle</h2>
        <dl>
          <div><dt>Year</dt><dd>{lot.modelYear}</dd></div>
          <div><dt>Odometer</dt><dd>{number.format(lot.odometerMiles)} miles</dd></div>
          <div><dt>Damage</dt><dd>{lot.damage}</dd></div>
        </dl>
        <p>{lot.description}</p>
      </section>

      <section className="lot-history" aria-labelledby="history">
        <h2 id="history">Bid history</h2>
        <BidHistory entries={history} myAlias={mine?.alias ?? null} />
      </section>
    </article>
  )
}

function reserveText(lot: Lot): string {
  if (lot.reserveMet) return 'reserve met'
  return lot.status === 'OPEN' ? 'reserve not met yet' : 'reserve not met'
}
