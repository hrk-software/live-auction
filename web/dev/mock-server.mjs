// A stand-in for the real server: same API, kept in memory, with simulated bidders.
// Run with `npm run mock`. PORT changes the port; DEMO=0 turns demo mode off (token: dev-token).
import { randomUUID } from 'node:crypto'
import { createServer } from 'node:http'

const PORT = Number(process.env.PORT ?? 8080)
const DEMO = process.env.DEMO !== '0'
const EXTENSION_MS = 30_000
const MAX_BID_CENTS = 100_000_000_00
const MINUTE = 60_000

const lots = new Map()
const bidders = new Map() // token -> bidder
let nextBidderId = 1

function addBidder(token, name) {
  const bidder = { id: nextBidderId++, name, admin: false }
  if (token) bidders.set(token, bidder)
  return bidder
}

// ---- Bidding rules ----

function increment(price) {
  if (price < 10_000) return 500
  if (price < 50_000) return 1_000
  if (price < 100_000) return 2_500
  if (price < 500_000) return 5_000
  if (price < 1_000_000) return 10_000
  return 25_000
}

const minimumBid = (lot) => (lot.leaderId === null ? lot.startingPriceCents : lot.price + increment(lot.price))

class Refused extends Error {
  constructor(status, code, extra = {}) {
    super(code)
    this.status = status
    this.body = { type: 'about:blank', title: code, status, code, ...extra }
  }
}

function placeBid(lot, bidder, maxCents, requestId) {
  if (!Number.isInteger(maxCents) || maxCents <= 0 || maxCents > MAX_BID_CENTS) throw new Refused(422, 'INVALID_AMOUNT')
  const saved = bidder.requests?.get(requestId)
  if (saved) {
    if (saved.lotId !== lot.id || saved.maxCents !== maxCents) throw new Refused(409, 'REQUEST_ID_REUSED')
    return { ...saved.result, replayed: true }
  }
  const now = Date.now()
  if (now < lot.startsAt) throw new Refused(409, 'NOT_STARTED')
  if (lot.status !== 'OPEN' || now >= lot.endsAt) throw new Refused(409, 'CLOSED')
  const leads = lot.leaderId === bidder.id
  const minimum = leads ? lot.leaderMax + 1 : minimumBid(lot)
  if (maxCents < minimum) throw new Refused(422, 'TOO_LOW', { minimumCents: minimum })

  if (lot.leaderId === null) {
    Object.assign(lot, { price: lot.startingPriceCents, leaderId: bidder.id, leaderMax: maxCents })
  } else if (leads) {
    lot.leaderMax = maxCents
  } else if (maxCents > lot.leaderMax) {
    const price = Math.min(maxCents, lot.leaderMax + increment(lot.leaderMax))
    Object.assign(lot, { price, leaderId: bidder.id, leaderMax: maxCents })
  } else {
    lot.price = Math.min(lot.leaderMax, maxCents + increment(maxCents))
  }
  if (lot.leaderMax >= lot.reserve) lot.price = Math.max(lot.price, lot.reserve)
  if (lot.endsAt - now < EXTENSION_MS) lot.endsAt = now + EXTENSION_MS

  if (!lot.aliases.has(bidder.id)) lot.aliases.set(bidder.id, `Bidder ${lot.aliases.size + 1}`)
  lot.maxima.set(bidder.id, maxCents)
  lot.bidCount++
  addEvent(lot, 'BID', now)
  const result = {
    seq: lot.events.length,
    priceCents: lot.price,
    leading: lot.leaderId === bidder.id,
    endsAt: iso(lot.endsAt),
    replayed: false,
  }
  bidder.requests ??= new Map()
  bidder.requests.set(requestId, { lotId: lot.id, maxCents, result })
  return result
}

function addEvent(lot, type, at) {
  const event = {
    seq: lot.events.length + 1,
    type,
    at: iso(at),
    priceCents: lot.price,
    bidder: lot.aliases.get(lot.leaderId) ?? null,
    bidCount: lot.bidCount,
    endsAt: iso(lot.endsAt),
    status: lot.status,
    minimumBidCents: minimumBid(lot),
  }
  lot.events.push(event)
  for (const response of lot.watchers) sendEvent(response, event)
}

// ---- What the API shows ----

const iso = (ms) => new Date(ms).toISOString()

const publicLot = (lot) => ({
  id: lot.id,
  title: lot.title,
  description: lot.description,
  modelYear: lot.modelYear,
  odometerMiles: lot.odometerMiles,
  damage: lot.damage,
  startingPriceCents: lot.startingPriceCents,
  priceCents: lot.price,
  minimumBidCents: minimumBid(lot),
  bidCount: lot.bidCount,
  leader: lot.aliases.get(lot.leaderId) ?? null,
  reserveMet: lot.price !== null && lot.price >= lot.reserve,
  startsAt: iso(lot.startsAt),
  endsAt: iso(lot.endsAt),
  serverTime: iso(Date.now()),
  status: lot.status,
  lastSeq: lot.events.length,
})

function myBids(bidder) {
  return [...lots.values()].filter((lot) => lot.maxima.has(bidder.id)).map((lot) => myBid(lot, bidder))
}

function myBid(lot, bidder) {
  if (!lot.maxima.has(bidder.id)) throw new Refused(404, 'NO_BID')
  const leading = lot.leaderId === bidder.id
  return { lot: publicLot(lot), yourMaxCents: lot.maxima.get(bidder.id), leading, won: leading && lot.status === 'SOLD' }
}

const sendEvent = (response, event) =>
  response.write(`id: ${event.seq}\nevent: lot\ndata: ${JSON.stringify(event)}\n\n`)

// ---- HTTP ----

function sendJson(response, status, body) {
  const type = status >= 400 ? 'application/problem+json' : 'application/json'
  response.writeHead(status, { 'Content-Type': type }).end(JSON.stringify(body))
}

async function readJson(request) {
  let text = ''
  for await (const chunk of request) text += chunk
  return JSON.parse(text)
}

function signedIn(request) {
  const bidder = bidders.get(request.headers.authorization?.replace(/^Bearer /, ''))
  if (!bidder) throw new Refused(401, 'UNAUTHORIZED')
  return bidder
}

function findLot(id) {
  const lot = lots.get(Number(id))
  if (!lot) throw new Refused(404, 'LOT_NOT_FOUND')
  return lot
}

function stream(request, response, lot) {
  response.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' })
  response.write(':connected\n\n')
  const lastSeen = request.headers['last-event-id']
  if (lastSeen) lot.events.slice(Number(lastSeen)).forEach((event) => sendEvent(response, event))
  lot.watchers.add(response)
  const heartbeat = setInterval(() => response.write(':\n\n'), 15_000)
  request.on('close', () => {
    clearInterval(heartbeat)
    lot.watchers.delete(response)
  })
}

async function handle(request, response) {
  const url = new URL(request.url, 'http://localhost')
  const route = `${request.method} ${url.pathname}`
  const [, lotId, rest = ''] = /^\/api\/lots\/(\d+)(\/[\w-]+)?$/.exec(url.pathname) ?? []

  if (route === 'GET /api/config') return sendJson(response, 200, { demo: DEMO, serverTime: iso(Date.now()) })
  if (route === 'POST /api/demo/session' && DEMO) {
    const token = randomUUID()
    return sendJson(response, 201, { token, name: addBidder(token, `Demo bidder ${nextBidderId}`).name })
  }
  if (route === 'GET /api/me') {
    const { id, name, admin } = signedIn(request)
    return sendJson(response, 200, { id, name, admin })
  }
  if (route === 'GET /api/me/bids') return sendJson(response, 200, myBids(signedIn(request)))
  if (route === 'GET /api/lots') {
    const open = url.searchParams.get('status') !== 'closed'
    const size = Number(url.searchParams.get('size') ?? 24)
    const start = Number(url.searchParams.get('page') ?? 0) * size
    const found = [...lots.values()].filter((lot) => (lot.status === 'OPEN') === open)
    found.sort((a, b) => (open ? a.endsAt - b.endsAt : b.endsAt - a.endsAt))
    return sendJson(response, 200, { items: found.slice(start, start + size).map(publicLot), total: found.length })
  }
  if (request.method === 'POST' && rest === '/bids') {
    const bidder = signedIn(request)
    const { maxCents } = await readJson(request)
    const result = placeBid(findLot(lotId), bidder, maxCents, request.headers['idempotency-key'])
    return sendJson(response, result.replayed ? 200 : 201, result)
  }
  if (request.method === 'GET' && lotId) {
    const lot = findLot(lotId)
    if (rest === '') return sendJson(response, 200, publicLot(lot))
    if (rest === '/my-bid') return sendJson(response, 200, myBid(lot, signedIn(request)))
    if (rest === '/stream') return stream(request, response, lot)
    if (rest === '/history') {
      const entries = lot.events.slice(-50).reverse()
      return sendJson(response, 200, entries.map(({ seq, type, at, priceCents, bidder, endsAt }) => ({ seq, type, at, priceCents, bidder, endsAt })))
    }
  }
  throw new Refused(404, 'NOT_FOUND')
}

// ---- Vehicles and simulated bidders ----

function addLot(title, modelYear, odometerMiles, damage, description, starting, reserve, endsInMs, crowdLimit, startsInMs = -60 * MINUTE) {
  const now = Date.now()
  const id = lots.size + 1
  lots.set(id, {
    id, title, description, modelYear, odometerMiles, damage,
    startingPriceCents: starting * 100,
    reserve: reserve * 100,
    crowdLimit: crowdLimit * 100, // simulated bidders stop here
    startsAt: now + startsInMs,
    endsAt: now + endsInMs,
    status: 'OPEN',
    price: null, leaderId: null, leaderMax: null, bidCount: 0,
    aliases: new Map(), maxima: new Map(), events: [], watchers: new Set(),
  })
}

addLot('2021 Alder Highmoor 4x4 SUV', 2021, 48210, 'Front end', 'Runs and drives. Front bumper, grille and left headlight are damaged. Airbags did not deploy. Two keys.', 4200, 9000, 14 * MINUTE, 14500)
addLot('2019 Corvane Vessa Sedan', 2019, 71934, 'Rear end', 'Engine starts. Trunk lid and rear bumper need replacing. Clean interior. One key.', 1500, 0, 6 * MINUTE, 5200)
addLot('2022 Tarn Haul 250 Crew Cab Pickup', 2022, 33077, 'None reported', 'Runs and drives. Tow package and bed liner. Service records included.', 12000, 21000, 47 * MINUTE, 26000)
addLot('2017 Pell Portage Cargo Van', 2017, 124560, 'Left side', 'Runs. Sliding door is dented and does not open. Shelving fitted in the back.', 2200, 0, 3 * MINUTE, 4300)
addLot('2020 Junco Pip Hatchback', 2020, 39880, 'Hail', 'Runs and drives. Dents on the roof and hood, glass is intact.', 1800, 3000, 3 * 60 * MINUTE, 1800)
addLot('2018 Solane GT Coupe', 2018, 58112, 'Front end', 'Does not start. Damage to front left wheel and suspension.', 3500, 0, 55_000, 3500)
addLot('2016 Corvane Laurel Wagon', 2016, 98450, 'None reported', 'Runs and drives. Some wear on the driver seat.', 900, 0, 26 * 60 * MINUTE, 1900, 20 * MINUTE)
addLot('2015 Alder Pine SUV', 2015, 131020, 'Rear end', 'Runs. Tailgate does not close.', 1200, 0, MINUTE, 3000)
addLot('2014 Junco Mote Hatchback', 2014, 87300, 'Front end', 'Does not start. Radiator is leaking.', 600, 2500, MINUTE, 900)

const crowd = ['A', 'B', 'C', 'D'].map((name) => addBidder(null, name))
const pick = (items) => items[Math.floor(Math.random() * items.length)]

/** One simulated bidder tries a maximum a few steps above the price. */
function simulateBid(lot) {
  const bidder = pick(crowd.filter((one) => one.id !== lot.leaderId))
  const minimum = minimumBid(lot)
  const max = minimum + increment(minimum) * Math.floor(Math.random() * 4)
  if (max < lot.crowdLimit && Date.now() >= lot.startsAt && Date.now() < lot.endsAt) {
    placeBid(lot, bidder, max, randomUUID())
  }
}

function closeDue() {
  for (const lot of lots.values()) {
    if (lot.status !== 'OPEN' || Date.now() < lot.endsAt) continue
    lot.status = lot.leaderId !== null && lot.price >= lot.reserve ? 'SOLD' : 'UNSOLD'
    addEvent(lot, 'CLOSED', Date.now())
  }
}

const openLots = () => [...lots.values()].filter((lot) => lot.status === 'OPEN')
for (let round = 0; round < 5; round++) openLots().forEach(simulateBid)
// The last two lots start out finished, one sold and one not.
for (const id of [8, 9]) lots.get(id).endsAt = Date.now()
closeDue()
setInterval(() => {
  const lot = pick(openLots())
  if (lot) simulateBid(lot)
}, 1500)
setInterval(closeDue, 500)

if (!DEMO) addBidder('dev-token', 'Dev bidder')

createServer((request, response) => {
  handle(request, response).catch((error) => {
    if (error instanceof Refused) return sendJson(response, error.status, error.body)
    console.error(error)
    sendJson(response, 500, { title: 'Mock server error', status: 500 })
  })
}).listen(PORT, () => console.log(`Mock auction server on http://localhost:${PORT} (${DEMO ? 'demo mode' : 'token: dev-token'})`))
