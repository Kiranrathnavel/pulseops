package io.pulseops.core.exception;

public class DuplicateEventException extends RuntimeException {

    public DuplicateEventException(String eventId) {
        super("Alert already ingested with event_id: " + eventId);
    }
}
