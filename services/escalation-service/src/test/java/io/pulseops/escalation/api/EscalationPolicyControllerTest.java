package io.pulseops.escalation.api;

import io.pulseops.common.api.GlobalExceptionHandler;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.common.security.GatewayServiceSecurityConfig;
import io.pulseops.escalation.api.dto.PolicyDtos.PolicyResponse;
import io.pulseops.escalation.service.DirectoryService;
import io.pulseops.escalation.service.EscalationJobService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = EscalationPolicyController.class)
@Import({GatewayServiceSecurityConfig.class, GlobalExceptionHandler.class})
class EscalationPolicyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DirectoryService directoryService;

    @MockitoBean
    private EscalationJobService jobService;

    @Test
    void enforcesAdminWriteAndViewerReadPermissions() throws Exception {
        mockMvc.perform(get("/api/v1/escalation-policies"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/escalation-policies")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"default-policy","tier1_wait_seconds":60}
                                """))
                .andExpect(status().isForbidden());

        PolicyResponse created = new PolicyResponse(
                UUID.randomUUID(), "default-policy", null, 60, 120,
                null, null, true, true, Instant.now(), Instant.now());
        when(directoryService.createPolicy(any())).thenReturn(created);
        when(directoryService.listPolicies()).thenReturn(List.of(created));

        mockMvc.perform(post("/api/v1/escalation-policies")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"default-policy","tier1_wait_seconds":60,"tier2_wait_seconds":120,"is_default":true}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("default-policy"))
                .andExpect(jsonPath("$.is_default").value(true));

        mockMvc.perform(get("/api/v1/escalation-policies")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tier1_wait_seconds").value(60));
    }
}
