import { useRef } from 'react'
import { PageTitle } from './components/PageTitle'
import { useSession } from './hooks/useSession'
import { parseRoute, useHash, type Route } from './lib/route'
import { ListPage } from './pages/ListPage'
import { LotPage } from './pages/LotPage'
import { MyBidsPage } from './pages/MyBidsPage'

export function App() {
  const route = parseRoute(useHash())
  const { demo } = useSession()
  const main = useRef<HTMLElement>(null)

  return (
    <>
      {/* A normal #main link would change the route, so this moves focus instead. */}
      <button className="skip" type="button" onClick={() => main.current?.focus()}>Skip to content</button>
      <header className="site-header">
        <div className="site-header-inner">
          <a className="brand" href="#/">Live Auction</a>
          <nav aria-label="Main">
            <a href="#/" aria-current={route.page === 'list' ? 'page' : undefined}>Auctions</a>
            <a href="#/my-bids" aria-current={route.page === 'my-bids' ? 'page' : undefined}>My bids</a>
          </nav>
          {demo && <p className="demo-label">Demo: simulated vehicles and bidders</p>}
        </div>
      </header>
      <main ref={main} tabIndex={-1}>
        <Page route={route} />
      </main>
    </>
  )
}

/** Keys make React start fresh for another lot or tab instead of showing the old one's data. */
function Page({ route }: { route: Route }) {
  switch (route.page) {
    case 'list':
      return <ListPage key={route.status} status={route.status} />
    case 'lot':
      return <LotPage key={route.id} id={route.id} />
    case 'my-bids':
      return <MyBidsPage />
    case 'not-found':
      return (
        <>
          <PageTitle>Page not found</PageTitle>
          <p><a href="#/">See open auctions</a></p>
        </>
      )
  }
}
