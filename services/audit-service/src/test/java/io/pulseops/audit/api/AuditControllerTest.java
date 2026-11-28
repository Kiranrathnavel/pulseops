package io.pulseops.audit.api;

import io.pulseops.audit.api.dto.AuditEventResponse;
import io.pulseops.audit.service.AuditLedgerService;
import io.pulseops.common.api.GlobalExceptionHandler;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.common.security.GatewayServiceSecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuditController.class)
@Import({GatewayServiceSecurityConfig.class, GlobalExceptionHandler.class})
class AuditControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuditLedgerService auditLedgerService;

    @Test
    void enforcesAuthAndReturnsIncidentTimeline() throws Exception {
        UUID incidentId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/audit/incidents/" + incidentId + "/timeline"))
                .andExpect(status().isUnauthorized());

        AuditEventResponse event = new AuditEventResponse(
                UUID.randomUUID(),
                "evt-1",
                "incident.created",
                "1.0",
                "IncidentCreatedEvent",
                "trace-1",
                incidentId,
                "fp-1",
                Instant.now(),
                Instant.now(),
                Instant.now(),
                Map.of("event_type", "IncidentCreatedEvent")
        );
        when(auditLedgerService.getIncidentTimeline(incidentId)).thenReturn(List.of(event));

        mockMvc.perform(get("/api/v1/audit/incidents/" + incidentId + "/timeline")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].event_type").value("IncidentCreatedEvent"))
                .andExpect(jsonPath("$[0].topic").value("incident.created"));
    }
}
