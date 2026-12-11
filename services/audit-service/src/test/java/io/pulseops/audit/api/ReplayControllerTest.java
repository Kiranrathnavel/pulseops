package io.pulseops.audit.api;

import io.pulseops.audit.api.dto.ReplayResponse;
import io.pulseops.audit.service.ReplayService;
import io.pulseops.common.api.GlobalExceptionHandler;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.common.security.GatewayServiceSecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ReplayController.class)
@Import({GatewayServiceSecurityConfig.class, GlobalExceptionHandler.class})
class ReplayControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReplayService replayService;

    @Test
    void enforcesAdminOnlyAccessAndReturnsSnakeCaseReplaySummary() throws Exception {
        String requestBody = """
                {
                  "start_time": "2026-12-01T10:00:00Z",
                  "end_time": "2026-12-01T11:00:00Z",
                  "source_filter": "prometheus",
                  "dry_run": true
                }
                """;

        mockMvc.perform(post("/api/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/replay")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isForbidden());

        UUID replayId = UUID.randomUUID();
        when(replayService.replayEvents(any(), eq("admin@pulseops.io"))).thenReturn(new ReplayResponse(
                replayId,
                Instant.parse("2026-12-01T10:00:00Z"),
                Instant.parse("2026-12-01T11:00:00Z"),
                "prometheus",
                3,
                0,
                true,
                true,
                Map.of("replay.alert.raw", 3),
                List.of("replay.alert.raw")
        ));

        mockMvc.perform(post("/api/v1/replay")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN,OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replay_id").value(replayId.toString()))
                .andExpect(jsonPath("$.source_filter").value("prometheus"))
                .andExpect(jsonPath("$.matched_events").value(3))
                .andExpect(jsonPath("$.published_events").value(0))
                .andExpect(jsonPath("$.notification_dispatch_disabled").value(true))
                .andExpect(jsonPath("$.dry_run").value(true))
                .andExpect(jsonPath("$.replay_topics[0]").value("replay.alert.raw"));
    }

    @Test
    void rejectsMissingRequiredTimestamps() throws Exception {
        mockMvc.perform(post("/api/v1/replay")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source_filter\":\"prometheus\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
