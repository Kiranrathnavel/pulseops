package io.pulseops.core.exception;

import io.pulseops.core.domain.IncidentStatus;

public class InvalidStateTransitionException extends RuntimeException {

    public InvalidStateTransitionException(IncidentStatus from, IncidentStatus to) {
        super("Cannot transition incident from " + from + " to " + to);
    }
}
