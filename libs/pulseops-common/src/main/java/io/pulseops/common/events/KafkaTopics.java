package io.pulseops.common.events;

public final class KafkaTopics {

    public static final String ALERT_RAW = "alert.raw";
    public static final String ALERT_EVALUATED = "alert.evaluated";
    public static final String INCIDENT_CREATED = "incident.created";
    public static final String INCIDENT_STATE_CHANGED = "incident.state.changed";
    public static final String ESCALATION_TRIGGERED = "escalation.triggered";
    public static final String ESCALATION_CANCELLED = "escalation.cancelled";
    public static final String NOTIFICATION_DISPATCHED = "notification.dispatched";
    public static final String NOTIFICATION_FAILED_DLQ = "notification.failed.dlq";

    private KafkaTopics() {
    }
}
