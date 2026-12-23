import { useSyncExternalStore } from 'react'

export type Route =
  | { page: 'list'; status: 'open' | 'closed' }
  | { page: 'lot'; id: number }
  | { page: 'my-bids' }
  | { page: 'not-found' }

/** Routes live after the #, so the server only ever has to serve index.html. */
export function parseRoute(hash: string): Route {
  const path = hash.replace(/^#/, '')
  if (path === '' || path === '/') return { page: 'list', status: 'open' }
  if (path === '/closed') return { page: 'list', status: 'closed' }
  if (path === '/my-bids') return { page: 'my-bids' }
  const lot = /^\/lots\/(\d{1,15})$/.exec(path)
  return lot ? { page: 'lot', id: Number(lot[1]) } : { page: 'not-found' }
}

function subscribe(onChange: () => void) {
  window.addEventListener('hashchange', onChange)
  return () => window.removeEventListener('hashchange', onChange)
}

export const useHash = () => useSyncExternalStore(subscribe, () => window.location.hash)
