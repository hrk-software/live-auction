import type { ReactNode } from 'react'
import type { Lot } from '../api/types'
import { bodyStyleOf } from '../lib/vehicle'
import { Countdown } from './Countdown'
import { bidCountText, Price } from './Price'
import { Vehicle } from './Vehicle'

const miles = new Intl.NumberFormat('en-US')

/** One line of a list. The link covers the whole row, so there is one tab stop per lot. */
export function LotRow({ lot, children }: { lot: Lot; children?: ReactNode }) {
  return (
    <li className="lot-row">
      <div className="lot-row-picture">
        <Vehicle style={bodyStyleOf(`${lot.title} ${lot.description}`)} />
      </div>
      <div className="lot-row-about">
        <h2 className="lot-row-title">
          <a href={`#/lots/${lot.id}`}>{lot.title}</a>
        </h2>
        <p className="quiet">
          Lot {lot.id}, {miles.format(lot.odometerMiles)} miles
        </p>
        <p className="quiet">Damage: {lot.damage}</p>
        {children}
      </div>
      <div className="lot-row-price">
        <Price lot={lot} />
        <span className="quiet">
          {bidCountText(lot.bidCount)}
          {lot.status === 'UNSOLD' && ', not sold'}
        </span>
      </div>
      <Countdown lot={lot} />
    </li>
  )
}
