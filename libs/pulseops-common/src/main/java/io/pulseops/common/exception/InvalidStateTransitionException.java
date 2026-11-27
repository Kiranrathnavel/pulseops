package io.pulseops.common.exception;

import io.pulseops.common.domain.IncidentStatus;

public class InvalidStateTransitionException extends RuntimeException {

    public InvalidStateTransitionException(IncidentStatus from, IncidentStatus to) {
        super("Cannot transition incident from " + from + " to " + to);
    }
}
