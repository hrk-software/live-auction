import { useCallback, useState } from 'react'
import { api } from '../api/client'
import { LotRow } from '../components/LotRow'
import { PageTitle } from '../components/PageTitle'
import { usePolled } from '../hooks/usePolled'

const PAGE_SIZE = 24

export function ListPage({ status }: { status: 'open' | 'closed' }) {
  const [page, setPage] = useState(0)
  const load = useCallback(() => api.lots(status, page, PAGE_SIZE), [status, page])
  const { data, failed, reload } = usePolled(load)
  const pages = Math.ceil((data?.total ?? 0) / PAGE_SIZE)
  // Lots leave this list as they close, so the page we are on may stop existing.
  if (data && page > 0 && page >= pages) setPage(Math.max(0, pages - 1))

  return (
    <>
      <PageTitle>{status === 'open' ? 'Open auctions' : 'Closed auctions'}</PageTitle>
      <nav className="tabs" aria-label="Auction status">
        <a href="#/" aria-current={status === 'open' ? 'page' : undefined}>Open</a>
        <a href="#/closed" aria-current={status === 'closed' ? 'page' : undefined}>Closed</a>
      </nav>
      {failed && (
        <div className="notice" role="alert">
          <p>{data ? 'Connection lost. Prices may be out of date.' : 'The auction list could not be loaded.'}</p>
          <button className="secondary" type="button" onClick={reload}>Try again</button>
        </div>
      )}
      {!data && !failed && <p>Loading auctions.</p>}
      {data?.total === 0 && (
        <p>{status === 'open' ? 'No auctions are open right now.' : 'No auctions have closed yet.'}</p>
      )}
      <ul className="lot-list">
        {data?.items.map((lot) => <LotRow key={lot.id} lot={lot} />)}
      </ul>
      {pages > 1 && (
        <nav className="pager" aria-label="Pages">
          <button className="secondary" type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Previous
          </button>
          <span>Page {page + 1} of {pages}</span>
          <button className="secondary" type="button" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
            Next
          </button>
        </nav>
      )}
    </>
  )
}
