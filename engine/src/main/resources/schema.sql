CREATE TABLE bidder (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        text  NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    token_hash  bytea NOT NULL UNIQUE,
    is_admin    boolean NOT NULL DEFAULT false,
    created_at  timestamptz NOT NULL
);

-- One row per vehicle. This row is also the lock that puts bids in order.
CREATE TABLE lot (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title                 text   NOT NULL CHECK (length(title) BETWEEN 1 AND 120),
    description           text   NOT NULL DEFAULT '',
    model_year            int    NOT NULL,
    odometer_miles        int    NOT NULL CHECK (odometer_miles >= 0),
    damage                text   NOT NULL DEFAULT 'None reported',
    starting_price_cents  bigint NOT NULL CHECK (starting_price_cents > 0),
    reserve_price_cents   bigint NOT NULL DEFAULT 0 CHECK (reserve_price_cents >= 0),
    starts_at             timestamptz NOT NULL,
    ends_at               timestamptz NOT NULL,
    extension_seconds     int    NOT NULL DEFAULT 30 CHECK (extension_seconds BETWEEN 0 AND 600),
    status                text   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','SOLD','UNSOLD')),
    price_cents           bigint,              -- null until the first bid
    leader_id             bigint REFERENCES bidder(id),
    leader_max_cents      bigint,              -- secret: only the leader may see it
    bid_count             int    NOT NULL DEFAULT 0,
    last_seq              bigint NOT NULL DEFAULT 0,
    CHECK (ends_at > starts_at),
    CHECK ((leader_id IS NULL) = (price_cents IS NULL)),
    CHECK ((leader_id IS NULL) = (leader_max_cents IS NULL)),
    CHECK (price_cents IS NULL OR price_cents <= leader_max_cents)
);
CREATE INDEX lot_closing ON lot (ends_at) WHERE status = 'OPEN';

-- Every accepted bid, never updated or deleted.
CREATE TABLE bid (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    lot_id        bigint NOT NULL REFERENCES lot(id),
    bidder_id     bigint NOT NULL REFERENCES bidder(id),
    request_id    uuid   NOT NULL,
    max_cents     bigint NOT NULL CHECK (max_cents > 0),
    seq           bigint NOT NULL,             -- order inside the lot
    placed_at     timestamptz NOT NULL,
    price_after   bigint NOT NULL,
    leader_after  bigint NOT NULL REFERENCES bidder(id),
    ends_after    timestamptz NOT NULL,
    UNIQUE (bidder_id, request_id),
    UNIQUE (lot_id, seq)
);

-- What the public may see, in order. Written in the same transaction as the change.
CREATE TABLE lot_event (
    lot_id        bigint NOT NULL REFERENCES lot(id),
    seq           bigint NOT NULL,
    type          text   NOT NULL CHECK (type IN ('BID','CLOSED')),
    at            timestamptz NOT NULL,
    price_cents   bigint,
    leader_id     bigint,
    bid_count     int    NOT NULL,
    ends_at       timestamptz NOT NULL,
    status        text   NOT NULL,
    PRIMARY KEY (lot_id, seq)
);
