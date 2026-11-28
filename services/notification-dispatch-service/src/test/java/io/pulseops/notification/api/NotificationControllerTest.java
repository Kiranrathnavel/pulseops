package io.pulseops.notification.api;

import io.pulseops.common.api.GlobalExceptionHandler;
import io.pulseops.common.security.GatewaySecurityHeaders;
import io.pulseops.common.security.GatewayServiceSecurityConfig;
import io.pulseops.notification.api.dto.NotificationResponse;
import io.pulseops.notification.domain.NotificationChannel;
import io.pulseops.notification.domain.NotificationStatus;
import io.pulseops.notification.service.NotificationDispatchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = NotificationController.class)
@Import({GatewayServiceSecurityConfig.class, GlobalExceptionHandler.class})
class NotificationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NotificationDispatchService dispatchService;

    @Test
    void enforcesAuthAndListsNotificationStatuses() throws Exception {
        mockMvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized());

        NotificationResponse response = new NotificationResponse(
                UUID.randomUUID(),
                "evt-1",
                UUID.randomUUID(),
                "IncidentCreatedEvent",
                NotificationChannel.EMAIL,
                "oncall@pulseops.local",
                "[P1] New Incident",
                "Incident opened",
                NotificationStatus.SENT,
                1,
                null,
                Instant.now(),
                Instant.now(),
                Instant.now(),
                List.of()
        );
        when(dispatchService.listNotifications(any(), any(), any())).thenReturn(new PageImpl<>(List.of(response)));

        mockMvc.perform(get("/api/v1/notifications")
                        .header(GatewaySecurityHeaders.HEADER_USER_ID, "viewer@pulseops.io")
                        .header(GatewaySecurityHeaders.HEADER_ROLES, "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("SENT"))
                .andExpect(jsonPath("$.content[0].channel").value("EMAIL"));
    }
}
