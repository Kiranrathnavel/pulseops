package io.pulseops.common.exception;

public class DuplicateEventException extends RuntimeException {

    public DuplicateEventException(String eventId) {
        super("Alert already ingested with event_id: " + eventId);
    }
}
