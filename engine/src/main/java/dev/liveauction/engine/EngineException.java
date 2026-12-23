package dev.liveauction.engine;

/**
 * The database failed, so the outcome is unknown: the change may or may not have been saved.
 * Sending the same bid again with the same request id is always safe.
 */
public class EngineException extends RuntimeException {

    public EngineException(Throwable cause) {
        super("Database error in the bidding engine", cause);
    }
}
