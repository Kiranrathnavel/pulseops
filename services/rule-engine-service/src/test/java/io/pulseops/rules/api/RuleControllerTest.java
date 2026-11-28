package io.pulseops.rules.api;

import io.pulseops.common.api.GlobalExceptionHandler;
import io.pulseops.common.domain.IncidentPriority;
import io.pulseops.common.exception.DuplicateResourceException;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.common.security.GatewayServiceSecurityConfig;
import io.pulseops.rules.api.dto.RuleListCache;
import io.pulseops.rules.api.dto.RuleResponse;
import io.pulseops.rules.service.RuleService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RuleController.class)
@Import({GatewayServiceSecurityConfig.class, GlobalExceptionHandler.class})
class RuleControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RuleService ruleService;

    @Test
    void enforcesRbacAndReturnsConflictOnRankTie() throws Exception {
        mockMvc.perform(get("/api/v1/rules"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "operator@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "OPERATOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"r1","rank":1,"priority_mapping":"P1"}
                                """))
                .andExpect(status().isForbidden());

        UUID ruleId = UUID.randomUUID();
        RuleResponse saved = new RuleResponse(
                ruleId,
                "prod-crit",
                1,
                "default",
                "prometheus",
                "CRITICAL",
                Map.of("env", "prod"),
                IncidentPriority.P1,
                300,
                null,
                true,
                "admin@pulseops.io",
                Instant.now(),
                Instant.now(),
                0L
        );
        when(ruleService.createRule(any(), eq("admin@pulseops.io"))).thenReturn(saved);

        mockMvc.perform(post("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"prod-crit","rank":1,"source_pattern":"prometheus","severity_pattern":"CRITICAL","priority_mapping":"P1"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("prod-crit"))
                .andExpect(jsonPath("$.priority_mapping").value("P1"));

        when(ruleService.createRule(any(), eq("admin@pulseops.io")))
                .thenThrow(new DuplicateResourceException("Active rule already exists for scope 'default' with rank 1"));

        mockMvc.perform(post("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "admin@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"other-rule","rank":1,"priority_mapping":"P2"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"));

        when(ruleService.listRules()).thenReturn(new RuleListCache(List.of(saved)));
        mockMvc.perform(get("/api/v1/rules")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("prod-crit"));
    }
}
