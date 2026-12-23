# Live Auction

**Real-time car auctions where two people can't win the same bid.** Bidders enter the most they would pay, and the system bids for them, only as high as needed. Everyone watching sees each new price as it happens.

![A bidder who has just been outbid](docs/lot.png)

Java 21, Spring Boot, PostgreSQL, React and TypeScript.

## Quick start

You need Docker.

```
git clone https://github.com/hrk-software/live-auction
cd live-auction
docker compose up --build
```

Open http://localhost:8080, pick a lot and place a bid. Simulated bidders compete with you. All vehicles are made up.

## The hard part

When hundreds of bids arrive for one car in its last seconds, each one must see the price the last one left behind. If two bids read the same old price, someone wins who shouldn't.

Here, each bid locks its lot's row in PostgreSQL first, so bids on one car are handled one at a time and bids on different cars don't wait for each other's locks. I compared that with two other ways, using 16 threads and 4,000 bids on a single car:

| | Rules broken | Bids accepted per second | Retries |
| --- | ---: | ---: | ---: |
| No lock | 19,709 | 957, many of them wrong | 0 |
| Check and retry | 0 | 437 | 5,869 |
| **Row lock (used here)** | **0** | **631** | **0** |

Each number is the median of 5 runs on a 2-core machine that also ran the database. Bids that arrive too late to beat the price are refused, so fewer are accepted than sent. Check and retry gives those refusals faster, but it accepts fewer bids. Spread over 200 cars, the row lock took about 3,300 bids per second with 0 broken rules, and there the methods were too close in speed to call.

## What it handles

- **A lost connection.** Every bid carries its own ID. If the answer gets lost, sending the bid again returns the first answer and never bids twice
- **Last-second bids.** A bid near the end adds time, so others can respond
- **Secret maximums.** Nobody else's maximum or the exact reserve price is ever sent out
- **Missed updates.** A browser that drops off gets every price it missed when it comes back
- **More than one server.** PostgreSQL tells every server about each new bid, so all viewers stay up to date

## How a bid works

1. Lock the lot's row, then read the clock. Waiting for the lock may have taken the bid past the end.
2. If this bid ID was seen before, return the first answer.
3. Check that the auction is open and the amount is high enough.
4. Work out the new price and leader. This part is pure functions with no database.
5. Save the bid, the event and the new price together, then tell every server.

## How it was tested

- **252 engine tests** against a real PostgreSQL database, including many threads bidding at once
- **A separate audit** replays every saved bid and checks the final price, leader and winner
- **Planted bugs.** 10 mistakes were added to the engine on purpose, one at a time, and the tests caught all 10
- **63 website tests**, and a check on every push that starts the whole app and places a bid

To run them, start PostgreSQL and set `TEST_DATABASE_URL`, `TEST_DATABASE_USER` and `TEST_DATABASE_PASSWORD`:

```
mvn verify
cd web && npm ci && npm test
```

## Where to look first

| | |
| --- | --- |
| `engine/` | The bidding rules, plain Java with no framework. Start with `BiddingEngine` and `BidRules` |
| `app/` | The Spring Boot API, live updates, logins and rate limits |
| `web/` | The React site |

## Limits

There are no payments, photos or identity checks. Servers must keep their clocks in sync, because the end time is checked against the server's clock. It has not been run in production.

MIT license.
