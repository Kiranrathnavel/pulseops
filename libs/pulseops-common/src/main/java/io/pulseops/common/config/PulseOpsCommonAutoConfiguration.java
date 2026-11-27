package io.pulseops.common.config;

import io.pulseops.common.api.GlobalExceptionHandler;
import io.pulseops.common.security.GatewayServiceSecurityConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@Import({GatewayServiceSecurityConfig.class, GlobalExceptionHandler.class})
public class PulseOpsCommonAutoConfiguration {
}
