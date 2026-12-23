package dev.liveauction.engine;

/** Why a bid was turned down. */
public enum Reason {
    LOT_NOT_FOUND,
    REQUEST_ID_REUSED,
    NOT_STARTED,
    CLOSED,
    TOO_LOW,
    INVALID_AMOUNT
}
