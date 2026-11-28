package io.pulseops.common.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IncidentStatusTest {

    @Test
    void permitsValidLifecycleTransitions() {
        assertThat(IncidentStatus.FIRING.canTransitionTo(IncidentStatus.ACKNOWLEDGED)).isTrue();
        assertThat(IncidentStatus.FIRING.canTransitionTo(IncidentStatus.ESCALATED)).isTrue();
        assertThat(IncidentStatus.FIRING.canTransitionTo(IncidentStatus.RESOLVED)).isTrue();
        assertThat(IncidentStatus.ESCALATED.canTransitionTo(IncidentStatus.ACKNOWLEDGED)).isTrue();
        assertThat(IncidentStatus.ESCALATED.canTransitionTo(IncidentStatus.CRITICAL)).isTrue();
        assertThat(IncidentStatus.ESCALATED.canTransitionTo(IncidentStatus.RESOLVED)).isTrue();
        assertThat(IncidentStatus.CRITICAL.canTransitionTo(IncidentStatus.ACKNOWLEDGED)).isTrue();
        assertThat(IncidentStatus.CRITICAL.canTransitionTo(IncidentStatus.RESOLVED)).isTrue();
        assertThat(IncidentStatus.ACKNOWLEDGED.canTransitionTo(IncidentStatus.RESOLVED)).isTrue();
        assertThat(IncidentStatus.RESOLVED.canTransitionTo(IncidentStatus.CLOSED)).isTrue();
    }

    @Test
    void rejectsInvalidTransitions() {
        assertThat(IncidentStatus.FIRING.canTransitionTo(IncidentStatus.CLOSED)).isFalse();
        assertThat(IncidentStatus.FIRING.canTransitionTo(IncidentStatus.CRITICAL)).isFalse();
        assertThat(IncidentStatus.FIRING.canTransitionTo(IncidentStatus.FIRING)).isFalse();
        assertThat(IncidentStatus.ACKNOWLEDGED.canTransitionTo(IncidentStatus.ESCALATED)).isFalse();
        assertThat(IncidentStatus.ACKNOWLEDGED.canTransitionTo(IncidentStatus.CRITICAL)).isFalse();
        assertThat(IncidentStatus.ACKNOWLEDGED.canTransitionTo(IncidentStatus.CLOSED)).isFalse();
        assertThat(IncidentStatus.RESOLVED.canTransitionTo(IncidentStatus.ACKNOWLEDGED)).isFalse();
        assertThat(IncidentStatus.CLOSED.canTransitionTo(IncidentStatus.FIRING)).isFalse();
        assertThat(IncidentStatus.CLOSED.canTransitionTo(IncidentStatus.RESOLVED)).isFalse();
        assertThat(IncidentStatus.FIRING.canTransitionTo(null)).isFalse();
    }
}
