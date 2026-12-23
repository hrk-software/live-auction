# Live Auction web

React and TypeScript, built with Vite. No runtime dependencies besides React.

```
npm ci
npm run mock      # mock API on http://localhost:8080, with simulated bidders
npm run dev       # site on http://localhost:5173, sends /api to port 8080
npm test
npm run build     # type check, then static files in dist/
npm run preview   # serves dist/ with the production Content-Security-Policy
```

`dev/mock-server.mjs` needs only Node. It keeps everything in memory and starts fresh each time.
`PORT=9000 npm run mock` changes the port (also change it in `vite.config.ts`).
`DEMO=0 npm run mock` turns demo mode off; sign in with the token `dev-token`.

Where to look first:

- `src/lib/lotState.ts` orders live events by `seq` and merges them with fetched data.
- `src/lib/bidAttempt.ts` holds the idempotency key and retries when an answer is lost.
- `src/lib/clock.ts` estimates server time, so countdowns ignore the device clock.
- `src/lib/money.ts` turns typed amounts into whole cents.

The lot page holds one event stream, and closes it while its tab is in the background. Over HTTP/1.1 a
browser allows six connections to a server, so six lot pages visible at once, in separate windows,
still use them all up and block bids. Serving the site over HTTP/2 removes that limit.

Pages use `#/` addresses, so the server only has to serve `index.html` and the files in `assets/`.
